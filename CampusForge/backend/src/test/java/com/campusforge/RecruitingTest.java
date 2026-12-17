package com.campusforge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class RecruitingTest {
    private static final String ROOT = "/api/v1";
    private static final String PROFILE = ROOT + "/me/profile";
    private static final String RESUME = ROOT + "/me/resume/skills";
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

    @Test
    void resumeParsingReturnsSuggestionsWithoutAutomaticallySavingSkills() throws Exception {
        byte[] txt = "An email study@example.test. React, PostgreSQL, and testing.".getBytes(StandardCharsets.UTF_8);
        mvc.perform(multipart(RESUME).file(upload("resume.txt", txt))).andExpect(status().isUnauthorized());
        String student = account("resume@example.test");
        for (MockMultipartFile file : List.of(upload("resume.txt", txt),
            upload("resume.pdf", pdf("React and PostgreSQL")), upload("resume.docx", docx("React and PostgreSQL")))) {
            mvc.perform(multipart(RESUME).file(file).header("Authorization", student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.skills", contains("postgresql", "react")))
                .andExpect(jsonPath("$.text").doesNotExist());
        }
        for (MockMultipartFile file : List.of(upload("resume.pdf", txt), upload("resume.exe", txt),
            upload("resume.txt", new byte[2 * 1024 * 1024 + 1]), upload("resume.txt", new byte[0]))) {
            mvc.perform(multipart(RESUME).file(file).header("Authorization", student))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(get(PROFILE).header("Authorization", student))
            .andExpect(status().isOk()).andExpect(jsonPath("$.skills").isEmpty())
            .andExpect(jsonPath("$.recruitingVisible").value(false));
    }

    @Test
    void ranksRelatedSkillsForOptedInStudentsAndRestrictsTheFeedToTheOwner() throws Exception {
        String owner = account("owner@example.test");
        String related = account("related@example.test");
        String direct = account("direct@example.test");
        String privateStudent = account("private@example.test");
        profile(related, "Related student", List.of("Vue"), true);
        profile(direct, "Direct student", List.of("React"), true);
        profile(privateStudent, "Private student", List.of("React"), false);

        String draftBody = send(post(PROJECTS), owner, Map.of("title", "Campus UI", "description", "Build a UI.",
                "capacity", 3, "requiredSkills", List.of("React"), "meetingSchedule", "WEEKENDS",
                "roles", List.of(Map.of("title", "Developer", "slots", 1))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String project = PROJECTS + "/" + json.readTree(draftBody).get("id").asText();
        String recruiting = project + "/recruiting";
        mvc.perform(get(recruiting).header("Authorization", owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isEmpty());
        send(patch(project), owner, Map.of("status", "OPEN")).andExpect(status().isOk());

        mvc.perform(get(recruiting).header("Authorization", related)).andExpect(status().isForbidden());
        mvc.perform(get(recruiting).header("Authorization", owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.remainingSeats").value(2))
            .andExpect(jsonPath("$.roles[0].available").value(1))
            .andExpect(jsonPath("$.items[*].displayName", contains("Direct student", "Related student")))
            .andExpect(jsonPath("$.items[0].matchedSkills", contains("react")))
            .andExpect(jsonPath("$.items[1].matchedSkills").isEmpty())
            .andExpect(jsonPath("$.items[1].relatedAreas", contains("Frontend development")))
            .andExpect(jsonPath("$.items[1].scheduleMatch").value(true))
            .andExpect(jsonPath("$.items[1].email").doesNotExist());

        send(post(project + "/applications"), direct, Map.of("pitch", "I can help.")).andExpect(status().isCreated());
        mvc.perform(get(recruiting).header("Authorization", owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].displayName", contains("Related student")));
        send(patch(PROFILE), related, Map.of("recruitingVisible", false)).andExpect(status().isOk());
        mvc.perform(get(recruiting).header("Authorization", owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isEmpty());
    }

    private void profile(String token, String name, List<String> skills, boolean visible) throws Exception {
        send(patch(PROFILE), token, Map.of("displayName", name, "skills", skills, "preferredSchedule", "WEEKENDS",
            "recruitingVisible", visible)).andExpect(status().isOk());
    }

    private String account(String email) throws Exception {
        var credentials = Map.of("email", email, "password", "recruiting-test-password");
        send(post(ROOT + "/auth/register"), null, credentials).andExpect(status().isCreated());
        String authenticated = send(post(ROOT + "/auth/login"), null, credentials)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(authenticated).get("accessToken").asText();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Map<String, ?> body) throws Exception {
        if (token != null) request.header("Authorization", token);
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private MockMultipartFile upload(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private byte[] pdf(String text) throws Exception {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            var page = new PDPage();
            document.addPage(page);
            try (var stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(40, 720);
                stream.showText(text);
                stream.endText();
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private byte[] docx(String text) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write("""
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body><w:p><w:r><w:t>%s</w:t></w:r></w:p></w:body>
                </w:document>
                """.formatted(text).getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }
}
