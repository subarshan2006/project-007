package com.tutorflow.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.audit.domain.OutboxEvent;
import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.OutboxEventRepository;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.config.WhatsAppProperties;
import com.tutorflow.notification.domain.Notification;
import com.tutorflow.notification.domain.NotificationStatus;
import com.tutorflow.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Coordinates non-blocking background outbox ingestion and retry-aware notification delivery.
 * Delegates each unit of work to an independent transaction boundary so mid-batch failures
 * never lose previously processed rows.
 */
@Service
public class NotificationWorkerService {

    private static final Logger log = LoggerFactory.getLogger(NotificationWorkerService.class);
    private static final int BATCH_SIZE = 50;

    private final OutboxEventRepository outboxEventRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final WhatsAppProperties properties;
    private final Clock clock;

    public NotificationWorkerService(
            OutboxEventRepository outboxEventRepository,
            NotificationRepository notificationRepository,
            NotificationService notificationService,
            WhatsAppProperties properties,
            Clock clock
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.notificationRepository = notificationRepository;
        this.notificationService = notificationService;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${tutorflow.whatsapp.poll-delay-ms:15000}")
    public void scheduledPoll() {
        if (!properties.schedulerEnabled()) {
            return;
        }
        processAllPending();
    }

    public NotificationDtos.DispatchRunSummary processCurrentTenantPending() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return runBatch(tenantId);
    }

    public NotificationDtos.DispatchRunSummary processAllPending() {
        return runBatch(null);
    }

    private NotificationDtos.DispatchRunSummary runBatch(UUID tenantIdFilter) {
        Instant now = clock.instant();
        List<String> subscribedEventTypes = List.of(
                NotificationService.EVENT_ABSENT_FINALIZED,
                NotificationService.EVENT_ABSENT_SUPERSEDED,
                NotificationService.EVENT_WHATSAPP_NOTIFICATION_REQUESTED
        );
        List<OutboxEvent> outboxBatch = tenantIdFilter != null
                ? outboxEventRepository.findByTenantIdAndStatusAndEventTypeInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        tenantIdFilter, OutboxStatus.PENDING, subscribedEventTypes, now, PageRequest.of(0, BATCH_SIZE))
                : outboxEventRepository.findByStatusAndEventTypeInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        OutboxStatus.PENDING, subscribedEventTypes, now, PageRequest.of(0, BATCH_SIZE));

        int outboxProcessed = 0;
        int notificationsCreated = 0;
        int cancelledCount = 0;

        for (OutboxEvent event : outboxBatch) {
            try {
                NotificationService.OutboxConsumeOutcome outcome =
                        notificationService.processSingleOutboxEvent(event.getId());
                outboxProcessed++;
                notificationsCreated += outcome.created();
                cancelledCount += outcome.cancelled();
            } catch (Exception ex) {
                log.error("Failed processing outbox eventId={}", event.getId(), ex);
            }
        }

        Instant deliveryNow = clock.instant();
        List<NotificationStatus> dispatchableStatuses = List.of(
                NotificationStatus.PENDING, NotificationStatus.QUEUED
        );
        List<Notification> deliveryBatch = tenantIdFilter != null
                ? notificationRepository.findByTenantIdAndStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        tenantIdFilter, dispatchableStatuses, deliveryNow, PageRequest.of(0, BATCH_SIZE))
                : notificationRepository.findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        dispatchableStatuses, deliveryNow, PageRequest.of(0, BATCH_SIZE));

        int deliveriesAttempted = 0;
        int sentCount = 0;
        int failedCount = 0;
        int scheduledRetryCount = 0;

        for (Notification n : deliveryBatch) {
            try {
                NotificationService.DeliveryStepOutcome step =
                        notificationService.deliverSingleNotification(n.getId());
                if (step != NotificationService.DeliveryStepOutcome.SKIPPED) {
                    deliveriesAttempted++;
                }
                switch (step) {
                    case SENT -> sentCount++;
                    case FAILED -> failedCount++;
                    case RETRY_SCHEDULED -> scheduledRetryCount++;
                    case CANCELLED -> cancelledCount++;
                    case SKIPPED -> {
                    }
                }
            } catch (Exception ex) {
                log.error("Failed delivering notificationId={}", n.getId(), ex);
            }
        }

        return new NotificationDtos.DispatchRunSummary(
                outboxProcessed,
                notificationsCreated,
                deliveriesAttempted,
                sentCount,
                failedCount,
                scheduledRetryCount,
                cancelledCount
        );
    }

    /**
     * Immediately processes a freshly committed outbox event and attempts one delivery cycle
     * in independent {@code REQUIRES_NEW} transactions. If the provider fails transiently,
     * the notification remains {@code QUEUED} with exponential backoff for the background worker.
     */
    public ImmediateDispatchResult processOutboxEventAndDeliverNow(UUID outboxEventId) {
        notificationService.processSingleOutboxEvent(outboxEventId);
        Optional<Notification> notifOpt = notificationRepository.findFirstBySourceOutboxEventId(outboxEventId);
        if (notifOpt.isEmpty()) {
            return new ImmediateDispatchResult(false, false, false, null, null, null, null);
        }
        Notification created = notifOpt.get();
        if (created.getStatus() == NotificationStatus.PENDING || created.getStatus() == NotificationStatus.QUEUED) {
            notificationService.deliverSingleNotification(created.getId());
            created = notificationRepository.findById(created.getId()).orElse(created);
        }
        boolean accepted = created.getStatus() == NotificationStatus.SENT
                || created.getStatus() == NotificationStatus.DELIVERED
                || created.getStatus() == NotificationStatus.READ;
        boolean queuedForRetry = created.getStatus() == NotificationStatus.QUEUED
                || created.getStatus() == NotificationStatus.PENDING;
        return new ImmediateDispatchResult(
                true,
                accepted,
                queuedForRetry,
                created.getId(),
                created.getGuardianId(),
                created.getFailureCode(),
                created.getFailureReason()
        );
    }

    /**
     * Enqueues one separate notification per student and materializes each as {@code QUEUED}
     * (or {@code FAILED}/{@code CANCELLED} if guardian consent/phone is missing) without dispatching yet.
     */
    public NotificationDtos.QueueStudentMessagesSummary queueOnlyForStudents(List<UUID> studentIds, String message) {
        List<UUID> outboxIds = notificationService.enqueueManualStudentMessages(studentIds, message);
        int queuedCount = 0;
        int failedCount = 0;
        int cancelledCount = 0;

        for (UUID outboxId : outboxIds) {
            notificationService.processSingleOutboxEvent(outboxId);
            Optional<Notification> notifOpt = notificationRepository.findFirstBySourceOutboxEventId(outboxId);
            if (notifOpt.isEmpty()) {
                continue;
            }
            NotificationStatus st = notifOpt.get().getStatus();
            if (st == NotificationStatus.QUEUED || st == NotificationStatus.PENDING) {
                queuedCount++;
            } else if (st == NotificationStatus.FAILED) {
                failedCount++;
            } else if (st == NotificationStatus.CANCELLED) {
                cancelledCount++;
            }
        }

        return new NotificationDtos.QueueStudentMessagesSummary(
                outboxIds.size(),
                queuedCount,
                failedCount,
                cancelledCount
        );
    }

    public record ImmediateDispatchResult(
            boolean attempted,
            boolean sent,
            boolean queuedForRetry,
            UUID notificationId,
            UUID guardianId,
            String failureCode,
            String failureReason
    ) {
    }
}
