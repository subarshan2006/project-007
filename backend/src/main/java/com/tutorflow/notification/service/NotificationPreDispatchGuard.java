package com.tutorflow.notification.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Module-decoupled pre-dispatch guard checked right before a queued notification is sent
 * to the WhatsApp provider. Returning a non-empty reason (formatted as {@code CODE: reason}
 * or plain reason) cancels the notification before dispatch.
 */
public interface NotificationPreDispatchGuard {

    Optional<String> checkCancellationReason(
            UUID tenantId,
            String eventType,
            String referenceType,
            UUID referenceId
    );
}
