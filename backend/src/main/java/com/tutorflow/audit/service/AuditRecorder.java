package com.tutorflow.audit.service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.domain.AuditLog;
import com.tutorflow.audit.domain.OutboxEvent;
import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.AuditLogRepository;
import com.tutorflow.audit.repository.OutboxEventRepository;
import com.tutorflow.common.web.CorrelationIdFilter;
import com.tutorflow.common.web.PageResponse;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public domain boundary service used by other modules to persist immutable audit entries and outbox events.
 */
@Service
public class AuditRecorder {

    private final AuditLogRepository auditLogRepository;
    private final OutboxEventRepository outboxEventRepository;

    public AuditRecorder(
            AuditLogRepository auditLogRepository,
            OutboxEventRepository outboxEventRepository
    ) {
        this.auditLogRepository = auditLogRepository;
        this.outboxEventRepository = outboxEventRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            UUID tenantId,
            UUID actorUserId,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState
    ) {
        auditLogRepository.save(buildEntry(
                tenantId, actorUserId, action, entityType, entityId, beforeState, afterState));
    }

    /**
     * Persists an audit entry in an independent transaction so security events (e.g., failed logins)
     * are preserved even when the caller throws an exception and rolls back its outer transaction.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordInNewTransaction(
            UUID tenantId,
            UUID actorUserId,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState
    ) {
        auditLogRepository.save(buildEntry(
                tenantId, actorUserId, action, entityType, entityId, beforeState, afterState));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueOutbox(
            UUID tenantId,
            String aggregateType,
            String aggregateId,
            String eventType,
            Map<String, Object> payload
    ) {
        enqueueOutboxEvent(tenantId, aggregateType, aggregateId, eventType, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueueOutboxEvent(
            UUID tenantId,
            String aggregateType,
            String aggregateId,
            String eventType,
            Map<String, Object> payload
    ) {
        OutboxEvent event = new OutboxEvent();
        event.setTenantId(tenantId);
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(payload != null ? payload : Map.of());
        event.setStatus(OutboxStatus.PENDING);
        return outboxEventRepository.saveAndFlush(event).getId();
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogView> findTenantAuditLogs(UUID tenantId, int page, int size) {
        Pageable pageable = PageResponse.boundedPageable(page, size, null);
        Page<AuditLogView> mapped = auditLogRepository
                .findByTenantIdOrderByCreatedAtDesc(tenantId, pageable)
                .map(AuditLogView::from);
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogView> findEntityAuditLogs(
            UUID tenantId,
            String entityType,
            String entityId,
            int page,
            int size
    ) {
        Pageable pageable = PageResponse.boundedPageable(page, size, null);
        Page<AuditLogView> mapped = auditLogRepository
                .findByTenantIdAndEntityTypeAndEntityIdOrderByCreatedAtDesc(tenantId, entityType, entityId, pageable)
                .map(AuditLogView::from);
        return PageResponse.from(mapped);
    }

    private AuditLog buildEntry(
            UUID tenantId,
            UUID actorUserId,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState
    ) {
        AuditLog entry = new AuditLog();
        entry.setTenantId(tenantId);
        entry.setActorUserId(actorUserId);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setBeforeState(beforeState);
        entry.setAfterState(afterState);
        entry.setCorrelationId(MDC.get(CorrelationIdFilter.MDC_KEY));
        return entry;
    }

    public record AuditLogView(
            UUID id,
            UUID actorUserId,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState,
            String correlationId,
            Instant createdAt
    ) {
        public static AuditLogView from(AuditLog log) {
            return new AuditLogView(
                    log.getId(),
                    log.getActorUserId(),
                    log.getAction(),
                    log.getEntityType(),
                    log.getEntityId(),
                    log.getBeforeState(),
                    log.getAfterState(),
                    log.getCorrelationId(),
                    log.getCreatedAt()
            );
        }
    }
}
