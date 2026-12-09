package com.tutorflow.audit.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.audit.domain.OutboxEvent;
import com.tutorflow.audit.domain.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    List<OutboxEvent> findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            OutboxStatus status,
            Instant threshold,
            Pageable pageable
    );

    List<OutboxEvent> findByStatusAndEventTypeInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            OutboxStatus status,
            Collection<String> eventTypes,
            Instant threshold,
            Pageable pageable
    );

    List<OutboxEvent> findByTenantIdAndStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            UUID tenantId,
            OutboxStatus status,
            Instant threshold,
            Pageable pageable
    );

    List<OutboxEvent> findByTenantIdAndStatusAndEventTypeInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            UUID tenantId,
            OutboxStatus status,
            Collection<String> eventTypes,
            Instant threshold,
            Pageable pageable
    );

    List<OutboxEvent> findByTenantIdAndAggregateTypeAndAggregateIdOrderByCreatedAtDesc(
            UUID tenantId,
            String aggregateType,
            String aggregateId
    );

    List<OutboxEvent> findByTenantIdAndEventTypeOrderByCreatedAtDesc(
            UUID tenantId,
            String eventType
    );

    long countByTenantIdAndStatus(UUID tenantId, OutboxStatus status);
}
