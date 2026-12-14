package com.campusforge.auth;

import com.campusforge.api.ApiException;
import com.campusforge.profiles.ProfileService;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(15);

    private final JdbcClient jdbc;
    private final ProfileService profiles;
    private final PasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final String dummyHash;

    AuthService(JdbcClient jdbc, ProfileService profiles, PasswordEncoder passwords, JwtEncoder tokens) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthController.Account register(String email, String password) {
        UUID id = UUID.randomUUID();
        Instant createdAt = jdbc.sql("""
                INSERT INTO app_user (id, email, password_hash)
                VALUES (:id, :email, :passwordHash)
                ON CONFLICT (email) DO NOTHING
                RETURNING created_at
                """)
            .param("id", id)
            .param("email", email)
            .param("passwordHash", passwords.encode(password))
            .query((row, index) -> row.getObject(1, OffsetDateTime.class).toInstant())
            .optional()
            .orElseThrow(() -> new ApiException(409, "EMAIL_IN_USE", "An account already uses this email."));
        profiles.create(id);
        return new AuthController.Account(id, email, createdAt);
    }

    AuthController.AccessToken login(String email, String password) {
        var account = jdbc.sql("SELECT id, password_hash FROM app_user WHERE email = :email")
            .param("email", email)
            .query((row, index) -> new StoredAccount(row.getObject("id", UUID.class), row.getString("password_hash")))
            .optional();
        boolean matches = passwords.matches(password, account.map(StoredAccount::passwordHash).orElse(dummyHash));
        if (!matches || account.isEmpty()) {
            throw new ApiException(401, "INVALID_CREDENTIALS", "Email or password is incorrect.");
        }
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder()
            .issuer(SecurityConfig.ISSUER)
            .audience(List.of(SecurityConfig.AUDIENCE))
            .subject(account.orElseThrow().id().toString())
            .issuedAt(now)
            .expiresAt(now.plus(TOKEN_LIFETIME))
            .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AuthController.AccessToken(token, "Bearer", TOKEN_LIFETIME.toSeconds());
    }

    private record StoredAccount(UUID id, String passwordHash) {}
}
