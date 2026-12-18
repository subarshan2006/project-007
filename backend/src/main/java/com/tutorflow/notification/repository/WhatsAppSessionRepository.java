package com.tutorflow.notification.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.WhatsAppSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WhatsAppSessionRepository extends JpaRepository<WhatsAppSession, UUID> {

    Optional<WhatsAppSession> findByTenantId(UUID tenantId);
}
