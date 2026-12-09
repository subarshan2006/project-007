package com.tutorflow.notification.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Provider boundary for server-side WhatsApp Business Cloud API template delivery.
 */
public interface WhatsAppGateway {

    SendResult sendTemplate(SendTemplateCommand command);

    record SendTemplateCommand(
            UUID tenantId,
            UUID notificationId,
            String recipientPhone,
            String providerTemplateName,
            String languageCode,
            List<String> bodyParameters
    ) {
    }

    record SendResult(
            boolean accepted,
            boolean retryable,
            Integer httpStatus,
            String providerMessageId,
            String errorCode,
            String errorMessage,
            Instant retryAfterAt
    ) {
        public static SendResult accepted(Integer httpStatus, String providerMessageId) {
            return new SendResult(true, false, httpStatus, providerMessageId, null, null, null);
        }

        public static SendResult transientFailure(
                Integer httpStatus,
                String errorCode,
                String errorMessage,
                Instant retryAfterAt
        ) {
            return new SendResult(false, true, httpStatus, null, errorCode, errorMessage, retryAfterAt);
        }

        public static SendResult permanentFailure(Integer httpStatus, String errorCode, String errorMessage) {
            return new SendResult(false, false, httpStatus, null, errorCode, errorMessage, null);
        }
    }
}
