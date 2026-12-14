package com.campusforge.projects;

import com.campusforge.api.ApiException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectAccess {
    private final JdbcClient jdbc;

    ProjectAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ProjectScope read(UUID projectId) {
        return lookup(projectId, false);
    }

    // All application writes and project edits share this lock before inspecting or changing capacity.
    @Transactional(propagation = Propagation.MANDATORY)
    public ProjectScope lock(UUID projectId) {
        return lookup(projectId, true);
    }

    public int roleSlots(UUID projectId, UUID roleId) {
        return jdbc.sql("SELECT slots FROM role_opening WHERE project_id = :project AND id = :role")
            .param("project", projectId).param("role", roleId).query(Integer.class).optional()
            .orElseThrow(() -> new ApiException(404, "ROLE_NOT_FOUND", "Role could not be found in this project."));
    }

    private ProjectScope lookup(UUID id, boolean lock) {
        return jdbc.sql("SELECT owner_id, capacity, status FROM project WHERE id = :id" + (lock ? " FOR UPDATE" : ""))
            .param("id", id)
            .query((row, index) -> new ProjectScope(
                row.getObject("owner_id", UUID.class), row.getInt("capacity"), row.getString("status")))
            .optional().orElseThrow(ProjectAccess::missingProject);
    }

    public static ApiException missingProject() {
        return new ApiException(404, "PROJECT_NOT_FOUND", "Project could not be found.");
    }

    public record ProjectScope(UUID ownerId, int capacity, String status) {
        public boolean open() {
            return "OPEN".equals(status);
        }

        public boolean acceptsDecisions() {
            return open() || "CLOSED".equals(status);
        }

        public void requireOwner(UUID userId) {
            if (ownerId.equals(userId)) return;
            if (!open()) throw missingProject();
            throw new ApiException(403, "FORBIDDEN", "Only the owner can review applications.");
        }
    }
}
