package com.tutorflow.dashboard.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.Announcement;
import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.AnnouncementRepository;
import com.tutorflow.academic.repository.SessionUpdateRepository;
import com.tutorflow.academic.service.AcademicService;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.Payment;
import com.tutorflow.fee.domain.VerificationStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.PaymentRepository;
import com.tutorflow.fee.service.FeeBillingService;
import com.tutorflow.fee.service.FeeDtos;
import com.tutorflow.notification.service.NotificationDtos;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.student.domain.Student;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.repository.StudentRepository;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.service.TimetableDtos;
import com.tutorflow.timetable.service.TimetableService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates live tenant-wide metrics, chart series, and today's activities for Admin Mode,
 * and strictly assigned-scope metrics for Tutor Mode.
 */
@Service
public class DashboardService {

    private static final DateTimeFormatter SHORT_DAY_FMT = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_MONTH_FMT = DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH);

    private final TenantService tenantService;
    private final StudentRepository studentRepository;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final TimetableService timetableService;
    private final FeeBillingService feeBillingService;
    private final FeeInvoiceRepository feeInvoiceRepository;
    private final PaymentRepository paymentRepository;
    private final AttendanceRecordRepository attendanceRecordRepository;
    private final SessionUpdateRepository sessionUpdateRepository;
    private final AcademicTestRepository academicTestRepository;
    private final AnnouncementRepository announcementRepository;
    private final NotificationService notificationService;
    private final AcademicService academicService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public DashboardService(
            TenantService tenantService,
            StudentRepository studentRepository,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            TimetableService timetableService,
            FeeBillingService feeBillingService,
            FeeInvoiceRepository feeInvoiceRepository,
            PaymentRepository paymentRepository,
            AttendanceRecordRepository attendanceRecordRepository,
            SessionUpdateRepository sessionUpdateRepository,
            AcademicTestRepository academicTestRepository,
            AnnouncementRepository announcementRepository,
            NotificationService notificationService,
            AcademicService academicService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.tenantService = tenantService;
        this.studentRepository = studentRepository;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.timetableService = timetableService;
        this.feeBillingService = feeBillingService;
        this.feeInvoiceRepository = feeInvoiceRepository;
        this.paymentRepository = paymentRepository;
        this.attendanceRecordRepository = attendanceRecordRepository;
        this.sessionUpdateRepository = sessionUpdateRepository;
        this.academicTestRepository = academicTestRepository;
        this.announcementRepository = announcementRepository;
        this.notificationService = notificationService;
        this.academicService = academicService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminDashboardDto getAdminDashboard() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        ZoneId zone = ZoneId.of(centre.timezone());
        LocalDate today = todayInZone(centre.timezone());
        YearMonth currentMonth = YearMonth.from(today);

        List<Student> allStudents = studentRepository.findByTenantIdOrderByFullNameAsc(tenantId);
        long totalStudents = allStudents.size();
        long activeStudents = allStudents.stream().filter(s -> s.getStatus() == StudentStatus.ACTIVE).count();
        long inactiveStudents = allStudents.stream().filter(s -> s.getStatus() == StudentStatus.INACTIVE).count();
        long archivedStudents = allStudents.stream().filter(s -> s.getStatus() == StudentStatus.ARCHIVED).count();

        List<BatchDtos.BatchDto> allBatches = batchService
                .listBatches(null, null, null, null, null, 0, 100)
                .items();

        long activeBatches = allBatches.stream().filter(b -> b.status() == BatchStatus.ACTIVE).count();
        long inactiveBatches = allBatches.stream().filter(b -> b.status() == BatchStatus.INACTIVE).count();
        List<BatchDtos.BatchDto> unassignedBatches = allBatches.stream()
                .filter(b -> b.status() == BatchStatus.ACTIVE && b.assignedTutor() == null)
                .toList();
        int totalActiveEnrollments = allBatches.stream().mapToInt(BatchDtos.BatchDto::activeEnrollmentCount).sum();

        int activeTutorsCount = tutorDirectoryService.listTutors(TutorStatus.ACTIVE).size();

        List<TimetableDtos.ClassSessionDto> sessionsWindow = timetableService.listSessions(
                null,
                null,
                null,
                today.minusDays(13),
                today.plusDays(7),
                null
        );

        List<TimetableDtos.ClassSessionDto> todayClasses = sessionsWindow.stream()
                .filter(s -> today.equals(s.sessionDate()) && s.status() != SessionStatus.CANCELLED)
                .toList();

        List<TimetableDtos.ClassSessionDto> upcomingClasses = sessionsWindow.stream()
                .filter(s -> s.sessionDate().isAfter(today) && s.status() == SessionStatus.SCHEDULED)
                .limit(10)
                .toList();

        long pendingAttendanceCount = sessionsWindow.stream()
                .filter(s -> !s.sessionDate().isAfter(today)
                        && s.status() == SessionStatus.SCHEDULED
                        && !s.attendanceFinalized())
                .count();

        List<AuditRecorder.AuditLogView> recentActivity = auditRecorder
                .findTenantAuditLogs(tenantId, 0, 8)
                .items();

        FeeDtos.FeeDashboardSummary feeSummary = feeBillingService.computeDashboardSummary(tenantId);
        NotificationDtos.DeliveryStatusCounts notifCounts = notificationService.computeStatusCounts(tenantId);
        int queuedAlerts = (int) (notifCounts.pending() + notifCounts.queued());

        List<AttendanceRecord> windowAttendance = attendanceRecordRepository
                .findByTenantIdAndSessionDateBetweenOrderBySessionDateAscCreatedAtAsc(
                        tenantId,
                        today.minusDays(13),
                        today
                );
        List<SessionUpdate> recentSessionUpdates = sessionUpdateRepository
                .findTop30ByTenantIdOrderByUpdateDateDescCreatedAtDesc(tenantId);
        List<FeeInvoice> allInvoices = feeInvoiceRepository
                .findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId);
        List<Payment> allPayments = paymentRepository
                .findByTenantIdOrderByPaymentDateDescCreatedAtDesc(tenantId);
        List<AcademicTest> allTests = academicTestRepository
                .findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId);
        List<Announcement> allAnnouncements = announcementRepository
                .findByTenantIdOrderByScheduledForDescCreatedAtDesc(tenantId);

        LiveMetrics liveMetrics = buildLiveMetrics(
                today,
                currentMonth,
                zone,
                todayClasses,
                pendingAttendanceCount,
                windowAttendance,
                recentSessionUpdates,
                allInvoices,
                allTests,
                allAnnouncements,
                notifCounts,
                feeSummary
        );

        DashboardCharts charts = buildCharts(
                today,
                currentMonth,
                allStudents,
                allBatches,
                sessionsWindow,
                windowAttendance,
                recentSessionUpdates,
                allInvoices,
                allPayments
        );

        return new AdminDashboardDto(
                new CentreSummary(centre.id(), centre.code(), centre.name(), centre.currencyCode(), centre.timezone()),
                new StudentStats(totalStudents, activeStudents, inactiveStudents, archivedStudents),
                new BatchStats(
                        allBatches.size(),
                        activeBatches,
                        inactiveBatches,
                        unassignedBatches.size(),
                        totalActiveEnrollments
                ),
                new TutorStats(activeTutorsCount, todayClasses.size(), pendingAttendanceCount),
                todayClasses,
                upcomingClasses,
                unassignedBatches,
                new AdminHooks(
                        new AttendanceHook("Live", pendingAttendanceCount, todayClasses.size(), true),
                        new FeeHook("Live", centre.currencyCode(), feeSummary.pendingInvoicesCount(), feeSummary.overdueAmount(), true),
                        new NotificationHook("Live", queuedAlerts, true)
                ),
                recentActivity,
                liveMetrics,
                charts
        );
    }

    private LiveMetrics buildLiveMetrics(
            LocalDate today,
            YearMonth currentMonth,
            ZoneId zone,
            List<TimetableDtos.ClassSessionDto> todayClasses,
            long pendingAttendanceCount,
            List<AttendanceRecord> windowAttendance,
            List<SessionUpdate> recentSessionUpdates,
            List<FeeInvoice> allInvoices,
            List<AcademicTest> allTests,
            List<Announcement> allAnnouncements,
            NotificationDtos.DeliveryStatusCounts notifCounts,
            FeeDtos.FeeDashboardSummary feeSummary
    ) {
        List<AttendanceRecord> todayAtt = windowAttendance.stream()
                .filter(a -> today.equals(a.getSessionDate()))
                .toList();
        long todayPresent = todayAtt.stream().filter(a -> a.getStatus() == AttendanceStatus.PRESENT).count();
        long todayAbsent = todayAtt.stream().filter(a -> a.getStatus() == AttendanceStatus.ABSENT).count();
        long todayLate = todayAtt.stream().filter(a -> a.getStatus() == AttendanceStatus.LATE).count();
        long todayLeave = todayAtt.stream().filter(a -> a.getStatus() == AttendanceStatus.LEAVE).count();

        String monthStr = currentMonth.toString();
        BigDecimal monthlyExpected = BigDecimal.ZERO;
        BigDecimal monthlyCollected = BigDecimal.ZERO;
        BigDecimal monthlyPending = BigDecimal.ZERO;
        for (FeeInvoice inv : allInvoices) {
            if (monthStr.equals(inv.getBillingMonth()) && inv.getStatus() != InvoiceStatus.VOID) {
                monthlyExpected = monthlyExpected.add(nonNull(inv.getTotalAmount()));
                BigDecimal netPaid = nonNull(inv.getPaidAmount()).subtract(nonNull(inv.getRefundedAmount()));
                if (netPaid.compareTo(BigDecimal.ZERO) > 0) {
                    monthlyCollected = monthlyCollected.add(netPaid);
                }
                monthlyPending = monthlyPending.add(nonNull(inv.getBalanceAmount()));
            }
        }

        Set<UUID> batchesWithStudyToday = recentSessionUpdates.stream()
                .filter(u -> today.equals(u.getUpdateDate()) && u.getBatchId() != null)
                .map(SessionUpdate::getBatchId)
                .collect(Collectors.toSet());
        long pendingDailyStudy = todayClasses.stream()
                .filter(c -> !batchesWithStudyToday.contains(c.batchId()))
                .count();

        long upcomingExams = allTests.stream()
                .filter(t -> t.getStatus() != TestStatus.CANCELLED
                        && !t.getTestDate().isBefore(today)
                        && !t.getTestDate().isAfter(today.plusDays(14)))
                .count();

        Instant sevenDaysAgo = today.minusDays(7).atStartOfDay(zone).toInstant();
        long recentAnnouncements = allAnnouncements.stream()
                .filter(a -> a.getCreatedAt() != null && !a.getCreatedAt().isBefore(sevenDaysAgo))
                .count();

        long pendingParentComms = notifCounts.pending() + notifCounts.queued();
        long failedWhatsApp = notifCounts.failed();

        return new LiveMetrics(
                todayPresent,
                todayAbsent,
                todayLate,
                todayLeave,
                scaleMoney(monthlyExpected),
                scaleMoney(monthlyCollected),
                scaleMoney(monthlyPending),
                pendingDailyStudy,
                upcomingExams,
                pendingParentComms,
                failedWhatsApp,
                recentAnnouncements,
                feeSummary.pendingInvoicesCount(),
                pendingAttendanceCount
        );
    }

    private DashboardCharts buildCharts(
            LocalDate today,
            YearMonth currentMonth,
            List<Student> allStudents,
            List<BatchDtos.BatchDto> allBatches,
            List<TimetableDtos.ClassSessionDto> sessionsWindow,
            List<AttendanceRecord> windowAttendance,
            List<SessionUpdate> recentSessionUpdates,
            List<FeeInvoice> allInvoices,
            List<Payment> allPayments
    ) {
        // 1. Attendance trends (last 7 days)
        Map<LocalDate, List<AttendanceRecord>> attByDate = windowAttendance.stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getSessionDate));
        List<AttendanceTrendPoint> attendanceTrend = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            List<AttendanceRecord> recs = attByDate.getOrDefault(d, List.of());
            long present = recs.stream()
                    .filter(r -> r.getStatus() == AttendanceStatus.PRESENT || r.getStatus() == AttendanceStatus.LATE)
                    .count();
            int total = recs.size();
            double rate = total > 0 ? roundOneDecimal((present * 100.0) / total) : 0.0;
            attendanceTrend.add(new AttendanceTrendPoint(d.format(SHORT_DAY_FMT), rate, present, total));
        }

        // 2 & 6. Monthly fee collection + Monthly income vs expenses (last 6 months)
        List<MonthlyFeePoint> monthlyFeeCollection = new ArrayList<>();
        List<IncomeExpensePoint> monthlyIncomeExpenses = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = currentMonth.minusMonths(i);
            String ymStr = ym.toString();
            String label = ym.format(SHORT_MONTH_FMT);

            BigDecimal expected = BigDecimal.ZERO;
            BigDecimal collectedFromInvoices = BigDecimal.ZERO;
            for (FeeInvoice inv : allInvoices) {
                if (ymStr.equals(inv.getBillingMonth()) && inv.getStatus() != InvoiceStatus.VOID) {
                    expected = expected.add(nonNull(inv.getTotalAmount()));
                    collectedFromInvoices = collectedFromInvoices.add(
                            nonNull(inv.getPaidAmount()).subtract(nonNull(inv.getRefundedAmount())).max(BigDecimal.ZERO)
                    );
                }
            }

            BigDecimal cashFlowIn = BigDecimal.ZERO;
            for (Payment p : allPayments) {
                if (p.getVerificationStatus() == VerificationStatus.VERIFIED
                        && YearMonth.from(p.getPaymentDate()).equals(ym)) {
                    cashFlowIn = cashFlowIn.add(nonNull(p.getAmount()));
                }
            }
            BigDecimal collected = cashFlowIn.compareTo(BigDecimal.ZERO) > 0 ? cashFlowIn : collectedFromInvoices;
            monthlyFeeCollection.add(new MonthlyFeePoint(label, expected.doubleValue(), collected.doubleValue()));
            monthlyIncomeExpenses.add(new IncomeExpensePoint(label, collected.doubleValue(), 0.0));
        }

        // 3. Student admission trends (last 6 months)
        Map<YearMonth, Long> admissionsByMonth = new LinkedHashMap<>();
        for (int i = 5; i >= 0; i--) {
            admissionsByMonth.put(currentMonth.minusMonths(i), 0L);
        }
        for (Student s : allStudents) {
            if (s.getJoiningDate() != null) {
                YearMonth jm = YearMonth.from(s.getJoiningDate());
                if (admissionsByMonth.containsKey(jm)) {
                    admissionsByMonth.put(jm, admissionsByMonth.get(jm) + 1);
                }
            }
        }
        List<AdmissionTrendPoint> admissionTrend = admissionsByMonth.entrySet().stream()
                .map(e -> new AdmissionTrendPoint(e.getKey().format(SHORT_MONTH_FMT), e.getValue()))
                .toList();

        // 4. Batch-wise attendance (top 6 active batches over last 14 days)
        Map<UUID, List<AttendanceRecord>> attByBatch = windowAttendance.stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getBatchId));
        List<BatchAttendancePoint> batchAttendance = allBatches.stream()
                .filter(b -> b.status() == BatchStatus.ACTIVE)
                .limit(6)
                .map(b -> {
                    List<AttendanceRecord> recs = attByBatch.getOrDefault(b.id(), List.of());
                    long present = recs.stream()
                            .filter(r -> r.getStatus() == AttendanceStatus.PRESENT || r.getStatus() == AttendanceStatus.LATE)
                            .count();
                    int total = recs.size();
                    double rate = total > 0 ? roundOneDecimal((present * 100.0) / total) : 0.0;
                    return new BatchAttendancePoint(b.name(), rate, present, total);
                })
                .toList();

        // 5. Daily study submission completion (last 7 days)
        Map<LocalDate, Long> sessionsByDay = sessionsWindow.stream()
                .filter(s -> s.status() != SessionStatus.CANCELLED)
                .collect(Collectors.groupingBy(TimetableDtos.ClassSessionDto::sessionDate, Collectors.counting()));
        Map<LocalDate, Long> updatesByDay = recentSessionUpdates.stream()
                .collect(Collectors.groupingBy(SessionUpdate::getUpdateDate, Collectors.counting()));
        List<DailyStudyPoint> dailyStudyCompletion = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            long totalSessions = sessionsByDay.getOrDefault(d, 0L);
            long submitted = Math.min(totalSessions, updatesByDay.getOrDefault(d, 0L));
            if (totalSessions == 0 && updatesByDay.getOrDefault(d, 0L) > 0) {
                submitted = updatesByDay.get(d);
            }
            double pct = totalSessions > 0 ? roundOneDecimal((submitted * 100.0) / totalSessions) : (submitted > 0 ? 100.0 : 0.0);
            dailyStudyCompletion.add(new DailyStudyPoint(d.format(SHORT_DAY_FMT), totalSessions, submitted, pct));
        }

        return new DashboardCharts(
                attendanceTrend,
                monthlyFeeCollection,
                admissionTrend,
                batchAttendance,
                dailyStudyCompletion,
                monthlyIncomeExpenses
        );
    }

    @Transactional(readOnly = true)
    public TutorDashboardDto getTutorDashboard() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());

        UUID callerTutorId = batchService.resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
        BatchDtos.TutorDto tutorProfile = callerTutorId != null
                ? tutorDirectoryService.mapTutorsByUserId(tenantId).get(ctx.userId())
                : null;

        List<BatchDtos.BatchDto> assignedBatches = callerTutorId != null
                ? batchService.listBatches(null, BatchStatus.ACTIVE, null, null, "ASSIGNED", 0, 100).items()
                : List.of();

        int assignedStudentCount = callerTutorId != null
                ? batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId()).size()
                : 0;

        List<TimetableDtos.ClassSessionDto> sessionsWindow = callerTutorId != null
                ? timetableService.listSessions(
                        null,
                        callerTutorId,
                        null,
                        today.minusDays(14),
                        today.plusDays(7),
                        "ASSIGNED"
                )
                : List.of();

        List<TimetableDtos.ClassSessionDto> todayClasses = sessionsWindow.stream()
                .filter(s -> today.equals(s.sessionDate()) && s.status() != SessionStatus.CANCELLED)
                .toList();

        List<TimetableDtos.ClassSessionDto> pendingAttendanceSessions = sessionsWindow.stream()
                .filter(s -> !s.sessionDate().isAfter(today)
                        && s.status() == SessionStatus.SCHEDULED
                        && !s.attendanceFinalized())
                .toList();

        List<TimetableDtos.ClassSessionDto> upcomingClasses = sessionsWindow.stream()
                .filter(s -> s.sessionDate().isAfter(today) && s.status() == SessionStatus.SCHEDULED)
                .limit(10)
                .toList();

        boolean canSwitchToAdmin = ctx.hasRole("CENTRE_ADMIN") || ctx.hasAnyPermission(
                "CENTRE_MANAGE",
                "USERS_MANAGE_TUTORS",
                "SETTINGS_MANAGE",
                "STUDENT_VIEW_ALL",
                "BATCH_VIEW_ALL",
                "REPORTS_VIEW_ALL"
        );

        return new TutorDashboardDto(
                new CentreSummary(centre.id(), centre.code(), centre.name(), centre.currencyCode(), centre.timezone()),
                tutorProfile != null,
                tutorProfile,
                canSwitchToAdmin,
                new TutorSummary(
                        assignedBatches.size(),
                        assignedStudentCount,
                        todayClasses.size(),
                        upcomingClasses.size(),
                        pendingAttendanceSessions.size()
                ),
                assignedBatches,
                todayClasses,
                pendingAttendanceSessions,
                upcomingClasses,
                new TutorHooks(
                        new AttendanceHook("Live", pendingAttendanceSessions.size(), todayClasses.size(), true),
                        liveAcademicHook(tenantId),
                        new NotificationHook("Live", 0, false)
                )
        );
    }

    private AcademicHook liveAcademicHook(UUID tenantId) {
        AcademicService.AcademicDashboardSummary summary = academicService.computeDashboardSummary(tenantId);
        return new AcademicHook(
                "Live",
                summary.publishedTestsCount(),
                summary.pendingAiReviewsCount(),
                true
        );
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static BigDecimal nonNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String scaleMoney(BigDecimal value) {
        return nonNull(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static double roundOneDecimal(double val) {
        return Math.round(val * 10.0) / 10.0;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    public record CentreSummary(UUID id, String code, String name, String currencyCode, String timezone) {
    }

    public record StudentStats(long total, long active, long inactive, long archived) {
    }

    public record BatchStats(
            long total,
            long active,
            long inactive,
            long unassignedActiveCount,
            int totalActiveEnrollments
    ) {
    }

    public record TutorStats(long activeTutors, long todayClassesCount, long pendingAttendanceCount) {
    }

    public record AttendanceHook(
            String sprintTag,
            long pendingAttendanceSessions,
            long todaySessionsTotal,
            boolean ready
    ) {
    }

    public record FeeHook(
            String sprintTag,
            String currencyCode,
            int pendingInvoicesCount,
            String overdueAmount,
            boolean ready
    ) {
    }

    public record NotificationHook(String sprintTag, int queuedCount, boolean ready) {
    }

    public record AcademicHook(
            String sprintTag,
            int recentTestsCount,
            int pendingRemarksCount,
            boolean ready
    ) {
    }

    public record AdminHooks(
            AttendanceHook attendance,
            FeeHook fees,
            NotificationHook notifications
    ) {
    }

    public record LiveMetrics(
            long todayPresent,
            long todayAbsent,
            long todayLate,
            long todayLeave,
            String monthlyExpectedFees,
            String monthlyCollectedFees,
            String monthlyPendingFees,
            long pendingDailyStudyCount,
            long upcomingExamsCount,
            long pendingParentCommunications,
            long failedWhatsAppCount,
            long recentAnnouncementsCount,
            long feeFollowUpsCount,
            long attendancePendingCount
    ) {
    }

    public record AttendanceTrendPoint(String label, double presentRate, long presentCount, int totalCount) {
    }

    public record MonthlyFeePoint(String month, double expected, double collected) {
    }

    public record AdmissionTrendPoint(String month, long admissions) {
    }

    public record BatchAttendancePoint(String batchName, double attendanceRate, long presentCount, int totalCount) {
    }

    public record DailyStudyPoint(String label, long sessionsTotal, long updatesSubmitted, double completionRate) {
    }

    public record IncomeExpensePoint(String month, double income, double expenses) {
    }

    public record DashboardCharts(
            List<AttendanceTrendPoint> attendanceTrend,
            List<MonthlyFeePoint> monthlyFeeCollection,
            List<AdmissionTrendPoint> admissionTrend,
            List<BatchAttendancePoint> batchAttendance,
            List<DailyStudyPoint> dailyStudyCompletion,
            List<IncomeExpensePoint> monthlyIncomeExpenses
    ) {
    }

    public record AdminDashboardDto(
            CentreSummary centre,
            StudentStats studentStats,
            BatchStats batchStats,
            TutorStats tutorStats,
            List<TimetableDtos.ClassSessionDto> todayClasses,
            List<TimetableDtos.ClassSessionDto> upcomingClasses,
            List<BatchDtos.BatchDto> unassignedBatches,
            AdminHooks hooks,
            List<AuditRecorder.AuditLogView> recentActivity,
            LiveMetrics liveMetrics,
            DashboardCharts charts
    ) {
    }

    public record TutorSummary(
            int assignedBatchCount,
            int assignedStudentCount,
            int todayClassesCount,
            int upcomingClassesCount,
            int pendingAttendanceCount
    ) {
    }

    public record TutorHooks(
            AttendanceHook attendance,
            AcademicHook academics,
            NotificationHook notifications
    ) {
    }

    public record TutorDashboardDto(
            CentreSummary centre,
            boolean hasTutorProfile,
            BatchDtos.TutorDto tutorProfile,
            boolean canSwitchToAdmin,
            TutorSummary summary,
            List<BatchDtos.BatchDto> assignedBatches,
            List<TimetableDtos.ClassSessionDto> todayClasses,
            List<TimetableDtos.ClassSessionDto> pendingAttendanceSessions,
            List<TimetableDtos.ClassSessionDto> upcomingClasses,
            TutorHooks hooks
    ) {
    }
}
