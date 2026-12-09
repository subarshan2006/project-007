package com.tutorflow.academic.domain;

import java.math.BigDecimal;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Immutable audit trail row created whenever a student's test result is edited after publication.
 */
@Entity
@Table(name = "test_result_revisions")
public class TestResultRevision extends BaseTenantEntity {

    @Column(name = "test_result_id", nullable = false)
    private UUID testResultId;

    @Column(name = "test_id", nullable = false)
    private UUID testId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "previous_marks", precision = 8, scale = 2)
    private BigDecimal previousMarks;

    @Column(name = "new_marks", precision = 8, scale = 2)
    private BigDecimal newMarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_attendance_status", nullable = false, length = 16)
    private TestAttendanceStatus previousAttendanceStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_attendance_status", nullable = false, length = 16)
    private TestAttendanceStatus newAttendanceStatus;

    @Column(name = "revision_reason", nullable = false, length = 300)
    private String revisionReason;

    @Column(name = "edited_by_user_id")
    private UUID editedByUserId;

    public UUID getTestResultId() {
        return testResultId;
    }

    public void setTestResultId(UUID testResultId) {
        this.testResultId = testResultId;
    }

    public UUID getTestId() {
        return testId;
    }

    public void setTestId(UUID testId) {
        this.testId = testId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public BigDecimal getPreviousMarks() {
        return previousMarks;
    }

    public void setPreviousMarks(BigDecimal previousMarks) {
        this.previousMarks = previousMarks;
    }

    public BigDecimal getNewMarks() {
        return newMarks;
    }

    public void setNewMarks(BigDecimal newMarks) {
        this.newMarks = newMarks;
    }

    public TestAttendanceStatus getPreviousAttendanceStatus() {
        return previousAttendanceStatus;
    }

    public void setPreviousAttendanceStatus(TestAttendanceStatus previousAttendanceStatus) {
        this.previousAttendanceStatus = previousAttendanceStatus;
    }

    public TestAttendanceStatus getNewAttendanceStatus() {
        return newAttendanceStatus;
    }

    public void setNewAttendanceStatus(TestAttendanceStatus newAttendanceStatus) {
        this.newAttendanceStatus = newAttendanceStatus;
    }

    public String getRevisionReason() {
        return revisionReason;
    }

    public void setRevisionReason(String revisionReason) {
        this.revisionReason = revisionReason;
    }

    public UUID getEditedByUserId() {
        return editedByUserId;
    }

    public void setEditedByUserId(UUID editedByUserId) {
        this.editedByUserId = editedByUserId;
    }
}
