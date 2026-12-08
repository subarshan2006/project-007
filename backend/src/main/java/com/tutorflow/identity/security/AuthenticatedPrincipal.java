package com.tutorflow.identity.security;

import java.util.Set;
import java.util.UUID;

/**
 * Server-verified authenticated principal bound to one active tenant workspace and session.
 */
public record AuthenticatedPrincipal(
        UUID userId,
        UUID tenantId,
        UUID sessionId,
        String tenantCode,
        String email,
        String fullName,
        boolean owner,
        Set<String> roles,
        Set<String> permissions
) {
}
