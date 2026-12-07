package com.tutorflow.audit.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.audit.domain.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, UUID> {
    Optional<IdempotencyRecord> findByTenantIdAndOperationAndIdempotencyKey(
            UUID tenantId,
            String operation,
            String idempotencyKey
    );
}
