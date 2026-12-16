package com.tutorflow.notification.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.NotificationTemplate;
import com.tutorflow.notification.domain.TemplateApprovalStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, UUID> {
    Optional<NotificationTemplate> findByIdAndTenantId(UUID id, UUID tenantId);

    List<NotificationTemplate> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    Optional<NotificationTemplate> findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
            UUID tenantId,
            String eventType,
            String languageCode
    );

    Optional<NotificationTemplate> findFirstByTenantIdAndEventTypeAndApprovalStatusAndActiveTrueOrderByUpdatedAtDesc(
            UUID tenantId,
            String eventType,
            TemplateApprovalStatus approvalStatus
    );

    boolean existsByTenantIdAndCodeIgnoreCaseAndLanguageCode(UUID tenantId, String code, String languageCode);

    Optional<NotificationTemplate> findByTenantIdAndCodeIgnoreCaseAndLanguageCode(
            UUID tenantId,
            String code,
            String languageCode
    );
}
