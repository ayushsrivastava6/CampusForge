package com.campusforge.memberships;

import com.campusforge.api.ApiException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MembershipService {
    private final JdbcClient jdbc;

    MembershipService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registerOwner(UUID projectId, UUID owner) {
        insert(projectId, owner, "OWNER", null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addMember(UUID projectId, UUID applicant, UUID roleId) {
        insert(projectId, applicant, "MEMBER", roleId);
    }

    public void requireAvailableSeat(UUID projectId, int capacity) {
        if (memberCount(projectId) >= capacity) {
            throw new ApiException(409, "PROJECT_FULL", "This project has no remaining seats.");
        }
    }

    public boolean contains(UUID projectId, UUID userId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM project_membership WHERE project_id = :project AND user_id = :user)
                """)
            .param("project", projectId).param("user", userId).query(Boolean.class).single();
    }

    public int memberCount(UUID projectId) {
        return jdbc.sql("SELECT count(*) FROM project_membership WHERE project_id = :project")
            .param("project", projectId).query(Integer.class).single();
    }

    public int assignedRoleCount(UUID projectId, UUID roleId) {
        return jdbc.sql("""
                SELECT count(*) FROM project_membership WHERE project_id = :project AND role_opening_id = :role
                """)
            .param("project", projectId).param("role", roleId).query(Integer.class).single();
    }

    List<Member> list(UUID projectId, UUID viewer) {
        // The caller's membership and roster are evaluated in the same database snapshot.
        List<Member> members = jdbc.sql("""
                SELECT m.user_id, m.role, m.joined_at, p.display_name, r.title AS role_title
                FROM project_membership m
                JOIN profile p ON p.user_id = m.user_id
                LEFT JOIN role_opening r ON r.id = m.role_opening_id
                WHERE m.project_id = :project AND EXISTS (
                    SELECT 1 FROM project_membership viewer
                    WHERE viewer.project_id = m.project_id AND viewer.user_id = :viewer
                )
                ORDER BY CASE m.role WHEN 'OWNER' THEN 0 ELSE 1 END, m.joined_at, m.user_id
                """)
            .param("project", projectId).param("viewer", viewer)
            .query((row, index) -> new Member(row.getObject("user_id", UUID.class), row.getString("display_name"),
                row.getString("role"), row.getString("role_title"),
                row.getObject("joined_at", OffsetDateTime.class).toInstant())).list();
        if (members.isEmpty()) {
            throw new ApiException(404, "TEAM_NOT_FOUND", "Team could not be found.");
        }
        return members;
    }

    private void insert(UUID projectId, UUID userId, String role, UUID roleId) {
        jdbc.sql("""
                INSERT INTO project_membership (project_id, user_id, role, role_opening_id)
                VALUES (:project, :user, :role, :opening)
                """)
            .param("project", projectId).param("user", userId).param("role", role)
            .param("opening", roleId).update();
    }

    record Member(UUID userId, String displayName, String role, String roleTitle, Instant joinedAt) {}
}
