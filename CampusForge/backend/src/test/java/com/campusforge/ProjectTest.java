package com.campusforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class ProjectTest {
    private static final String PROJECTS = "/api/v1/projects";
    private static final String MINE = "/api/v1/me/projects";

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
    private String other;

    @BeforeEach
    void accounts() throws Exception {
        String identifier = UUID.randomUUID().toString();
        owner = createAccount("owner-" + identifier + "@example.test", "192.0.2.101");
        other = createAccount("other-" + identifier + "@example.test", "192.0.2.102");
    }

    @Test
    void ownerCanEditPublishCloseAndArchiveWhileVisibilityFollowsStatus() throws Exception {
        JsonNode draft = createProject("Lifecycle project", List.of("Java"), "Developer");
        String id = draft.get("id").asText();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");

        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", owner))
            .andExpect(status().isOk());
        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", other))
            .andExpect(status().isNotFound());
        change(other, id, Map.of("status", "OPEN")).andExpect(status().isNotFound());
        mvc.perform(get(MINE).header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        change(owner, id, Map.of("status", "OPEN", "title", "Lifecycle published"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.requiredSkills", contains("java")));
        change(other, id, Map.of("title", "Changed")).andExpect(status().isForbidden());
        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", other))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Lifecycle published"));

        change(owner, id, Map.of("status", "DRAFT")).andExpect(status().isConflict());
        change(owner, id, Map.of("status", "CLOSED")).andExpect(status().isOk());
        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", other))
            .andExpect(status().isNotFound());
        change(owner, id, Map.of("status", "ARCHIVED")).andExpect(status().isOk());
        change(owner, id, Map.of("status", "OPEN")).andExpect(status().isConflict());
        mvc.perform(get(PROJECTS).param("query", "Lifecycle").header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(MINE).header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.id == '%s')].status".formatted(id),
                contains("ARCHIVED")));
    }

    @Test
    void discoveryCombinesFiltersAndPaginatesOpenProjectsInStableOrder() throws Exception {
        String first = createProject("FilterLab Alpha", List.of("JAVA", " java "), "Developer").get("id").asText();
        String second = createProject("FilterLab Beta", List.of("Java"), "developer").get("id").asText();
        String wrongSkill = createProject("FilterLab Gamma", List.of("Python"), "Developer").get("id").asText();
        String wrongRole = createProject("FilterLab Delta", List.of("Java"), "Designer").get("id").asText();
        createProject("FilterLab hidden draft", List.of("Java"), "Developer");
        for (String id : List.of(first, second, wrongSkill, wrongRole)) {
            change(owner, id, Map.of("status", "OPEN")).andExpect(status().isOk());
        }
        jdbc.update("UPDATE project SET created_at = '2026-01-01T00:00:00Z' WHERE id IN (?, ?)",
            UUID.fromString(first), UUID.fromString(second));
        List<String> orderedIds = List.of(first, second).stream().sorted(Comparator.reverseOrder()).toList();
        for (int page = 0; page < 2; page++) {
            mvc.perform(get(PROJECTS).header("Authorization", other)
                    .param("query", "filterlab").param("skill", "JAVA").param("role", " DEVELOPER ")
                    .param("page", String.valueOf(page)).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(orderedIds.get(page))))
                .andExpect(jsonPath("$.items[0].requiredSkills", contains("java")))
                .andExpect(jsonPath("$.hasNext").value(page == 0));
        }
    }

    @Test
    void rejectsInvalidProjectsAndKeepsEditsAtomic() throws Exception {
        mvc.perform(post(PROJECTS).header("Authorization", owner)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.title").exists());
        JsonNode draft = createProject("Validation lab", List.of("Kotlin"), "Developer");
        String id = draft.get("id").asText();
        String roleId = draft.get("roles").get(0).get("id").asText();

        change(owner, id, Map.of("title", "Should roll back", "capacity", 1))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.roles").exists());
        change(owner, id, Map.of("requiredSkills", List.of("x".repeat(51))))
            .andExpect(status().isBadRequest());
        change(owner, id, Map.of("roles", List.of(Map.of("title", "Developer", "slots", 1),
                Map.of("title", "developer", "slots", 1))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.roles").exists());
        change(owner, id, Map.of("roles", List.of(Map.of("title", "DEVELOPER", "slots", 2))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Validation lab"))
            .andExpect(jsonPath("$.roles[0].id").value(roleId))
            .andExpect(jsonPath("$.roles[0].slots").value(2));
        mvc.perform(get(PROJECTS).param("size", "51").header("Authorization", owner))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.size").exists());
        mvc.perform(get(PROJECTS + "/bad-id").header("Authorization", owner))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.id").exists());
    }

    @Test
    void repositoryLinksFollowProjectVisibilityAndOnlyOwnersCanChangeThem() throws Exception {
        String url = "https://github.com/example/study-room-finder";
        String draft = mvc.perform(post(PROJECTS).header("Authorization", owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                    "title", "GitHub project", "description", "A project with a repository.", "capacity", 4,
                    "repositoryUrl", url + "/"))))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.repositoryUrl").value(url))
            .andReturn().getResponse().getContentAsString();
        String id = json.readTree(draft).get("id").asText();

        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", other)).andExpect(status().isNotFound());
        change(owner, id, Map.of("status", "OPEN")).andExpect(status().isOk())
            .andExpect(jsonPath("$.repositoryUrl").value(url));
        mvc.perform(get(PROJECTS + "/" + id).header("Authorization", other)).andExpect(status().isOk())
            .andExpect(jsonPath("$.repositoryUrl").value(url));
        change(other, id, Map.of("repositoryUrl", "")).andExpect(status().isForbidden());
        for (String invalid : List.of("http://github.com/example/project", "https://github.com.evil.test/user/project",
                "https://github.com@example.test/user/project", "https://github.com/example/project?token=demo",
                "https://github.com/example/project/issues", "https://github.com/example/..")) {
            change(owner, id, Map.of("repositoryUrl", invalid)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.repositoryUrl").exists());
        }
        change(owner, id, Map.of("repositoryUrl", "")).andExpect(status().isOk())
            .andExpect(jsonPath("$.repositoryUrl").value(""));
    }

    @Test
    void projectEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get(PROJECTS)).andExpect(status().isUnauthorized());
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
        mvc.perform(post(PROJECTS).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(patch(PROJECTS + "/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
    }

    private String createAccount(String email, String address) throws Exception {
        String data = json.writeValueAsString(Map.of("email", email, "password", "project-test-password"));
        mvc.perform(post("/api/v1/auth/register").with(request -> { request.setRemoteAddr(address); return request; }).contentType(MediaType.APPLICATION_JSON).content(data))
            .andExpect(status().isCreated());
        String response = mvc.perform(post("/api/v1/auth/login").with(request -> { request.setRemoteAddr(address); return request; }).contentType(MediaType.APPLICATION_JSON).content(data))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("accessToken").asText();
    }

    private JsonNode createProject(String title, List<String> skills, String role) throws Exception {
        String data = json.writeValueAsString(Map.of("title", title, "description", "A student collaboration project.",
            "capacity", 4, "requiredSkills", skills, "roles", List.of(Map.of("title", role, "slots", 1))));
        return json.readTree(mvc.perform(post(PROJECTS).header("Authorization", owner)
                .contentType(MediaType.APPLICATION_JSON).content(data))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions change(String token, String id, Map<String, ?> changes) throws Exception {
        return mvc.perform(patch(PROJECTS + "/" + id).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(changes)));
    }
}
