package com.tutorflow.report.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.domain.HomeworkAssignment;
import com.tutorflow.academic.domain.HomeworkStatus;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.SessionUpdateEntry;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TutorRemark;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.HomeworkAssignmentRepository;
import com.tutorflow.academic.repository.HomeworkSubmissionRepository;
import com.tutorflow.academic.repository.SessionUpdateEntryRepository;
import com.tutorflow.academic.repository.SessionUpdateRepository;
import com.tutorflow.academic.repository.TestResultRepository;
import com.tutorflow.academic.repository.TutorRemarkRepository;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.config.SchedulerProperties;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.TamilTranslationService;
import com.tutorflow.report.domain.MonthlyStudentReport;
import com.tutorflow.report.repository.MonthlyStudentReportRepository;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Generates factual, branded Monthly Student PDF Reports in Tamil, English, or Tanglish
 * solely from verified database records, supports batch generation, and dispatches reports via WhatsApp.
 */
@Service
public class MonthlyReportService {

    private final MonthlyStudentReportRepository reportRepository;
    private final StudentService studentService;
    private final BatchService batchService;
    private final AttendanceRecordRepository attendanceRepository;
    private final SessionUpdateRepository sessionUpdateRepository;
    private final SessionUpdateEntryRepository sessionUpdateEntryRepository;
    private final HomeworkSubmissionRepository homeworkSubmissionRepository;
    private final HomeworkAssignmentRepository homeworkAssignmentRepository;
    private final TestResultRepository testResultRepository;
    private final AcademicTestRepository testRepository;
    private final TutorRemarkRepository remarkRepository;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final TamilTranslationService tamilTranslationService;
    private final SchedulerProperties schedulerProperties;
    private final Clock clock;

    public MonthlyReportService(
            MonthlyStudentReportRepository reportRepository,
            StudentService studentService,
            BatchService batchService,
            AttendanceRecordRepository attendanceRepository,
            SessionUpdateRepository sessionUpdateRepository,
            SessionUpdateEntryRepository sessionUpdateEntryRepository,
            HomeworkSubmissionRepository homeworkSubmissionRepository,
            HomeworkAssignmentRepository homeworkAssignmentRepository,
            TestResultRepository testResultRepository,
            AcademicTestRepository testRepository,
            TutorRemarkRepository remarkRepository,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            TamilTranslationService tamilTranslationService,
            SchedulerProperties schedulerProperties,
            Clock clock
    ) {
        this.reportRepository = reportRepository;
        this.studentService = studentService;
        this.batchService = batchService;
        this.attendanceRepository = attendanceRepository;
        this.sessionUpdateRepository = sessionUpdateRepository;
        this.sessionUpdateEntryRepository = sessionUpdateEntryRepository;
        this.homeworkSubmissionRepository = homeworkSubmissionRepository;
        this.homeworkAssignmentRepository = homeworkAssignmentRepository;
        this.testResultRepository = testResultRepository;
        this.testRepository = testRepository;
        this.remarkRepository = remarkRepository;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.tamilTranslationService = tamilTranslationService;
        this.schedulerProperties = schedulerProperties;
        this.clock = clock;
    }

    public record MonthlyReportPreviewDto(
            UUID studentId,
            String studentName,
            String admissionNumber,
            String grade,
            String batchName,
            String reportingMonth,
            String preferredLanguage,
            String centreName,
            int totalScheduledClasses,
            int presentDays,
            int absentDays,
            int approvedLeaveDays,
            int lateArrivals,
            BigDecimal attendancePercentage,
            List<String> attendanceDatesSummary,
            Map<String, Integer> unitTotals,
            List<String> subjectActivitiesSummary,
            int homeworkCompleted,
            int homeworkPending,
            List<String> examSummaries,
            String tutorRemarks,
            String nextMonthGoals,
            String deliveryStatus
    ) {
    }

    public record GenerateRequest(
            UUID studentId,
            UUID batchId,
            String reportingMonth,
            String tutorRemarks,
            String nextMonthGoals,
            boolean sendWhatsApp
    ) {
    }

    @Transactional
    public MonthlyReportPreviewDto previewAndSaveReport(
            UUID studentId,
            String reportingMonth,
            String tutorRemarks,
            String nextMonthGoals
    ) {
        TenantContext ctx = TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated context required."));
        return generateAndPersistInternal(ctx.tenantId(), ctx.userId(), studentId, reportingMonth, tutorRemarks, nextMonthGoals);
    }

    @Transactional
    public List<MonthlyReportPreviewDto> generateBatchReports(GenerateRequest req) {
        TenantContext ctx = TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated context required."));
        UUID tenantId = ctx.tenantId();
        List<UUID> targets = new ArrayList<>();
        if (req.studentId() != null) {
            targets.add(req.studentId());
        } else if (req.batchId() != null) {
            Set<UUID> enrolled = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, req.batchId());
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, enrolled);
            enrolled.stream()
                    .filter(id -> briefs.containsKey(id) && briefs.get(id).status() == StudentStatus.ACTIVE)
                    .forEach(targets::add);
        }

        List<MonthlyReportPreviewDto> out = new ArrayList<>(targets.size());
        for (UUID sId : targets) {
            MonthlyReportPreviewDto dto = generateAndPersistInternal(
                    tenantId, ctx.userId(), sId, req.reportingMonth(), req.tutorRemarks(), req.nextMonthGoals()
            );
            if (req.sendWhatsApp()) {
                dispatchReportViaWhatsAppInternal(tenantId, dto);
            }
            out.add(dto);
        }
        return out;
    }

    @Transactional
    public MonthlyReportPreviewDto sendReportWhatsApp(UUID studentId, String reportingMonth) {
        TenantContext ctx = TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated context required."));
        MonthlyReportPreviewDto dto = generateAndPersistInternal(
                ctx.tenantId(), ctx.userId(), studentId, reportingMonth, null, null
        );
        dispatchReportViaWhatsAppInternal(ctx.tenantId(), dto);
        return previewAndSaveReport(studentId, reportingMonth, null, null);
    }

    @Transactional(readOnly = true)
    public List<MonthlyReportPreviewDto> listMonthReports(String reportingMonth) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        String month = normalizeMonth(reportingMonth);
        return reportRepository.findByTenantIdAndReportingMonthOrderByCreatedAtDesc(tenantId, month).stream()
                .map(r -> generateAndPersistReadView(tenantId, r.getStudentId(), month, r))
                .toList();
    }

    @Transactional
    public byte[] renderMonthlyReportPdf(UUID studentId, String reportingMonth, String overrideRemarks, String overrideGoals) {
        TenantContext ctx = TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated context required."));
        MonthlyReportPreviewDto report = generateAndPersistInternal(
                ctx.tenantId(), ctx.userId(), studentId, reportingMonth, overrideRemarks, overrideGoals
        );
        return renderPdfBytes(report);
    }

    @Scheduled(cron = "${tutorflow.scheduler.monthly-reports-cron:0 0 9 1 * *}")
    public void scheduledMonthlyReportSweep() {
        if (!schedulerProperties.enabled()) {
            return;
        }
        YearMonth prevMonth = YearMonth.now(clock).minusMonths(1);
        for (TenantProfileDto centre : tenantService.listActiveCentres()) {
            for (StudentService.ReportStudentBrief sb : studentService.findAllStudentsSummaryForTenant(centre.id())) {
                if (sb.status() == StudentStatus.ACTIVE) {
                    generateAndPersistInternal(centre.id(), null, sb.studentId(), prevMonth.toString(), null, null);
                }
            }
        }
    }

    private MonthlyReportPreviewDto generateAndPersistInternal(
            UUID tenantId,
            UUID actorUserId,
            UUID studentId,
            String reportingMonth,
            String tutorRemarks,
            String nextMonthGoals
    ) {
        String month = normalizeMonth(reportingMonth);
        MonthlyStudentReport entity = reportRepository
                .findByTenantIdAndStudentIdAndReportingMonth(tenantId, studentId, month)
                .orElseGet(() -> {
                    MonthlyStudentReport fresh = new MonthlyStudentReport();
                    fresh.setTenantId(tenantId);
                    fresh.setStudentId(studentId);
                    fresh.setReportingMonth(month);
                    return fresh;
                });

        MonthlyReportPreviewDto computed = generateAndPersistReadView(tenantId, studentId, month, entity);

        entity.setPreferredLanguage(computed.preferredLanguage());
        entity.setAttendancePercentage(computed.attendancePercentage());
        entity.setTotalSums(computed.unitTotals().getOrDefault("sums", 0));
        entity.setTotalQuestions(computed.unitTotals().getOrDefault("questions", 0));
        entity.setTotalChapters(computed.unitTotals().getOrDefault("chapters", 0));
        if (StringUtils.hasText(tutorRemarks)) entity.setTutorRemarks(tutorRemarks.trim());
        if (StringUtils.hasText(nextMonthGoals)) entity.setNextMonthGoals(nextMonthGoals.trim());
        entity.setGeneratedByUserId(actorUserId);
        MonthlyStudentReport saved = reportRepository.save(entity);

        return new MonthlyReportPreviewDto(
                computed.studentId(), computed.studentName(), computed.admissionNumber(),
                computed.grade(), computed.batchName(), month, computed.preferredLanguage(),
                computed.centreName(), computed.totalScheduledClasses(), computed.presentDays(),
                computed.absentDays(), computed.approvedLeaveDays(), computed.lateArrivals(),
                computed.attendancePercentage(), computed.attendanceDatesSummary(), computed.unitTotals(),
                computed.subjectActivitiesSummary(), computed.homeworkCompleted(), computed.homeworkPending(),
                computed.examSummaries(), saved.getTutorRemarks() != null ? saved.getTutorRemarks() : computed.tutorRemarks(),
                saved.getNextMonthGoals(), saved.getDeliveryStatus()
        );
    }

    private MonthlyReportPreviewDto generateAndPersistReadView(
            UUID tenantId,
            UUID studentId,
            String month,
            MonthlyStudentReport savedEntity
    ) {
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Centre not found."));
        StudentDtos.StudentDto student = studentService.getStudent(studentId);
        YearMonth ym = YearMonth.parse(month);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();

        List<StudentDtos.MapItem> stuBatches = batchService.findBatchSummariesForStudent(tenantId, studentId);
        String batchLabel = stuBatches.isEmpty() ? "Individual"
                : stuBatches.stream().map(StudentDtos.MapItem::title).collect(Collectors.joining(", "));

        List<AttendanceRecord> att = attendanceRepository
                .findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(tenantId, studentId, start, end);
        int present = (int) att.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count();
        int absent = (int) att.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count();
        int leave = (int) att.stream().filter(r -> r.getStatus() == AttendanceStatus.LEAVE).count();
        int late = (int) att.stream().filter(r -> r.getStatus() == AttendanceStatus.LATE).count();
        int totalClasses = att.size();
        BigDecimal attPct = totalClasses == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf((present + late) * 100.0 / totalClasses).setScale(2, RoundingMode.HALF_UP);
        List<String> attDates = att.stream().limit(20)
                .map(r -> r.getSessionDate() + ": " + r.getStatus().name())
                .toList();

        // Daily Study entries for the month (strictly verified DB records)
        List<SessionUpdateEntry> studyEntries = sessionUpdateEntryRepository
                .findTop50ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        Set<UUID> suIds = studyEntries.stream().map(SessionUpdateEntry::getSessionUpdateId).collect(Collectors.toSet());
        Map<UUID, SessionUpdate> suMap = suIds.isEmpty()
                ? Map.of()
                : sessionUpdateRepository.findAllById(suIds).stream().collect(Collectors.toMap(SessionUpdate::getId, s -> s));

        Map<String, Integer> unitTotals = new LinkedHashMap<>();
        List<String> activityLines = new ArrayList<>();
        for (SessionUpdateEntry e : studyEntries) {
            SessionUpdate header = suMap.get(e.getSessionUpdateId());
            if (header != null && (header.getUpdateDate().isBefore(start) || header.getUpdateDate().isAfter(end))) {
                continue;
            }
            String datePrefix = header != null ? header.getUpdateDate().toString() : "";
            if (e.getActivities() != null && !e.getActivities().isEmpty()) {
                for (DailyStudyActivity a : e.getActivities()) {
                    if (a.quantity() != null && StringUtils.hasText(a.unit())) {
                        String u = a.unit().trim().toLowerCase();
                        unitTotals.merge(u, a.quantity(), Integer::sum);
                    }
                    activityLines.add(datePrefix + " • " + a.subject() + " - " + a.topic()
                            + (a.quantity() != null ? " (" + a.quantity() + " " + (a.unit() != null ? a.unit() : "") + ")" : ""));
                }
            } else {
                activityLines.add(datePrefix + " • " + e.getTopics() + ": " + e.getSessionCovered());
            }
        }

        // Homework summary
        List<HomeworkSubmission> hwSubs = homeworkSubmissionRepository
                .findTop100ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        int hwDone = (int) hwSubs.stream().filter(h -> h.getStatus() == HomeworkStatus.COMPLETED).count();
        int hwPending = hwSubs.size() - hwDone;

        // Exam results
        List<TestResult> results = testResultRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        Set<UUID> testIds = results.stream().map(TestResult::getTestId).collect(Collectors.toSet());
        Map<UUID, AcademicTest> tests = testIds.isEmpty()
                ? Map.of()
                : testRepository.findAllById(testIds).stream().collect(Collectors.toMap(AcademicTest::getId, t -> t));
        List<String> examSummaries = new ArrayList<>();
        for (TestResult r : results) {
            AcademicTest t = tests.get(r.getTestId());
            if (t == null || t.getTestDate().isBefore(start) || t.getTestDate().isAfter(end)) continue;
            examSummaries.add(t.getTestDate() + " • " + t.getSubjectName() + " (" + t.getTitle() + "): "
                    + (r.getMarksObtained() != null ? r.getMarksObtained() + "/" + t.getMaxMarks() + " (" + r.getPercentage() + "%)" : r.getAttendanceStatus()));
        }

        // Approved Tutor Remarks
        List<TutorRemark> remarks = remarkRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        String latestRemark = remarks.isEmpty() ? null : remarks.getFirst().getRemarkText();

        String prefLang = StringUtils.hasText(student.preferredLanguage()) ? student.preferredLanguage() : "en";
        return new MonthlyReportPreviewDto(
                studentId,
                student.fullName(),
                student.admissionNumber(),
                student.grade(),
                batchLabel,
                month,
                prefLang,
                centre.name(),
                totalClasses,
                present,
                absent,
                leave,
                late,
                attPct,
                attDates,
                unitTotals,
                activityLines,
                hwDone,
                hwPending,
                examSummaries,
                savedEntity.getTutorRemarks() != null ? savedEntity.getTutorRemarks() : latestRemark,
                savedEntity.getNextMonthGoals(),
                savedEntity.getDeliveryStatus()
        );
    }

    private void dispatchReportViaWhatsAppInternal(UUID tenantId, MonthlyReportPreviewDto r) {
        String enSummary = "Monthly Progress (" + r.reportingMonth() + ") for " + r.studentName()
                + ": Attendance " + r.presentDays() + "/" + r.totalScheduledClasses() + " (" + r.attendancePercentage() + "%)"
                + ", Homework Completed " + r.homeworkCompleted()
                + (StringUtils.hasText(r.nextMonthGoals()) ? ". Next Month Goals: " + r.nextMonthGoals() : "");
        String taSummary = tamilTranslationService.translateToTamil(enSummary);
        UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                tenantId,
                r.studentId(),
                "MONTHLY_REPORT",
                "MONTHLY_REPORT",
                "MONTHLY_REPORT_V1",
                "Monthly Academic Report",
                "{{1}} ({{2}}): {{3}}",
                List.of(r.centreName(), r.reportingMonth(), enSummary),
                List.of(r.centreName(), r.reportingMonth(), taSummary),
                "MONTHLY_STUDENT_REPORT",
                r.studentId()
        ));
        NotificationWorkerService.ImmediateDispatchResult res = workerService.processOutboxEventAndDeliverNow(outboxId);
        reportRepository.findByTenantIdAndStudentIdAndReportingMonth(tenantId, r.studentId(), r.reportingMonth())
                .ifPresent(entity -> {
                    entity.setNotificationId(res.notificationId());
                    entity.setDeliveryStatus(res.sent() ? "SENT" : (res.queuedForRetry() ? "QUEUED" : "FAILED"));
                    reportRepository.save(entity);
                });
    }

    public byte[] renderPdfBytes(MonthlyReportPreviewDto r) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 28, 28, 30, 30);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            BaseFont unicode = PdfReportExporter.loadTamilOrUnicodeBaseFont();
            Font hFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, Color.WHITE);
            Font subHFont = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, new Color(224, 231, 255));
            Font secFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, new Color(79, 70, 229));
            Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, new Color(15, 23, 42));

            PdfPTable banner = new PdfPTable(1);
            banner.setWidthPercentage(100);
            PdfPCell cell = new PdfPCell();
            cell.setBackgroundColor(new Color(15, 39, 68));
            cell.setPadding(12);
            cell.setBorder(Rectangle.NO_BORDER);
            String titleLine = "ta".equalsIgnoreCase(r.preferredLanguage())
                    ? r.centreName() + " — மாதாந்திர கல்வி அறிக்கை (" + r.reportingMonth() + ")"
                    : r.centreName() + " — Monthly Academic Report (" + r.reportingMonth() + ")";
            cell.addElement(PdfReportExporter.processMixedText(titleLine, hFont, unicode));
            cell.addElement(PdfReportExporter.processMixedText(
                    "Student: " + r.studentName() + " (#" + r.admissionNumber() + ") | Std " + r.grade() + " | Batch: " + r.batchName(),
                    subHFont, unicode));
            banner.addCell(cell);
            banner.setSpacingAfter(10f);
            doc.add(banner);

            doc.add(new Paragraph(PdfReportExporter.processMixedText(
                    "ta".equalsIgnoreCase(r.preferredLanguage()) ? "1. வருகை விவரம் (Attendance Summary)" : "1. Attendance Summary",
                    secFont, unicode)));
            doc.add(new Paragraph(PdfReportExporter.processMixedText(
                    "Scheduled: " + r.totalScheduledClasses() + " | Present: " + r.presentDays()
                            + " | Absent: " + r.absentDays() + " | Leave: " + r.approvedLeaveDays()
                            + " | Late: " + r.lateArrivals() + " | Attendance %: " + r.attendancePercentage() + "%",
                    bodyFont, unicode)));

            doc.add(new Paragraph(PdfReportExporter.processMixedText(
                    "\n2. Daily Study History (Verified Logs Only)", secFont, unicode)));
            if (!r.unitTotals().isEmpty()) {
                String totalsLine = r.unitTotals().entrySet().stream()
                        .map(e -> e.getKey() + ": " + e.getValue())
                        .collect(Collectors.joining("  |  "));
                doc.add(new Paragraph(PdfReportExporter.processMixedText("Activity Totals (by unit): " + totalsLine, bodyFont, unicode)));
            }
            if (r.subjectActivitiesSummary().isEmpty()) {
                doc.add(new Paragraph(PdfReportExporter.processMixedText("No daily study records logged for this month.", bodyFont, unicode)));
            } else {
                for (String line : r.subjectActivitiesSummary().stream().limit(25).toList()) {
                    doc.add(new Paragraph(PdfReportExporter.processMixedText("• " + line, bodyFont, unicode)));
                }
            }

            doc.add(new Paragraph(PdfReportExporter.processMixedText(
                    "\n3. Homework & Examinations", secFont, unicode)));
            doc.add(new Paragraph(PdfReportExporter.processMixedText(
                    "Homework Completed: " + r.homeworkCompleted() + " | Pending: " + r.homeworkPending(),
                    bodyFont, unicode)));
            if (r.examSummaries().isEmpty()) {
                doc.add(new Paragraph(PdfReportExporter.processMixedText("No examinations held during this month.", bodyFont, unicode)));
            } else {
                for (String ex : r.examSummaries()) {
                    doc.add(new Paragraph(PdfReportExporter.processMixedText("• " + ex, bodyFont, unicode)));
                }
            }

            if (StringUtils.hasText(r.tutorRemarks())) {
                doc.add(new Paragraph(PdfReportExporter.processMixedText("\n4. Tutor Remarks", secFont, unicode)));
                doc.add(new Paragraph(PdfReportExporter.processMixedText(r.tutorRemarks(), bodyFont, unicode)));
            }
            if (StringUtils.hasText(r.nextMonthGoals())) {
                doc.add(new Paragraph(PdfReportExporter.processMixedText("\n5. Next Month Academic Goals", secFont, unicode)));
                doc.add(new Paragraph(PdfReportExporter.processMixedText(r.nextMonthGoals(), bodyFont, unicode)));
            }

            doc.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to render monthly PDF report.");
        }
    }

    private String normalizeMonth(String m) {
        if (!StringUtils.hasText(m)) {
            return YearMonth.now(clock).toString();
        }
        return YearMonth.parse(m.trim()).toString();
    }
}
