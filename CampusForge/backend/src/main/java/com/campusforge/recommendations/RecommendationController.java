package com.campusforge.recommendations;

import com.campusforge.api.ApiError;
import com.campusforge.api.ApiException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RecommendationController {
    private final RecommendationService recommendations;

    RecommendationController(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    @GetMapping("/api/v1/me/recommendations")
    Feed list(@AuthenticationPrincipal Jwt principal, @RequestParam(defaultValue = "12") int limit) {
        if (limit < 1 || limit > 24) {
            throw new ApiException(new ApiError(400, "VALIDATION_FAILED", "Check the request parameters.",
                Map.of("limit", "Choose between 1 and 24 recommendations.")));
        }
        return new Feed(recommendations.recommend(UUID.fromString(principal.getSubject()), limit));
    }

    record Feed(List<ProjectRanker.Recommendation> items) {}
}
