package com.tutorflow.academic.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "parent_meetings")
public class ParentMeeting extends BaseTenantEntity {

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "guardian_id")
    private UUID guardianId;

    @Column(name = "tutor_user_id")
    private UUID tutorUserId;

    @Column(name = "requested_by", nullable = false, length = 16)
    private String requestedBy = "STAFF";

    @Column(name = "scheduled_date", nullable = false)
    private LocalDate scheduledDate;

    @Column(name = "start_time", nullable = false, length = 5)
    private String startTime;

    @Column(name = "end_time", nullable = false, length = 5)
    private String endTime;

    @Column(name = "status", nullable = false, length = 24)
    private String status = "REQUESTED";

    @Column(name = "agenda", columnDefinition = "TEXT")
    private String agenda;

    @Column(name = "private_notes", columnDefinition = "TEXT")
    private String privateNotes;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public UUID getGuardianId() { return guardianId; }
    public void setGuardianId(UUID guardianId) { this.guardianId = guardianId; }
    public UUID getTutorUserId() { return tutorUserId; }
    public void setTutorUserId(UUID tutorUserId) { this.tutorUserId = tutorUserId; }
    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }
    public LocalDate getScheduledDate() { return scheduledDate; }
    public void setScheduledDate(LocalDate scheduledDate) { this.scheduledDate = scheduledDate; }
    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }
    public String getEndTime() { return endTime; }
    public void setEndTime(String endTime) { this.endTime = endTime; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAgenda() { return agenda; }
    public void setAgenda(String agenda) { this.agenda = agenda; }
    public String getPrivateNotes() { return privateNotes; }
    public void setPrivateNotes(String privateNotes) { this.privateNotes = privateNotes; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant reminderSentAt) { this.reminderSentAt = reminderSentAt; }
}
