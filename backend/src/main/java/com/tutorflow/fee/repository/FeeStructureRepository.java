package com.tutorflow.fee.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeStructure;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeStructureRepository extends JpaRepository<FeeStructure, UUID> {
    Optional<FeeStructure> findByIdAndTenantId(UUID id, UUID tenantId);

    List<FeeStructure> findByTenantIdOrderByActiveDescEffectiveFromDesc(UUID tenantId);

    List<FeeStructure> findByTenantIdAndActiveTrue(UUID tenantId);
}
