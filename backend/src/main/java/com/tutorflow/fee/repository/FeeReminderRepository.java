package com.tutorflow.fee.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeReminder;
import com.tutorflow.fee.domain.ReminderStage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeReminderRepository extends JpaRepository<FeeReminder, UUID> {
    List<FeeReminder> findByTenantIdOrderByScheduledDateDescCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndInvoiceIdAndReminderTypeAndScheduledDate(
            UUID tenantId,
            UUID invoiceId,
            ReminderStage reminderType,
            LocalDate scheduledDate
    );

    boolean existsByTenantIdAndInvoiceIdAndScheduledDate(
            UUID tenantId,
            UUID invoiceId,
            LocalDate scheduledDate
    );
}
