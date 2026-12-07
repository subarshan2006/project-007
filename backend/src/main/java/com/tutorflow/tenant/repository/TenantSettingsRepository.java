package com.tutorflow.tenant.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.tenant.domain.TenantSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantSettingsRepository extends JpaRepository<TenantSettings, UUID> {
    Optional<TenantSettings> findByTenantId(UUID tenantId);
}
