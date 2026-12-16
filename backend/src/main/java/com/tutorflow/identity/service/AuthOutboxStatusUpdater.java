package com.tutorflow.identity.service;

import java.util.UUID;

import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.OutboxEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transitions {@code AUTH_*} outbox rows in an independent transaction after email dispatch.
 */
@Component
public class AuthOutboxStatusUpdater {

    private final OutboxEventRepository outboxEventRepository;

    public AuthOutboxStatusUpdater(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDispatched(UUID outboxId) {
        outboxEventRepository.findById(outboxId).ifPresent(event -> {
            event.setStatus(OutboxStatus.DISPATCHED);
            outboxEventRepository.save(event);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID outboxId) {
        outboxEventRepository.findById(outboxId).ifPresent(event -> {
            event.setRetryCount(event.getRetryCount() + 1);
            event.setStatus(OutboxStatus.FAILED);
            outboxEventRepository.save(event);
        });
    }
}
