package com.tutorflow.academic.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.AnnouncementCategory;
import com.tutorflow.academic.domain.AnnouncementScope;
import com.tutorflow.academic.domain.GradingPolicy;
import com.tutorflow.academic.domain.TestAttendanceStatus;
import com.tutorflow.academic.service.AcademicDtos;
import com.tutorflow.academic.service.AcademicService;
import com.tutorflow.academic.service.AnnouncementReminderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RBAC-enforced Sprint 9 controllers for academics (subjects, tests, marks revisions, analytics,
 * tutor remarks, AI drafts + human approval gate) and announcements/scheduled reminders.
 */
@RestController
@Tag(name = "Academics, AI & Announcements", description = "Tests, mark revisions, progress analytics, AI draft review gate, announcements & reminders")
public class AcademicAndAnnouncementController {

    private final AcademicService academicService;
    private final AnnouncementReminderService announcementService;

    public AcademicAndAnnouncementController(
            AcademicService academicService,
            AnnouncementReminderService announcementService
    ) {
        this.academicService = academicService;
        this.announcementService = announcementService;
    }

    // --- Subjects & Tests ---

    @GetMapping("/api/v1/academics/subjects")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List centre subjects")
    public ResponseEntity<List<AcademicDtos.SubjectDto>> listSubjects() {
        return ResponseEntity.ok(academicService.listSubjects());
    }

    @PostMapping("/api/v1/academics/subjects")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Create academic subject")
    public ResponseEntity<AcademicDtos.SubjectDto> createSubject(@Valid @RequestBody CreateSubjectRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(academicService.createSubject(req.code(), req.name()));
    }

    @GetMapping("/api/v1/academics/tests")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List tests scoped to centre or assigned batches")
    public ResponseEntity<List<AcademicDtos.TestDto>> listTests(@RequestParam(required = false) UUID batchId) {
        return ResponseEntity.ok(academicService.listTests(batchId));
    }

    @PostMapping("/api/v1/academics/tests")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Create test with subject, max marks, and grading policy")
    public ResponseEntity<AcademicDtos.TestDto> createTest(@Valid @RequestBody CreateTestRequest req) {
        AcademicDtos.TestDto created = academicService.createTest(new AcademicService.CreateTestCommand(
                req.batchId(),
                req.subjectId(),
                req.subjectName(),
                req.title(),
                req.testDate(),
                req.maxMarks(),
                req.passingMarks(),
                req.gradingPolicy(),
                Boolean.TRUE.equals(req.publishImmediately())
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/api/v1/academics/tests/{testId}")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Update test metadata, subject, grading rules, or publish status")
    public ResponseEntity<AcademicDtos.TestDto> updateTest(
            @PathVariable UUID testId,
            @RequestBody UpdateTestRequest req
    ) {
        return ResponseEntity.ok(academicService.updateTest(testId, new AcademicService.UpdateTestCommand(
                req.subjectId(),
                req.subjectName(),
                req.title(),
                req.testDate(),
                req.maxMarks(),
                req.passingMarks(),
                req.gradingPolicy(),
                Boolean.TRUE.equals(req.publish())
        )));
    }

    @PostMapping("/api/v1/academics/tests/{testId}/cancel")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Cancel a test (blocks further result recording)")
    public ResponseEntity<AcademicDtos.TestDto> cancelTest(
            @PathVariable UUID testId,
            @Valid @RequestBody CancelTestRequest req
    ) {
        return ResponseEntity.ok(academicService.cancelTest(testId, req.reason()));
    }

    @GetMapping("/api/v1/academics/tests/{testId}/results")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "List recorded test results")
    public ResponseEntity<List<AcademicDtos.TestResultDto>> listTestResults(@PathVariable UUID testId) {
        return ResponseEntity.ok(academicService.listTestResults(testId));
    }

    @PutMapping("/api/v1/academics/tests/{testId}/results")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Record initial test scores or revise published results with mandatory audit reason")
    public ResponseEntity<List<AcademicDtos.TestResultDto>> recordOrReviseResults(
            @PathVariable UUID testId,
            @Valid @RequestBody RecordResultsRequest req
    ) {
        List<AcademicService.ResultEntryCommand> entries = req.entries().stream()
                .map(e -> new AcademicService.ResultEntryCommand(
                        e.studentId(),
                        e.attendanceStatus() != null ? e.attendanceStatus() : TestAttendanceStatus.APPEARED,
                        e.marksObtained(),
                        e.remarks(),
                        e.revisionReason()
                ))
                .toList();
        return ResponseEntity.ok(academicService.recordOrReviseResults(
                testId,
                Boolean.TRUE.equals(req.publishTest()),
                req.notifyParents(),
                entries
        ));
    }

    @PostMapping("/api/v1/academics/tests/{testId}/notify-results")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI')")
    @Operation(summary = "Send published test results to eligible parents via WhatsApp outbox")
    public ResponseEntity<AcademicDtos.TestResultNotificationSummary> notifyPublishedResults(
            @PathVariable UUID testId
    ) {
        return ResponseEntity.ok(academicService.notifyPublishedTestResults(testId));
    }

    @GetMapping("/api/v1/academics/tests/{testId}/revisions")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI')")
    @Operation(summary = "List immutable revision audit trail for post-publish mark edits")
    public ResponseEntity<List<AcademicDtos.TestResultRevisionDto>> listTestRevisions(@PathVariable UUID testId) {
        return ResponseEntity.ok(academicService.listTestRevisions(testId));
    }

    @GetMapping("/api/v1/academics/analytics")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('REPORTS_VIEW_ALL') or hasAuthority('REPORTS_VIEW_ASSIGNED')")
    @Operation(summary = "Generate cohort and student progress analytics grounded in test and attendance records")
    public ResponseEntity<AcademicDtos.AcademicAnalyticsDto> analytics(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID studentId
    ) {
        return ResponseEntity.ok(academicService.getAnalytics(batchId, studentId));
    }

    // --- Tutor Remarks & Guardrailed AI Review Gate ---

    @GetMapping("/api/v1/academics/remarks")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('STUDENT_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "List tutor remarks and AI drafts")
    public ResponseEntity<List<AcademicDtos.TutorRemarkDto>> listRemarks(
            @RequestParam(required = false) UUID studentId,
            @RequestParam(defaultValue = "false") boolean approvedParentOnly
    ) {
        return ResponseEntity.ok(academicService.listRemarks(studentId, approvedParentOnly));
    }

    @PostMapping("/api/v1/academics/remarks")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Create manual tutor remark")
    public ResponseEntity<AcademicDtos.TutorRemarkDto> createManualRemark(@Valid @RequestBody CreateRemarkRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(academicService.createManualRemark(
                req.studentId(),
                req.batchId(),
                req.remarkText(),
                Boolean.TRUE.equals(req.publishImmediately())
        ));
    }

    @PostMapping("/api/v1/academics/remarks/ai-draft")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI')")
    @Operation(summary = "Generate a data-grounded AI summary draft (never auto-published; requires human approval)")
    public ResponseEntity<AcademicDtos.TutorRemarkDto> generateAiDraft(@Valid @RequestBody GenerateAiDraftRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(academicService.generateAiDraftRemark(
                req.studentId(),
                req.batchId()
        ));
    }

    @PostMapping("/api/v1/academics/remarks/{remarkId}/review")
    @PreAuthorize("hasAuthority('ACADEMICS_APPROVE_AI') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Approve or reject a remark/AI draft (AI drafts enforce ACADEMICS_APPROVE_AI permission)")
    public ResponseEntity<AcademicDtos.TutorRemarkDto> reviewRemark(
            @PathVariable UUID remarkId,
            @Valid @RequestBody ReviewRemarkRequest req
    ) {
        return ResponseEntity.ok(academicService.reviewRemark(
                remarkId,
                req.approve(),
                req.editedRemarkText(),
                req.rejectionReason()
        ));
    }

    @PostMapping("/api/v1/academics/remarks/{remarkId}/send-parent")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ACADEMICS_APPROVE_AI')")
    @Operation(summary = "Deliver an approved remark to parent via WhatsApp (blocks unapproved AI drafts)")
    public ResponseEntity<AcademicDtos.TutorRemarkDto> sendRemarkToParent(@PathVariable UUID remarkId) {
        return ResponseEntity.ok(academicService.sendRemarkToParent(remarkId));
    }

    // --- Announcements & Multi-Category Scheduled Reminders ---

    @GetMapping("/api/v1/announcements")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('BATCH_MANAGE') or hasAuthority('ACADEMICS_MANAGE') or hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List announcements with per-student delivery & skip-reason breakdown")
    public ResponseEntity<List<AcademicDtos.AnnouncementDto>> listAnnouncements() {
        return ResponseEntity.ok(announcementService.listAnnouncements());
    }

    @PostMapping("/api/v1/announcements")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('BATCH_MANAGE') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Schedule or dispatch centre-wide/batch announcement with opt-out, inactive filtering, and duplicate idempotency")
    public ResponseEntity<AcademicDtos.AnnouncementDto> createAnnouncement(
            @Valid @RequestBody CreateAnnouncementRequest req
    ) {
        AcademicDtos.AnnouncementDto created = announcementService.createOrDispatchAnnouncement(
                new AnnouncementReminderService.CreateAnnouncementCommand(
                        req.title(),
                        req.messageBody(),
                        req.audienceScope(),
                        req.batchId(),
                        req.category(),
                        req.scheduledFor(),
                        req.idempotencyKey(),
                        req.studentIds(),
                        req.dispatchNow() == null || req.dispatchNow()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/api/v1/announcements/dispatch-due")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('BATCH_MANAGE') or hasAuthority('ACADEMICS_MANAGE')")
    @Operation(summary = "Dispatch scheduled announcements whose scheduled_for timestamp is due")
    public ResponseEntity<AcademicDtos.AnnouncementDispatchSummary> dispatchDueAnnouncements() {
        return ResponseEntity.ok(announcementService.dispatchDueScheduledAnnouncementsForCurrentTenant());
    }

    @GetMapping("/api/v1/announcements/reminders")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('BATCH_MANAGE') or hasAuthority('ACADEMICS_MANAGE') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "List scheduled multi-category reminders")
    public ResponseEntity<List<AcademicDtos.ScheduledReminderDto>> listReminders() {
        return ResponseEntity.ok(announcementService.listScheduledReminders());
    }

    @PostMapping("/api/v1/announcements/reminders/evaluate")
    @PreAuthorize("hasAuthority('CENTRE_MANAGE') or hasAuthority('BATCH_MANAGE') or hasAuthority('ACADEMICS_MANAGE') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Evaluate and idempotently dispatch reminders for upcoming tests, pending attendance, classes & unresolved fees")
    public ResponseEntity<AcademicDtos.ReminderEvaluationResult> evaluateReminders(
            @RequestParam(required = false) LocalDate targetDate
    ) {
        return ResponseEntity.ok(announcementService.evaluateAndDispatchReminders(targetDate));
    }

    // --- Request Records ---

    public record CreateSubjectRequest(String code, @NotBlank String name) {
    }

    public record CreateTestRequest(
            @NotNull UUID batchId,
            UUID subjectId,
            String subjectName,
            @NotBlank String title,
            @NotNull LocalDate testDate,
            @NotNull BigDecimal maxMarks,
            BigDecimal passingMarks,
            GradingPolicy gradingPolicy,
            Boolean publishImmediately
    ) {
    }

    public record UpdateTestRequest(
            UUID subjectId,
            String subjectName,
            String title,
            LocalDate testDate,
            BigDecimal maxMarks,
            BigDecimal passingMarks,
            GradingPolicy gradingPolicy,
            Boolean publish
    ) {
    }

    public record CancelTestRequest(@NotBlank String reason) {
    }

    public record ResultEntryRequest(
            @NotNull UUID studentId,
            TestAttendanceStatus attendanceStatus,
            BigDecimal marksObtained,
            String remarks,
            String revisionReason
    ) {
    }

    public record RecordResultsRequest(
            Boolean publishTest,
            Boolean notifyParents,
            @NotEmpty @Valid List<ResultEntryRequest> entries
    ) {
    }

    public record CreateRemarkRequest(
            @NotNull UUID studentId,
            UUID batchId,
            @NotBlank String remarkText,
            Boolean publishImmediately
    ) {
    }

    public record GenerateAiDraftRequest(
            @NotNull UUID studentId,
            UUID batchId
    ) {
    }

    public record ReviewRemarkRequest(
            boolean approve,
            String editedRemarkText,
            String rejectionReason
    ) {
    }

    public record CreateAnnouncementRequest(
            @NotBlank String title,
            @NotBlank String messageBody,
            @NotNull AnnouncementScope audienceScope,
            UUID batchId,
            AnnouncementCategory category,
            Instant scheduledFor,
            String idempotencyKey,
            List<UUID> studentIds,
            Boolean dispatchNow
    ) {
    }
}
