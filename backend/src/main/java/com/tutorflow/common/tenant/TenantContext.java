package com.tutorflow.common.tenant;

import java.util.Set;
import java.util.UUID;

/**
 * Immutable authenticated tenant, actor, and authorization context bound for the duration of a request.
 */
public record TenantContext(
        UUID tenantId,
        UUID userId,
        String activeMode,
        Set<String> roles,
        Set<String> permissions) {

    public TenantContext {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    /**
     * Backward-compatible constructor for tests or callers without resolved authorities.
     */
    public TenantContext(UUID tenantId, UUID userId, String activeMode) {
        this(tenantId, userId, activeMode, Set.of(), Set.of());
    }

    public boolean hasRole(String roleCode) {
        return roleCode != null && roles.contains(roleCode);
    }

    public boolean hasPermission(String permissionCode) {
        return permissionCode != null && permissions.contains(permissionCode);
    }

    public boolean hasAnyPermission(String... permissionCodes) {
        if (permissionCodes == null) {
            return false;
        }
        for (String code : permissionCodes) {
            if (hasPermission(code)) {
                return true;
            }
        }
        return false;
    }
}
