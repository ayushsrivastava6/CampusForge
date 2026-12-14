package com.campusforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.Base64;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class WorkspaceTest {
    private static final String ROOT = "/api/v1";
    private static final String PROJECTS = ROOT + "/projects";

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
    private Account owner;
    private Account teammate;
    private Account outsider;
    private String project;

    @BeforeEach
    void team() throws Exception {
        owner = account("192.0.2.121");
        teammate = account("192.0.2.122");
        outsider = account("192.0.2.123");
        project = createProject(owner);
        jsonRequest(patch(PROJECTS + "/" + project), owner, Map.of("status", "OPEN")).andExpect(status().isOk());
        String path = PROJECTS + "/" + project + "/applications";
        String application = id(jsonRequest(post(path), teammate, Map.of("pitch", "I can help.")), 201);
        jsonRequest(patch(path + "/" + application), owner, Map.of("status", "ACCEPTED")).andExpect(status().isOk());
    }

    @Test
    void teammatesCreateAssignAndMoveTasksAndCanFindTheirWorkspace() throws Exception {
        mvc.perform(get(ROOT + "/me/projects").param("includeJoined", "true").header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(project)));
        mvc.perform(get(ROOT + "/me/projects").header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(ROOT + "/me/projects").param("includeJoined", "true").header("Authorization", outsider.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        var create = jsonRequest(post(tasks(project)), owner, Map.of("title", " Set up the repo ", "assigneeId", teammate.id()))
            .andExpect(jsonPath("$.status").value("TODO"))
            .andExpect(jsonPath("$.assigneeId").value(teammate.id()));
        String task = id(create, 201);
        id(jsonRequest(post(tasks(project)), teammate, Map.of("title", "Add the README")), 201);

        jsonRequest(patch(tasks(project) + "/" + task), teammate, Map.of("status", "IN_PROGRESS", "description", "Working"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Set up the repo"));
        mvc.perform(get(tasks(project)).param("status", "TODO").header("Authorization", owner.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].title", contains("Add the README")));
        mvc.perform(get(tasks(project)).param("status", "IN_PROGRESS").header("Authorization", owner.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(task)));
        jsonRequest(patch(tasks(project) + "/" + task), teammate, Map.of("status", "DONE", "unassign", true))
            .andExpect(status().isOk()).andExpect(jsonPath("$.assigneeId").doesNotExist());
        mvc.perform(get(tasks(project)).param("status", "DONE").header("Authorization", owner.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(task)));

        jsonRequest(post(tasks(project)), owner, Map.of("title", "Wrong assignee", "assigneeId", outsider.id()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.assigneeId").exists());
        jsonRequest(post(tasks(project)), owner, Map.of("title", " ")).andExpect(status().isBadRequest());
        mvc.perform(get(tasks(project)).param("size", "1").header("Authorization", owner.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void teammatesExchangeMessagesAndReadEarlierAndLaterPagesInOrder() throws Exception {
        String hello = id(jsonRequest(post(messages(project)), owner, Map.of("body", "I created a task.")), 201);
        String reply = id(jsonRequest(post(messages(project)), teammate, Map.of("body", "I moved it to Done."))
            .andExpect(jsonPath("$.senderId").value(teammate.id())), 201);
        String thanks = id(jsonRequest(post(messages(project)), owner, Map.of("body", "Thanks!")), 201);

        mvc.perform(get(messages(project)).param("size", "2").header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(reply, thanks)))
            .andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(messages(project)).param("before", reply).header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(hello)))
            .andExpect(jsonPath("$.hasMore").value(false));
        mvc.perform(get(messages(project)).param("after", hello).header("Authorization", owner.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].body", contains("I moved it to Done.", "Thanks!")));
        mvc.perform(get(messages(project)).param("before", reply).param("after", hello).header("Authorization", owner.token()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.after").exists());
        jsonRequest(post(messages(project)), owner, Map.of("body", "x".repeat(2001))).andExpect(status().isBadRequest());
        jsonRequest(post(messages(project)), teammate, Map.of("body", "Spoofed", "senderId", owner.id()))
            .andExpect(status().isBadRequest());
    }

    @Test
    void blocksOutsidersAndRejectsTaskIdsAndCursorsFromAnotherWorkspace() throws Exception {
        String task = id(jsonRequest(post(tasks(project)), owner, Map.of("title", "Private task")), 201);
        String message = id(jsonRequest(post(messages(project)), owner, Map.of("body", "Private message")), 201);

        mvc.perform(get(tasks(project))).andExpect(status().isUnauthorized());
        mvc.perform(get(messages(project))).andExpect(status().isUnauthorized());
        mvc.perform(get(tasks(project)).header("Authorization", outsider.token())).andExpect(status().isNotFound());
        mvc.perform(get(messages(project)).header("Authorization", outsider.token())).andExpect(status().isNotFound());
        jsonRequest(post(tasks(project)), outsider, Map.of("title", "Blocked")).andExpect(status().isNotFound());
        jsonRequest(patch(tasks(project) + "/" + task), outsider, Map.of("status", "DONE")).andExpect(status().isNotFound());
        jsonRequest(post(messages(project)), outsider, Map.of("body", "Blocked")).andExpect(status().isNotFound());

        String otherProject = createProject(owner);
        jsonRequest(patch(tasks(otherProject) + "/" + task), owner, Map.of("status", "DONE"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        mvc.perform(get(messages(otherProject)).param("before", message).header("Authorization", owner.token()))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));
        mvc.perform(get(tasks(project)).header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].status", contains("TODO")));
    }

    @Test
    void archivedWorkspaceRemainsReadableAndBlocksWrites() throws Exception {
        String task = id(jsonRequest(post(tasks(project)), owner, Map.of("title", "Keep this task")), 201);
        String message = id(jsonRequest(post(messages(project)), teammate, Map.of("body", "Keep this message")), 201);
        jsonRequest(patch(PROJECTS + "/" + project), owner, Map.of("status", "CLOSED")).andExpect(status().isOk());
        jsonRequest(patch(tasks(project) + "/" + task), teammate, Map.of("status", "DONE")).andExpect(status().isOk());
        jsonRequest(patch(PROJECTS + "/" + project), owner, Map.of("status", "ARCHIVED")).andExpect(status().isOk());
        mvc.perform(get(tasks(project)).header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(task)));
        mvc.perform(get(messages(project)).header("Authorization", teammate.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id", contains(message)));
        jsonRequest(post(tasks(project)), teammate, Map.of("title", "Too late")).andExpect(status().isConflict());
        jsonRequest(patch(tasks(project) + "/" + task), owner, Map.of("status", "TODO")).andExpect(status().isConflict());
        jsonRequest(post(messages(project)), owner, Map.of("body", "Too late")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("WORKSPACE_READ_ONLY"));
    }

    @Test
    void limitsRecentMessagesPerSenderWithoutBlockingTheirTeammate() throws Exception {
        UUID projectId = UUID.fromString(project);
        jdbc.update("""
                INSERT INTO workspace_message (id, project_id, sender_id, body, created_at)
                VALUES (?, ?, ?, 'An older message', clock_timestamp() - INTERVAL '2 minutes')
                """, UUID.randomUUID(), projectId, UUID.fromString(owner.id()));
        for (int count = 0; count < 19; count++) {
            jdbc.update("""
                    INSERT INTO workspace_message (id, project_id, sender_id, body)
                    VALUES (?, ?, ?, 'Recent message')
                    """, UUID.randomUUID(), projectId, UUID.fromString(owner.id()));
        }
        jsonRequest(post(messages(project)), owner, Map.of("body", "Twentieth recent message")).andExpect(status().isCreated());
        jsonRequest(post(messages(project)), owner, Map.of("body", "Too many messages")).andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("MESSAGE_RATE_LIMIT"));
        jsonRequest(post(messages(project)), teammate, Map.of("body", "Teammate can still reply")).andExpect(status().isCreated());
    }

    private Account account(String address) throws Exception {
        String payload = json.writeValueAsString(Map.of("email", UUID.randomUUID() + "@example.test",
            "password", "workspace-test-password"));
        var created = mvc.perform(post(ROOT + "/auth/register").with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(payload));
        String userId = id(created, 201);
        var login = mvc.perform(post(ROOT + "/auth/login").with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(payload));
        return new Account("Bearer " + response(login, 200).get("accessToken").asText(), userId);
    }

    private String createProject(Account account) throws Exception {
        return id(jsonRequest(post(PROJECTS), account, Map.of("title", "Team workspace", "description", "Test project", "capacity", 3)), 201);
    }

    private String tasks(String projectId) {
        return PROJECTS + "/" + projectId + "/tasks";
    }

    private String messages(String projectId) {
        return PROJECTS + "/" + projectId + "/messages";
    }

    private ResultActions jsonRequest(MockHttpServletRequestBuilder request, Account account, Map<String, ?> data) throws Exception {
        return mvc.perform(request.header("Authorization", account.token())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(data)));
    }

    private String id(ResultActions result, int code) throws Exception {
        return response(result, code).get("id").asText();
    }

    private JsonNode response(ResultActions result, int code) throws Exception {
        return json.readTree(result.andExpect(status().is(code)).andReturn().getResponse().getContentAsString());
    }

    private record Account(String token, String id) {}
}
