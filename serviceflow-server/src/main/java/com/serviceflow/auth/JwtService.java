package com.serviceflow.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey key;
    private final Clock clock;
    private final String issuer;
    private final long expirationSeconds;

    public JwtService(Clock clock,
                      @Value("${serviceflow.jwt.secret}") String secret,
                      @Value("${serviceflow.jwt.issuer}") String issuer,
                      @Value("${serviceflow.jwt.expiration-seconds}") long expirationSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("SF_JWT_SECRET 必须至少 32 字节，且只能由环境变量注入");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
        this.issuer = issuer;
        this.expirationSeconds = expirationSeconds;
    }

    public long expiresIn() {
        return expirationSeconds;
    }

    public String issue(AuthenticatedUser user) {
        var now = clock.instant();
        return Jwts.builder()
                .subject(user.username())
                .issuer(issuer)
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(expirationSeconds)))
                .claim("userId", user.userId())
                .claim("displayName", user.displayName())
                .claim("roles", user.roles())
                .claim("perms", user.permissions())
                .claim("regions", user.regions())
                .claim("allRegions", user.allRegions())
                .signWith(key)
                .compact();
    }

    public AuthenticatedUser parse(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Number userId = claims.get("userId", Number.class);
        return new AuthenticatedUser(
                userId == null ? null : userId.longValue(),
                claims.getSubject(),
                claims.get("displayName", String.class),
                stringList(claims.get("roles")),
                stringList(claims.get("perms")),
                stringList(claims.get("regions")),
                Boolean.TRUE.equals(claims.get("allRegions", Boolean.class)));
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(String::valueOf).toList();
    }
}
