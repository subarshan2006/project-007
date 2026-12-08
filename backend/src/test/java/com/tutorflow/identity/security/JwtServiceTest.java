package com.tutorflow.identity.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.tutorflow.common.config.TutorFlowProperties;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    @Test
    void signsValidatesAndRejectsExpiredOrTamperedTokens() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-08T10:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        TutorFlowProperties props = new TutorFlowProperties(
                new TutorFlowProperties.Security("0123456789abcdef0123456789abcdef", 30),
                new TutorFlowProperties.Cors(List.of("http://localhost:5173")),
                new TutorFlowProperties.Startup(false)
        );
        JwtService jwtService = new JwtService(props, clock);

        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        JwtService.IssuedAccessToken issued = jwtService.issueAccessToken(
                userId, sessionId, tenantId, "apex-academy", "owner@apex.in"
        );

        JwtService.VerifiedAccessClaims claims = jwtService.parseAndValidate(issued.token());
        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.sessionId()).isEqualTo(sessionId);
        assertThat(claims.tenantId()).isEqualTo(tenantId);
        assertThat(claims.tenantCode()).isEqualTo("apex-academy");

        // Tampered token rejected
        String tampered = issued.token().substring(0, issued.token().length() - 4) + "abcd";
        assertThatThrownBy(() -> jwtService.parseAndValidate(tampered))
                .isInstanceOf(JwtException.class);

        // Advance past 30-minute TTL -> expired rejected
        now.set(now.get().plusSeconds(1805));
        assertThatThrownBy(() -> jwtService.parseAndValidate(issued.token()))
                .isInstanceOf(ExpiredJwtException.class);
    }
}
