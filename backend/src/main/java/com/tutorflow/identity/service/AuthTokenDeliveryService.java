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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publishes durable outbox delivery events for account activation and password reset emails,
 * dispatches them via {@link AuthEmailSender} after transaction commit without persisting raw tokens
 * in {@code outbox_events} or {@code audit_logs}, and maintains a dev/test in-memory preview buffer.
 */
@Service
public class AuthTokenDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(AuthTokenDeliveryService.class);

    private final AuditRecorder auditRecorder;
    private final AuthEmailSender authEmailSender;
    private final AuthOutboxStatusUpdater outboxStatusUpdater;
    private final ConcurrentHashMap<String, CapturedToken> latestByEmailAndType = new ConcurrentHashMap<>();

    public AuthTokenDeliveryService(AuditRecorder auditRecorder) {
        this(auditRecorder, (AuthEmailSender) null, (AuthOutboxStatusUpdater) null);
    }

    @Autowired
    public AuthTokenDeliveryService(
            AuditRecorder auditRecorder,
            ObjectProvider<AuthEmailSender> authEmailSenderProvider,
            ObjectProvider<AuthOutboxStatusUpdater> outboxStatusUpdaterProvider
    ) {
        this(
                auditRecorder,
                authEmailSenderProvider != null ? authEmailSenderProvider.getIfAvailable() : null,
                outboxStatusUpdaterProvider != null ? outboxStatusUpdaterProvider.getIfAvailable() : null
        );
    }

    AuthTokenDeliveryService(
            AuditRecorder auditRecorder,
            AuthEmailSender authEmailSender,
            AuthOutboxStatusUpdater outboxStatusUpdater
    ) {
        this.auditRecorder = auditRecorder;
        this.authEmailSender = authEmailSender;
        this.outboxStatusUpdater = outboxStatusUpdater;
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

        UUID outboxId = auditRecorder.enqueueOutboxEvent(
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

        AuthEmailSender.AuthEmailMessage emailMessage = new AuthEmailSender.AuthEmailMessage(
                email, tenantCode, tokenType, rawToken, expiresAt
        );
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliverPostCommit(outboxId, emailMessage);
                }
            });
        } else {
            deliverPostCommit(outboxId, emailMessage);
        }
    }

    private void deliverPostCommit(UUID outboxId, AuthEmailSender.AuthEmailMessage message) {
        try {
            if (authEmailSender != null) {
                authEmailSender.sendAuthEmail(message);
            }
            if (outboxStatusUpdater != null) {
                outboxStatusUpdater.markDispatched(outboxId);
            }
        } catch (Exception ex) {
            log.error("Auth email dispatch failed for outboxId={} email={} type={}: {}",
                    outboxId, message.toEmail(), message.tokenType(), ex.getMessage());
            if (outboxStatusUpdater != null) {
                outboxStatusUpdater.markFailed(outboxId);
            }
        }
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
