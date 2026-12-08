package com.tutorflow.batch.domain;

import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Student enrollment in a batch with effective date bounds supporting multi-batch enrollment
 * and mid-month batch transfers.
 */
@Entity
@Table(name = "batch_students")
public class BatchStudent extends BaseTenantEntity {

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "enrolled_from", nullable = false)
    private LocalDate enrolledFrom;

    @Column(name = "enrolled_to")
    private LocalDate enrolledTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private EnrollmentStatus status = EnrollmentStatus.ACTIVE;

    @Column(name = "transfer_target_batch_id")
    private UUID transferTargetBatchId;

    @Column(name = "notes", length = 500)
    private String notes;

    public boolean isEligibleOn(LocalDate date) {
        if (date == null || enrolledFrom == null) {
            return false;
        }
        if (date.isBefore(enrolledFrom)) {
            return false;
        }
        return enrolledTo == null || !date.isAfter(enrolledTo);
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

    public LocalDate getEnrolledFrom() {
        return enrolledFrom;
    }

    public void setEnrolledFrom(LocalDate enrolledFrom) {
        this.enrolledFrom = enrolledFrom;
    }

    public LocalDate getEnrolledTo() {
        return enrolledTo;
    }

    public void setEnrolledTo(LocalDate enrolledTo) {
        this.enrolledTo = enrolledTo;
    }

    public EnrollmentStatus getStatus() {
        return status;
    }

    public void setStatus(EnrollmentStatus status) {
        this.status = status;
    }

    public UUID getTransferTargetBatchId() {
        return transferTargetBatchId;
    }

    public void setTransferTargetBatchId(UUID transferTargetBatchId) {
        this.transferTargetBatchId = transferTargetBatchId;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
