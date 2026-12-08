package com.tutorflow.student.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.student.domain.Guardian;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface GuardianRepository extends JpaRepository<Guardian, UUID>, JpaSpecificationExecutor<Guardian> {
    Optional<Guardian> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Guardian> findByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    Optional<Guardian> findByTenantIdAndNormalizedPrimaryPhone(UUID tenantId, String normalizedPrimaryPhone);

    boolean existsByTenantIdAndNormalizedPrimaryPhoneAndIdNot(
            UUID tenantId,
            String normalizedPrimaryPhone,
            UUID excludedId
    );
}
