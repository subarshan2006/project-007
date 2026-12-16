package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for transactional authentication email delivery
 * (account activation and password reset).
 */
@ConfigurationProperties(prefix = "tutorflow.mail")
public record MailProperties(
        boolean enabled,
        String fromAddress,
        String fromName,
        String frontendBaseUrl
) {
    public MailProperties {
        if (fromAddress == null || fromAddress.isBlank()) {
            fromAddress = "noreply@tutorflow.local";
        }
        if (fromName == null || fromName.isBlank()) {
            fromName = "TutorFlow";
        }
        if (frontendBaseUrl == null || frontendBaseUrl.isBlank()) {
            frontendBaseUrl = "http://localhost:5173";
        }
    }
}
