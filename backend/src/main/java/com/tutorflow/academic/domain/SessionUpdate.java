package com.tutorflow.academic.domain;

import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * End-of-session update header covering batch-wise, per-student, or uploaded handwritten sheet updates.
 */
@Entity
@Table(name = "session_updates")
public class SessionUpdate extends BaseTenantEntity {

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "class_session_id")
    private UUID classSessionId;

    @Column(name = "created_by_user_id", nullable = false)
    private UUID createdByUserId;

    @Column(name = "update_date", nullable = false)
    private LocalDate updateDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 24)
    private SessionUpdateMode mode;

    @Column(name = "default_topics", length = 500)
    private String defaultTopics;

    @Column(name = "default_summary", columnDefinition = "TEXT")
    private String defaultSummary;

    @Column(name = "homework", columnDefinition = "TEXT")
    private String homework;

    @Column(name = "tamil_topics", length = 500)
    private String tamilTopics;

    @Column(name = "tamil_summary", columnDefinition = "TEXT")
    private String tamilSummary;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private SessionUpdateStatus status = SessionUpdateStatus.DRAFT;

    @Column(name = "sent_count", nullable = false)
    private int sentCount = 0;

    @Column(name = "failed_count", nullable = false)
    private int failedCount = 0;

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public UUID getClassSessionId() {
        return classSessionId;
    }

    public void setClassSessionId(UUID classSessionId) {
        this.classSessionId = classSessionId;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public void setCreatedByUserId(UUID createdByUserId) {
        this.createdByUserId = createdByUserId;
    }

    public LocalDate getUpdateDate() {
        return updateDate;
    }

    public void setUpdateDate(LocalDate updateDate) {
        this.updateDate = updateDate;
    }

    public SessionUpdateMode getMode() {
        return mode;
    }

    public void setMode(SessionUpdateMode mode) {
        this.mode = mode;
    }

    public String getDefaultTopics() {
        return defaultTopics;
    }

    public void setDefaultTopics(String defaultTopics) {
        this.defaultTopics = defaultTopics;
    }

    public String getDefaultSummary() {
        return defaultSummary;
    }

    public void setDefaultSummary(String defaultSummary) {
        this.defaultSummary = defaultSummary;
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

    public String getTamilSummary() {
        return tamilSummary;
    }

    public void setTamilSummary(String tamilSummary) {
        this.tamilSummary = tamilSummary;
    }

    public SessionUpdateStatus getStatus() {
        return status;
    }

    public void setStatus(SessionUpdateStatus status) {
        this.status = status;
    }

    public int getSentCount() {
        return sentCount;
    }

    public void setSentCount(int sentCount) {
        this.sentCount = sentCount;
    }

    public int getFailedCount() {
        return failedCount;
    }

    public void setFailedCount(int failedCount) {
        this.failedCount = failedCount;
    }
}
