package com.campusforge.auth;

import com.campusforge.api.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {
    static final String ISSUER = "campusforge";
    static final String AUDIENCE = "campusforge-api";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ObjectMapper json,
                                      @Value("${campusforge.release-headers:false}") boolean releaseHeaders) throws Exception {
        var bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint unauthorized = (request, response, exception) -> {
            bearerEntryPoint.commence(request, response, exception);
            writeError(response, json, new ApiError(response.getStatus(), "AUTHENTICATION_REQUIRED",
                "Sign in with a valid access token."));
        };

        if (releaseHeaders) {
            http.headers(headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives(
                "default-src 'self'; img-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")));
        }

        return http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**", "/actuator/health").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/", "/index.html", "/assets/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                .requestMatchers("/api/v1/me/profile", "/api/v1/me/profile/photo").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/projects", "/api/v1/projects/{id}", "/api/v1/me/projects").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/v1/projects").authenticated()
                .requestMatchers(HttpMethod.PATCH, "/api/v1/projects/{id}").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/projects/{id}/applications", "/api/v1/me/applications",
                    "/api/v1/projects/{id}/members").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/v1/projects/{id}/applications").authenticated()
                .requestMatchers(HttpMethod.PATCH, "/api/v1/projects/{id}/applications/{applicationId}").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/projects/{id}/tasks", "/api/v1/projects/{id}/messages").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/v1/projects/{id}/tasks", "/api/v1/projects/{id}/messages").authenticated()
                .requestMatchers(HttpMethod.PATCH, "/api/v1/projects/{id}/tasks/{taskId}").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/me/notifications", "/api/v1/me/notifications/unread-count").authenticated()
                .requestMatchers(HttpMethod.PATCH, "/api/v1/me/notifications/{id}").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/me/recommendations").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/projects/{id}/recruiting").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/v1/me/resume/skills").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized)
                .accessDeniedHandler((request, response, exception) ->
                    writeError(response, json, new ApiError(403, "FORBIDDEN", "Access denied."))))
            .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(unauthorized)
                .jwt(Customizer.withDefaults()))
            .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        var encoder = new Pbkdf2PasswordEncoder("", 16, 600_000,
            Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        return new DelegatingPasswordEncoder(
            "pbkdf2-sha256", Map.of("pbkdf2-sha256", encoder));
    }

    @Bean
    SecretKey signingKey(@Value("${CAMPUSFORGE_JWT_SECRET}") String encodedSecret) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(encodedSecret);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("CAMPUSFORGE_JWT_SECRET must be Base64.");
        }
        if (key.length < 32) {
            throw new IllegalArgumentException("CAMPUSFORGE_JWT_SECRET must contain at least 32 random bytes.");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey signingKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(signingKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey signingKey) {
        var decoder = NimbusJwtDecoder.withSecretKey(signingKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            new JwtIssuerValidator(ISSUER),
            new JwtTimestampValidator(Duration.ZERO),
            new JwtClaimValidator<>("exp", expiry -> expiry != null),
            new JwtClaimValidator<List<String>>("aud", audience -> audience != null && audience.contains(AUDIENCE)),
            new JwtClaimValidator<String>("sub", SecurityConfig::isUserId)));
        return decoder;
    }

    private static boolean isUserId(String subject) {
        try {
            return subject != null && UUID.fromString(subject).toString().equals(subject);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static void writeError(HttpServletResponse response, ObjectMapper json, ApiError error)
            throws IOException {
        response.setStatus(error.status());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), error);
    }
}
