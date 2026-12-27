package com.tutorflow.fee.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeReminderConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeReminderConfigRepository extends JpaRepository<FeeReminderConfig, UUID> {
    Optional<FeeReminderConfig> findByTenantId(UUID tenantId);
}
