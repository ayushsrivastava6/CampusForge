package com.campusforge.workspace;

import com.campusforge.api.ApiError;
import com.campusforge.api.ApiException;
import com.campusforge.memberships.MembershipService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.workspace.TaskController.*;

@Service
class TaskService {
    private static final String TASKS = """
        SELECT t.id, t.title, t.description, t.status, t.assignee_id, t.updated_at, p.display_name
        FROM workspace_task t
        LEFT JOIN profile p ON p.user_id = t.assignee_id
        """;

    private final JdbcClient jdbc;
    private final WorkspaceAccess access;
    private final MembershipService memberships;

    TaskService(JdbcClient jdbc, WorkspaceAccess access, MembershipService memberships) {
        this.jdbc = jdbc;
        this.access = access;
        this.memberships = memberships;
    }

    TaskPage list(UUID projectId, UUID viewer, Filters filters) {
        access.requireMember(projectId, viewer);
        String statusFilter = filters.status() == null ? "" : filters.status().name();
        List<Task> rows = jdbc.sql(TASKS + """
            WHERE t.project_id = :project AND (:status = '' OR t.status = :status)
            ORDER BY t.position
            LIMIT :limit OFFSET :offset
            """)
            .param("project", projectId).param("status", statusFilter)
            .param("limit", filters.size() + 1).param("offset", filters.page() * filters.size())
            .query(this::map).list();
        boolean hasNext = rows.size() > filters.size() && filters.page() < 10000;
        return new TaskPage(rows.subList(0, Math.min(rows.size(), filters.size())), filters.page(), filters.size(), hasNext);
    }

    @Transactional
    public Task create(UUID projectId, UUID actor, Create input) {
        access.lockForWrite(projectId, actor);
        checkAssignee(projectId, input.assigneeId());
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO workspace_task (id, project_id, title, description, status, assignee_id)
                VALUES (:id, :project, :title, :description, 'TODO', :assignee)
                """)
            .param("id", id).param("project", projectId).param("title", title(input.title()))
            .param("description", input.description() == null ? "" : input.description().strip())
            .param("assignee", input.assigneeId()).update();
        return get(projectId, id);
    }

    @Transactional
    public Task update(UUID projectId, UUID id, UUID actor, Update input) {
        access.lockForWrite(projectId, actor);
        Task existing = get(projectId, id);
        if (input.unassign() && input.assigneeId() != null) {
            throw invalid("assigneeId", "Choose an assignee or unassign the task.");
        }
        checkAssignee(projectId, input.assigneeId());
        UUID assignee = input.assigneeId() == null ? existing.assigneeId() : input.assigneeId();
        if (input.unassign()) {
            assignee = null;
        }
        jdbc.sql("""
                UPDATE workspace_task SET title = :title, description = :description,
                    status = :status, assignee_id = :assignee, updated_at = clock_timestamp()
                WHERE project_id = :project AND id = :id
                """)
            .param("id", id).param("project", projectId)
            .param("title", input.title() == null ? existing.title() : title(input.title()))
            .param("description", input.description() == null ? existing.description() : input.description().strip())
            .param("status", input.status() == null ? existing.status().name() : input.status().name())
            .param("assignee", assignee).update();
        return get(projectId, id);
    }

    private Task get(UUID projectId, UUID id) {
        return jdbc.sql(TASKS + "WHERE t.project_id = :project AND t.id = :id")
            .param("project", projectId).param("id", id).query(this::map).optional()
            .orElseThrow(() -> new ApiException(404, "TASK_NOT_FOUND", "Task could not be found in this workspace."));
    }

    private Task map(ResultSet row, int index) throws SQLException {
        return new Task(row.getObject("id", UUID.class), row.getString("title"), row.getString("description"),
            Status.valueOf(row.getString("status")), row.getObject("assignee_id", UUID.class),
            row.getString("display_name"), row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private void checkAssignee(UUID projectId, UUID assignee) {
        if (assignee != null && !memberships.contains(projectId, assignee)) {
            throw invalid("assigneeId", "Choose a member of this project.");
        }
    }

    private static String title(String value) {
        if (value.isBlank()) {
            throw invalid("title", "Enter a task title.");
        }
        return value.strip();
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(new ApiError(400, "VALIDATION_FAILED", "Check the highlighted fields.",
            Map.of(field, message)));
    }
}
