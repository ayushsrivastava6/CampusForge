package com.campusforge.recommendations;

import com.campusforge.api.ApiException;
import com.campusforge.scheduling.Schedule;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.campusforge.recommendations.ProjectRanker.*;

@Service
class RecommendationService {
    private final JdbcClient jdbc;

    RecommendationService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Recommendation> recommend(UUID viewer, int limit) {
        Signals profile = jdbc.sql("""
                SELECT p.interests, p.preferred_schedule, ARRAY(
                    SELECT s.normalized_name
                    FROM profile_skill ps JOIN skill s ON s.id = ps.skill_id
                    WHERE ps.profile_id = p.user_id
                ) AS skills
                FROM profile p WHERE p.user_id = :viewer
                """)
            .param("viewer", viewer)
            .query((row, index) -> new Signals(
                Set.of((String[]) row.getArray("skills").getArray()),
                row.getString("interests"), Schedule.valueOf(row.getString("preferred_schedule"))))
            .optional()
            .orElseThrow(() -> new ApiException(404, "PROFILE_NOT_FOUND", "Profile could not be found."));

        List<Candidate> eligible = jdbc.sql("""
                SELECT p.id, p.title, p.description, p.meeting_schedule, p.created_at,
                    p.capacity - team.member_count AS remaining_seats,
                    ARRAY(
                        SELECT s.normalized_name
                        FROM project_skill ps JOIN skill s ON s.id = ps.skill_id
                        WHERE ps.project_id = p.id ORDER BY s.normalized_name
                    ) AS skills
                FROM project p
                CROSS JOIN LATERAL (
                    SELECT count(*) AS member_count FROM project_membership m WHERE m.project_id = p.id
                ) team
                WHERE p.status = 'OPEN' AND p.owner_id <> :viewer AND team.member_count < p.capacity
                  AND NOT EXISTS (
                      SELECT 1 FROM project_membership m WHERE m.project_id = p.id AND m.user_id = :viewer
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM project_application a WHERE a.project_id = p.id AND a.applicant_id = :viewer
                  )
                """)
            .param("viewer", viewer)
            .query((row, index) -> new Candidate(row.getObject("id", UUID.class),
                row.getString("title"), row.getString("description"),
                Arrays.asList((String[]) row.getArray("skills").getArray()),
                Schedule.valueOf(row.getString("meeting_schedule")), row.getInt("remaining_seats"),
                row.getObject("created_at", OffsetDateTime.class).toInstant()))
            .list();
        return ProjectRanker.rank(profile, eligible, limit);
    }
}
