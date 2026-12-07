package com.tutorflow.common.tenant;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;

/**
 * Thread-local holder for the server-resolved {@link TenantContext}.
 * Always cleared at request completion to prevent context leakage across pooled threads.
 */
public final class TenantContextHolder {

    private static final String MDC_TENANT_KEY = "tenantId";
    private static final ThreadLocal<TenantContext> CONTEXT = new ThreadLocal<>();

    private TenantContextHolder() {
    }

    public static void set(TenantContext context) {
        if (context == null) {
            clear();
            return;
        }
        CONTEXT.set(context);
        if (context.tenantId() != null) {
            MDC.put(MDC_TENANT_KEY, context.tenantId().toString());
        }
    }

    public static Optional<TenantContext> get() {
        return Optional.ofNullable(CONTEXT.get());
    }

    public static UUID requireTenantId() {
        return get()
                .map(TenantContext::tenantId)
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    public static void clear() {
        CONTEXT.remove();
        MDC.remove(MDC_TENANT_KEY);
    }
}
