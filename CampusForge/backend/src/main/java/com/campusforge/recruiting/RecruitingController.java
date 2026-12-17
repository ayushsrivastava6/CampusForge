package com.campusforge.recruiting;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RecruitingController {
    private final RecruitingService recruiting;

    RecruitingController(RecruitingService recruiting) {
        this.recruiting = recruiting;
    }

    @GetMapping("/api/v1/projects/{id}/recruiting")
    RecruitingService.Feed list(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal) {
        return recruiting.suggest(id, UUID.fromString(principal.getSubject()));
    }
}
