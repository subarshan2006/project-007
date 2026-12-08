package com.tutorflow.student.service;

import java.util.List;
import java.util.UUID;

/**
 * Optional read port implemented by the Batch module (Sprint 3+) to populate
 * enrolled batch items on the consolidated student profile without violating ADR-001.
 */
public interface StudentBatchTabPort {
    List<StudentDtos.MapItem> findBatchSummariesForStudent(UUID tenantId, UUID studentId);
}
