package com.campusforge.recommendations;

import com.campusforge.scheduling.Schedule;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static com.campusforge.recommendations.ProjectRanker.*;
import static org.assertj.core.api.Assertions.assertThat;

class ProjectRankerTest {
    @Test
    void ranksLabeledProjectMatchesAndMeasuresTopThreePrecision() throws IOException {
        var mapper = new ObjectMapper().findAndRegisterModules();
        Evaluation evaluation;
        try (var fixture = getClass().getResourceAsStream("/recommendations/labeled-matches.json")) {
            evaluation = mapper.readValue(fixture, Evaluation.class);
        }

        int relevantTopThree = 0;
        int strongTopOne = 0;
        for (Example example : evaluation.cases()) {
            assertThat(example.relevance().keySet()).containsExactlyInAnyOrderElementsOf(
                evaluation.projects().stream().map(Candidate::title).toList());
            var ranked = rank(example.profile(), evaluation.projects(), 3);
            assertThat(ranked).hasSize(3);
            assertThat(ranked.getFirst().project().title()).as(example.name()).isEqualTo(example.expectedTop());
            if (example.relevance().get(ranked.getFirst().project().title()) == 2) strongTopOne++;
            for (Recommendation item : ranked) {
                if (example.relevance().get(item.project().title()) > 0) relevantTopThree++;
                assertThat(item.score()).isEqualTo(item.reasons().stream().mapToInt(Reason::points).sum());
            }
        }
        assertThat(relevantTopThree).as("relevant projects in the nine top-three positions").isEqualTo(9);
        assertThat(strongTopOne).as("strongest-fit first results across the three profiles").isEqualTo(3);
    }

    @Test
    void explanationUsesOnlyMatchingSignalsAndRespectsTheScoreCaps() {
        var project = candidate("00000000-0000-0000-0000-000000000001",
            "Campus gardens", "Gardens accessibility mapping design research engineering botanical.",
            List.of("java", "react"), Schedule.WEEKENDS, "2026-01-01T00:00:00Z");
        var profile = new Signals(Set.of("java", "react", "python"),
            "ACCESSIBILITY, mapping design research engineering botanical gardens", Schedule.WEEKENDS);
        var match = rank(profile, List.of(project), 1).getFirst();
        assertThat(match.score()).isEqualTo(100);
        assertThat(match.reasons()).extracting(Reason::kind).containsExactly(Kind.SKILLS, Kind.INTERESTS, Kind.SCHEDULE);
        assertThat(match.reasons()).extracting(Reason::points).containsExactly(60, 25, 15);
        assertThat(match.reasons().get(0).text()).contains("2 of 2", "java", "react").doesNotContain("python");
        assertThat(match.reasons().get(1).text()).contains("accessibility, botanical, design, engineering, gardens")
            .doesNotContain("mapping", "research");
        assertThat(match.reasons().get(2).text()).contains("weekends");

        var partial = rank(new Signals(Set.of("react"), "garden and arch", Schedule.WEEKDAY_EVENINGS),
            List.of(project), 1).getFirst();
        assertThat(partial.score()).isEqualTo(30);
        assertThat(partial.reasons()).extracting(Reason::kind).containsExactly(Kind.SKILLS);
    }

    @Test
    void coldStartUsesRecencyAndIdWithoutClaimingAProfileMatch() {
        var old = candidate("f0000000-0000-0000-0000-000000000001", "Old", "",
            List.of("java"), Schedule.FLEXIBLE, "2026-01-01T00:00:00Z");
        var newestLowId = candidate("10000000-0000-0000-0000-000000000002", "Newest low ID", "",
            List.of(), Schedule.UNSPECIFIED, "2026-01-02T00:00:00Z");
        var newestHighId = candidate("f0000000-0000-0000-0000-000000000003", "Newest high ID", "",
            List.of(), Schedule.UNSPECIFIED, "2026-01-02T00:00:00Z");

        var result = rank(new Signals(Set.of(), "", Schedule.FLEXIBLE), List.of(old, newestLowId, newestHighId), 2);
        assertThat(result).extracting(item -> item.project().title()).containsExactly("Newest high ID", "Newest low ID");
        assertThat(result).allSatisfy(item -> {
            assertThat(item.score()).isZero();
            assertThat(item.reasons()).extracting(Reason::kind).containsExactly(Kind.OPEN_PROJECT);
        });
    }

    private Candidate candidate(String id, String title, String description, List<String> skills, Schedule schedule,
                                String createdAt) {
        return new Candidate(UUID.fromString(id), title, description, skills, schedule, 1, Instant.parse(createdAt));
    }

    record Evaluation(List<Candidate> projects, List<Example> cases) {}
    record Example(String name, Signals profile, Map<String, Integer> relevance, String expectedTop) {}
}
