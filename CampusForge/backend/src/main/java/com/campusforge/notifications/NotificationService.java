package com.campusforge.notifications;

import com.campusforge.api.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.notifications.NotificationController.*;

@Service
public class NotificationService {
    private static final String FEED = """
        SELECT n.id, n.type, n.application_id, n.created_at, n.read_at,
            p.id AS project_id, p.title, actor.display_name
        FROM notification n
        JOIN project_application a ON a.id = n.application_id
        JOIN project p ON p.id = a.project_id
        JOIN profile actor ON actor.user_id = n.actor_id
        WHERE n.recipient_id = :recipient
        """;

    private final JdbcClient jdbc;

    NotificationService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public enum Type {
        APPLICATION_RECEIVED, APPLICATION_WITHDRAWN, APPLICATION_ACCEPTED, APPLICATION_REJECTED, TEAM_MEMBER_JOINED
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordApplicationEvent(UUID applicationId, UUID recipient, UUID actor, Type type) {
        jdbc.sql("""
                INSERT INTO notification (recipient_id, actor_id, application_id, type)
                VALUES (:recipient, :actor, :application, :type)
                """)
            .param("recipient", recipient).param("actor", actor).param("application", applicationId)
            .param("type", type.name()).update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordTeamJoin(UUID applicationId, UUID projectId, UUID newMember) {
        jdbc.sql("""
                INSERT INTO notification (recipient_id, actor_id, application_id, type)
                SELECT user_id, :newMember, :application, 'TEAM_MEMBER_JOINED'
                FROM project_membership
                WHERE project_id = :project AND role = 'MEMBER' AND user_id <> :newMember
                """)
            .param("project", projectId).param("newMember", newMember).param("application", applicationId)
            .update();
    }

    Page list(UUID recipient, Paging paging) {
        String unreadFilter = paging.unreadOnly() ? " AND n.read_at IS NULL" : "";
        List<Notification> rows = jdbc.sql(FEED + unreadFilter + """
             ORDER BY n.created_at DESC, n.id DESC LIMIT :limit OFFSET :offset
            """)
            .param("recipient", recipient).param("limit", paging.size() + 1)
            .param("offset", paging.page() * paging.size()).query(this::map).list();
        boolean hasNext = rows.size() > paging.size() && paging.page() < 10000;
        return new Page(rows.subList(0, Math.min(rows.size(), paging.size())), paging.page(), paging.size(), hasNext);
    }

    long countUnread(UUID recipient) {
        return jdbc.sql("SELECT count(*) FROM notification WHERE recipient_id = :recipient AND read_at IS NULL")
            .param("recipient", recipient).query(Long.class).single();
    }

    @Transactional
    public Notification mark(UUID recipient, UUID id, boolean read) {
        int changed = jdbc.sql("""
                UPDATE notification
                SET read_at = CASE WHEN :read THEN COALESCE(read_at, clock_timestamp()) ELSE NULL END
                WHERE recipient_id = :recipient AND id = :id
                """)
            .param("read", read).param("recipient", recipient).param("id", id).update();
        if (changed == 0) {
            throw new ApiException(404, "NOTIFICATION_NOT_FOUND", "Notification could not be found.");
        }
        return jdbc.sql(FEED + " AND n.id = :id")
            .param("recipient", recipient).param("id", id).query(this::map).single();
    }

    private Notification map(ResultSet row, int index) throws SQLException {
        Type type = Type.valueOf(row.getString("type"));
        UUID applicationId = type == Type.TEAM_MEMBER_JOINED ? null : row.getObject("application_id", UUID.class);
        return new Notification(row.getObject("id", UUID.class), type,
            row.getObject("project_id", UUID.class), row.getString("title"), applicationId,
            row.getString("display_name"), timestamp(row, "created_at"), timestamp(row, "read_at"));
    }

    private static Instant timestamp(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
