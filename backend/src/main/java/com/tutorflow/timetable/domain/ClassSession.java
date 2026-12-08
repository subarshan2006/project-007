package com.tutorflow.timetable.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Materialized scheduled class occurrence stored with UTC timestamps and centre-timezone calendar date.
 * Preserves historical schedule snapshot even when future recurring timetables change.
 */
@Entity
@Table(name = "class_sessions")
public class ClassSession extends BaseTenantEntity {

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "schedule_id")
    private UUID scheduleId;

    @Column(name = "tutor_id")
    private UUID tutorId;

    @Column(name = "session_date", nullable = false)
    private LocalDate sessionDate;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "subject", length = 160)
    private String subject;

    @Column(name = "room", length = 120)
    private String room;

    @Enumerated(EnumType.STRING)
    @Column(name = "session_type", nullable = false, length = 32)
    private SessionType sessionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private SessionStatus status = SessionStatus.SCHEDULED;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @Column(name = "rescheduled_from_session_id")
    private UUID rescheduledFromSessionId;

    @Column(name = "has_attendance", nullable = false)
    private boolean hasAttendance = false;

    @Column(name = "attendance_finalized", nullable = false)
    private boolean attendanceFinalized = false;

    @Column(name = "attendance_finalized_at")
    private Instant attendanceFinalizedAt;

    @Column(name = "attendance_finalized_by_user_id")
    private UUID attendanceFinalizedByUserId;

    @Column(name = "attendance_version", nullable = false)
    private long attendanceVersion = 0L;

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public UUID getScheduleId() {
        return scheduleId;
    }

    public void setScheduleId(UUID scheduleId) {
        this.scheduleId = scheduleId;
    }

    public UUID getTutorId() {
        return tutorId;
    }

    public void setTutorId(UUID tutorId) {
        this.tutorId = tutorId;
    }

    public LocalDate getSessionDate() {
        return sessionDate;
    }

    public void setSessionDate(LocalDate sessionDate) {
        this.sessionDate = sessionDate;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(Instant startsAt) {
        this.startsAt = startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(Instant endsAt) {
        this.endsAt = endsAt;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getRoom() {
        return room;
    }

    public void setRoom(String room) {
        this.room = room;
    }

    public SessionType getSessionType() {
        return sessionType;
    }

    public void setSessionType(SessionType sessionType) {
        this.sessionType = sessionType;
    }

    public SessionStatus getStatus() {
        return status;
    }

    public void setStatus(SessionStatus status) {
        this.status = status;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public void setCancellationReason(String cancellationReason) {
        this.cancellationReason = cancellationReason;
    }

    public UUID getRescheduledFromSessionId() {
        return rescheduledFromSessionId;
    }

    public void setRescheduledFromSessionId(UUID rescheduledFromSessionId) {
        this.rescheduledFromSessionId = rescheduledFromSessionId;
    }

    public boolean isHasAttendance() {
        return hasAttendance;
    }

    public void setHasAttendance(boolean hasAttendance) {
        this.hasAttendance = hasAttendance;
    }

    public boolean isAttendanceFinalized() {
        return attendanceFinalized;
    }

    public void setAttendanceFinalized(boolean attendanceFinalized) {
        this.attendanceFinalized = attendanceFinalized;
    }

    public Instant getAttendanceFinalizedAt() {
        return attendanceFinalizedAt;
    }

    public void setAttendanceFinalizedAt(Instant attendanceFinalizedAt) {
        this.attendanceFinalizedAt = attendanceFinalizedAt;
    }

    public UUID getAttendanceFinalizedByUserId() {
        return attendanceFinalizedByUserId;
    }

    public void setAttendanceFinalizedByUserId(UUID attendanceFinalizedByUserId) {
        this.attendanceFinalizedByUserId = attendanceFinalizedByUserId;
    }

    public long getAttendanceVersion() {
        return attendanceVersion;
    }

    public void setAttendanceVersion(long attendanceVersion) {
        this.attendanceVersion = attendanceVersion;
    }
}
