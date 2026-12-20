package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.SessionUpdate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionUpdateRepository extends JpaRepository<SessionUpdate, UUID> {
    Optional<SessionUpdate> findByIdAndTenantId(UUID id, UUID tenantId);

    List<SessionUpdate> findTop30ByTenantIdOrderByUpdateDateDescCreatedAtDesc(UUID tenantId);
}
