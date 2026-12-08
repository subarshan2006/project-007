package com.tutorflow.batch.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Optional port implemented by the Timetable module to handle future unmarked scheduled sessions
 * when a tutor is deactivated or reassigned without disturbing historical attended sessions.
 */
public interface TutorSessionCleanupPort {

    int reassignOrClearFutureUnmarkedSessions(
            UUID tenantId,
            UUID oldTutorId,
            UUID replacementTutorId,
            LocalDate effectiveFromDate
    );

    int assignBatchFutureUnmarkedSessions(
            UUID tenantId,
            UUID batchId,
            UUID newTutorId,
            LocalDate effectiveFromDate
    );

    long countFutureScheduledSessionsForTutor(UUID tenantId, UUID tutorId, LocalDate fromDate);
}
