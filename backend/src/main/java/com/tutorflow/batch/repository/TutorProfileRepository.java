package com.tutorflow.batch.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.batch.domain.TutorProfile;
import com.tutorflow.batch.domain.TutorStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TutorProfileRepository extends JpaRepository<TutorProfile, UUID> {
    Optional<TutorProfile> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<TutorProfile> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<TutorProfile> findByTenantIdOrderByFullNameAsc(UUID tenantId);

    List<TutorProfile> findByTenantIdAndStatusOrderByFullNameAsc(UUID tenantId, TutorStatus status);

    List<TutorProfile> findByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);
}
