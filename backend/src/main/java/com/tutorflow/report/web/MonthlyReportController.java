package com.tutorflow.report.web;

import java.util.List;
import java.util.UUID;

import com.tutorflow.report.service.MonthlyReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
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

@RestController
@RequestMapping("/api/v1/monthly-reports")
@Tag(name = "Monthly Student Reports", description = "Preview, batch-generate, export Tamil-safe PDFs, and send monthly reports via WhatsApp")
public class MonthlyReportController {

    private final MonthlyReportService reportService;

    public MonthlyReportController(MonthlyReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "List generated monthly reports for a month")
    public ResponseEntity<List<MonthlyReportService.MonthlyReportPreviewDto>> listReports(
            @RequestParam(required = false) String month
    ) {
        return ResponseEntity.ok(reportService.listMonthReports(month));
    }

    @GetMapping("/students/{studentId}/preview")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Preview a verified monthly student report before PDF download or WhatsApp dispatch")
    public ResponseEntity<MonthlyReportService.MonthlyReportPreviewDto> previewReport(
            @PathVariable UUID studentId,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String tutorRemarks,
            @RequestParam(required = false) String nextMonthGoals
    ) {
        return ResponseEntity.ok(reportService.previewAndSaveReport(studentId, month, tutorRemarks, nextMonthGoals));
    }

    @PostMapping("/generate-batch")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Generate batch or individual monthly student reports with optional WhatsApp dispatch")
    public ResponseEntity<List<MonthlyReportService.MonthlyReportPreviewDto>> generateBatch(
            @RequestBody MonthlyReportService.GenerateRequest req
    ) {
        return ResponseEntity.ok(reportService.generateBatchReports(req));
    }

    @PostMapping("/students/{studentId}/send-whatsapp")
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Send a generated monthly report to the student's parent via WhatsApp")
    public ResponseEntity<MonthlyReportService.MonthlyReportPreviewDto> sendWhatsApp(
            @PathVariable UUID studentId,
            @RequestParam(required = false) String month
    ) {
        return ResponseEntity.ok(reportService.sendReportWhatsApp(studentId, month));
    }

    @GetMapping(value = "/students/{studentId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Download branded Tamil-safe Monthly Student Academic Report PDF")
    public ResponseEntity<byte[]> downloadPdf(
            @PathVariable UUID studentId,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String tutorRemarks,
            @RequestParam(required = false) String nextMonthGoals
    ) {
        byte[] pdf = reportService.renderMonthlyReportPdf(studentId, month, tutorRemarks, nextMonthGoals);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"monthly-report-" + studentId + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
