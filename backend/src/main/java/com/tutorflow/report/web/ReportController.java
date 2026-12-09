package com.tutorflow.report.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.report.domain.ExportFormat;
import com.tutorflow.report.domain.ReportType;
import com.tutorflow.report.service.ReportAggregationService;
import com.tutorflow.report.service.ReportDtos;
import com.tutorflow.report.service.ReportJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RBAC-enforced Sprint 8 reporting endpoints for daily/monthly attendance,
 * finance reconciliation, centre administration, student individual reports,
 * direct PDF/Excel/CSV exports, and async point-in-time snapshot jobs.
 */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports & Exports", description = "Reconcilable daily/monthly attendance, finance, centre, student reports & branded PDF/Excel exports")
public class ReportController {

    private final ReportAggregationService aggregationService;
    private final ReportJobService jobService;

    public ReportController(ReportAggregationService aggregationService, ReportJobService jobService) {
        this.aggregationService = aggregationService;
        this.jobService = jobService;
    }

    @GetMapping("/attendance/daily")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Daily attendance report with batch breakdown and WhatsApp absent alert status")
    public ResponseEntity<ReportDtos.DailyAttendanceReportDto> dailyAttendance(
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) String scope
    ) {
        return ResponseEntity.ok(aggregationService.getDailyAttendanceReport(date, batchId, scope));
    }

    @GetMapping("/attendance/monthly")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Monthly attendance report with absence trend, batch comparison, and student comparison")
    public ResponseEntity<ReportDtos.MonthlyAttendanceReportDto> monthlyAttendance(
            @RequestParam(required = false) String month,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) String scope
    ) {
        return ResponseEntity.ok(aggregationService.getMonthlyAttendanceReport(month, batchId, scope));
    }

    @GetMapping("/finance")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL')")
    @Operation(summary = "Centre-wide finance & collection reconciliation report")
    public ResponseEntity<ReportDtos.FinanceReportDto> financeReport(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return ResponseEntity.ok(aggregationService.getFinanceReport(fromDate, toDate));
    }

    @GetMapping("/centre")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL')")
    @Operation(summary = "Centre administration report covering students, batches, and tutor activity")
    public ResponseEntity<ReportDtos.CentreAdminReportDto> centreReport(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return ResponseEntity.ok(aggregationService.getCentreAdminReport(fromDate, toDate));
    }

    @GetMapping("/students/{studentId}")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Individual student report consolidating attendance, fees, academics, and communications")
    public ResponseEntity<ReportDtos.StudentIndividualReportDto> studentReport(
            @PathVariable UUID studentId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String scope
    ) {
        return ResponseEntity.ok(aggregationService.getStudentReport(studentId, fromDate, toDate, scope));
    }

    @GetMapping("/export")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Generate and download branded PDF, Excel (.xlsx), or formula-safe CSV report")
    public ResponseEntity<byte[]> exportReport(
            @RequestParam ReportType reportType,
            @RequestParam ExportFormat format,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID studentId,
            @RequestParam(required = false) String scope
    ) {
        ReportDtos.ExportTableModel table = aggregationService.buildExportTable(
                reportType, date, month, fromDate, toDate, batchId, studentId, scope
        );
        byte[] bytes = jobService.renderBytes(table, format);
        MediaType mediaType = switch (format) {
            case PDF -> MediaType.APPLICATION_PDF;
            case XLSX -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case CSV -> MediaType.parseMediaType("text/csv; charset=UTF-8");
        };
        String fileName = reportType.name().toLowerCase() + "-report." + format.name().toLowerCase();

        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .body(bytes);
    }

    @PostMapping("/jobs")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Queue a point-in-time snapshot export job (async by default for large exports)")
    public ResponseEntity<ReportDtos.ReportJobDto> createExportJob(@Valid @RequestBody CreateReportJobRequest req) {
        ReportDtos.ReportJobDto job = jobService.enqueueSnapshotJob(new ReportJobService.CreateJobCommand(
                req.reportType(),
                req.exportFormat(),
                req.date(),
                req.month(),
                req.fromDate(),
                req.toDate(),
                req.batchId(),
                req.studentId(),
                req.scope(),
                req.runSynchronously()
        ));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job);
    }

    @GetMapping("/jobs")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "List report snapshot export jobs")
    public ResponseEntity<List<ReportDtos.ReportJobDto>> listJobs() {
        return ResponseEntity.ok(jobService.listJobs());
    }

    @GetMapping("/jobs/{jobId}")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Get status of a report snapshot export job")
    public ResponseEntity<ReportDtos.ReportJobDto> getJob(@PathVariable UUID jobId) {
        return ResponseEntity.ok(jobService.getJob(jobId));
    }

    @GetMapping("/jobs/{jobId}/download")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Download completed report export artifact")
    public ResponseEntity<byte[]> downloadJob(@PathVariable UUID jobId) {
        ReportJobService.DownloadPayload payload = jobService.downloadJobArtifact(jobId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(payload.fileName()).build().toString())
                .body(payload.bytes());
    }

    public record CreateReportJobRequest(
            @NotNull ReportType reportType,
            @NotNull ExportFormat exportFormat,
            LocalDate date,
            String month,
            LocalDate fromDate,
            LocalDate toDate,
            UUID batchId,
            UUID studentId,
            String scope,
            Boolean runSynchronously
    ) {
    }
}
