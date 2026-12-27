package com.tutorflow.academic.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.EarlyWarningConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EarlyWarningConfigRepository extends JpaRepository<EarlyWarningConfig, UUID> {

    Optional<EarlyWarningConfig> findByTenantId(UUID tenantId);
}
