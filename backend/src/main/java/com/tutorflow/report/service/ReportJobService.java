package com.tutorflow.report.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.report.domain.ExportFormat;
import com.tutorflow.report.domain.GeneratedReport;
import com.tutorflow.report.domain.ReportJob;
import com.tutorflow.report.domain.ReportJobStatus;
import com.tutorflow.report.domain.ReportType;
import com.tutorflow.report.repository.GeneratedReportRepository;
import com.tutorflow.report.repository.ReportJobRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Coordinates snapshot capture inside repeatable read boundaries and asynchronous
 * PDF/XLSX/CSV rendering so concurrent edits never tear exports and core APIs stay non-blocking.
 */
@Service
public class ReportJobService {

    private final ReportJobRepository jobRepository;
    private final GeneratedReportRepository generatedRepository;
    private final ReportAggregationService aggregationService;
    private final PdfReportExporter pdfExporter;
    private final ExcelReportExporter excelExporter;
    private final AuditRecorder auditRecorder;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ReportJobService selfProxy;

    public ReportJobService(
            ReportJobRepository jobRepository,
            GeneratedReportRepository generatedRepository,
            ReportAggregationService aggregationService,
            PdfReportExporter pdfExporter,
            ExcelReportExporter excelExporter,
            AuditRecorder auditRecorder,
            ObjectMapper objectMapper,
            Clock clock,
            @Lazy ReportJobService selfProxy
    ) {
        this.jobRepository = jobRepository;
        this.generatedRepository = generatedRepository;
        this.aggregationService = aggregationService;
        this.pdfExporter = pdfExporter;
        this.excelExporter = excelExporter;
        this.auditRecorder = auditRecorder;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.selfProxy = selfProxy;
    }

    @Transactional
    public ReportDtos.ReportJobDto enqueueSnapshotJob(CreateJobCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        aggregationService.assertCanCreateReport(cmd.reportType(), cmd.requestedScope());

        // Capture point-in-time snapshot right at submission so subsequent concurrent edits do not tear the export
        ReportDtos.ExportTableModel snapshot = aggregationService.buildExportTable(
                cmd.reportType(),
                cmd.date(),
                cmd.month(),
                cmd.fromDate(),
                cmd.toDate(),
                cmd.batchId(),
                cmd.studentId(),
                cmd.requestedScope()
        );

        Map<String, Object> params = new LinkedHashMap<>();
        if (cmd.date() != null) params.put("date", cmd.date().toString());
        if (cmd.month() != null) params.put("month", cmd.month());
        if (cmd.fromDate() != null) params.put("fromDate", cmd.fromDate().toString());
        if (cmd.toDate() != null) params.put("toDate", cmd.toDate().toString());
        if (cmd.batchId() != null) params.put("batchId", cmd.batchId().toString());
        if (cmd.studentId() != null) params.put("studentId", cmd.studentId().toString());

        Map<String, Object> serializedSnapshot = objectMapper.convertValue(snapshot, new TypeReference<>() {});

        ReportJob job = new ReportJob();
        job.setTenantId(tenantId);
        job.setRequestedByUserId(ctx.userId());
        job.setReportType(cmd.reportType());
        job.setExportFormat(cmd.exportFormat());
        job.setScope(ctx.hasPermission("REPORTS_VIEW_ALL") && !"ASSIGNED".equalsIgnoreCase(cmd.requestedScope())
                ? "ALL" : "ASSIGNED");
        job.setParameters(params);
        job.setSnapshotPayload(serializedSnapshot);
        job.setStatus(ReportJobStatus.QUEUED);
        job.setRowCount(snapshot.rows().size());

        ReportJob saved = jobRepository.saveAndFlush(job);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "REPORT_JOB_QUEUED",
                "REPORT_JOB",
                saved.getId().toString(),
                null,
                Map.of(
                        "reportType", saved.getReportType().name(),
                        "exportFormat", saved.getExportFormat().name(),
                        "rowCount", saved.getRowCount()
                )
        );

        UUID jobId = saved.getId();
        if (Boolean.TRUE.equals(cmd.runSynchronously())) {
            processJobInternal(jobId);
            return ReportDtos.ReportJobDto.from(jobRepository.findById(jobId).orElse(saved));
        }

        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    selfProxy.renderJobAsync(jobId);
                }
            });
        } else {
            selfProxy.renderJobAsync(jobId);
        }
        return ReportDtos.ReportJobDto.from(saved);
    }

    @Async
    @Transactional
    public void renderJobAsync(UUID jobId) {
        processJobInternal(jobId);
    }

    @Transactional
    public void processJobInternal(UUID jobId) {
        ReportJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null || job.getStatus() == ReportJobStatus.COMPLETED) {
            return;
        }
        job.setStatus(ReportJobStatus.PROCESSING);
        job.setStartedAt(clock.instant());
        jobRepository.saveAndFlush(job);

        try {
            ReportDtos.ExportTableModel model = objectMapper.convertValue(
                    job.getSnapshotPayload(), ReportDtos.ExportTableModel.class
            );
            byte[] rendered = renderBytes(model, job.getExportFormat());
            String contentType = switch (job.getExportFormat()) {
                case PDF -> "application/pdf";
                case XLSX -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                case CSV -> "text/csv; charset=UTF-8";
            };
            String ext = job.getExportFormat().name().toLowerCase();
            String fileName = job.getReportType().name().toLowerCase() + "-" + job.getId().toString().substring(0, 8) + "." + ext;

            GeneratedReport artifact = new GeneratedReport();
            artifact.setTenantId(job.getTenantId());
            artifact.setReportJobId(job.getId());
            artifact.setReportType(job.getReportType());
            artifact.setExportFormat(job.getExportFormat());
            artifact.setFileName(fileName);
            artifact.setContentType(contentType);
            artifact.setByteSize(rendered.length);
            artifact.setChecksumSha256(sha256Hex(rendered));
            artifact.setContentBytes(rendered);
            generatedRepository.save(artifact);

            job.setStatus(ReportJobStatus.COMPLETED);
            job.setCompletedAt(clock.instant());
            jobRepository.save(job);
        } catch (Exception ex) {
            job.setStatus(ReportJobStatus.FAILED);
            job.setErrorMessage(ex.getMessage() != null
                    ? ex.getMessage().substring(0, Math.min(ex.getMessage().length(), 480))
                    : "Export rendering failed.");
            job.setCompletedAt(clock.instant());
            jobRepository.save(job);
        }
    }

    @Transactional(readOnly = true)
    public List<ReportDtos.ReportJobDto> listJobs() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        List<ReportJob> list = ctx.hasPermission("REPORTS_VIEW_ALL")
                ? jobRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)
                : jobRepository.findByTenantIdAndRequestedByUserIdOrderByCreatedAtDesc(tenantId, ctx.userId());
        return list.stream().map(ReportDtos.ReportJobDto::from).toList();
    }

    @Transactional(readOnly = true)
    public ReportDtos.ReportJobDto getJob(UUID jobId) {
        TenantContext ctx = requireContext();
        ReportJob job = jobRepository.findByIdAndTenantId(jobId, ctx.tenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Report job not found."));
        if (!ctx.hasPermission("REPORTS_VIEW_ALL") && !ctx.userId().equals(job.getRequestedByUserId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You can only access your own report export jobs.");
        }
        return ReportDtos.ReportJobDto.from(job);
    }

    @Transactional(readOnly = true)
    public DownloadPayload downloadJobArtifact(UUID jobId) {
        TenantContext ctx = requireContext();
        ReportJob job = jobRepository.findByIdAndTenantId(jobId, ctx.tenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Report job not found."));
        if (!ctx.hasPermission("REPORTS_VIEW_ALL") && !ctx.userId().equals(job.getRequestedByUserId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You can only download your own report export jobs.");
        }
        if (job.getStatus() != ReportJobStatus.COMPLETED) {
            throw new ApiException(ErrorCode.CONFLICT, "Report export job is not yet completed (" + job.getStatus() + ").");
        }
        GeneratedReport artifact = generatedRepository.findByReportJobIdAndTenantId(jobId, ctx.tenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Rendered export file missing."));
        return new DownloadPayload(artifact.getFileName(), artifact.getContentType(), artifact.getContentBytes());
    }

    public byte[] renderBytes(ReportDtos.ExportTableModel model, ExportFormat format) {
        return switch (format) {
            case PDF -> pdfExporter.export(model);
            case XLSX -> excelExporter.exportXlsx(model);
            case CSV -> excelExporter.exportCsv(model);
        };
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (Exception ex) {
            return HexFormat.of().formatHex("unavailable".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    public record CreateJobCommand(
            ReportType reportType,
            ExportFormat exportFormat,
            LocalDate date,
            String month,
            LocalDate fromDate,
            LocalDate toDate,
            UUID batchId,
            UUID studentId,
            String requestedScope,
            Boolean runSynchronously
    ) {
    }

    public record DownloadPayload(String fileName, String contentType, byte[] bytes) {
    }
}
