package com.tutorflow.academic.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.AnnouncementRecipient;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnnouncementRecipientRepository extends JpaRepository<AnnouncementRecipient, UUID> {
    List<AnnouncementRecipient> findByTenantIdAndAnnouncementIdOrderByCreatedAtAsc(UUID tenantId, UUID announcementId);
}
