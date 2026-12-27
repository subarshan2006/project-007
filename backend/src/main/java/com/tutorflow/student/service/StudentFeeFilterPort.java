package com.tutorflow.student.service;

import java.util.Set;
import java.util.UUID;

/**
 * Decoupled port allowing StudentService to filter students by current fee status
 * ({@code PAID}, {@code UNPAID}, {@code OVERDUE}) without importing fee-module packages.
 */
public interface StudentFeeFilterPort {
    Set<UUID> findStudentIdsByFeeStatus(UUID tenantId, String feeStatus);
}
