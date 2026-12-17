package com.campusforge.projects;

import com.campusforge.api.ApiError;
import com.campusforge.api.ApiException;
import com.campusforge.applications.ApplicationService;
import com.campusforge.memberships.MembershipService;
import com.campusforge.scheduling.Schedule;
import com.campusforge.skills.SkillCatalog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.projects.ProjectController.*;

@Service
class ProjectService {
    private static final String PROJECTS = """
        SELECT p.*, viewer.role AS viewer_role, (
            SELECT count(*) FROM project_membership m WHERE m.project_id = p.id
        ) AS member_count, ARRAY(
            SELECT s.normalized_name FROM project_skill ps JOIN skill s ON s.id = ps.skill_id
            WHERE ps.project_id = p.id ORDER BY s.normalized_name
        ) AS required_skills, COALESCE((
            SELECT jsonb_agg(jsonb_build_object('id', r.id, 'title', r.title, 'slots', r.slots)
                ORDER BY r.normalized_title)
            FROM role_opening r WHERE r.project_id = p.id
        ), '[]'::jsonb) AS roles
        FROM project p
        LEFT JOIN project_membership viewer ON viewer.project_id = p.id AND viewer.user_id = :viewer
        """;
    private static final Pattern GITHUB_REPOSITORY = Pattern.compile(
        "https://github\\.com/([a-z0-9][a-z0-9-]{0,38})/([a-z0-9_.-]{1,100})/?", Pattern.CASE_INSENSITIVE);
    private static final String PAGE_ORDER = " ORDER BY p.created_at DESC, p.id DESC LIMIT :limit OFFSET :offset";
    private static final TypeReference<List<Role>> ROLES = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final SkillCatalog skills;
    private final ObjectMapper json;

    private final MembershipService memberships;
    private final ApplicationService applications;

    ProjectService(JdbcClient jdbc, SkillCatalog skills, ObjectMapper json,
                   MembershipService memberships, ApplicationService applications) {
        this.memberships = memberships;
        this.applications = applications;
        this.jdbc = jdbc;
        this.skills = skills;
        this.json = json;
    }

    ProjectPage discover(UUID userId, Discovery filters) {
        return page(jdbc.sql(PROJECTS + """
            WHERE p.status = 'OPEN'
              AND (:query = '' OR strpos(lower(p.title), lower(:query)) > 0
                    OR strpos(lower(p.description), lower(:query)) > 0)
              AND (:skill = '' OR EXISTS (
                  SELECT 1 FROM project_skill ps JOIN skill s ON s.id = ps.skill_id
                  WHERE ps.project_id = p.id AND s.normalized_name = :skill
              ))
              AND (:role = '' OR EXISTS (
                  SELECT 1 FROM role_opening r WHERE r.project_id = p.id AND r.normalized_title = :role
              ))
            """ + PAGE_ORDER)
            .param("viewer", userId)
            .param("query", orEmpty(filters.query()).strip())
            .param("skill", SkillCatalog.normalize(orEmpty(filters.skill())))
            .param("role", SkillCatalog.normalize(orEmpty(filters.role()))), filters.pagination());
    }

    ProjectPage mine(UUID userId, Pagination pagination, boolean includeJoined) {
        String filter = includeJoined ? "WHERE viewer.user_id IS NOT NULL" : "WHERE p.owner_id = :viewer";
        return page(jdbc.sql(PROJECTS + filter + PAGE_ORDER).param("viewer", userId), pagination);
    }

    Project get(UUID userId, UUID id) {
        return jdbc.sql(PROJECTS + "WHERE p.id = :id AND (p.status = 'OPEN' OR viewer.user_id IS NOT NULL)")
            .param("id", id).param("viewer", userId)
            .query(this::readProject).optional()
            .orElseThrow(() -> new ApiException(404, "PROJECT_NOT_FOUND", "Project could not be found."));
    }

    @Transactional
    public Project create(UUID owner, Create request) {
        UUID id = UUID.randomUUID();
        List<String> requiredSkills = normalizeSkills(request.requiredSkills());
        Map<String, RoleInput> roles = validateRoles(request.roles(), request.capacity());
        jdbc.sql("""
                INSERT INTO project (id, owner_id, title, description, capacity, status, meeting_schedule, repository_url)
                VALUES (:id, :owner, :title, :description, :capacity, 'DRAFT', :schedule, :repositoryUrl)
                """)
            .param("id", id).param("owner", owner).param("title", requiredText(request.title(), "title"))
            .param("description", requiredText(request.description(), "description")).param("capacity", request.capacity())
            .param("schedule", (request.meetingSchedule() == null ? Schedule.UNSPECIFIED : request.meetingSchedule()).name())
            .param("repositoryUrl", orEmpty(repositoryUrl(request.repositoryUrl())))
            .update();
        memberships.registerOwner(id, owner);
        replaceSkills(id, requiredSkills);
        saveRoles(id, roles);
        return get(owner, id);
    }

    @Transactional
    public Project update(UUID owner, UUID id, Update request) {
        boolean ownsProject = jdbc.sql("SELECT id FROM project WHERE id = :id AND owner_id = :owner FOR UPDATE")
            .param("id", id).param("owner", owner).query(UUID.class).optional().isPresent();
        Project current = get(owner, id);
        if (!ownsProject) {
            throw new ApiException(403, "FORBIDDEN", "Only the owner can edit this project.");
        }

        Status status = request.status() == null ? current.status() : request.status();
        validateTransition(current.status(), status);
        int capacity = request.capacity() == null ? current.capacity() : request.capacity();
        if (capacity < current.memberCount()) {
            throw new ApiException(409, "PROJECT_CAPACITY_IN_USE", "Capacity cannot be below the existing team size.");
        }
        List<RoleInput> roleInputs = request.roles() == null
            ? current.roles().stream().map(role -> new RoleInput(role.title(), role.slots())).toList()
            : request.roles();
        Map<String, RoleInput> roles = validateRoles(roleInputs, capacity);
        if (request.roles() != null) {
            checkRoleChanges(id, current.roles(), roles);
        }

        jdbc.sql("""
                UPDATE project SET title = :title, description = :description, capacity = :capacity, status = :status,
                    meeting_schedule = COALESCE(:schedule, meeting_schedule),
                    repository_url = COALESCE(:repositoryUrl, repository_url)
                WHERE id = :id
                """)
            .param("id", id)
            .param("title", request.title() == null ? current.title() : requiredText(request.title(), "title"))
            .param("description", request.description() == null
                ? current.description() : requiredText(request.description(), "description"))
            .param("schedule", request.meetingSchedule() == null ? null : request.meetingSchedule().name())
            .param("repositoryUrl", repositoryUrl(request.repositoryUrl()))
            .param("capacity", capacity).param("status", status.name()).update();
        if (request.requiredSkills() != null) {
            replaceSkills(id, normalizeSkills(request.requiredSkills()));
        }
        if (request.roles() != null) {
            saveRoles(id, roles);
        }
        return get(owner, id);
    }

    private ProjectPage page(JdbcClient.StatementSpec statement, Pagination pagination) {
        List<Project> results = statement
            .param("limit", pagination.size() + 1).param("offset", pagination.page() * pagination.size())
            .query(this::readProject).list();
        boolean hasNext = results.size() > pagination.size() && pagination.page() < 10000;
        return new ProjectPage(results.subList(0, Math.min(results.size(), pagination.size())),
            pagination.page(), pagination.size(), hasNext);
    }

    private Project readProject(ResultSet row, int rowNumber) throws SQLException {
        List<Role> roles;
        try {
            roles = json.readValue(row.getString("roles"), ROLES);
        } catch (JsonProcessingException exception) {
            throw new SQLException("Could not read project roles", exception);
        }
        return new Project(row.getObject("id", UUID.class), row.getObject("owner_id", UUID.class),
            row.getString("title"), row.getString("description"), row.getInt("capacity"),
            Status.valueOf(row.getString("status")), row.getObject("created_at", OffsetDateTime.class).toInstant(),
            Arrays.asList((String[]) row.getArray("required_skills").getArray()), roles,
            row.getString("viewer_role"), row.getInt("member_count"), Schedule.valueOf(row.getString("meeting_schedule")),
            row.getString("repository_url"));
    }

    private void replaceSkills(UUID id, List<String> names) {
        jdbc.sql("DELETE FROM project_skill WHERE project_id = :id").param("id", id).update();
        for (String name : names) {
            jdbc.sql("INSERT INTO project_skill (project_id, skill_id) VALUES (:id, :skill)")
                .param("id", id).param("skill", skills.resolve(name)).update();
        }
    }

    private void checkRoleChanges(UUID projectId, List<Role> existing, Map<String, RoleInput> updated) {
        for (Role role : existing) {
            RoleInput next = updated.get(SkillCatalog.normalize(role.title()));
            if (next == null && applications.hasRoleApplications(projectId, role.id())) {
                throw new ApiException(409, "ROLE_IN_USE", "A role with application history cannot be removed.");
            }
            if (next != null && next.slots() < role.slots()
                    && next.slots() < memberships.assignedRoleCount(projectId, role.id())) {
                throw new ApiException(409, "ROLE_CAPACITY_IN_USE", "Role slots cannot be below the number of assigned members.");
            }
        }
    }

    private void saveRoles(UUID id, Map<String, RoleInput> roles) {
        for (var entry : roles.entrySet()) {
            jdbc.sql("""
                    INSERT INTO role_opening (id, project_id, title, normalized_title, slots)
                    VALUES (:id, :project, :title, :name, :slots)
                    ON CONFLICT (project_id, normalized_title)
                    DO UPDATE SET title = EXCLUDED.title, slots = EXCLUDED.slots
                    """)
                .param("id", UUID.randomUUID()).param("project", id).param("name", entry.getKey())
                .param("title", entry.getValue().title()).param("slots", entry.getValue().slots()).update();
        }
        if (roles.isEmpty()) {
            jdbc.sql("DELETE FROM role_opening WHERE project_id = :id").param("id", id).update();
        } else {
            jdbc.sql("DELETE FROM role_opening WHERE project_id = :id AND normalized_title NOT IN (:names)")
                .param("id", id).param("names", roles.keySet()).update();
        }
    }

    private static Map<String, RoleInput> validateRoles(List<RoleInput> inputs, int capacity) {
        Map<String, RoleInput> roles = new LinkedHashMap<>();
        if (inputs == null) return roles;
        int slots = 0;
        for (RoleInput input : inputs) {
            String title = requiredText(input.title(), "roles");
            if (roles.putIfAbsent(SkillCatalog.normalize(title), new RoleInput(title, input.slots())) != null) {
                throw invalid("roles", "Role titles must be unique.");
            }
            slots += input.slots();
        }
        if (slots >= capacity) {
            throw invalid("roles", "Role slots must fit within the spaces available after the owner.");
        }
        return roles;
    }

    private static void validateTransition(Status from, Status to) {
        boolean allowed = switch (from) {
            case DRAFT -> to == Status.DRAFT || to == Status.OPEN;
            case OPEN -> to == Status.OPEN || to == Status.CLOSED || to == Status.ARCHIVED;
            case CLOSED -> to == Status.CLOSED || to == Status.ARCHIVED;
            case ARCHIVED -> false;
        };
        if (!allowed) {
            throw new ApiException(409, "PROJECT_STATE_CONFLICT", "That change is unavailable for this project.");
        }
    }

    private static List<String> normalizeSkills(List<String> inputs) {
        if (inputs == null) return List.of();
        List<String> names = inputs.stream().map(SkillCatalog::normalize).distinct().sorted().toList();
        if (names.stream().anyMatch(name -> name.isBlank() || name.length() > 50)) {
            throw invalid("requiredSkills", "Each skill must contain between 1 and 50 characters.");
        }
        return names;
    }

    private static String repositoryUrl(String value) {
        if (value == null) return null;
        if (value.isBlank()) return "";
        var repository = GITHUB_REPOSITORY.matcher(value.strip());
        if (!repository.matches() || ".".equals(repository.group(2)) || "..".equals(repository.group(2))) {
            throw invalid("repositoryUrl", "Enter a GitHub repository URL like https://github.com/owner/project.");
        }
        return "https://github.com/" + repository.group(1) + "/" + repository.group(2);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String requiredText(String value, String field) {
        if (value.isBlank()) {
            throw invalid(field, "Enter a value.");
        }
        return value.strip();
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(new ApiError(400, "VALIDATION_FAILED", "Check the highlighted fields.",
            Map.of(field, message)));
    }
}
