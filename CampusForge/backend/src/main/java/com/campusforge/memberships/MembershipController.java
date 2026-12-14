package com.campusforge.memberships;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MembershipController {
    private final MembershipService memberships;

    MembershipController(MembershipService memberships) {
        this.memberships = memberships;
    }

    @GetMapping("/api/v1/projects/{id}/members")
    List<MembershipService.Member> list(@PathVariable UUID id, @AuthenticationPrincipal Jwt principal) {
        return memberships.list(id, UUID.fromString(principal.getSubject()));
    }
}
