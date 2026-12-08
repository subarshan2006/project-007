package com.tutorflow.tenant.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.tenant.domain.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    Optional<Tenant> findByCode(String code);

    Optional<Tenant> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByNormalizedNameAndNormalizedPhone(String normalizedName, String normalizedPhone);

    boolean existsByNormalizedNameAndNormalizedPhoneAndIdNot(
            String normalizedName,
            String normalizedPhone,
            UUID excludedTenantId
    );
}
