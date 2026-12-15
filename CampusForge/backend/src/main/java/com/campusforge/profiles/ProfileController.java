package com.campusforge.profiles;

import com.campusforge.scheduling.Schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/me/profile")
class ProfileController {
    private final ProfileService profiles;

    private final ProfilePhotos photos;

    ProfileController(ProfileService profiles, ProfilePhotos photos) {
        this.profiles = profiles;
        this.photos = photos;
    }

    @GetMapping
    Profile get(@AuthenticationPrincipal Jwt principal) {
        return profiles.get(UUID.fromString(principal.getSubject()));
    }

    @PatchMapping
    Profile update(@AuthenticationPrincipal Jwt principal, @Valid @RequestBody Update update) {
        return profiles.update(UUID.fromString(principal.getSubject()), update);
    }

    @GetMapping("/photo")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG)
            .body(photos.get(UUID.fromString(principal.getSubject())));
    }

    @PostMapping(path = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    PhotoVersion upload(@AuthenticationPrincipal Jwt principal, @RequestParam("file") MultipartFile file) {
        return new PhotoVersion(photos.replace(UUID.fromString(principal.getSubject()), file));
    }

    @DeleteMapping("/photo")
    PhotoVersion remove(@AuthenticationPrincipal Jwt principal) {
        photos.remove(UUID.fromString(principal.getSubject()));
        return new PhotoVersion(null);
    }

    record PhotoVersion(UUID photoVersion) {}

    record Profile(UUID userId, String displayName, String bio, String availability,
                   String interests, List<String> skills, Schedule preferredSchedule, boolean recruitingVisible,
                   String collegeName, String rollNumber, String academicYear, String companyName, String jobRole,
                   UUID photoVersion) {}

    record Update(
        @Size(max = 80) @Pattern(regexp = "[^\\x00]*") String displayName,
        @Size(max = 500) @Pattern(regexp = "[^\\x00]*") String bio,
        @Size(max = 120) @Pattern(regexp = "[^\\x00]*") String availability,
        @Size(max = 250) @Pattern(regexp = "[^\\x00]*") String interests,
        @Size(max = 160) @Pattern(regexp = "[^\\x00]*") String collegeName,
        @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String rollNumber,
        @Size(max = 40) @Pattern(regexp = "[^\\x00]*") String academicYear,
        @Size(max = 160) @Pattern(regexp = "[^\\x00]*") String companyName,
        @Size(max = 100) @Pattern(regexp = "[^\\x00]*") String jobRole,
        Schedule preferredSchedule,
        Boolean recruitingVisible,
        @Size(max = 20) List<@NotBlank @Size(max = 50) @Pattern(regexp = "[^\\x00]*") String> skills
    ) {}
}
