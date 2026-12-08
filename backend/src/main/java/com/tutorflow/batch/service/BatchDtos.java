package com.tutorflow.batch.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.BatchStudent;
import com.tutorflow.batch.domain.EnrollmentStatus;
import com.tutorflow.batch.domain.TutorProfile;
import com.tutorflow.batch.domain.TutorStatus;

/**
 * Canonical Sprint 3 DTOs for Tutor profiles, Batches, Enrollments, and Session Eligibility.
 */
public final class BatchDtos {

    private BatchDtos() {
    }

    public record TutorDto(
            UUID id,
            UUID userId,
            String fullName,
            String email,
            String phone,
            List<String> subjects,
            TutorStatus status,
            Instant createdAt
    ) {
        public static TutorDto from(TutorProfile tutor) {
            return new TutorDto(
                    tutor.getId(),
                    tutor.getUserId(),
                    tutor.getFullName(),
                    tutor.getEmail(),
                    tutor.getPhone(),
                    List.copyOf(tutor.getSubjects()),
                    tutor.getStatus(),
                    tutor.getCreatedAt()
            );
        }
    }

    public record AssignedTutorBrief(UUID id, String fullName, String email, TutorStatus status) {
        public static AssignedTutorBrief from(TutorProfile tutor) {
            return new AssignedTutorBrief(
                    tutor.getId(),
                    tutor.getFullName(),
                    tutor.getEmail(),
                    tutor.getStatus()
            );
        }
    }

    public record BatchDto(
            UUID id,
            String name,
            String code,
            List<String> subjects,
            String grade,
            Integer capacity,
            AssignedTutorBrief assignedTutor,
            String defaultRoom,
            BatchStatus status,
            String notes,
            int activeEnrollmentCount,
            Instant deactivatedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static BatchDto from(
                Batch batch,
                AssignedTutorBrief tutorBrief,
                int activeEnrollmentCount
        ) {
            return new BatchDto(
                    batch.getId(),
                    batch.getName(),
                    batch.getCode(),
                    List.copyOf(batch.getSubjects()),
                    batch.getGrade(),
                    batch.getCapacity(),
                    tutorBrief,
                    batch.getDefaultRoom(),
                    batch.getStatus(),
                    batch.getNotes(),
                    activeEnrollmentCount,
                    batch.getDeactivatedAt(),
                    batch.getCreatedAt(),
                    batch.getUpdatedAt()
            );
        }
    }

    public record EnrollmentDto(
            UUID id,
            UUID batchId,
            UUID studentId,
            String studentName,
            String admissionNumber,
            String studentGrade,
            LocalDate enrolledFrom,
            LocalDate enrolledTo,
            EnrollmentStatus status,
            UUID transferTargetBatchId,
            String notes,
            Instant createdAt
    ) {
        public static EnrollmentDto from(
                BatchStudent bs,
                String studentName,
                String admissionNumber,
                String studentGrade
        ) {
            return new EnrollmentDto(
                    bs.getId(),
                    bs.getBatchId(),
                    bs.getStudentId(),
                    studentName,
                    admissionNumber,
                    studentGrade,
                    bs.getEnrolledFrom(),
                    bs.getEnrolledTo(),
                    bs.getStatus(),
                    bs.getTransferTargetBatchId(),
                    bs.getNotes(),
                    bs.getCreatedAt()
            );
        }
    }

    public record EligibleStudentDto(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            LocalDate enrolledFrom,
            LocalDate enrolledTo,
            EnrollmentStatus enrollmentStatus
    ) {
    }

    public record AssignedBatchBrief(
            UUID batchId,
            String name,
            String grade,
            BatchStatus status,
            int activeEnrollmentCount
    ) {
    }
}
