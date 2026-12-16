package com.tutorflow.identity.service;

import java.time.Instant;

import com.tutorflow.identity.domain.AuthTokenType;

/**
 * Outbound transactional email sender for account activation and password reset links.
 */
public interface AuthEmailSender {

    void sendAuthEmail(AuthEmailMessage message);

    record AuthEmailMessage(
            String toEmail,
            String tenantCode,
            AuthTokenType tokenType,
            String rawToken,
            Instant expiresAt
    ) {
    }
}
