package com.tutorflow.student.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Outbound port from the Student module to initialize current-month billing when a student
 * is registered with a direct monthly fee amount.
 */
public interface StudentFeeRegistrationPort {

    void ensureInitialMonthlyInvoiceForStudent(
            UUID tenantId,
            UUID actorUserId,
            UUID studentId,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            LocalDate joiningDate
    );
}
