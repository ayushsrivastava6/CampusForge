package com.campusforge.projects;

import com.campusforge.scheduling.Schedule;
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
class ProjectController {
    private final ProjectService projects;

    ProjectController(ProjectService projects) {
        this.projects = projects;
    }

    @GetMapping("/api/v1/projects")
    ProjectPage discover(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute Discovery filters) {
        return projects.discover(userId(principal), filters);
    }

    @GetMapping("/api/v1/me/projects")
    ProjectPage mine(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute Pagination pagination,
                     @RequestParam(defaultValue = "false") boolean includeJoined) {
        return projects.mine(userId(principal), pagination, includeJoined);
    }

    @GetMapping("/api/v1/projects/{id}")
    Project get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return projects.get(userId(principal), id);
    }

    @PostMapping("/api/v1/projects")
    @ResponseStatus(HttpStatus.CREATED)
    Project create(@AuthenticationPrincipal Jwt principal, @Valid @RequestBody Create request) {
        return projects.create(userId(principal), request);
    }

    @PatchMapping("/api/v1/projects/{id}")
    Project update(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                   @Valid @RequestBody Update request) {
        return projects.update(userId(principal), id, request);
    }

    private static UUID userId(Jwt principal) {
        return UUID.fromString(principal.getSubject());
    }

    enum Status { DRAFT, OPEN, CLOSED, ARCHIVED }

    record Project(UUID id, UUID ownerId, String title, String description, int capacity, Status status,
                   Instant createdAt, List<String> requiredSkills, List<Role> roles, String viewerRole, int memberCount, Schedule meetingSchedule,
                   String repositoryUrl) {}

    record ProjectPage(List<Project> items, int page, int size, boolean hasNext) {}

    record Role(UUID id, String title, int slots) {}

    record RoleInput(
        @NotBlank @Size(max = 80) @Pattern(regexp = "[^\\x00]*") String title,
        @NotNull @Min(1) @Max(49) Integer slots
    ) {}

    record Create(
        @NotBlank @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String title,
        @NotBlank @Size(max = 3000) @Pattern(regexp = "[^\\x00]*") String description,
        @NotNull @Min(1) @Max(50) Integer capacity,
        Schedule meetingSchedule,
        @Size(max = 300) String repositoryUrl,
        @Size(max = 20) List<@NotBlank @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String> requiredSkills,
        @Size(max = 20) List<@NotNull @Valid RoleInput> roles
    ) {}

    record Update(
        @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String title,
        @Size(max = 3000) @Pattern(regexp = "[^\\x00]*") String description,
        @Min(1) @Max(50) Integer capacity,
        Schedule meetingSchedule,
        @Size(max = 300) String repositoryUrl,
        @Size(max = 20) List<@NotBlank @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String> requiredSkills,
        @Size(max = 20) List<@NotNull @Valid RoleInput> roles,
        Status status
    ) {}

    record Discovery(
        @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String query,
        @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String skill,
        @Size(max = 80) @Pattern(regexp = "[^\\x00]*") String role,
        @Min(0) @Max(10000) Integer page,
        @Min(1) @Max(50) Integer size
    ) {
        Pagination pagination() {
            return new Pagination(page, size);
        }
    }

    record Pagination(@Min(0) @Max(10000) Integer page, @Min(1) @Max(50) Integer size) {
        Pagination {
            if (page == null) page = 0;
            if (size == null) size = 12;
        }
    }
}
