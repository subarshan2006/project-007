package com.tutorflow.academic.domain;

import java.time.Instant;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "homework_submissions")
public class HomeworkSubmission extends BaseTenantEntity {

    @Column(name = "homework_id", nullable = false, updatable = false)
    private UUID homeworkId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private HomeworkStatus status = HomeworkStatus.ASSIGNED;

    @Column(name = "tutor_remarks", columnDefinition = "TEXT")
    private String tutorRemarks;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "last_notified_at")
    private Instant lastNotifiedAt;

    public UUID getHomeworkId() {
        return homeworkId;
    }

    public void setHomeworkId(UUID homeworkId) {
        this.homeworkId = homeworkId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public HomeworkStatus getStatus() {
        return status;
    }

    public void setStatus(HomeworkStatus status) {
        this.status = status;
    }

    public String getTutorRemarks() {
        return tutorRemarks;
    }

    public void setTutorRemarks(String tutorRemarks) {
        this.tutorRemarks = tutorRemarks;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getLastNotifiedAt() {
        return lastNotifiedAt;
    }

    public void setLastNotifiedAt(Instant lastNotifiedAt) {
        this.lastNotifiedAt = lastNotifiedAt;
    }
}
