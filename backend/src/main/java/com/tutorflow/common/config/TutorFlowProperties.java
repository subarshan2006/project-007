package com.tutorflow.common.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Strongly typed configuration properties under the {@code tutorflow} namespace.
 */
@ConfigurationProperties(prefix = "tutorflow")
public record TutorFlowProperties(
        Security security,
        Cors cors,
        Startup startup
) {
    public record Security(String jwtSecret, int accessTokenTtlMinutes) {
    }

    public record Cors(List<String> allowedOrigins) {
    }

    public record Startup(boolean failOnMissingEnv) {
    }
}
