package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.SyllabusEntry;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SyllabusEntryRepository extends JpaRepository<SyllabusEntry, UUID> {

    List<SyllabusEntry> findByTenantIdOrderBySubjectAscCreatedAtAsc(UUID tenantId);

    List<SyllabusEntry> findByTenantIdAndBatchIdOrderBySubjectAscCreatedAtAsc(UUID tenantId, UUID batchId);

    Optional<SyllabusEntry> findByIdAndTenantId(UUID id, UUID tenantId);
}
