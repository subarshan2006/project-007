package com.tutorflow.fee.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeReminder;
import com.tutorflow.fee.domain.ReminderStage;
import com.tutorflow.fee.domain.ReminderStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeReminderRepository extends JpaRepository<FeeReminder, UUID> {
    List<FeeReminder> findByTenantIdOrderByScheduledDateDescCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndInvoiceIdAndReminderTypeAndScheduledDate(
            UUID tenantId,
            UUID invoiceId,
            ReminderStage reminderType,
            LocalDate scheduledDate
    );

    boolean existsByTenantIdAndInvoiceIdAndReminderTypeAndStatusIn(
            UUID tenantId,
            UUID invoiceId,
            ReminderStage reminderType,
            Collection<ReminderStatus> statuses
    );

    Optional<FeeReminder> findFirstByTenantIdAndInvoiceIdAndReminderTypeAndStatusInOrderByScheduledDateDescCreatedAtDesc(
            UUID tenantId,
            UUID invoiceId,
            ReminderStage reminderType,
            Collection<ReminderStatus> statuses
    );

    boolean existsByTenantIdAndInvoiceIdAndScheduledDate(
            UUID tenantId,
            UUID invoiceId,
            LocalDate scheduledDate
    );
}
