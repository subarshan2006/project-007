package com.tutorflow.notification.domain;

/**
 * End-to-end delivery lifecycle states for outbound guardian WhatsApp notifications.
 */
public enum NotificationStatus {
    PENDING,
    QUEUED,
    SENT,
    DELIVERED,
    READ,
    FAILED,
    CANCELLED
}
