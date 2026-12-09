package com.tutorflow.notification.domain;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Approved or draft WhatsApp message template scoped per tuition centre.
 */
@Entity
@Table(name = "notification_templates")
public class NotificationTemplate extends BaseTenantEntity {

    @Column(name = "code", nullable = false, length = 96)
    private String code;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "provider_template_name", nullable = false, length = 160)
    private String providerTemplateName;

    @Column(name = "language_code", nullable = false, length = 16)
    private String languageCode = "en";

    @Column(name = "event_type", nullable = false, length = 96)
    private String eventType;

    @Column(name = "body_template", nullable = false, length = 1000)
    private String bodyTemplate;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 32)
    private TemplateApprovalStatus approvalStatus = TemplateApprovalStatus.DRAFT;

    @Column(name = "active", nullable = false)
    private boolean active = true;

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
    }

    public String getProviderTemplateName() {
        return providerTemplateName;
    }

    public void setProviderTemplateName(String providerTemplateName) {
        this.providerTemplateName = providerTemplateName;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getBodyTemplate() {
        return bodyTemplate;
    }

    public void setBodyTemplate(String bodyTemplate) {
        this.bodyTemplate = bodyTemplate;
    }

    public TemplateApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(TemplateApprovalStatus approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
