package com.campusforge.profiles;

import com.campusforge.scheduling.Schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/profile")
class ProfileController {
    private final ProfileService profiles;

    ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    Profile get(@AuthenticationPrincipal Jwt principal) {
        return profiles.get(UUID.fromString(principal.getSubject()));
    }

    @PatchMapping
    Profile update(@AuthenticationPrincipal Jwt principal, @Valid @RequestBody Update update) {
        return profiles.update(UUID.fromString(principal.getSubject()), update);
    }

    record Profile(UUID userId, String displayName, String bio, String availability,
                   String interests, List<String> skills, Schedule preferredSchedule) {}

    record Update(
        @Size(max = 80) @Pattern(regexp = "[^\\x00]*") String displayName,
        @Size(max = 500) @Pattern(regexp = "[^\\x00]*") String bio,
        @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String availability,
        @Size(max = 250) @Pattern(regexp = "[^\\x00]*") String interests,
        Schedule preferredSchedule,
        @Size(max = 20) List<@NotBlank @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String> skills
    ) {}
}
