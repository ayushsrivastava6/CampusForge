package com.campusforge.messaging;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MessageController {
    private final MessageService messages;

    MessageController(MessageService messages) {
        this.messages = messages;
    }

    @GetMapping("/api/v1/projects/{id}/messages")
    MessagePage list(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute Paging paging) {
        return messages.list(id, UUID.fromString(principal.getSubject()), paging);
    }

    @PostMapping("/api/v1/projects/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    Message send(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal, @Valid @RequestBody Send request) {
        return messages.send(id, UUID.fromString(principal.getSubject()), request.body());
    }

    record Send(@NotBlank @Size(max = 2000) @Pattern(regexp = "[^\\x00]*") String body) {}

    record Message(UUID id, UUID senderId, String senderName, String body, Instant createdAt) {}

    record MessagePage(List<Message> items, boolean hasMore) {}

    record Paging(UUID before, UUID after, @Min(1) @Max(50) Integer size) {
        Paging {
            if (size == null) size = 30;
        }
    }
}
