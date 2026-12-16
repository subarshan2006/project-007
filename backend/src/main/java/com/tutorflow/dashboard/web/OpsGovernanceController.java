package com.tutorflow.dashboard.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.tutorflow.audit.domain.BackgroundJobLog;
import com.tutorflow.audit.domain.JobStatus;
import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.BackgroundJobLogRepository;
import com.tutorflow.audit.repository.OutboxEventRepository;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationDtos;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.report.service.ReportAggregationService;
import com.tutorflow.report.service.ReportDtos;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.repository.StudentRepository;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sprint 10 operational monitoring, dead-letter alert counts, financial integrity verification,
 * and tenant-scoped privacy portability export endpoints.
 */
@RestController
@RequestMapping("/api/v1/system")
@Tag(name = "Operations & Compliance", description = "Operational alerts, outbox/notification health, and tenant privacy export")
public class OpsGovernanceController {

    private final TenantService tenantService;
    private final StudentService studentService;
    private final StudentRepository studentRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final BackgroundJobLogRepository backgroundJobLogRepository;
    private final NotificationService notificationService;
    private final ReportAggregationService reportAggregationService;

    public OpsGovernanceController(
            TenantService tenantService,
            StudentService studentService,
            StudentRepository studentRepository,
            OutboxEventRepository outboxEventRepository,
            BackgroundJobLogRepository backgroundJobLogRepository,
            NotificationService notificationService,
            ReportAggregationService reportAggregationService
    ) {
        this.tenantService = tenantService;
        this.studentService = studentService;
        this.studentRepository = studentRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.backgroundJobLogRepository = backgroundJobLogRepository;
        this.notificationService = notificationService;
        this.reportAggregationService = reportAggregationService;
    }

    @GetMapping("/monitoring")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Operational telemetry and alert status for failed outbox events, WhatsApp failures, and ledger health")
    public ResponseEntity<MonitoringSnapshot> monitoring() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        long pendingOutbox = outboxEventRepository.countByTenantIdAndStatus(tenantId, OutboxStatus.PENDING);
        long failedOutbox = outboxEventRepository.countByTenantIdAndStatus(tenantId, OutboxStatus.FAILED);
        NotificationDtos.DeliveryStatusCounts notif = notificationService.computeStatusCounts(tenantId);
        ReportDtos.FinanceReportDto finance = reportAggregationService.getFinanceReport(null, null);

        String alertState = (failedOutbox > 0 || notif.failed() > 0 || !finance.reconciled())
                ? "ATTENTION_REQUIRED"
                : "HEALTHY";

        return ResponseEntity.ok(new MonitoringSnapshot(
                alertState,
                Instant.now(),
                pendingOutbox,
                failedOutbox,
                notif.queued() + notif.pending(),
                notif.failed(),
                finance.reconciled()
        ));
    }

    @GetMapping("/jobs")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Recent background scheduler executions for this centre")
    public ResponseEntity<List<BackgroundJobView>> recentJobs() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<BackgroundJobView> jobs = backgroundJobLogRepository
                .findTop25ByTenantIdOrTenantIdIsNullOrderByStartedAtDesc(tenantId)
                .stream()
                .map(BackgroundJobView::from)
                .toList();
        return ResponseEntity.ok(jobs);
    }

    @GetMapping("/privacy-export")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') and hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Tenant-scoped data portability export bundle excluding platform credentials and secret hashes")
    public ResponseEntity<TenantPrivacyExportBundle> privacyExport() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        List<StudentService.ReportStudentBrief> students = studentService.findAllStudentsSummaryForTenant(tenantId);
        long activeCount = studentRepository.countByTenantIdAndStatus(tenantId, StudentStatus.ACTIVE);
        long archivedCount = studentRepository.countByTenantIdAndStatus(tenantId, StudentStatus.ARCHIVED);

        return ResponseEntity.ok(new TenantPrivacyExportBundle(
                Instant.now(),
                centre.id(),
                centre.code(),
                centre.name(),
                centre.timezone(),
                centre.currencyCode(),
                activeCount,
                archivedCount,
                students.size(),
                students
        ));
    }

    public record MonitoringSnapshot(
            String alertState,
            Instant checkedAt,
            long pendingOutboxCount,
            long failedOutboxCount,
            long queuedNotificationsCount,
            long failedNotificationsCount,
            boolean ledgerReconciled
    ) {
    }

    public record BackgroundJobView(
            UUID id,
            String jobName,
            JobStatus status,
            Instant startedAt,
            Instant finishedAt,
            String summary,
            String errorMessage
    ) {
        public static BackgroundJobView from(BackgroundJobLog log) {
            return new BackgroundJobView(
                    log.getId(),
                    log.getJobName(),
                    log.getStatus(),
                    log.getStartedAt(),
                    log.getFinishedAt(),
                    log.getSummary(),
                    log.getErrorMessage()
            );
        }
    }

    public record TenantPrivacyExportBundle(
            Instant exportedAt,
            UUID tenantId,
            String tenantCode,
            String centreName,
            String timezone,
            String currencyCode,
            long activeStudents,
            long archivedStudents,
            int totalStudentRecords,
            List<StudentService.ReportStudentBrief> students
    ) {
    }
}
