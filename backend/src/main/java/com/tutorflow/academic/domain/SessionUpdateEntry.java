package com.tutorflow.academic.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Per-student session update entry linked to a parent-facing WhatsApp notification.
 */
@Entity
@Table(name = "session_update_entries")
public class SessionUpdateEntry extends BaseTenantEntity {

    @Column(name = "session_update_id", nullable = false, updatable = false)
    private UUID sessionUpdateId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "extracted_student_name", length = 160)
    private String extractedStudentName;

    @Column(name = "topics", nullable = false, length = 500)
    private String topics;

    @Column(name = "session_covered", nullable = false, columnDefinition = "TEXT")
    private String sessionCovered;

    @Column(name = "homework", columnDefinition = "TEXT")
    private String homework;

    @Column(name = "tamil_topics", length = 500)
    private String tamilTopics;

    @Column(name = "tamil_session_covered", columnDefinition = "TEXT")
    private String tamilSessionCovered;

    @Column(name = "confidence_score", precision = 4, scale = 2)
    private BigDecimal confidenceScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 24)
    private SessionUpdateEntryStatus deliveryStatus = SessionUpdateEntryStatus.PENDING;

    @Column(name = "notification_id")
    private UUID notificationId;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "activities_json", nullable = false, columnDefinition = "jsonb")
    private List<DailyStudyActivity> activities = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 24)
    private DailyStudyVerificationStatus verificationStatus = DailyStudyVerificationStatus.VERIFIED;

    @Enumerated(EnumType.STRING)
    @Column(name = "input_method", nullable = false, length = 24)
    private DailyStudyInputMethod inputMethod = DailyStudyInputMethod.MANUAL;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    public UUID getSessionUpdateId() {
        return sessionUpdateId;
    }

    public void setSessionUpdateId(UUID sessionUpdateId) {
        this.sessionUpdateId = sessionUpdateId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public String getExtractedStudentName() {
        return extractedStudentName;
    }

    public void setExtractedStudentName(String extractedStudentName) {
        this.extractedStudentName = extractedStudentName;
    }

    public String getTopics() {
        return topics;
    }

    public void setTopics(String topics) {
        this.topics = topics;
    }

    public String getSessionCovered() {
        return sessionCovered;
    }

    public void setSessionCovered(String sessionCovered) {
        this.sessionCovered = sessionCovered;
    }

    public String getHomework() {
        return homework;
    }

    public void setHomework(String homework) {
        this.homework = homework;
    }

    public String getTamilTopics() {
        return tamilTopics;
    }

    public void setTamilTopics(String tamilTopics) {
        this.tamilTopics = tamilTopics;
    }

    public String getTamilSessionCovered() {
        return tamilSessionCovered;
    }

    public void setTamilSessionCovered(String tamilSessionCovered) {
        this.tamilSessionCovered = tamilSessionCovered;
    }

    public BigDecimal getConfidenceScore() {
        return confidenceScore;
    }

    public void setConfidenceScore(BigDecimal confidenceScore) {
        this.confidenceScore = confidenceScore;
    }

    public SessionUpdateEntryStatus getDeliveryStatus() {
        return deliveryStatus;
    }

    public void setDeliveryStatus(SessionUpdateEntryStatus deliveryStatus) {
        this.deliveryStatus = deliveryStatus;
    }

    public UUID getNotificationId() {
        return notificationId;
    }

    public void setNotificationId(UUID notificationId) {
        this.notificationId = notificationId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public List<DailyStudyActivity> getActivities() {
        return activities;
    }

    public void setActivities(List<DailyStudyActivity> activities) {
        this.activities = activities != null ? activities : new ArrayList<>();
    }

    public DailyStudyVerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(DailyStudyVerificationStatus verificationStatus) {
        this.verificationStatus = verificationStatus != null ? verificationStatus : DailyStudyVerificationStatus.VERIFIED;
    }

    public DailyStudyInputMethod getInputMethod() {
        return inputMethod;
    }

    public void setInputMethod(DailyStudyInputMethod inputMethod) {
        this.inputMethod = inputMethod != null ? inputMethod : DailyStudyInputMethod.MANUAL;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }
}
