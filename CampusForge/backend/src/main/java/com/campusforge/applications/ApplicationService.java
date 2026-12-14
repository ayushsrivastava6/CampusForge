package com.campusforge.applications;

import com.campusforge.api.ApiException;
import com.campusforge.memberships.MembershipService;
import com.campusforge.notifications.NotificationService;
import com.campusforge.projects.ProjectAccess;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.applications.ApplicationController.*;

@Service
public class ApplicationService {
    private static final String APPLICATIONS = """
        SELECT a.*, p.title AS project_title, pr.display_name AS applicant_name, r.title AS role_title
        FROM project_application a
        JOIN project p ON p.id = a.project_id
        JOIN profile pr ON pr.user_id = a.applicant_id
        LEFT JOIN role_opening r ON r.id = a.role_opening_id
        """;
    private static final String PAGE = " ORDER BY a.created_at DESC, a.id DESC LIMIT :limit OFFSET :offset";

    private final JdbcClient jdbc;
    private final ProjectAccess projects;
    private final MembershipService memberships;

    private final NotificationService notifications;

    ApplicationService(JdbcClient jdbc, ProjectAccess projects, MembershipService memberships,
                       NotificationService notifications) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.memberships = memberships;
        this.notifications = notifications;
    }

    @Transactional
    public Application submit(UUID projectId, UUID applicant, Submission input) {
        var project = projects.lock(projectId);
        if (project.ownerId().equals(applicant)) {
            throw new ApiException(403, "OWNER_CANNOT_APPLY", "You cannot apply to your own project.");
        }
        if (!project.open()) {
            throw ProjectAccess.missingProject();
        }

        UUID id = UUID.randomUUID();
        int inserted = jdbc.sql("""
                INSERT INTO project_application (id, project_id, applicant_id, role_opening_id, pitch, status)
                VALUES (:id, :project, :applicant, :role, :pitch, 'PENDING')
                ON CONFLICT (project_id, applicant_id) DO NOTHING
                """)
            .param("id", id).param("project", projectId).param("applicant", applicant)
            .param("role", validateRole(projectId, input.roleOpeningId())).param("pitch", input.pitch().strip()).update();
        if (inserted == 0) {
            throw new ApiException(409, "ALREADY_APPLIED", "You have already applied to this project.");
        }

        requireSeat(projectId, project.capacity(), input.roleOpeningId());
        notifications.recordApplicationEvent(id, project.ownerId(), applicant, NotificationService.Type.APPLICATION_RECEIVED);
        return find(projectId, id, applicant);
    }

    ApplicationPage inbox(UUID projectId, UUID owner, Paging paging) {
        projects.read(projectId).requireOwner(owner);
        return page(jdbc.sql(APPLICATIONS + "WHERE a.project_id = :project" + PAGE)
            .param("project", projectId), paging);
    }

    ApplicationPage mine(UUID applicant, UUID projectId, Paging paging) {
        if (projectId != null) {
            return page(jdbc.sql(APPLICATIONS + "WHERE a.applicant_id = :user AND a.project_id = :project" + PAGE)
                .param("user", applicant).param("project", projectId), paging);
        }
        return page(jdbc.sql(APPLICATIONS + "WHERE a.applicant_id = :user" + PAGE).param("user", applicant), paging);
    }

    @Transactional
    public Application decide(UUID projectId, UUID applicationId, UUID actor, DecisionStatus decision) {
        var project = projects.lock(projectId);
        boolean owner = project.ownerId().equals(actor);
        Application current = find(projectId, applicationId, actor);
        if (owner == (decision == DecisionStatus.WITHDRAWN)) {
            throw new ApiException(403, "FORBIDDEN", "You cannot make that decision on this application.");
        }
        if (current.status() != Status.PENDING) {
            throw new ApiException(409, "APPLICATION_STATE_CONFLICT", "This application is no longer pending.");
        }
        if (decision == DecisionStatus.ACCEPTED) {
            if (!project.acceptsDecisions()) {
                throw new ApiException(409, "PROJECT_STATE_CONFLICT", "This project can no longer accept applications.");
            }
            requireSeat(projectId, project.capacity(), current.roleOpeningId());
            memberships.addMember(projectId, current.applicantId(), current.roleOpeningId());
        }
        jdbc.sql("UPDATE project_application SET status = :status, updated_at = clock_timestamp() WHERE id = :id")
            .param("status", decision.name()).param("id", applicationId).update();
        var type = switch (decision) {
            case ACCEPTED -> NotificationService.Type.APPLICATION_ACCEPTED;
            case REJECTED -> NotificationService.Type.APPLICATION_REJECTED;
            case WITHDRAWN -> NotificationService.Type.APPLICATION_WITHDRAWN;
        };
        notifications.recordApplicationEvent(applicationId, owner ? current.applicantId() : project.ownerId(), actor, type);
        if (decision == DecisionStatus.ACCEPTED) {
            notifications.recordTeamJoin(applicationId, projectId, current.applicantId());
        }
        return find(projectId, applicationId, actor);
    }

    public boolean hasRoleApplications(UUID projectId, UUID roleId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM project_application
                    WHERE project_id = :project AND role_opening_id = :role)
                """)
            .param("project", projectId).param("role", roleId).query(Boolean.class).single();
    }

    private UUID validateRole(UUID projectId, UUID roleId) {
        if (roleId != null) projects.roleSlots(projectId, roleId);
        return roleId;
    }

    private void requireSeat(UUID projectId, int capacity, UUID roleId) {
        memberships.requireAvailableSeat(projectId, capacity);
        if (roleId != null && memberships.assignedRoleCount(projectId, roleId) >= projects.roleSlots(projectId, roleId)) {
            throw new ApiException(409, "ROLE_FULL", "This role has no remaining seats.");
        }
    }

    private Application find(UUID projectId, UUID id, UUID actor) {
        return jdbc.sql(APPLICATIONS + """
            WHERE a.project_id = :project AND a.id = :id AND (a.applicant_id = :actor OR p.owner_id = :actor)
            """).param("project", projectId).param("id", id).param("actor", actor)
            .query(this::map).optional()
            .orElseThrow(() -> new ApiException(404, "APPLICATION_NOT_FOUND", "Application could not be found."));
    }

    private ApplicationPage page(JdbcClient.StatementSpec query, Paging paging) {
        List<Application> rows = query.param("limit", paging.size() + 1).param("offset", paging.page() * paging.size())
            .query(this::map).list();
        boolean hasNext = rows.size() > paging.size() && paging.page() < 10000;
        return new ApplicationPage(rows.subList(0, Math.min(rows.size(), paging.size())),
            paging.page(), paging.size(), hasNext);
    }

    private Application map(ResultSet row, int index) throws SQLException {
        return new Application(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
            row.getString("project_title"), row.getObject("applicant_id", UUID.class), row.getString("applicant_name"),
            row.getObject("role_opening_id", UUID.class), row.getString("role_title"),
            row.getString("pitch"), Status.valueOf(row.getString("status")),
            row.getObject("created_at", OffsetDateTime.class).toInstant(),
            row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
