package com.tutorflow.report.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.report.domain.MonthlyStudentReport;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MonthlyStudentReportRepository extends JpaRepository<MonthlyStudentReport, UUID> {
    Optional<MonthlyStudentReport> findByTenantIdAndStudentIdAndReportingMonth(
            UUID tenantId, UUID studentId, String reportingMonth);

    List<MonthlyStudentReport> findByTenantIdAndReportingMonthOrderByCreatedAtDesc(
            UUID tenantId, String reportingMonth);
}
