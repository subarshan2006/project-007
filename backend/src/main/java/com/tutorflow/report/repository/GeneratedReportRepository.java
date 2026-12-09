package com.tutorflow.report.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.report.domain.GeneratedReport;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GeneratedReportRepository extends JpaRepository<GeneratedReport, UUID> {
    Optional<GeneratedReport> findByReportJobIdAndTenantId(UUID reportJobId, UUID tenantId);
}
