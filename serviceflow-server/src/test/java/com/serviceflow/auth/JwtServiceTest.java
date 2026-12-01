package com.serviceflow.auth;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = UUID.randomUUID() + UUID.randomUUID().toString();

    private static AuthenticatedUser sampleUser() {
        return new AuthenticatedUser(1001L, "admin", "演示-系统管理员",
                List.of("ADMIN"), List.of("admin:config", "customer:read"),
                List.of(), true);
    }

    @Test
    void issuedTokenCarriesIdentityAndPermissions() {
        JwtService service = new JwtService(Clock.systemUTC(), SECRET, "serviceflow-server-test", 3600);
        String token = service.issue(sampleUser());

        AuthenticatedUser parsed = service.parse(token);
        assertThat(parsed.userId()).isEqualTo(1001L);
        assertThat(parsed.username()).isEqualTo("admin");
        assertThat(parsed.permissions()).containsExactly("admin:config", "customer:read");
        assertThat(parsed.allRegions()).isTrue();
        assertThat(service.expiresIn()).isEqualTo(3600);
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtService service = new JwtService(Clock.systemUTC(), SECRET, "serviceflow-server-test", 3600);
        String token = service.issue(sampleUser());
        
        String[] parts = token.split("\\.");
        char first = parts[1].charAt(0) == 'e' ? 'f' : 'e';
        parts[1] = first + parts[1].substring(1);
        String tampered = String.join(".", parts);

        assertThatThrownBy(() -> service.parse(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        JwtService service = new JwtService(Clock.systemUTC(), SECRET, "serviceflow-server-test", 1);
        String token = service.issue(sampleUser());
        Thread.sleep(1200);

        assertThatThrownBy(() -> service.parse(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tooShortSecretFailsFast() {
        assertThatThrownBy(() -> new JwtService(Clock.systemUTC(), "short", "issuer", 3600))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");
    }
}
