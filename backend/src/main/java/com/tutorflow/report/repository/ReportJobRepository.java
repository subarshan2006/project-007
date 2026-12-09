package com.tutorflow.report.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.report.domain.ReportJob;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportJobRepository extends JpaRepository<ReportJob, UUID> {
    Optional<ReportJob> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ReportJob> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<ReportJob> findByTenantIdAndRequestedByUserIdOrderByCreatedAtDesc(UUID tenantId, UUID requestedByUserId);
}
