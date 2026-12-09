package com.tutorflow.academic.domain;

import java.time.Instant;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Tutor observation or guardrailed AI academic summary draft requiring human approval before parent delivery.
 */
@Entity
@Table(name = "tutor_remarks")
public class TutorRemark extends BaseTenantEntity {

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "author_user_id")
    private UUID authorUserId;

    @Column(name = "author_name", nullable = false, length = 120)
    private String authorName;

    @Column(name = "remark_text", nullable = false, columnDefinition = "TEXT")
    private String remarkText;

    @Column(name = "ai_generated", nullable = false)
    private boolean aiGenerated = false;

    @Column(name = "ai_insufficient_data", nullable = false)
    private boolean aiInsufficientData = false;

    @Column(name = "ai_data_points_count", nullable = false)
    private int aiDataPointsCount = 0;

    @Column(name = "ai_trend_flag", length = 40)
    private String aiTrendFlag;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 24)
    private RemarkApprovalStatus approvalStatus = RemarkApprovalStatus.DRAFT;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_by_name", length = 120)
    private String approvedByName;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "rejection_reason", length = 300)
    private String rejectionReason;

    @Column(name = "parent_visible", nullable = false)
    private boolean parentVisible = false;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public UUID getAuthorUserId() {
        return authorUserId;
    }

    public void setAuthorUserId(UUID authorUserId) {
        this.authorUserId = authorUserId;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }

    public String getRemarkText() {
        return remarkText;
    }

    public void setRemarkText(String remarkText) {
        this.remarkText = remarkText;
    }

    public boolean isAiGenerated() {
        return aiGenerated;
    }

    public void setAiGenerated(boolean aiGenerated) {
        this.aiGenerated = aiGenerated;
    }

    public boolean isAiInsufficientData() {
        return aiInsufficientData;
    }

    public void setAiInsufficientData(boolean aiInsufficientData) {
        this.aiInsufficientData = aiInsufficientData;
    }

    public int getAiDataPointsCount() {
        return aiDataPointsCount;
    }

    public void setAiDataPointsCount(int aiDataPointsCount) {
        this.aiDataPointsCount = aiDataPointsCount;
    }

    public String getAiTrendFlag() {
        return aiTrendFlag;
    }

    public void setAiTrendFlag(String aiTrendFlag) {
        this.aiTrendFlag = aiTrendFlag;
    }

    public RemarkApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(RemarkApprovalStatus approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public UUID getApprovedByUserId() {
        return approvedByUserId;
    }

    public void setApprovedByUserId(UUID approvedByUserId) {
        this.approvedByUserId = approvedByUserId;
    }

    public String getApprovedByName() {
        return approvedByName;
    }

    public void setApprovedByName(String approvedByName) {
        this.approvedByName = approvedByName;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    public boolean isParentVisible() {
        return parentVisible;
    }

    public void setParentVisible(boolean parentVisible) {
        this.parentVisible = parentVisible;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(Instant deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }
}
