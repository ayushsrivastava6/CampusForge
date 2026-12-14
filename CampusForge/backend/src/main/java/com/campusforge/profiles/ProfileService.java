package com.campusforge.profiles;

import com.campusforge.api.ApiError;
import com.campusforge.api.ApiException;
import com.campusforge.scheduling.Schedule;
import com.campusforge.skills.SkillCatalog;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {
    private final JdbcClient jdbc;

    private final SkillCatalog skillCatalog;

    ProfileService(JdbcClient jdbc, SkillCatalog skillCatalog) {
        this.jdbc = jdbc;
        this.skillCatalog = skillCatalog;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void create(UUID userId) {
        jdbc.sql("INSERT INTO profile (user_id) VALUES (:id)").param("id", userId).update();
    }

    ProfileController.Profile get(UUID userId) {
        return jdbc.sql("""
                SELECT user_id, display_name, bio, availability, interests, preferred_schedule, ARRAY(
                    SELECT s.normalized_name
                    FROM profile_skill ps JOIN skill s ON s.id = ps.skill_id
                    WHERE ps.profile_id = p.user_id
                    ORDER BY s.normalized_name
                ) AS skills
                FROM profile p WHERE user_id = :id
                """)
            .param("id", userId)
            .query((row, index) -> new ProfileController.Profile(
                row.getObject("user_id", UUID.class),
                row.getString("display_name"),
                row.getString("bio"),
                row.getString("availability"),
                row.getString("interests"),
                Arrays.asList((String[]) row.getArray("skills").getArray()),
                Schedule.valueOf(row.getString("preferred_schedule"))))
            .optional()
            .orElseThrow(ProfileService::missingProfile);
    }

    @Transactional
    public ProfileController.Profile update(UUID userId, ProfileController.Update update) {
        List<String> skills = update.skills() == null ? null : update.skills().stream()
            .map(SkillCatalog::normalize)
            .distinct()
            .sorted()
            .toList();
        if (skills != null && skills.stream().anyMatch(skill -> skill.isBlank() || skill.length() > 50)) {
            throw new ApiException(new ApiError(400, "VALIDATION_FAILED", "Check the highlighted fields.",
                Map.of("skills", "Each skill must contain between 1 and 50 characters.")));
        }

        // Lock the profile row even for a skills-only edit so replacements cannot interleave.
        int updated = jdbc.sql("""
                UPDATE profile SET
                    display_name = COALESCE(:displayName, display_name),
                    bio = COALESCE(:bio, bio),
                    availability = COALESCE(:availability, availability),
                    interests = COALESCE(:interests, interests),
                    preferred_schedule = COALESCE(:schedule, preferred_schedule)
                WHERE user_id = :id
                """)
            .param("id", userId)
            .param("displayName", strip(update.displayName()))
            .param("bio", strip(update.bio()))
            .param("availability", strip(update.availability()))
            .param("interests", strip(update.interests()))
            .param("schedule", update.preferredSchedule() == null ? null : update.preferredSchedule().name())
            .update();
        if (updated == 0) {
            throw missingProfile();
        }
        if (skills != null) {
            replaceSkills(userId, skills);
        }
        return get(userId);
    }

    private void replaceSkills(UUID userId, List<String> skills) {
        jdbc.sql("DELETE FROM profile_skill WHERE profile_id = :id").param("id", userId).update();
        for (String skill : skills) {
            jdbc.sql("INSERT INTO profile_skill (profile_id, skill_id) VALUES (:id, :skill)")
                .param("id", userId)
                .param("skill", skillCatalog.resolve(skill))
                .update();
        }
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    private static ApiException missingProfile() {
        return new ApiException(404, "PROFILE_NOT_FOUND", "Profile could not be found.");
    }
}
