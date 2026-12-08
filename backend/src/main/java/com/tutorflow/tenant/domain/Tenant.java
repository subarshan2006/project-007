package com.tutorflow.tenant.domain;

import java.util.Locale;

import com.tutorflow.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Represents one independent tuition centre workspace.
 */
@Entity
@Table(name = "tenants")
public class Tenant extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "owner_name", nullable = false, length = 160)
    private String ownerName = "";

    @Column(name = "contact_email", length = 255)
    private String contactEmail;

    @Column(name = "phone", length = 32)
    private String phone;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "normalized_name", length = 160)
    private String normalizedName;

    @Column(name = "normalized_phone", length = 32)
    private String normalizedPhone;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private TenantStatus status = TenantStatus.ACTIVE;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone = "UTC";

    public static String normalizeName(String rawName) {
        if (rawName == null) {
            return null;
        }
        String collapsed = rawName.trim().replaceAll("\\s+", " ");
        return collapsed.isEmpty() ? null : collapsed.toLowerCase(Locale.ROOT);
    }

    public static String normalizePhone(String rawPhone) {
        if (rawPhone == null) {
            return null;
        }
        String stripped = rawPhone.trim().replaceAll("[\\s\\-()]", "");
        return stripped.isEmpty() ? null : stripped;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        this.normalizedName = normalizeName(name);
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
        this.normalizedPhone = normalizePhone(phone);
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getNormalizedName() {
        return normalizedName;
    }

    public String getNormalizedPhone() {
        return normalizedPhone;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public void setStatus(TenantStatus status) {
        this.status = status;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }
}
