package com.tutorflow.student.domain;

import java.time.Instant;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Tenant-owned parent or guardian contact with explicit WhatsApp messaging preference
 * and audited consent tracking.
 */
@Entity
@Table(name = "guardians")
public class Guardian extends BaseTenantEntity {

    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;

    @Column(name = "primary_phone", nullable = false, length = 32)
    private String primaryPhone;

    @Column(name = "normalized_primary_phone", nullable = false, length = 32)
    private String normalizedPrimaryPhone;

    @Column(name = "secondary_phone", length = 32)
    private String secondaryPhone;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "whatsapp_enabled", nullable = false)
    private boolean whatsappEnabled = true;

    @Column(name = "whatsapp_number", length = 32)
    private String whatsappNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "consent_status", nullable = false, length = 32)
    private GuardianConsentStatus consentStatus = GuardianConsentStatus.NOT_ASKED;

    @Column(name = "consent_updated_at")
    private Instant consentUpdatedAt;

    @Column(name = "consent_source", length = 96)
    private String consentSource;

    @Column(name = "preferred_language", nullable = false, length = 16)
    private String preferredLanguage = "en";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private GuardianStatus status = GuardianStatus.ACTIVE;

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPrimaryPhone() {
        return primaryPhone;
    }

    public void setPrimaryPhone(String primaryPhone) {
        this.primaryPhone = primaryPhone;
    }

    public String getNormalizedPrimaryPhone() {
        return normalizedPrimaryPhone;
    }

    public void setNormalizedPrimaryPhone(String normalizedPrimaryPhone) {
        this.normalizedPrimaryPhone = normalizedPrimaryPhone;
    }

    public String getSecondaryPhone() {
        return secondaryPhone;
    }

    public void setSecondaryPhone(String secondaryPhone) {
        this.secondaryPhone = secondaryPhone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public boolean isWhatsappEnabled() {
        return whatsappEnabled;
    }

    public void setWhatsappEnabled(boolean whatsappEnabled) {
        this.whatsappEnabled = whatsappEnabled;
    }

    public String getWhatsappNumber() {
        return whatsappNumber;
    }

    public void setWhatsappNumber(String whatsappNumber) {
        this.whatsappNumber = whatsappNumber;
    }

    public GuardianConsentStatus getConsentStatus() {
        return consentStatus;
    }

    public void setConsentStatus(GuardianConsentStatus consentStatus) {
        this.consentStatus = consentStatus;
    }

    public Instant getConsentUpdatedAt() {
        return consentUpdatedAt;
    }

    public void setConsentUpdatedAt(Instant consentUpdatedAt) {
        this.consentUpdatedAt = consentUpdatedAt;
    }

    public String getConsentSource() {
        return consentSource;
    }

    public void setConsentSource(String consentSource) {
        this.consentSource = consentSource;
    }

    public String getPreferredLanguage() {
        return preferredLanguage;
    }

    public void setPreferredLanguage(String preferredLanguage) {
        this.preferredLanguage = preferredLanguage;
    }

    public GuardianStatus getStatus() {
        return status;
    }

    public void setStatus(GuardianStatus status) {
        this.status = status;
    }
}
