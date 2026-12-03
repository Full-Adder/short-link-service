package com.shortlink.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shortlink.auth.jwt.JwtProperties;
import com.shortlink.auth.jwt.JwtService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "test-secret-0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-04T00:00:00Z");

    @Test
    void issuesAndParsesAccessToken() {
        JwtService jwtService = new JwtService(properties(Duration.ofHours(2)), fixedClock(NOW));

        String token = jwtService.issueAccessToken(1001L, 88L, 3, "USER");
        JwtService.JwtPayload payload = jwtService.parseAccessToken(token);

        assertThat(payload.userId()).isEqualTo(1001L);
        assertThat(payload.sessionId()).isEqualTo(88L);
        assertThat(payload.tokenVersion()).isEqualTo(3);
        assertThat(payload.role()).isEqualTo("USER");
        assertThat(jwtService.accessTokenSeconds()).isEqualTo(7200);
    }

    @Test
    void expiredAccessTokenIsRejected() {
        JwtService issuer = new JwtService(properties(Duration.ofHours(2)), fixedClock(NOW));
        String token = issuer.issueAccessToken(1001L, 88L, 0, "USER");

        JwtService later = new JwtService(properties(Duration.ofHours(2)),
                fixedClock(NOW.plus(Duration.ofHours(3))));

        assertThatThrownBy(() -> later.parseAccessToken(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tamperedAccessTokenIsRejected() {
        JwtService jwtService = new JwtService(properties(Duration.ofHours(2)), fixedClock(NOW));
        String token = jwtService.issueAccessToken(1001L, 88L, 0, "USER");

        assertThatThrownBy(() -> jwtService.parseAccessToken(token + "x")).isInstanceOf(JwtException.class);
    }

    private static JwtProperties properties(Duration accessTtl) {
        return new JwtProperties(SECRET, accessTtl, Duration.ofDays(7));
    }

    private static Clock fixedClock(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }
}
