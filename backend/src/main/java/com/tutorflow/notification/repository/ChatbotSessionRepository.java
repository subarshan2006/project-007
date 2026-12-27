package com.tutorflow.notification.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.ChatbotSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatbotSessionRepository extends JpaRepository<ChatbotSession, UUID> {
    Optional<ChatbotSession> findByTenantIdAndGuardianId(UUID tenantId, UUID guardianId);

    List<ChatbotSession> findByTenantIdAndHandoverOpenOrderByUpdatedAtDesc(UUID tenantId, boolean handoverOpen);

    Optional<ChatbotSession> findByIdAndTenantId(UUID id, UUID tenantId);
}
