package com.campusforge;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class FoundationTest {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-bookworm");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        registry.add("CAMPUSFORGE_JWT_SECRET", () -> Base64.getEncoder().encodeToString(secret));
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Test void healthAndMigration() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM schema_baseline", Integer.class)).isEqualTo(1);
    }

    @Test
    void upgradesExistingSchemasAndPreservesTheirData() {
        String schema = "phase_one_upgrade";
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("1").load().migrate();
        var originalTimestamp = OffsetDateTime.parse("2026-01-02T03:04:05Z");
        jdbc.update("UPDATE phase_one_upgrade.schema_baseline SET initialized_at = ? WHERE id = 1",
            originalTimestamp);

        var upgraded = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("2").load();
        assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(upgraded.info().current().getVersion().getVersion()).isEqualTo("2");
        assertThat(jdbc.queryForObject("""
                SELECT initialized_at FROM phase_one_upgrade.schema_baseline WHERE id = 1
                """, OffsetDateTime.class)).isEqualTo(originalTimestamp);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM phase_one_upgrade.profile", Integer.class))
            .isZero();

        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO phase_one_upgrade.app_user (id, email, password_hash) VALUES (?, ?, ?)",
            userId, "phase-two@example.test", "fixture-only");
        jdbc.update("INSERT INTO phase_one_upgrade.profile (user_id, display_name) VALUES (?, ?)",
            userId, "Phase Two Student");

        var withProjects = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("3").load();
        assertThat(withProjects.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withProjects.info().current().getVersion().getVersion()).isEqualTo("3");
        assertThat(jdbc.queryForObject("SELECT display_name FROM phase_one_upgrade.profile WHERE user_id = ?",
            String.class, userId)).isEqualTo("Phase Two Student");
        UUID projectId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO phase_one_upgrade.project (id, owner_id, title, description, capacity, status)
                VALUES (?, ?, 'Existing draft', 'A Phase 3 project', 4, 'DRAFT')
                """, projectId, userId);

        var withTeams = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("4").load();
        assertThat(withTeams.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withTeams.info().current().getVersion().getVersion()).isEqualTo("4");
        UUID memberId = UUID.randomUUID();
        jdbc.update("INSERT INTO phase_one_upgrade.app_user (id, email, password_hash) VALUES (?, ?, ?)",
            memberId, "phase-four@example.test", "fixture-only");
        jdbc.update("INSERT INTO phase_one_upgrade.project_membership (project_id, user_id, role) VALUES (?, ?, 'MEMBER')",
            projectId, memberId);

        var withWorkspace = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("5").load();
        assertThat(withWorkspace.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withWorkspace.info().current().getVersion().getVersion()).isEqualTo("5");
        assertThat(jdbc.queryForObject("""
                SELECT role FROM phase_one_upgrade.project_membership WHERE project_id = ? AND user_id = ?
                """, String.class, projectId, memberId)).isEqualTo("MEMBER");
        assertThat(jdbc.queryForObject("""
                SELECT title FROM phase_one_upgrade.project WHERE id = ?
                """, String.class, projectId)).isEqualTo("Existing draft");
        assertThat(jdbc.queryForObject("""
                SELECT role FROM phase_one_upgrade.project_membership WHERE project_id = ? AND user_id = ?
                """, String.class, projectId, userId)).isEqualTo("OWNER");

        jdbc.update("""
                INSERT INTO phase_one_upgrade.workspace_task (id, project_id, title, status)
                VALUES (?, ?, 'Existing task', 'TODO')
                """, UUID.randomUUID(), projectId);
        var withNotifications = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("6").load();
        assertThat(withNotifications.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withNotifications.info().current().getVersion().getVersion()).isEqualTo("6");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM phase_one_upgrade.workspace_task WHERE project_id = ?
                """, Integer.class, projectId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM phase_one_upgrade.notification", Integer.class)).isZero();

        var withRecommendations = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("7").load();
        assertThat(withRecommendations.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withRecommendations.info().current().getVersion().getVersion()).isEqualTo("7");
        assertThat(jdbc.queryForObject("""
                SELECT preferred_schedule FROM phase_one_upgrade.profile WHERE user_id = ?
                """, String.class, userId)).isEqualTo("UNSPECIFIED");
        assertThat(jdbc.queryForObject("""
                SELECT meeting_schedule FROM phase_one_upgrade.project WHERE id = ?
                """, String.class, projectId)).isEqualTo("UNSPECIFIED");

        var withRecruiting = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("8").load();
        assertThat(withRecruiting.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT recruiting_visible FROM phase_one_upgrade.profile WHERE user_id = ?
                """, Boolean.class, userId)).isFalse();

        var withProfileDetails = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("9").load();
        assertThat(withProfileDetails.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT college_name FROM phase_one_upgrade.profile WHERE user_id = ?
                """, String.class, userId)).isEmpty();

        var withRepositoryLinks = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(schema).target("10").load();
        assertThat(withRepositoryLinks.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(withRepositoryLinks.info().current().getVersion().getVersion()).isEqualTo("10");
        assertThat(jdbc.queryForObject("""
                SELECT repository_url FROM phase_one_upgrade.project WHERE id = ?
                """, String.class, projectId)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT title FROM phase_one_upgrade.project WHERE id = ?
                """, String.class, projectId)).isEqualTo("Existing draft");
    }
}
