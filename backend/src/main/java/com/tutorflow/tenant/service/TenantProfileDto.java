package com.tutorflow.tenant.service;

import java.time.Instant;
import java.util.UUID;

import com.tutorflow.tenant.domain.Tenant;
import com.tutorflow.tenant.domain.TenantSettings;
import com.tutorflow.tenant.domain.TenantStatus;

/**
 * Public read projection of a tuition centre workspace and its baseline settings.
 */
public record TenantProfileDto(
        UUID id,
        String code,
        String name,
        String ownerName,
        String contactEmail,
        String phone,
        String address,
        TenantStatus status,
        String timezone,
        String currencyCode,
        String attendanceLatePolicy,
        String attendanceLeavePolicy,
        String billingMode,
        boolean whatsappEnabled,
        Instant createdAt,
        Instant updatedAt
) {
    public static TenantProfileDto from(Tenant tenant, TenantSettings settings) {
        return new TenantProfileDto(
                tenant.getId(),
                tenant.getCode(),
                tenant.getName(),
                tenant.getOwnerName(),
                tenant.getContactEmail(),
                tenant.getPhone(),
                tenant.getAddress(),
                tenant.getStatus(),
                tenant.getTimezone(),
                settings != null ? settings.getCurrencyCode() : "INR",
                settings != null ? settings.getAttendanceLatePolicy() : "COUNT_AS_PRESENT",
                settings != null ? settings.getAttendanceLeavePolicy() : "EXCLUDE_FROM_ABSENCE",
                settings != null ? settings.getBillingMode() : "PER_BATCH",
                settings != null && settings.isWhatsappEnabled(),
                tenant.getCreatedAt(),
                tenant.getUpdatedAt()
        );
    }
}
