package com.tutorflow.notification.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.notification.domain.NotificationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationAttemptRepository extends JpaRepository<NotificationAttempt, UUID> {
    List<NotificationAttempt> findByTenantIdAndNotificationIdOrderByAttemptNumberAsc(
            UUID tenantId,
            UUID notificationId
    );

    List<NotificationAttempt> findByTenantIdAndNotificationIdInOrderByAttemptNumberDesc(
            UUID tenantId,
            Collection<UUID> notificationIds
    );

    long countByTenantIdAndNotificationId(UUID tenantId, UUID notificationId);
}
