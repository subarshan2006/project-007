package com.tutorflow.notification.domain;

/**
 * Lifecycle states of a centre's WhatsApp Web QR multi-device link.
 */
public enum WhatsAppConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    QR_READY,
    CONNECTED,
    ERROR
}
