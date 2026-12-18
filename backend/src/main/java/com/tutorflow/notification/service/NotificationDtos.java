package com.tutorflow.notification.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.tutorflow.notification.domain.AttemptOutcome;
import com.tutorflow.notification.domain.Notification;
import com.tutorflow.notification.domain.NotificationAttempt;
import com.tutorflow.notification.domain.NotificationStatus;
import com.tutorflow.notification.domain.NotificationTemplate;
import com.tutorflow.notification.domain.TemplateApprovalStatus;
import com.tutorflow.notification.domain.WhatsAppConnectionStatus;

/**
 * Canonical Sprint 6 DTOs for notification templates, delivery status tracking, retry attempts, and webhook ingestion.
 */
public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record TemplateDto(
            UUID id,
            String code,
            String name,
            String providerTemplateName,
            String languageCode,
            String eventType,
            String bodyTemplate,
            TemplateApprovalStatus approvalStatus,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static TemplateDto from(NotificationTemplate t) {
            return new TemplateDto(
                    t.getId(),
                    t.getCode(),
                    t.getName(),
                    t.getProviderTemplateName(),
                    t.getLanguageCode(),
                    t.getEventType(),
                    t.getBodyTemplate(),
                    t.getApprovalStatus(),
                    t.isActive(),
                    t.getCreatedAt(),
                    t.getUpdatedAt()
            );
        }
    }

    public record AttemptDto(
            UUID id,
            int attemptNumber,
            String providerName,
            AttemptOutcome outcome,
            Integer httpStatus,
            String providerMessageId,
            String errorCode,
            String errorMessage,
            Instant attemptedAt
    ) {
        public static AttemptDto from(NotificationAttempt a) {
            return new AttemptDto(
                    a.getId(),
                    a.getAttemptNumber(),
                    a.getProviderName(),
                    a.getOutcome(),
                    a.getHttpStatus(),
                    a.getProviderMessageId(),
                    a.getErrorCode(),
                    a.getErrorMessage(),
                    a.getAttemptedAt()
            );
        }
    }

    public record NotificationDto(
            UUID id,
            UUID templateId,
            UUID studentId,
            String studentName,
            UUID guardianId,
            String guardianName,
            UUID attendanceRecordId,
            UUID classSessionId,
            String referenceType,
            UUID referenceId,
            String channel,
            String eventType,
            String recipientPhone,
            String templateName,
            String languageCode,
            List<String> templateParams,
            String renderedMessage,
            NotificationStatus status,
            String failureCode,
            String failureReason,
            int retryCount,
            int maxRetries,
            Instant nextAttemptAt,
            String providerMessageId,
            Instant sentAt,
            Instant deliveredAt,
            Instant readAt,
            Instant cancelledAt,
            Instant createdAt,
            List<AttemptDto> attempts
    ) {
        public static NotificationDto from(
                Notification n,
                String studentName,
                String guardianName,
                List<AttemptDto> attempts
        ) {
            return new NotificationDto(
                    n.getId(),
                    n.getTemplateId(),
                    n.getStudentId(),
                    studentName,
                    n.getGuardianId(),
                    guardianName,
                    n.getAttendanceRecordId(),
                    n.getClassSessionId(),
                    n.getReferenceType(),
                    n.getReferenceId(),
                    n.getChannel(),
                    n.getEventType(),
                    n.getRecipientPhone(),
                    n.getTemplateName(),
                    n.getLanguageCode(),
                    List.copyOf(n.getTemplateParams()),
                    n.getRenderedMessage(),
                    n.getStatus(),
                    n.getFailureCode(),
                    n.getFailureReason(),
                    n.getRetryCount(),
                    n.getMaxRetries(),
                    n.getNextAttemptAt(),
                    n.getProviderMessageId(),
                    n.getSentAt(),
                    n.getDeliveredAt(),
                    n.getReadAt(),
                    n.getCancelledAt(),
                    n.getCreatedAt(),
                    attempts != null ? attempts : List.of()
            );
        }
    }

    public record DeliveryStatusCounts(
            long pending,
            long queued,
            long sent,
            long delivered,
            long read,
            long failed,
            long cancelled
    ) {
    }

    public record DeliveryDashboardResponse(
            boolean whatsappEnabled,
            DeliveryStatusCounts counts,
            List<NotificationDto> items,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext,
            boolean hasPrevious
    ) {
    }

    public record DispatchRunSummary(
            int outboxEventsProcessed,
            int notificationsCreated,
            int deliveriesAttempted,
            int sentCount,
            int failedCount,
            int scheduledRetryCount,
            int cancelledCount
    ) {
    }

    public record WebhookProcessingSummary(
            int totalStatusUpdates,
            int appliedUpdates,
            int duplicateSkipped
    ) {
    }

    public record WhatsAppSessionDto(
            WhatsAppConnectionStatus status,
            String phoneNumber,
            String displayName,
            String qrCodeDataUrl,
            String lastError,
            boolean bridgeEnabled,
            boolean bridgeAvailable,
            String deliveryMode,
            Instant connectedAt,
            Instant updatedAt
    ) {
    }

    public record WhatsAppTestSendResponse(
            boolean sent,
            String recipientPhone,
            String providerMessageId,
            String errorCode,
            String errorMessage
    ) {
    }

    public record QueueStudentMessagesSummary(
            int requestedCount,
            int queuedCount,
            int failedCount,
            int cancelledCount
    ) {
    }
}
