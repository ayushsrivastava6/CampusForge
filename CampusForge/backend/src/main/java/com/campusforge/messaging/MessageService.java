package com.campusforge.messaging;

import com.campusforge.api.ApiError;
import com.campusforge.api.ApiException;
import com.campusforge.workspace.WorkspaceAccess;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.messaging.MessageController.*;

@Service
class MessageService {
    private static final String MESSAGES = """
        SELECT m.id, m.sender_id, m.body, m.created_at, p.display_name
        FROM workspace_message m JOIN profile p ON p.user_id = m.sender_id
        """;
    private static final int MESSAGES_PER_MINUTE = 20;

    private final JdbcClient jdbc;
    private final WorkspaceAccess access;

    MessageService(JdbcClient jdbc, WorkspaceAccess access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    MessagePage list(UUID projectId, UUID viewer, Paging paging) {
        access.requireMember(projectId, viewer);
        if (paging.before() != null && paging.after() != null) {
            throw new ApiException(new ApiError(400, "VALIDATION_FAILED", "Choose one pagination direction.",
                Map.of("after", "Use either before or after.")));
        }
        boolean forward = paging.after() != null;
        UUID cursor = forward ? paging.after() : paging.before();
        long anchor = cursor == null ? Long.MAX_VALUE : cursorPosition(projectId, cursor);
        String order = forward ? "m.position > :anchor ORDER BY m.position ASC"
            : "m.position < :anchor ORDER BY m.position DESC";
        List<Message> rows = jdbc.sql(MESSAGES + "WHERE m.project_id = :project AND " + order + " LIMIT :limit")
            .param("project", projectId).param("anchor", anchor).param("limit", paging.size() + 1)
            .query(this::map).list();
        List<Message> page = rows.subList(0, Math.min(rows.size(), paging.size()));
        return new MessagePage(forward ? page : page.reversed(), rows.size() > paging.size());
    }

    @Transactional
    public Message send(UUID projectId, UUID sender, String body) {
        access.lockForWrite(projectId, sender);
        int recentMessages = jdbc.sql("""
                SELECT count(*) FROM workspace_message
                WHERE project_id = :project AND sender_id = :sender
                    AND created_at >= statement_timestamp() - INTERVAL '1 minute'
                """)
            .param("project", projectId).param("sender", sender).query(Integer.class).single();
        if (recentMessages >= MESSAGES_PER_MINUTE) {
            throw new ApiException(429, "MESSAGE_RATE_LIMIT", "Too many messages. Try again in a minute.");
        }

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO workspace_message (id, project_id, sender_id, body)
                VALUES (:id, :project, :sender, :body)
                """)
            .param("id", id).param("project", projectId).param("sender", sender).param("body", body.strip()).update();
        return jdbc.sql(MESSAGES + "WHERE m.project_id = :project AND m.id = :id")
            .param("project", projectId).param("id", id).query(this::map).single();
    }

    private long cursorPosition(UUID projectId, UUID cursor) {
        return jdbc.sql("SELECT position FROM workspace_message WHERE project_id = :project AND id = :id")
            .param("project", projectId).param("id", cursor).query(Long.class).optional()
            .orElseThrow(() -> new ApiException(404, "MESSAGE_NOT_FOUND", "Message could not be found in this workspace."));
    }

    private Message map(ResultSet row, int index) throws SQLException {
        return new Message(row.getObject("id", UUID.class), row.getObject("sender_id", UUID.class),
            row.getString("display_name"), row.getString("body"), row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
