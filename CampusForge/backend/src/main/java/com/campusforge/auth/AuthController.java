package com.campusforge.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private final AuthService auth;
    private final AuthThrottle throttle;

    AuthController(AuthService auth, AuthThrottle throttle) {
        this.auth = auth;
        this.throttle = throttle;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Account register(@Valid @RequestBody Credentials credentials) {
        return throttle.withPasswordWork(() -> auth.register(credentials.email(), credentials.password()));
    }

    @PostMapping("/login")
    ResponseEntity<AccessToken> login(@Valid @RequestBody Credentials credentials) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(throttle.withPasswordWork(() -> auth.login(credentials.email(), credentials.password())));
    }

    record Credentials(
        @NotBlank @Email @Size(max = 254) @Pattern(regexp = "[^\\x00]*") String email,
        @NotBlank @Size(min = 12, max = 128) String password
    ) {
        Credentials {
            if (email != null) {
                email = email.strip().toLowerCase(Locale.ROOT);
            }
        }
    }

    record Account(UUID id, String email, Instant createdAt) {}
    record AccessToken(String accessToken, String tokenType, long expiresIn) {}
}
