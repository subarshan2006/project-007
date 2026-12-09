package com.tutorflow.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Server-side configuration for WhatsApp Business Cloud API delivery and webhook HMAC verification.
 * Credentials are never returned to frontend clients.
 */
@ConfigurationProperties(prefix = "tutorflow.whatsapp")
public record WhatsAppProperties(
        String mode,
        String apiBaseUrl,
        String phoneNumberId,
        String accessToken,
        String appSecret,
        String verifyToken,
        boolean schedulerEnabled,
        int maxRetries,
        int baseRetryDelaySeconds
) {
    public boolean isCloudApiMode() {
        return "CLOUD_API".equalsIgnoreCase(mode);
    }

    public int resolvedMaxRetries() {
        return maxRetries > 0 ? maxRetries : 3;
    }

    public int resolvedBaseDelaySeconds() {
        return Math.max(baseRetryDelaySeconds, 0);
    }
}
