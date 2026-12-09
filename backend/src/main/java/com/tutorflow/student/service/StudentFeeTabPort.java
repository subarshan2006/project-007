package com.tutorflow.student.service;

import java.util.UUID;

/**
 * Optional read port implemented by the Fee module (Sprint 7+) to populate
 * live fee invoices, payments, and balances on the consolidated student profile without violating ADR-001.
 */
public interface StudentFeeTabPort {
    StudentDtos.FeeTabSection buildFeeTabForStudent(UUID tenantId, UUID studentId, String currencyCode);
}
