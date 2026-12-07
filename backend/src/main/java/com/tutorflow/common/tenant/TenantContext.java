package com.tutorflow.common.tenant;

import java.util.UUID;

/**
 * Immutable authenticated tenant & actor context bound for the duration of a request.
 */
public record TenantContext(UUID tenantId, UUID userId, String activeMode) {
}
