package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties governing Sprint 1 authentication tokens, dev previews, and rate limits.
 */
@ConfigurationProperties(prefix = "tutorflow.auth")
public record AuthProperties(
        int refreshTokenTtlDays,
        int activationTokenTtlHours,
        int passwordResetTokenTtlMinutes,
        boolean exposeDevTokens,
        RateLimit rateLimit
) {
    public AuthProperties {
        if (refreshTokenTtlDays <= 0) {
            refreshTokenTtlDays = 7;
        }
        if (activationTokenTtlHours <= 0) {
            activationTokenTtlHours = 24;
        }
        if (passwordResetTokenTtlMinutes <= 0) {
            passwordResetTokenTtlMinutes = 30;
        }
        if (rateLimit == null) {
            rateLimit = new RateLimit(true, 5, 5, 5, 10, 900);
        }
    }

    public record RateLimit(
            boolean enabled,
            int loginMaxAttempts,
            int registrationMaxAttempts,
            int resetRequestMaxAttempts,
            int tokenVerifyMaxAttempts,
            int windowSeconds
    ) {
        public RateLimit {
            if (loginMaxAttempts <= 0) {
                loginMaxAttempts = 5;
            }
            if (registrationMaxAttempts <= 0) {
                registrationMaxAttempts = 5;
            }
            if (resetRequestMaxAttempts <= 0) {
                resetRequestMaxAttempts = 5;
            }
            if (tokenVerifyMaxAttempts <= 0) {
                tokenVerifyMaxAttempts = 10;
            }
            if (windowSeconds <= 0) {
                windowSeconds = 900;
            }
        }
    }
}
