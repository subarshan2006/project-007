package com.tutorflow.identity.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.tutorflow.common.config.TutorFlowProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

/**
 * Signs and verifies short-lived HMAC-SHA256 JWT access tokens bound to a server-tracked session and tenant.
 */
@Service
public class JwtService {

    private final SecretKey signingKey;
    private final int accessTokenTtlMinutes;
    private final Clock clock;

    public JwtService(TutorFlowProperties properties, Clock clock) {
        String rawSecret = properties.security().jwtSecret();
        this.signingKey = Keys.hmacShaKeyFor(deriveKeyBytes(rawSecret));
        this.accessTokenTtlMinutes = Math.max(properties.security().accessTokenTtlMinutes(), 1);
        this.clock = clock;
    }

    public IssuedAccessToken issueAccessToken(
            UUID userId,
            UUID sessionId,
            UUID tenantId,
            String tenantCode,
            String email
    ) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(accessTokenTtlMinutes, ChronoUnit.MINUTES);

        String token = Jwts.builder()
                .subject(userId.toString())
                .id(sessionId.toString())
                .claim("tid", tenantId.toString())
                .claim("tcode", tenantCode)
                .claim("email", email)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();

        return new IssuedAccessToken(token, expiresAt, accessTokenTtlMinutes * 60L);
    }

    public VerifiedAccessClaims parseAndValidate(String rawToken) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(rawToken)
                .getPayload();

        UUID userId = UUID.fromString(claims.getSubject());
        UUID sessionId = UUID.fromString(claims.getId());
        UUID tenantId = UUID.fromString(claims.get("tid", String.class));
        String tenantCode = claims.get("tcode", String.class);
        return new VerifiedAccessClaims(userId, sessionId, tenantId, tenantCode);
    }

    private static byte[] deriveKeyBytes(String rawSecret) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(rawSecret.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    public record IssuedAccessToken(String token, Instant expiresAt, long expiresInSeconds) {
    }

    public record VerifiedAccessClaims(UUID userId, UUID sessionId, UUID tenantId, String tenantCode) {
    }
}
