package com.shortlink.auth.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * access token 签发与校验（HS256）。
 * 刷新令牌不是 JWT：它是随机串，仅以 SHA-256 落库（03 §3.2）。
 */
@Component
public class JwtService {

    public static final String USER_AUDIENCE = "user";
    public static final String ADMIN_AUDIENCE = "admin";

    private final SecretKey key;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public String issueAccessToken(long userId, long sessionId, int tokenVersion, String role) {
        Instant now = clock.instant();
        String audience = "ADMIN".equalsIgnoreCase(role) ? ADMIN_AUDIENCE : USER_AUDIENCE;
        return Jwts.builder()
                .subject(Long.toString(userId))
                .audience().add(audience).and()
                .claim("sid", sessionId)
                .claim("tv", tokenVersion)
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.accessTokenTtl())))
                .signWith(key)
                .compact();
    }

    public JwtPayload parseAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Number sid = claims.get("sid", Number.class);
        Number tv = claims.get("tv", Number.class);
        String role = claims.get("role", String.class);
        String audience = claims.getAudience() == null || claims.getAudience().isEmpty()
                ? USER_AUDIENCE : claims.getAudience().iterator().next();
        return new JwtPayload(Long.parseLong(claims.getSubject()),
                sid == null ? 0L : sid.longValue(),
                tv == null ? 0 : tv.intValue(),
                role == null ? "USER" : role,
                audience);
    }

    public long accessTokenSeconds() {
        return properties.accessTokenTtl().toSeconds();
    }

    public record JwtPayload(long userId, long sessionId, int tokenVersion, String role, String audience) {
    }
}
