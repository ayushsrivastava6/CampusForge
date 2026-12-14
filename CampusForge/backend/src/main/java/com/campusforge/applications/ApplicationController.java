package com.campusforge.applications;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ApplicationController {
    private final ApplicationService applications;

    ApplicationController(ApplicationService applications) {
        this.applications = applications;
    }

    @PostMapping("/api/v1/projects/{id}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    Application create(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal, @Valid @RequestBody Submission input) {
        return applications.submit(id, student(principal), input);
    }

    @GetMapping("/api/v1/projects/{id}/applications")
    ApplicationPage inbox(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal,
                          @Valid @ModelAttribute Paging paging) {
        return applications.inbox(id, student(principal), paging);
    }

    @GetMapping("/api/v1/me/applications")
    ApplicationPage mine(@AuthenticationPrincipal Jwt principal, @RequestParam(required = false) UUID projectId,
                         @Valid @ModelAttribute Paging paging) {
        return applications.mine(student(principal), projectId, paging);
    }

    @PatchMapping("/api/v1/projects/{id}/applications/{applicationId}")
    Application decide(@PathVariable UUID id, @PathVariable UUID applicationId,
                       @AuthenticationPrincipal Jwt principal, @Valid @RequestBody Decision decision) {
        return applications.decide(id, applicationId, student(principal), decision.status());
    }

    private static UUID student(Jwt principal) {
        return UUID.fromString(principal.getSubject());
    }

    enum Status { PENDING, ACCEPTED, REJECTED, WITHDRAWN }
    enum DecisionStatus { ACCEPTED, REJECTED, WITHDRAWN }

    record Submission(
        @NotBlank @Size(max = 1000) @Pattern(regexp = "[^\\x00]*") String pitch,
        UUID roleOpeningId
    ) {}

    record Decision(@NotNull DecisionStatus status) {}

    record Application(UUID id, UUID projectId, String projectTitle, UUID applicantId, String applicantName,
                       UUID roleOpeningId, String roleTitle, String pitch, Status status,
                       Instant createdAt, Instant updatedAt) {}

    record ApplicationPage(List<Application> items, int page, int size, boolean hasNext) {}

    record Paging(@Min(0) @Max(10000) Integer page, @Min(1) @Max(50) Integer size) {
        Paging {
            if (page == null) page = 0;
            if (size == null) size = 12;
        }
    }
}
