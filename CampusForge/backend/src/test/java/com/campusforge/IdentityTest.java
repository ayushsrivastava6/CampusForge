package com.campusforge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class IdentityTest {
    private static final String PASSWORD = "local-integration-password";
    private static final String PROFILE = "/api/v1/me/profile";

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
    @Autowired JwtEncoder jwtEncoder;

    @Test
    void registersAndSignsInWithNormalizedEmail() throws Exception {
        String email = "student@example.test";
        auth("register", " STUDENT@example.test ", PASSWORD, "192.0.2.1")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(jsonPath("$.createdAt").exists())
            .andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE email = ?", String.class, email))
            .startsWith("{pbkdf2-sha256}")
            .doesNotContain(PASSWORD);
        auth("register", email, PASSWORD, "192.0.2.1")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("EMAIL_IN_USE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile p JOIN app_user u ON u.id = p.user_id WHERE u.email = ?",
            Integer.class, email)).isEqualTo(1);

        String token = login(email, "192.0.2.1");
        mvc.perform(get(PROFILE).header("Authorization", token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value(""))
            .andExpect(jsonPath("$.skills").isEmpty());
    }

    @Test
    void rejectsMalformedRegistrationAndInvalidCredentials() throws Exception {
        auth("register", "invalid", "short", "192.0.2.2")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors.email").exists())
            .andExpect(jsonPath("$.fieldErrors.password").exists());

        register("credentials@example.test", "192.0.2.2");
        for (String email : List.of("credentials@example.test", "missing@example.test")) {
            auth("login", email, "incorrect-password", "192.0.2.2")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        }
    }

    @Test
    void protectsTheProfileFromMissingAndInvalidTokens() throws Exception {
        mvc.perform(get(PROFILE))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
            .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(patch(PROFILE).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get(PROFILE).header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized());

        Instant now = Instant.now();
        var expired = JwtClaimsSet.builder().issuer("campusforge").audience(List.of("campusforge-api"))
            .subject(UUID.randomUUID().toString()).issuedAt(now.minusSeconds(60))
            .expiresAt(now.minusSeconds(1)).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expired))
            .getTokenValue();
        mvc.perform(get(PROFILE).header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void updatesOnlyTheSignedInProfileAndReusesNormalizedSkills() throws Exception {
        register("owner@example.test", "192.0.2.3");
        register("other@example.test", "192.0.2.3");
        String owner = login("owner@example.test", "192.0.2.3");
        String other = login("other@example.test", "192.0.2.3");

        update(owner, Map.of("displayName", "Alex", "bio", "Builder", "availability", "Weekends",
            "interests", "Robotics", "skills", List.of(" Type Script ", "JAVA", "java", "TYPE   SCRIPT")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.interests").value("Robotics"))
            .andExpect(jsonPath("$.skills", contains("java", "type script")));

        update(other, Map.of("skills", List.of(" Java ")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value(""))
            .andExpect(jsonPath("$.skills", contains("java")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM skill WHERE normalized_name = 'java'", Integer.class))
            .isEqualTo(1);

        UUID ownerId = jdbc.queryForObject("SELECT id FROM app_user WHERE email = 'owner@example.test'", UUID.class);
        update(other, Map.of("userId", ownerId, "displayName", "Modified"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_BODY"));
        update(owner, Map.of("skills", List.of("   ")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get(PROFILE).header("Authorization", owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Alex"))
            .andExpect(jsonPath("$.skills", contains("java", "type script")));
        update(owner, Map.of("skills", List.of()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.availability").value("Weekends"))
            .andExpect(jsonPath("$.skills").isEmpty());
        mvc.perform(get(PROFILE).header("Authorization", other))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.skills", contains("java")));
    }

    @Test
    void updatesClearsAndProtectsPrivateCollegeAndWorkDetails() throws Exception {
        register("education@example.test", "192.0.2.6");
        register("education-other@example.test", "192.0.2.6");
        String owner = login("education@example.test", "192.0.2.6");
        String other = login("education-other@example.test", "192.0.2.6");

        update(owner, Map.of("collegeName", " Example Institute ", "rollNumber", "0007-A", "academicYear", "Year 3",
            "companyName", " Example Studio ", "jobRole", "Software Intern"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collegeName").value("Example Institute"))
            .andExpect(jsonPath("$.rollNumber").value("0007-A"))
            .andExpect(jsonPath("$.academicYear").value("Year 3"))
            .andExpect(jsonPath("$.companyName").value("Example Studio"))
            .andExpect(jsonPath("$.jobRole").value("Software Intern"));
        update(owner, Map.of("rollNumber", "x".repeat(51), "collegeName", "invalid\0name"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors.rollNumber").exists())
            .andExpect(jsonPath("$.fieldErrors.collegeName").exists());
        update(owner, Map.of("companyName", "", "jobRole", ""))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.companyName").value(""))
            .andExpect(jsonPath("$.jobRole").value(""))
            .andExpect(jsonPath("$.rollNumber").value("0007-A"));
        mvc.perform(get(PROFILE).header("Authorization", other))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rollNumber").value(""))
            .andExpect(jsonPath("$.collegeName").value(""));
    }

    @Test
    void validatesResizesAndRemovesOnlyTheSignedInProfilePhoto() throws Exception {
        register("photo-owner@example.test", "192.0.2.7");
        register("photo-other@example.test", "192.0.2.7");
        String owner = login("photo-owner@example.test", "192.0.2.7");
        String other = login("photo-other@example.test", "192.0.2.7");
        String path = PROFILE + "/photo";
        var sample = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(400, 350, BufferedImage.TYPE_INT_RGB), "JPEG", sample);
        var jpeg = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", sample.toByteArray());
        var invalid = new MockMultipartFile("file", "fake.png", "image/png", new byte[]{1, 2, 3});

        mvc.perform(multipart(path).file(jpeg)).andExpect(status().isUnauthorized());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        mvc.perform(multipart(path).file(jpeg).header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.photoVersion").isString());
        mvc.perform(multipart(path).file(invalid).header("Authorization", owner))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROFILE_PHOTO"));
        mvc.perform(delete(path).header("Authorization", other)).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", other)).andExpect(status().isNotFound());

        byte[] bytes = mvc.perform(get(path).header("Authorization", owner))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.IMAGE_PNG))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn().getResponse().getContentAsByteArray();
        BufferedImage saved = ImageIO.read(new ByteArrayInputStream(bytes));
        assertThat(saved.getWidth()).isEqualTo(256);
        assertThat(saved.getHeight()).isEqualTo(256);

        mvc.perform(delete(path).header("Authorization", owner)).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", owner)).andExpect(status().isNotFound());
    }

    @Test
    void rateLimitsRepeatedAuthRequests() throws Exception {
        for (int attempt = 0; attempt < 24; attempt++) {
            var result = auth("login", "invalid", "", "192.0.2.4");
            if (result.andReturn().getResponse().getStatus() == 429) {
                result.andExpect(header().exists("Retry-After"))
                    .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
                return;
            }
            result.andExpect(status().isBadRequest());
        }
        throw new AssertionError("Expected auth requests to be rate limited");
    }

    @Test
    void concurrentRegistrationsCreateExactlyOneAccountAndProfile() throws Exception {
        String email = "concurrent@example.test";
        String address = "192.0.2.5";
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> register = () -> {
                start.await(10, TimeUnit.SECONDS);
                return auth("register", email, PASSWORD, address).andReturn().getResponse().getStatus();
            };
            var first = executor.submit(register);
            var second = executor.submit(register);
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(201, 409);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM profile p JOIN app_user u ON u.id = p.user_id WHERE u.email = ?
                """, Integer.class, email))
            .isEqualTo(1);
    }

    private void register(String email, String address) throws Exception {
        auth("register", email, PASSWORD, address).andExpect(status().isCreated());
    }

    private String login(String email, String address) throws Exception {
        String response = auth("login", email, PASSWORD, address)
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.expiresIn").value(900))
            .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("accessToken").asText();
    }

    private ResultActions auth(String action, String email, String password, String address) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + action).with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
            Map.of("email", email, "password", password))));
    }

    private ResultActions update(String token, Map<String, ?> fields) throws Exception {
        return mvc.perform(patch(PROFILE).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fields)));
    }
}
