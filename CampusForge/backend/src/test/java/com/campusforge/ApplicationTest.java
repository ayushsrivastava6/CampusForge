package com.campusforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class ApplicationTest {
    private static final String ROOT = "/api/v1";
    private static final String PROJECTS = ROOT + "/projects";
    private static final String MINE = ROOT + "/me/applications";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-bookworm");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        registry.add("CAMPUSFORGE_JWT_SECRET", () -> Base64.getEncoder().encodeToString(secret));
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private String owner;
    private String applicant;
    private String other;

    @BeforeEach
    void signIn() throws Exception {
        owner = account("192.0.2.111");
        applicant = account("192.0.2.112");
        other = account("192.0.2.113");
    }

    @Test
    void acceptedApplicationCreatesMembershipAndAllowsOnlyTeamToReadRoster() throws Exception {
        JsonNode draft = draft(4, 2);
        String project = draft.get("id").asText();
        String role = draft.at("/roles/0/id").asText();
        String otherProject = publish(draft(4, 2));
        projectChange(project, Map.of("status", "OPEN")).andExpect(status().isOk());
        mvc.perform(get(roster(project)).header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].role", contains("OWNER")));
        mvc.perform(get(roster(project)).header("Authorization", applicant)).andExpect(status().isNotFound());
        mvc.perform(get(inbox(project))).andExpect(status().isUnauthorized());
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());

        String id = applicationId(apply(project, applicant, Map.of("pitch", "I can build the API.", "roleOpeningId", role)));
        mvc.perform(get(inbox(project)).header("Authorization", applicant)).andExpect(status().isForbidden());
        mvc.perform(get(inbox(project)).header("Authorization", owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value(id))
            .andExpect(jsonPath("$.items[0].roleTitle").value("Developer"));
        mvc.perform(get(MINE).param("projectId", project).header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        decision(otherProject, id, owner, "ACCEPTED").andExpect(status().isNotFound());
        decision(project, id, other, "WITHDRAWN").andExpect(status().isNotFound());
        decision(project, id, applicant, "ACCEPTED").andExpect(status().isForbidden());
        decision(project, id, owner, "WITHDRAWN").andExpect(status().isForbidden());

        projectChange(project, Map.of("status", "CLOSED")).andExpect(status().isOk());
        decision(project, id, owner, "ACCEPTED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACCEPTED"));
        decision(project, id, owner, "ACCEPTED").andExpect(status().isConflict());
        mvc.perform(get(MINE).header("Authorization", applicant))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].status", contains("ACCEPTED")));
        mvc.perform(get(roster(project)).header("Authorization", applicant))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].role", contains("OWNER", "MEMBER")))
            .andExpect(jsonPath("$[1].roleTitle").value("Developer"))
            .andExpect(jsonPath("$[1].email").doesNotExist());
        mvc.perform(get(PROJECTS + "/" + project).header("Authorization", applicant))
            .andExpect(status().isOk()).andExpect(jsonPath("$.viewerRole").value("MEMBER"));
        mvc.perform(get(roster(project)).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(get(PROJECTS + "/" + project).header("Authorization", other)).andExpect(status().isNotFound());
    }

    @Test
    void validatesSubmissionsAndPreventsReapplyingAfterWithdrawalOrRejection() throws Exception {
        JsonNode draft = draft(3, 0);
        String project = draft.get("id").asText();
        apply(project, applicant, Map.of("pitch", "Drafts are private")).andExpect(status().isNotFound());
        publish(draft);
        apply(project, owner, Map.of("pitch", "Owner")).andExpect(status().isForbidden());
        apply(project, applicant, Map.of("pitch", " ")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors.pitch").exists());
        String foreignRole = draft(3, 1).at("/roles/0/id").asText();
        apply(project, applicant, Map.of("pitch", "Wrong role", "roleOpeningId", foreignRole))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ROLE_NOT_FOUND"));

        String id = applicationId(apply(project, applicant, Map.of("pitch", "Interested.")));
        apply(project, applicant, Map.of("pitch", "Duplicate.")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_APPLIED"));
        decision(project, id, applicant, "WITHDRAWN").andExpect(status().isOk());
        decision(project, id, owner, "ACCEPTED").andExpect(status().isConflict());
        apply(project, applicant, Map.of("pitch", "Trying again.")).andExpect(status().isConflict());

        String rejected = applicationId(apply(project, other, Map.of("pitch", "Interested too.")));
        decision(project, rejected, owner, "REJECTED").andExpect(status().isOk());
        mvc.perform(get(MINE).header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].status", contains("REJECTED")));
        apply(project, other, Map.of("pitch", "Trying again.")).andExpect(status().isConflict());
        mvc.perform(get(roster(project)).header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].role", contains("OWNER")));
    }

    @Test
    void roleSeatsAndProjectEditsRespectExistingAssignments() throws Exception {
        JsonNode draft = draft(4, 1);
        String project = publish(draft);
        String role = draft.at("/roles/0/id").asText();
        Map<String, String> pitch = Map.of("pitch", "Developer candidate", "roleOpeningId", role);
        String accepted = applicationId(apply(project, applicant, pitch));
        String pending = applicationId(apply(project, other, pitch));

        projectChange(project, Map.of("roles", List.of())).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROLE_IN_USE"));
        decision(project, accepted, owner, "ACCEPTED").andExpect(status().isOk());
        decision(project, pending, owner, "ACCEPTED").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROLE_FULL"));

        projectChange(project, Map.of("roles", List.of(Map.of("title", "Developer", "slots", 2))))
            .andExpect(status().isOk());
        decision(project, pending, owner, "ACCEPTED").andExpect(status().isOk());
        projectChange(project, Map.of("roles", List.of(Map.of("title", "Developer", "slots", 1))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROLE_CAPACITY_IN_USE"));
        projectChange(project, Map.of("capacity", 2)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PROJECT_CAPACITY_IN_USE"));
    }

    @Test
    void simultaneousDecisionsCanFillTheFinalSeatOnlyOnce() throws Exception {
        String project = publish(draft(2, 0));
        String first = applicationId(apply(project, applicant, Map.of("pitch", "First candidate")));
        String second = applicationId(apply(project, other, Map.of("pitch", "Second candidate")));

        var ready = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(acceptTogether(ready, project, first));
            var two = executor.submit(acceptTogether(ready, project, second));
            assertThat(List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200, 409);
        }

        UUID projectId = UUID.fromString(project);
        assertThat(jdbc.queryForList("SELECT status FROM project_application WHERE project_id = ?", String.class, projectId))
            .containsExactlyInAnyOrder("ACCEPTED", "PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_membership WHERE project_id = ?", Integer.class, projectId))
            .isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM project_membership m JOIN project_application a
                ON a.project_id = m.project_id AND a.applicant_id = m.user_id
                WHERE m.project_id = ? AND a.status = 'ACCEPTED'
                """, Integer.class, projectId)).isEqualTo(1);
    }

    private Callable<Integer> acceptTogether(CyclicBarrier ready, String project, String application) {
        return () -> {
            ready.await(10, TimeUnit.SECONDS);
            return decision(project, application, owner, "ACCEPTED").andReturn().getResponse().getStatus();
        };
    }

    private String account(String address) throws Exception {
        String data = json.writeValueAsString(Map.of("email", UUID.randomUUID() + "@example.test",
            "password", "application-test-password"));
        mvc.perform(post(ROOT + "/auth/register").with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(data)).andExpect(status().isCreated());
        var response = mvc.perform(post(ROOT + "/auth/login").with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(data))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("accessToken").asText();
    }

    private JsonNode draft(int capacity, int slots) throws Exception {
        var roles = slots == 0 ? List.of() : List.of(Map.of("title", "Developer", "slots", slots));
        String body = json.writeValueAsString(Map.of("title", "Applications project", "description", "Build an API.",
            "capacity", capacity, "roles", roles));
        var response = mvc.perform(post(PROJECTS).header("Authorization", owner)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response);
    }

    private String publish(JsonNode draft) throws Exception {
        String id = draft.get("id").asText();
        projectChange(id, Map.of("status", "OPEN")).andExpect(status().isOk());
        return id;
    }

    private ResultActions projectChange(String project, Map<String, ?> body) throws Exception {
        return mvc.perform(patch(PROJECTS + "/" + project).header("Authorization", owner)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions apply(String project, String token, Map<String, ?> body) throws Exception {
        return mvc.perform(post(inbox(project)).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private String applicationId(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
            .get("id").asText();
    }

    private ResultActions decision(String project, String application, String token, String next) throws Exception {
        return mvc.perform(patch(inbox(project) + "/" + application).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", next))));
    }

    private String inbox(String project) {
        return PROJECTS + "/" + project + "/applications";
    }

    private String roster(String project) {
        return PROJECTS + "/" + project + "/members";
    }
}
