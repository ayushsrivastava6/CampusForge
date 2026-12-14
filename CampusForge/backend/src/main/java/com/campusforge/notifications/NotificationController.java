package com.campusforge.notifications;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/notifications")
class NotificationController {
    private final NotificationService notifications;

    NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    Page list(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute Paging paging) {
        return notifications.list(user(principal), paging);
    }

    @GetMapping("/unread-count")
    UnreadCount unreadCount(@AuthenticationPrincipal Jwt principal) {
        return new UnreadCount(notifications.countUnread(user(principal)));
    }

    @PatchMapping("/{id}")
    Notification mark(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id, @Valid @RequestBody Mark mark) {
        return notifications.mark(user(principal), id, mark.read());
    }

    private static UUID user(Jwt principal) {
        return UUID.fromString(principal.getSubject());
    }

    record Notification(UUID id, NotificationService.Type type, UUID projectId, String projectTitle,
                        UUID applicationId, String actorName, Instant createdAt, Instant readAt) {}

    record Page(List<Notification> items, int page, int size, boolean hasNext) {}
    record UnreadCount(long unreadCount) {}
    record Mark(@NotNull Boolean read) {}

    record Paging(Boolean unreadOnly, @Min(0) @Max(10000) Integer page, @Min(1) @Max(50) Integer size) {
        Paging {
            if (unreadOnly == null) unreadOnly = false;
            if (page == null) page = 0;
            if (size == null) size = 12;
        }
    }
}
