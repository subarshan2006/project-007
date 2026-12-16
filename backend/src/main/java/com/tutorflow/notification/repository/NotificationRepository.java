package com.tutorflow.notification.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.Notification;
import com.tutorflow.notification.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface NotificationRepository
        extends JpaRepository<Notification, UUID>, JpaSpecificationExecutor<Notification> {

    Optional<Notification> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Notification> findByProviderMessageId(String providerMessageId);

    List<Notification> findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            Collection<NotificationStatus> statuses,
            Instant threshold,
            Pageable pageable
    );

    List<Notification> findByTenantIdAndStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            UUID tenantId,
            Collection<NotificationStatus> statuses,
            Instant threshold,
            Pageable pageable
    );

    List<Notification> findByTenantIdAndAttendanceRecordId(UUID tenantId, UUID attendanceRecordId);

    List<Notification> findByTenantIdAndClassSessionIdIn(UUID tenantId, Collection<UUID> sessionIds);

    List<Notification> findByTenantIdAndStudentIdOrderByCreatedAtDesc(UUID tenantId, UUID studentId);

    Page<Notification> findByTenantIdOrderByCreatedAtDesc(UUID tenantId, Pageable pageable);

    boolean existsBySourceOutboxEventIdAndGuardianId(UUID sourceOutboxEventId, UUID guardianId);

    boolean existsBySourceOutboxEventIdAndGuardianIdIsNull(UUID sourceOutboxEventId);

    Optional<Notification> findFirstBySourceOutboxEventId(UUID sourceOutboxEventId);

    long countByTenantIdAndStatus(UUID tenantId, NotificationStatus status);

    long countByTenantIdAndStatusIn(UUID tenantId, Collection<NotificationStatus> statuses);
}
