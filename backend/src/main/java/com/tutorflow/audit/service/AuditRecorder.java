package com.tutorflow.audit.service;

import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.domain.AuditLog;
import com.tutorflow.audit.repository.AuditLogRepository;
import com.tutorflow.common.web.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public domain boundary service used by other modules to persist immutable audit entries.
 */
@Service
public class AuditRecorder {

    private final AuditLogRepository auditLogRepository;

    public AuditRecorder(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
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
        AuditLog entry = new AuditLog();
        entry.setTenantId(tenantId);
        entry.setActorUserId(actorUserId);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setBeforeState(beforeState);
        entry.setAfterState(afterState);
        entry.setCorrelationId(MDC.get(CorrelationIdFilter.MDC_KEY));
        auditLogRepository.save(entry);
    }
}
