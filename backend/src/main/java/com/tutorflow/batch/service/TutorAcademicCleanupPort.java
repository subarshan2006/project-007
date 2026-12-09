package com.tutorflow.batch.service;

import java.util.UUID;

/**
 * Port implemented by the Sprint 9 Academic module so tutor deactivation cleanly
 * reassigns open non-cancelled tests when a tutor leaves the centre.
 */
public interface TutorAcademicCleanupPort {

    int reassignTestsForDepartedTutor(UUID tenantId, UUID previousTutorId, UUID replacementTutorId);
}
