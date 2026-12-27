package com.tutorflow.attendance.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Session-scoped student attendance record enforcing database-level uniqueness
 * on (class_session_id, student_id) and optimistic concurrency control.
 */
@Entity
@Table(name = "attendance_records")
public class AttendanceRecord extends BaseTenantEntity {

    @Column(name = "class_session_id", nullable = false, updatable = false)
    private UUID classSessionId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "session_date", nullable = false, updatable = false)
    private LocalDate sessionDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private AttendanceStatus status;

    @Column(name = "remarks", length = 300)
    private String remarks;

    @Column(name = "arrival_time", length = 8)
    private String arrivalTime;

    @Column(name = "departure_time", length = 8)
    private String departureTime;

    @Column(name = "early_departure", nullable = false)
    private boolean earlyDeparture = false;

    @Column(name = "late_arrival", nullable = false)
    private boolean lateArrival = false;

    @Column(name = "marked_by_user_id")
    private UUID markedByUserId;

    @Column(name = "marked_at", nullable = false)
    private Instant markedAt;

    @Column(name = "finalized", nullable = false)
    private boolean finalized = false;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public UUID getClassSessionId() {
        return classSessionId;
    }

    public void setClassSessionId(UUID classSessionId) {
        this.classSessionId = classSessionId;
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

    public LocalDate getSessionDate() {
        return sessionDate;
    }

    public void setSessionDate(LocalDate sessionDate) {
        this.sessionDate = sessionDate;
    }

    public AttendanceStatus getStatus() {
        return status;
    }

    public void setStatus(AttendanceStatus status) {
        this.status = status;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public String getArrivalTime() {
        return arrivalTime;
    }

    public void setArrivalTime(String arrivalTime) {
        this.arrivalTime = arrivalTime;
    }

    public String getDepartureTime() {
        return departureTime;
    }

    public void setDepartureTime(String departureTime) {
        this.departureTime = departureTime;
    }

    public boolean isEarlyDeparture() {
        return earlyDeparture;
    }

    public void setEarlyDeparture(boolean earlyDeparture) {
        this.earlyDeparture = earlyDeparture;
    }

    public boolean isLateArrival() {
        return lateArrival;
    }

    public void setLateArrival(boolean lateArrival) {
        this.lateArrival = lateArrival;
    }

    public UUID getMarkedByUserId() {
        return markedByUserId;
    }

    public void setMarkedByUserId(UUID markedByUserId) {
        this.markedByUserId = markedByUserId;
    }

    public Instant getMarkedAt() {
        return markedAt;
    }

    public void setMarkedAt(Instant markedAt) {
        this.markedAt = markedAt;
    }

    public boolean isFinalized() {
        return finalized;
    }

    public void setFinalized(boolean finalized) {
        this.finalized = finalized;
    }

    public Instant getFinalizedAt() {
        return finalizedAt;
    }

    public void setFinalizedAt(Instant finalizedAt) {
        this.finalizedAt = finalizedAt;
    }

    public long getVersion() {
        return version;
    }
}
