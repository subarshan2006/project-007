package com.tutorflow.student.service;

import java.util.Set;
import java.util.UUID;

/**
 * Decoupled port allowing StudentService to filter students by batch or assigned tutor
 * without importing batch-module packages directly.
 */
public interface StudentBatchFilterPort {
    Set<UUID> findStudentIdsInBatch(UUID tenantId, UUID batchId);

    Set<UUID> findStudentIdsForTutor(UUID tenantId, UUID tutorId);
}
