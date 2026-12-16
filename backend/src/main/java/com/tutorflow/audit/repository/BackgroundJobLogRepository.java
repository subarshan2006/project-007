package com.tutorflow.audit.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.audit.domain.BackgroundJobLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BackgroundJobLogRepository extends JpaRepository<BackgroundJobLog, UUID> {
    List<BackgroundJobLog> findTop25ByTenantIdOrTenantIdIsNullOrderByStartedAtDesc(UUID tenantId);
}
