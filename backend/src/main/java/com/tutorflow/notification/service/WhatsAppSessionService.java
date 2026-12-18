package com.tutorflow.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.config.WhatsAppBridgeProperties;
import com.tutorflow.notification.config.WhatsAppProperties;
import com.tutorflow.notification.domain.WhatsAppConnectionStatus;
import com.tutorflow.notification.domain.WhatsAppSession;
import com.tutorflow.notification.repository.WhatsAppSessionRepository;
import com.tutorflow.student.domain.PhoneValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Manages per-centre WhatsApp QR link state, syncing live bridge status with PostgreSQL
 * and allowing direct test messages over the connected WhatsApp number.
 */
@Service
public class WhatsAppSessionService {

    private final WhatsAppSessionRepository sessionRepository;
    private final WhatsAppBridgeClient bridgeClient;
    private final WhatsAppBridgeProperties bridgeProperties;
    private final WhatsAppProperties whatsAppProperties;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public WhatsAppSessionService(
            WhatsAppSessionRepository sessionRepository,
            WhatsAppBridgeClient bridgeClient,
            WhatsAppBridgeProperties bridgeProperties,
            WhatsAppProperties whatsAppProperties,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.sessionRepository = sessionRepository;
        this.bridgeClient = bridgeClient;
        this.bridgeProperties = bridgeProperties;
        this.whatsAppProperties = whatsAppProperties;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional
    public NotificationDtos.WhatsAppSessionDto getCurrentTenantStatus() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return getStatus(tenantId);
    }

    @Transactional
    public NotificationDtos.WhatsAppSessionDto getStatus(UUID tenantId) {
        WhatsAppSession session = sessionRepository.findByTenantId(tenantId).orElse(null);
        if (!bridgeProperties.enabled()) {
            return toDto(session, false, null);
        }
        try {
            WhatsAppBridgeClient.BridgeSessionPayload live = bridgeClient.getStatus(tenantId);
            WhatsAppSession synced = upsertSessionFromBridge(tenantId, live);
            return toDto(synced, true, null);
        } catch (ApiException ex) {
            String note = ex.getMessage();
            return toDto(session, false, note);
        }
    }

    @Transactional
    public NotificationDtos.WhatsAppSessionDto connectCurrentTenant() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        WhatsAppBridgeClient.BridgeSessionPayload live = bridgeClient.connect(tenantId);
        WhatsAppSession synced = upsertSessionFromBridge(tenantId, live);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "WHATSAPP_QR_CONNECT_REQUESTED",
                "WHATSAPP_SESSION",
                synced.getId().toString(),
                null,
                Map.of("status", synced.getStatus().name())
        );
        return toDto(synced, true, null);
    }

    @Transactional
    public NotificationDtos.WhatsAppSessionDto disconnectCurrentTenant() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        boolean bridgeAvailable = bridgeProperties.enabled();
        WhatsAppBridgeClient.BridgeSessionPayload live = null;

        if (bridgeProperties.enabled()) {
            try {
                live = bridgeClient.disconnect(tenantId);
            } catch (ApiException ex) {
                bridgeAvailable = false;
            }
        }

        WhatsAppSession session = sessionRepository.findByTenantId(tenantId)
                .orElseGet(() -> createEmptySession(tenantId));
        session.setStatus(WhatsAppConnectionStatus.DISCONNECTED);
        session.setPhoneNumber(live != null ? live.phoneNumber() : null);
        session.setDisplayName(live != null ? live.displayName() : null);
        session.setQrCodeDataUrl(null);
        session.setLastError(null);
        session.setDisconnectedAt(clock.instant());
        WhatsAppSession saved = sessionRepository.save(session);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "WHATSAPP_QR_DISCONNECTED",
                "WHATSAPP_SESSION",
                saved.getId().toString(),
                null,
                Map.of("status", saved.getStatus().name())
        );
        return toDto(saved, bridgeAvailable, null);
    }

    @Transactional
    public NotificationDtos.WhatsAppTestSendResponse sendTestMessage(String rawPhone, String rawMessage) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        String normalizedPhone = PhoneValidator.normalizeRequired(rawPhone, "recipientPhone");
        if (!StringUtils.hasText(rawMessage)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Test message text is required.");
        }

        NotificationDtos.WhatsAppSessionDto statusDto = getStatus(tenantId);
        if (statusDto.status() != WhatsAppConnectionStatus.CONNECTED) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "WhatsApp number is not connected. Scan the QR code first before sending a test message."
            );
        }

        WhatsAppGateway.SendResult result = bridgeClient.sendText(tenantId, normalizedPhone, rawMessage.trim());
        Map<String, Object> auditData = new LinkedHashMap<>();
        auditData.put("recipientPhone", normalizedPhone);
        auditData.put("accepted", result.accepted());
        if (result.providerMessageId() != null) {
            auditData.put("providerMessageId", result.providerMessageId());
        }
        if (result.errorCode() != null) {
            auditData.put("errorCode", result.errorCode());
        }
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "WHATSAPP_TEST_MESSAGE_SENT",
                "WHATSAPP_SESSION",
                tenantId.toString(),
                null,
                auditData
        );

        return new NotificationDtos.WhatsAppTestSendResponse(
                result.accepted(),
                normalizedPhone,
                result.providerMessageId(),
                result.errorCode(),
                result.errorMessage()
        );
    }

    @Transactional
    public boolean isTenantQrConnected(UUID tenantId) {
        if (!bridgeProperties.enabled() || tenantId == null) {
            return false;
        }
        WhatsAppSession existing = sessionRepository.findByTenantId(tenantId).orElse(null);
        if (existing != null && existing.getStatus() == WhatsAppConnectionStatus.CONNECTED) {
            return true;
        }
        try {
            WhatsAppBridgeClient.BridgeSessionPayload live = bridgeClient.getStatus(tenantId);
            WhatsAppSession synced = upsertSessionFromBridge(tenantId, live);
            return synced.getStatus() == WhatsAppConnectionStatus.CONNECTED;
        } catch (ApiException ex) {
            return false;
        }
    }

    private WhatsAppSession upsertSessionFromBridge(
            UUID tenantId,
            WhatsAppBridgeClient.BridgeSessionPayload live
    ) {
        WhatsAppSession session = sessionRepository.findByTenantId(tenantId)
                .orElseGet(() -> createEmptySession(tenantId));

        WhatsAppConnectionStatus nextStatus = live.status() != null
                ? live.status()
                : WhatsAppConnectionStatus.DISCONNECTED;
        WhatsAppConnectionStatus previous = session.getStatus();

        session.setStatus(nextStatus);
        session.setPhoneNumber(live.phoneNumber());
        session.setDisplayName(live.displayName());
        session.setQrCodeDataUrl(nextStatus == WhatsAppConnectionStatus.QR_READY ? live.qrCodeDataUrl() : null);
        session.setLastError(truncateError(live.lastError()));

        Instant now = clock.instant();
        if (nextStatus == WhatsAppConnectionStatus.CONNECTED && previous != WhatsAppConnectionStatus.CONNECTED) {
            session.setConnectedAt(now);
        } else if (nextStatus == WhatsAppConnectionStatus.DISCONNECTED
                && previous == WhatsAppConnectionStatus.CONNECTED) {
            session.setDisconnectedAt(now);
        }

        return sessionRepository.save(session);
    }

    private WhatsAppSession createEmptySession(UUID tenantId) {
        WhatsAppSession session = new WhatsAppSession();
        session.setTenantId(tenantId);
        session.setStatus(WhatsAppConnectionStatus.DISCONNECTED);
        return session;
    }

    private NotificationDtos.WhatsAppSessionDto toDto(
            WhatsAppSession session,
            boolean bridgeAvailable,
            String unavailableReason
    ) {
        String mode = whatsAppProperties.mode() != null ? whatsAppProperties.mode() : "SANDBOX";
        if (session == null) {
            return new NotificationDtos.WhatsAppSessionDto(
                    WhatsAppConnectionStatus.DISCONNECTED,
                    null,
                    null,
                    null,
                    unavailableReason,
                    bridgeProperties.enabled(),
                    bridgeAvailable,
                    mode,
                    null,
                    null
            );
        }
        String lastError = StringUtils.hasText(unavailableReason) ? unavailableReason : session.getLastError();
        return new NotificationDtos.WhatsAppSessionDto(
                session.getStatus(),
                session.getPhoneNumber(),
                session.getDisplayName(),
                session.getQrCodeDataUrl(),
                lastError,
                bridgeProperties.enabled(),
                bridgeAvailable,
                mode,
                session.getConnectedAt(),
                session.getUpdatedAt()
        );
    }

    private static String truncateError(String err) {
        if (!StringUtils.hasText(err)) {
            return null;
        }
        String trimmed = err.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
