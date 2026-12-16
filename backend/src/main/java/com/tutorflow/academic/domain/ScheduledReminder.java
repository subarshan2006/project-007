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
 * Idempotent scheduled reminder log across upcoming tests, pending attendance, upcoming classes, and unpaid fees.
 */
@Entity
@Table(name = "scheduled_reminders")
public class ScheduledReminder extends BaseTenantEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "reminder_kind", nullable = false, length = 32)
    private ReminderKind reminderKind;

    @Column(name = "reference_id", nullable = false)
    private UUID referenceId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "student_id")
    private UUID studentId;

    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    @Column(name = "message_summary", nullable = false, length = 300)
    private String messageSummary;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ScheduledReminderStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 140)
    private String idempotencyKey;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel = "WHATSAPP";

    @Column(name = "dispatched_count", nullable = false)
    private int dispatchedCount = 0;

    public ReminderKind getReminderKind() {
        return reminderKind;
    }

    public void setReminderKind(ReminderKind reminderKind) {
        this.reminderKind = reminderKind;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public void setReferenceId(UUID referenceId) {
        this.referenceId = referenceId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public void setTargetDate(LocalDate targetDate) {
        this.targetDate = targetDate;
    }

    public String getMessageSummary() {
        return messageSummary;
    }

    public void setMessageSummary(String messageSummary) {
        this.messageSummary = messageSummary;
    }

    public ScheduledReminderStatus getStatus() {
        return status;
    }

    public void setStatus(ScheduledReminderStatus status) {
        this.status = status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public int getDispatchedCount() {
        return dispatchedCount;
    }

    public void setDispatchedCount(int dispatchedCount) {
        this.dispatchedCount = dispatchedCount;
    }
}
