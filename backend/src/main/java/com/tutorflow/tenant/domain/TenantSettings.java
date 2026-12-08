package com.tutorflow.tenant.domain;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Per-centre policy and messaging configuration isolated per tenant.
 */
@Entity
@Table(name = "tenant_settings")
public class TenantSettings {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, unique = true, updatable = false)
    private UUID tenantId;

    @Column(name = "currency_code", nullable = false, length = 10)
    private String currencyCode = "INR";

    @Column(name = "attendance_late_policy", nullable = false, length = 40)
    private String attendanceLatePolicy = "COUNT_AS_PRESENT";

    @Column(name = "attendance_leave_policy", nullable = false, length = 40)
    private String attendanceLeavePolicy = "EXCLUDE_FROM_ABSENCE";

    @Column(name = "billing_mode", nullable = false, length = 40)
    private String billingMode = "PER_BATCH";

    @Column(name = "whatsapp_enabled", nullable = false)
    private boolean whatsappEnabled = false;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "extra_config", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> extraConfig = new HashMap<>();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        this.updatedAt = Instant.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public void setTenantId(UUID tenantId) {
        this.tenantId = tenantId;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public void setCurrencyCode(String currencyCode) {
        this.currencyCode = currencyCode;
    }

    public String getAttendanceLatePolicy() {
        return attendanceLatePolicy;
    }

    public void setAttendanceLatePolicy(String attendanceLatePolicy) {
        this.attendanceLatePolicy = attendanceLatePolicy;
    }

    public String getAttendanceLeavePolicy() {
        return attendanceLeavePolicy;
    }

    public void setAttendanceLeavePolicy(String attendanceLeavePolicy) {
        this.attendanceLeavePolicy = attendanceLeavePolicy;
    }

    public String getBillingMode() {
        return billingMode;
    }

    public void setBillingMode(String billingMode) {
        this.billingMode = billingMode;
    }

    public boolean isWhatsappEnabled() {
        return whatsappEnabled;
    }

    public void setWhatsappEnabled(boolean whatsappEnabled) {
        this.whatsappEnabled = whatsappEnabled;
    }

    public Map<String, Object> getExtraConfig() {
        return extraConfig;
    }

    public void setExtraConfig(Map<String, Object> extraConfig) {
        this.extraConfig = extraConfig;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
