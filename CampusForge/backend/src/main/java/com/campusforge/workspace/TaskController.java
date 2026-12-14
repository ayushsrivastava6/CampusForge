package com.campusforge.workspace;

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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class TaskController {
    private final TaskService tasks;

    TaskController(TaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping("/api/v1/projects/{id}/tasks")
    TaskPage list(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute Filters filters) {
        return tasks.list(id, user(principal), filters);
    }

    @PostMapping("/api/v1/projects/{id}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    Task create(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal, @Valid @RequestBody Create request) {
        return tasks.create(id, user(principal), request);
    }

    @PatchMapping("/api/v1/projects/{id}/tasks/{taskId}")
    Task update(@PathVariable UUID id, @PathVariable UUID taskId, @AuthenticationPrincipal Jwt principal,
                @Valid @RequestBody Update request) {
        return tasks.update(id, taskId, user(principal), request);
    }

    private static UUID user(Jwt principal) {
        return UUID.fromString(principal.getSubject());
    }

    enum Status { TODO, IN_PROGRESS, DONE }

    record Task(UUID id, String title, String description, Status status, UUID assigneeId,
                String assigneeName, Instant updatedAt) {}

    record TaskPage(List<Task> items, int page, int size, boolean hasNext) {}

    record Create(
        @NotBlank @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String title,
        @Size(max = 2000) @Pattern(regexp = "[^\\x00]*") String description,
        UUID assigneeId
    ) {}

    record Update(
        @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String title,
        @Size(max = 2000) @Pattern(regexp = "[^\\x00]*") String description,
        Status status,
        UUID assigneeId,
        boolean unassign
    ) {}

    record Filters(Status status, @Min(0) @Max(10000) Integer page, @Min(1) @Max(50) Integer size) {
        Filters {
            if (page == null) page = 0;
            if (size == null) size = 12;
        }
    }
}
