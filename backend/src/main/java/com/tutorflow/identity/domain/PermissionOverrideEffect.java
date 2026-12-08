package com.tutorflow.identity.domain;

/**
 * Per-user explicit authorization delta applied on top of role permissions.
 */
public enum PermissionOverrideEffect {
    GRANT,
    REVOKE
}
