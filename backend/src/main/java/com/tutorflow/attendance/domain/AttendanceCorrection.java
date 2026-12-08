package com.tutorflow.attendance.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Append-only audit entry capturing any modification after initial attendance marking/finalization.
 */
@Entity
@Table(name = "attendance_corrections")
public class AttendanceCorrection {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "attendance_record_id", nullable = false, updatable = false)
    private UUID attendanceRecordId;

    @Column(name = "class_session_id", nullable = false, updatable = false)
    private UUID classSessionId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "old_status", nullable = false, length = 24, updatable = false)
    private AttendanceStatus oldStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, length = 24, updatable = false)
    private AttendanceStatus newStatus;

    @Column(name = "old_remarks", length = 300, updatable = false)
    private String oldRemarks;

    @Column(name = "new_remarks", length = 300, updatable = false)
    private String newRemarks;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "reason", nullable = false, length = 500, updatable = false)
    private String reason;

    @Column(name = "alert_superseded", nullable = false, updatable = false)
    private boolean alertSuperseded = false;

    @Column(name = "corrected_at", nullable = false, updatable = false)
    private Instant correctedAt;

    @PrePersist
    protected void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.correctedAt == null) {
            this.correctedAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public void setTenantId(UUID tenantId) {
        this.tenantId = tenantId;
    }

    public UUID getAttendanceRecordId() {
        return attendanceRecordId;
    }

    public void setAttendanceRecordId(UUID attendanceRecordId) {
        this.attendanceRecordId = attendanceRecordId;
    }

    public UUID getClassSessionId() {
        return classSessionId;
    }

    public void setClassSessionId(UUID classSessionId) {
        this.classSessionId = classSessionId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public AttendanceStatus getOldStatus() {
        return oldStatus;
    }

    public void setOldStatus(AttendanceStatus oldStatus) {
        this.oldStatus = oldStatus;
    }

    public AttendanceStatus getNewStatus() {
        return newStatus;
    }

    public void setNewStatus(AttendanceStatus newStatus) {
        this.newStatus = newStatus;
    }

    public String getOldRemarks() {
        return oldRemarks;
    }

    public void setOldRemarks(String oldRemarks) {
        this.oldRemarks = oldRemarks;
    }

    public String getNewRemarks() {
        return newRemarks;
    }

    public void setNewRemarks(String newRemarks) {
        this.newRemarks = newRemarks;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public void setActorUserId(UUID actorUserId) {
        this.actorUserId = actorUserId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public boolean isAlertSuperseded() {
        return alertSuperseded;
    }

    public void setAlertSuperseded(boolean alertSuperseded) {
        this.alertSuperseded = alertSuperseded;
    }

    public Instant getCorrectedAt() {
        return correctedAt;
    }

    public void setCorrectedAt(Instant correctedAt) {
        this.correctedAt = correctedAt;
    }
}
