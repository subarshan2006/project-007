package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {
    Optional<Announcement> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Announcement> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    List<Announcement> findByTenantIdOrderByScheduledForDescCreatedAtDesc(UUID tenantId);
}
