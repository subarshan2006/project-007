package com.tutorflow.identity.service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.identity.domain.AuthTokenType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Publishes durable outbox delivery events for account activation and password reset emails.
 * Also retains an in-memory buffer strictly for non-production automated tests and dev inbox preview;
 * raw tokens are never persisted in {@code outbox_events} or {@code audit_logs}.
 */
@Service
public class AuthTokenDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(AuthTokenDeliveryService.class);

    private final AuditRecorder auditRecorder;
    private final ConcurrentHashMap<String, CapturedToken> latestByEmailAndType = new ConcurrentHashMap<>();

    public AuthTokenDeliveryService(AuditRecorder auditRecorder) {
        this.auditRecorder = auditRecorder;
    }

    public void dispatchToken(
            UUID tenantId,
            UUID userId,
            String email,
            String tenantCode,
            AuthTokenType tokenType,
            String rawToken,
            Instant expiresAt
    ) {
        String eventType = tokenType == AuthTokenType.EMAIL_ACTIVATION
                ? "AUTH_ACTIVATION_EMAIL_REQUESTED"
                : "AUTH_PASSWORD_RESET_EMAIL_REQUESTED";

        auditRecorder.enqueueOutbox(
                tenantId,
                "USER",
                userId.toString(),
                eventType,
                Map.of(
                        "email", email,
                        "tenantCode", tenantCode,
                        "tokenType", tokenType.name(),
                        "expiresAt", expiresAt.toString()
                )
        );

        String key = buildKey(email, tokenType);
        latestByEmailAndType.put(key, new CapturedToken(email, tokenType, rawToken, expiresAt));
        log.debug("Queued {} notification for email={} tenantCode={}", tokenType, email, tenantCode);
    }

    public Optional<CapturedToken> findLatestCaptured(String email, AuthTokenType tokenType) {
        if (email == null || tokenType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(latestByEmailAndType.get(buildKey(email, tokenType)));
    }

    public List<CapturedToken> listCapturedForEmail(String email) {
        if (email == null) {
            return List.of();
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return latestByEmailAndType.values().stream()
                .filter(entry -> entry.email().equalsIgnoreCase(normalized))
                .toList();
    }

    public void clearCaptured() {
        latestByEmailAndType.clear();
    }

    private static String buildKey(String email, AuthTokenType tokenType) {
        return email.trim().toLowerCase(Locale.ROOT) + ":" + tokenType.name();
    }

    public record CapturedToken(
            String email,
            AuthTokenType tokenType,
            String rawToken,
            Instant expiresAt
    ) {
    }
}
