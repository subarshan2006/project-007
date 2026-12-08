package com.tutorflow.batch.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Port implemented by the Timetable module to validate tutor and student schedule overlaps
 * without creating a circular dependency from {@code batch} to {@code timetable}.
 */
public interface ScheduleConflictChecker {
    void assertNoTutorConflictOnBatchAssignment(UUID tenantId, UUID tutorId, UUID batchId);

    void assertNoStudentScheduleConflictOnEnrollment(
            UUID tenantId,
            UUID studentId,
            UUID targetBatchId,
            LocalDate enrolledFrom,
            UUID excludedClosingBatchId
    );
}
