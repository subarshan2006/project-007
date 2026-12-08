package com.tutorflow.batch.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.batch.domain.Batch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BatchRepository extends JpaRepository<Batch, UUID>, JpaSpecificationExecutor<Batch> {
    Optional<Batch> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Batch> findByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    List<Batch> findByTenantIdAndAssignedTutorId(UUID tenantId, UUID assignedTutorId);

    List<Batch> findByTenantIdOrderByNameAsc(UUID tenantId);

    boolean existsByTenantIdAndNameIgnoreCase(UUID tenantId, String name);

    boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(UUID tenantId, String name, UUID excludedId);
}
