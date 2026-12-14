package com.campusforge.recommendations;

import com.campusforge.scheduling.Schedule;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class ProjectRanker {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Set<String> STOP_WORDS = Set.of(
        "about", "also", "and", "are", "can", "for", "from", "has", "have", "into",
        "our", "the", "their", "them", "this", "want", "was", "who", "will", "with", "you", "your"
    );
    private static final Comparator<Recommendation> ORDER = Comparator.comparingInt(Recommendation::score).reversed()
        .thenComparing(item -> item.project().createdAt(), Comparator.reverseOrder())
        .thenComparing(item -> item.project().id().toString(), Comparator.reverseOrder());

    private ProjectRanker() {}

    static List<Recommendation> rank(Signals profile, List<Candidate> candidates, int limit) {
        Set<String> interests = words(profile.interests());
        return candidates.stream()
            .map(candidate -> score(profile, interests, candidate))
            .sorted(ORDER)
            .limit(limit)
            .toList();
    }

    private static Recommendation score(Signals profile, Set<String> interests, Candidate project) {
        List<Reason> reasons = new ArrayList<>();
        List<String> matchedSkills = project.requiredSkills().stream()
            .filter(profile.skills()::contains).sorted().toList();
        if (!matchedSkills.isEmpty()) {
            int points = 60 * matchedSkills.size() / project.requiredSkills().size();
            reasons.add(new Reason(Kind.SKILLS, points,
                "Matches %d of %d required skills (%s).".formatted(matchedSkills.size(),
                    project.requiredSkills().size(), String.join(", ", matchedSkills))));
        }

        if (!interests.isEmpty()) {
            List<String> matchedTopics = words(project.title() + " " + project.description()).stream()
                .filter(interests::contains).sorted().limit(5).toList();
            if (!matchedTopics.isEmpty()) {
                reasons.add(new Reason(Kind.INTERESTS, 5 * matchedTopics.size(),
                    "The project mentions topics from your interests (%s).".formatted(String.join(", ", matchedTopics))));
            }
        }

        if (profile.schedule().matches(project.meetingSchedule())) {
            reasons.add(new Reason(Kind.SCHEDULE, 15,
                "The project’s meeting time matches your preference for %s.".formatted(profile.schedule().label())));
        }

        if (reasons.isEmpty()) {
            reasons.add(new Reason(Kind.OPEN_PROJECT, 0, "This project is open and has room for new members."));
        }
        return new Recommendation(project, reasons.stream().mapToInt(Reason::points).sum(), List.copyOf(reasons));
    }

    private static Set<String> words(String text) {
        return WORD.matcher(text.toLowerCase(Locale.ROOT)).results()
            .map(match -> match.group()).filter(word -> word.length() >= 3 && !STOP_WORDS.contains(word))
            .collect(Collectors.toSet());
    }

    enum Kind { SKILLS, INTERESTS, SCHEDULE, OPEN_PROJECT }

    record Signals(Set<String> skills, String interests, Schedule schedule) {}
    record Candidate(UUID id, String title, String description, List<String> requiredSkills,
                     Schedule meetingSchedule, int remainingSeats, Instant createdAt) {}
    record Reason(Kind kind, int points, String text) {}
    record Recommendation(Candidate project, int score, List<Reason> reasons) {}
}
