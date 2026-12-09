package com.tutorflow.notification.domain;

/**
 * Approval lifecycle state for outbound WhatsApp templates.
 */
public enum TemplateApprovalStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED
}
