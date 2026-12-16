package com.tutorflow.academic.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {
    Optional<Announcement> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Announcement> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    List<Announcement> findByTenantIdOrderByScheduledForDescCreatedAtDesc(UUID tenantId);

    @Query(
            value = """
                    SELECT * FROM announcements
                    WHERE status = 'SCHEDULED' AND scheduled_for <= :threshold
                    ORDER BY scheduled_for ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<Announcement> findDueScheduledForUpdate(@Param("threshold") Instant threshold, @Param("limit") int limit);

    @Query(
            value = """
                    SELECT * FROM announcements
                    WHERE tenant_id = :tenantId AND status = 'SCHEDULED' AND scheduled_for <= :threshold
                    ORDER BY scheduled_for ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    List<Announcement> findDueScheduledForTenantForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("threshold") Instant threshold,
            @Param("limit") int limit
    );
}
