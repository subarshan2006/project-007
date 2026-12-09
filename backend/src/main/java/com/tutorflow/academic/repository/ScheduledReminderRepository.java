package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.ScheduledReminder;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScheduledReminderRepository extends JpaRepository<ScheduledReminder, UUID> {
    Optional<ScheduledReminder> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    List<ScheduledReminder> findByTenantIdOrderByTargetDateDescCreatedAtDesc(UUID tenantId);
}
