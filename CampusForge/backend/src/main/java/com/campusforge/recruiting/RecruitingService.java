package com.campusforge.recruiting;

import com.campusforge.memberships.MembershipService;
import com.campusforge.projects.ProjectAccess;
import com.campusforge.scheduling.Schedule;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RecruitingService {
    private final JdbcClient jdbc;
    private final ProjectAccess projects;
    private final MembershipService memberships;
    private final SkillModel model;

    RecruitingService(JdbcClient jdbc, ProjectAccess projects, MembershipService memberships, SkillModel model) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.memberships = memberships;
        this.model = model;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Feed suggest(UUID projectId, UUID viewer) {
        var project = projects.read(projectId);
        project.requireOwner(viewer);
        int seats = project.capacity() - memberships.memberCount(projectId);
        var roles = jdbc.sql("""
                SELECT r.id, r.title, r.slots, r.slots - count(m.user_id) AS available
                FROM role_opening r LEFT JOIN project_membership m
                    ON m.project_id = r.project_id AND m.role_opening_id = r.id
                WHERE r.project_id = :project
                GROUP BY r.id ORDER BY r.normalized_title
                """).param("project", projectId)
            .query((row, index) -> new Opening(row.getObject("id", UUID.class), row.getString("title"),
                row.getInt("available"), row.getInt("slots"))).list();
        if (!project.open() || seats == 0) return new Feed(seats, roles, List.of());

        var target = jdbc.sql("""
                SELECT meeting_schedule, ARRAY(
                    SELECT s.normalized_name FROM project_skill ps JOIN skill s ON s.id = ps.skill_id
                    WHERE ps.project_id = p.id ORDER BY s.normalized_name
                ) AS skills FROM project p WHERE id = :project
                """).param("project", projectId)
            .query((row, index) -> new Target(List.of((String[]) row.getArray("skills").getArray()),
                Schedule.valueOf(row.getString("meeting_schedule")))).single();
        var students = jdbc.sql("""
                SELECT p.user_id, p.display_name, p.preferred_schedule,
                    array_agg(s.normalized_name ORDER BY s.normalized_name) AS skills
                FROM profile p JOIN profile_skill ps ON ps.profile_id = p.user_id JOIN skill s ON s.id = ps.skill_id
                WHERE p.recruiting_visible AND p.user_id <> :viewer
                  AND NOT EXISTS (SELECT 1 FROM project_membership m
                    WHERE m.project_id = :project AND m.user_id = p.user_id)
                  AND NOT EXISTS (SELECT 1 FROM project_application a
                    WHERE a.project_id = :project AND a.applicant_id = p.user_id)
                GROUP BY p.user_id
                """).param("project", projectId).param("viewer", viewer)
            .query((row, index) -> new Student(row.getObject("user_id", UUID.class), row.getString("display_name"),
                List.of((String[]) row.getArray("skills").getArray()), Schedule.valueOf(row.getString("preferred_schedule"))))
            .list();
        var items = students.stream().map(student -> rank(student, target))
            .filter(item -> !item.matchedSkills().isEmpty() || !item.relatedAreas().isEmpty())
            .sorted(Comparator.comparingInt(Suggestion::score).reversed().thenComparing(Suggestion::id))
            .limit(12).toList();
        return new Feed(seats, roles, items);
    }

    private Suggestion rank(Student student, Target target) {
        List<String> exact = target.skills().stream().filter(student.skills()::contains).toList();
        Set<String> targetAreas = model.areas(target.skills().stream().filter(skill -> !exact.contains(skill)).toList());
        List<String> related = model.areas(student.skills().stream().filter(skill -> !exact.contains(skill)).toList())
            .stream().filter(targetAreas::contains).sorted().toList();
        boolean scheduleMatch = target.schedule().matches(student.schedule());
        int exactPoints = target.skills().isEmpty() ? 0 : 60 * exact.size() / target.skills().size();
        int score = exactPoints + Math.min(25, related.size() * 10) + (scheduleMatch ? 15 : 0);
        return new Suggestion(student.id(), student.name(), score, exact, related, scheduleMatch);
    }

    record Feed(int remainingSeats, List<Opening> roles, List<Suggestion> items) {}
    record Opening(UUID id, String title, int available, int slots) {}
    record Suggestion(UUID id, String displayName, int score, List<String> matchedSkills,
                      List<String> relatedAreas, boolean scheduleMatch) {}
    private record Student(UUID id, String name, List<String> skills, Schedule schedule) {}
    private record Target(List<String> skills, Schedule schedule) {}
}
