package com.tutorflow.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the local/sidecar WhatsApp Web QR bridge service.
 */
@ConfigurationProperties(prefix = "tutorflow.whatsapp.bridge")
public record WhatsAppBridgeProperties(
        boolean enabled,
        String baseUrl,
        String secret,
        int timeoutSeconds
) {
    public String resolvedBaseUrl() {
        return baseUrl != null && !baseUrl.isBlank() ? baseUrl.trim() : "http://localhost:3001";
    }

    public int resolvedTimeoutSeconds() {
        return timeoutSeconds > 0 ? timeoutSeconds : 15;
    }
}
