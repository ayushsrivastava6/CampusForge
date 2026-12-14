package com.campusforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class RecommendationTest {
    private static final String ROOT = "/api/v1";
    private static final String PROJECTS = ROOT + "/projects";
    private static final String PROFILE = ROOT + "/me/profile";
    private static final String FEED = ROOT + "/me/recommendations";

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
    private String owner;
    private String viewer;
    private String newcomer;

    @BeforeEach
    void accounts() throws Exception {
        owner = account("project-owner@example.test");
        viewer = account("recommendation-viewer@example.test");
        newcomer = account("new-student@example.test");
    }

    @Test
    void servesPersonalizedExplanationsAndExcludesProjectsTheStudentCannotApplyTo() throws Exception {
        mvc.perform(get(FEED)).andExpect(status().isUnauthorized());
        mvc.perform(get(FEED).header("Authorization", viewer).param("limit", "25"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.limit").exists());

        send(patch(PROFILE), viewer, Map.of("skills", List.of("React", "Mapping"), "interests", "Accessibility",
            "availability", "Another text field", "preferredSchedule", "WEEKENDS"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.preferredSchedule").value("WEEKENDS"));

        String top = publish(owner, project(owner, "Accessibility Map", 3, List.of("React", "Mapping"), "WEEKENDS"));
        String fallback = publish(owner, project(owner, "Equipment Lending", 3, List.of("Java"), "FLEXIBLE"));
        publish(viewer, project(viewer, "My Accessibility Project", 3, List.of("React"), "WEEKENDS"));
        project(owner, "Private Draft", 3, List.of("React"), "WEEKENDS");
        publish(owner, project(owner, "Full Project", 1, List.of("React"), "WEEKENDS"));
        String closed = publish(owner, project(owner, "Closed Project", 3, List.of("React"), "WEEKENDS"));
        changeProject(owner, closed, "CLOSED").andExpect(status().isOk());
        String archived = publish(owner, project(owner, "Archived Project", 3, List.of("React"), "WEEKENDS"));
        changeProject(owner, archived, "ARCHIVED").andExpect(status().isOk());
        String prior = publish(owner, project(owner, "Already Applied", 3, List.of("React"), "WEEKENDS"));
        String withdrawn = apply(viewer, prior);
        send(patch(PROJECTS + "/" + prior + "/applications/" + withdrawn), viewer, Map.of("status", "WITHDRAWN"))
            .andExpect(status().isOk());
        String joined = publish(owner, project(owner, "Already on Team", 3, List.of("React"), "WEEKENDS"));
        String accepted = apply(viewer, joined);
        send(patch(PROJECTS + "/" + joined + "/applications/" + accepted), owner, Map.of("status", "ACCEPTED"))
            .andExpect(status().isOk());

        mvc.perform(get(FEED).header("Authorization", viewer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].project.id", contains(top, fallback)))
            .andExpect(jsonPath("$.items[0].score").value(80))
            .andExpect(jsonPath("$.items[0].project.remainingSeats").value(2))
            .andExpect(jsonPath("$.items[0].reasons[*].kind", contains("SKILLS", "INTERESTS", "SCHEDULE")))
            .andExpect(jsonPath("$.items[0].reasons[0].text", containsString("mapping, react")))
            .andExpect(jsonPath("$.items[0].reasons[1].text", containsString("accessibility")))
            .andExpect(jsonPath("$.items[0].reasons[2].text", containsString("weekends")))
            .andExpect(jsonPath("$.items[1].reasons[*].kind", contains("OPEN_PROJECT")));

        mvc.perform(get(FEED).header("Authorization", newcomer).param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].score").value(0))
            .andExpect(jsonPath("$.items[0].reasons[*].kind", contains("OPEN_PROJECT")));

        send(patch(PROFILE), viewer, Map.of("skills", List.of("Java"), "interests", "", "preferredSchedule", "UNSPECIFIED"))
            .andExpect(status().isOk());
        mvc.perform(get(FEED).header("Authorization", viewer).param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].project.id", contains(fallback)))
            .andExpect(jsonPath("$.items[0].score").value(60))
            .andExpect(jsonPath("$.items[0].reasons[*].kind", contains("SKILLS")));
    }

    private String account(String email) throws Exception {
        String credentials = json.writeValueAsString(Map.of("email", email, "password", "recommendation-test-password"));
        mvc.perform(post(ROOT + "/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isCreated());
        String response = mvc.perform(post(ROOT + "/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("accessToken").asText();
    }

    private String project(String token, String title, int capacity, List<String> skills, String schedule) throws Exception {
        return id(send(post(PROJECTS), token, Map.of("title", title, "description", "A student collaboration project.",
                "capacity", capacity, "requiredSkills", skills, "meetingSchedule", schedule))
            .andExpect(jsonPath("$.meetingSchedule").value(schedule)));
    }

    private String publish(String token, String id) throws Exception {
        changeProject(token, id, "OPEN").andExpect(status().isOk());
        return id;
    }

    private ResultActions changeProject(String token, String id, String state) throws Exception {
        return send(patch(PROJECTS + "/" + id), token, Map.of("status", state));
    }

    private String apply(String token, String project) throws Exception {
        return id(send(post(PROJECTS + "/" + project + "/applications"), token, Map.of("pitch", "I can help.")));
    }

    private String id(ResultActions result) throws Exception {
        JsonNode value = json.readTree(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return value.get("id").asText();
    }

    private ResultActions send(MockHttpServletRequestBuilder builder, String token, Map<String, ?> payload) throws Exception {
        return mvc.perform(builder.header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(payload)));
    }
}
