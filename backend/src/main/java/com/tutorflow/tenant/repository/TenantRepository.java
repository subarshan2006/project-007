package com.tutorflow.tenant.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.tenant.domain.Tenant;
import com.tutorflow.tenant.domain.TenantStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    List<Tenant> findByStatus(TenantStatus status);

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
