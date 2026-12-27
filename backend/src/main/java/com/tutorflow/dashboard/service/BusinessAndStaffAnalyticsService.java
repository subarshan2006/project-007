package com.tutorflow.dashboard.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.SyllabusEntry;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.HomeworkSubmissionRepository;
import com.tutorflow.academic.repository.SessionUpdateRepository;
import com.tutorflow.academic.repository.SyllabusEntryRepository;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.domain.TutorProfile;
import com.tutorflow.batch.repository.BatchRepository;
import com.tutorflow.batch.repository.TutorProfileRepository;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.CentreExpense;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.Payment;
import com.tutorflow.fee.repository.CentreExpenseRepository;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.PaymentRepository;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BusinessAndStaffAnalyticsService {

    public record StaffActivityRowDto(
            UUID tutorProfileId,
            UUID userId,
            String fullName,
            String status,
            int assignedBatches,
            int classesConducted,
            int attendanceSubmitted,
            int dailyStudySubmitted,
            int pendingSubmissions,
            int homeworkReviewed,
            int testsManaged,
            double averageSyllabusPct
    ) {
    }

    public record MonthlyFinancialTrendDto(
            String month,
            BigDecimal collectedRevenue,
            BigDecimal staffSalaries,
            BigDecimal operationalExpenses,
            BigDecimal operatingProfit
    ) {
    }

    public record BusinessAnalyticsDto(
            LocalDate fromDate,
            LocalDate toDate,
            String currencyCode,
            long totalStudents,
            long activeStudents,
            long admissionsInRange,
            long withdrawalsInRange,
            BigDecimal expectedRevenue,
            BigDecimal collectedRevenue,
            BigDecimal outstandingFees,
            BigDecimal staffSalaries,
            BigDecimal operationalExpenses,
            BigDecimal operatingProfit,
            List<MonthlyFinancialTrendDto> monthlyTrends
    ) {
    }

    private final TutorProfileRepository tutorProfileRepository;
    private final BatchRepository batchRepository;
    private final ClassSessionRepository classSessionRepository;
    private final AttendanceRecordRepository attendanceRepository;
    private final SessionUpdateRepository sessionUpdateRepository;
    private final HomeworkSubmissionRepository homeworkSubmissionRepository;
    private final AcademicTestRepository testRepository;
    private final SyllabusEntryRepository syllabusRepository;
    private final StudentService studentService;
    private final FeeInvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final CentreExpenseRepository expenseRepository;
    private final TenantService tenantService;
    private final Clock clock;

    public BusinessAndStaffAnalyticsService(
            TutorProfileRepository tutorProfileRepository,
            BatchRepository batchRepository,
            ClassSessionRepository classSessionRepository,
            AttendanceRecordRepository attendanceRepository,
            SessionUpdateRepository sessionUpdateRepository,
            HomeworkSubmissionRepository homeworkSubmissionRepository,
            AcademicTestRepository testRepository,
            SyllabusEntryRepository syllabusRepository,
            StudentService studentService,
            FeeInvoiceRepository invoiceRepository,
            PaymentRepository paymentRepository,
            CentreExpenseRepository expenseRepository,
            TenantService tenantService,
            Clock clock
    ) {
        this.tutorProfileRepository = tutorProfileRepository;
        this.batchRepository = batchRepository;
        this.classSessionRepository = classSessionRepository;
        this.attendanceRepository = attendanceRepository;
        this.sessionUpdateRepository = sessionUpdateRepository;
        this.homeworkSubmissionRepository = homeworkSubmissionRepository;
        this.testRepository = testRepository;
        this.syllabusRepository = syllabusRepository;
        this.studentService = studentService;
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
        this.expenseRepository = expenseRepository;
        this.tenantService = tenantService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<StaffActivityRowDto> getStaffActivity(LocalDate fromDate, LocalDate toDate) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        ZoneId zone = ZoneId.of(centre != null ? centre.timezone() : "Asia/Kolkata");
        LocalDate end = toDate != null ? toDate : LocalDate.now(clock.withZone(zone));
        LocalDate start = fromDate != null ? fromDate : end.minusDays(30);

        List<TutorProfile> tutors = tutorProfileRepository.findByTenantIdOrderByFullNameAsc(tenantId);
        List<Batch> batches = batchRepository.findByTenantIdOrderByNameAsc(tenantId);
        List<ClassSession> sessions = classSessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, start, end);
        List<AttendanceRecord> attendance = attendanceRepository.findByTenantIdAndSessionDateBetweenOrderBySessionDateAscCreatedAtAsc(tenantId, start, end);
        List<SessionUpdate> studyUpdates = sessionUpdateRepository.findTop30ByTenantIdOrderByUpdateDateDescCreatedAtDesc(tenantId);
        List<HomeworkSubmission> hwSubs = homeworkSubmissionRepository.findByTenantId(tenantId);
        List<AcademicTest> tests = testRepository.findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId);
        List<SyllabusEntry> syllabus = syllabusRepository.findByTenantIdOrderBySubjectAscCreatedAtAsc(tenantId);

        Map<UUID, List<Batch>> batchesByTutorProfile = batches.stream()
                .filter(b -> b.getAssignedTutorId() != null)
                .collect(Collectors.groupingBy(Batch::getAssignedTutorId));
        Map<UUID, Long> studyByCreator = studyUpdates.stream()
                .filter(su -> !su.getUpdateDate().isBefore(start) && !su.getUpdateDate().isAfter(end))
                .collect(Collectors.groupingBy(SessionUpdate::getCreatedByUserId, Collectors.counting()));
        long totalHwReviewed = hwSubs.stream().filter(h -> h.getCompletedAt() != null).count();

        List<StaffActivityRowDto> rows = new ArrayList<>(tutors.size());
        for (TutorProfile tp : tutors) {
            List<Batch> myBatches = batchesByTutorProfile.getOrDefault(tp.getId(), List.of());
            Set<UUID> myBatchIds = myBatches.stream().map(Batch::getId).collect(Collectors.toSet());

            int classesCount = (int) sessions.stream()
                    .filter(s -> s.getStatus() != SessionStatus.CANCELLED && (myBatchIds.contains(s.getBatchId()) || (tp.getUserId() != null && tp.getUserId().equals(s.getTutorId()))))
                    .count();
            int attCount = (int) attendance.stream()
                    .filter(a -> myBatchIds.contains(a.getBatchId()))
                    .map(AttendanceRecord::getClassSessionId)
                    .distinct()
                    .count();
            int pendingAtt = Math.max(0, classesCount - attCount);
            int studyCount = tp.getUserId() != null ? studyByCreator.getOrDefault(tp.getUserId(), 0L).intValue() : 0;
            int myTests = (int) tests.stream()
                    .filter(t -> myBatchIds.contains(t.getBatchId()) || (tp.getUserId() != null && tp.getUserId().equals(t.getAssignedTutorId())))
                    .count();
            double avgSyl = syllabus.stream()
                    .filter(se -> myBatchIds.contains(se.getBatchId()))
                    .mapToInt(SyllabusEntry::getCompletionPct)
                    .average()
                    .orElse(0.0);

            rows.add(new StaffActivityRowDto(
                    tp.getId(),
                    tp.getUserId(),
                    tp.getFullName(),
                    tp.getStatus().name(),
                    myBatches.size(),
                    classesCount,
                    attCount,
                    studyCount,
                    pendingAtt,
                    (int) totalHwReviewed,
                    myTests,
                    Math.round(avgSyl * 10.0) / 10.0
            ));
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public BusinessAnalyticsDto getBusinessAnalytics(LocalDate fromDate, LocalDate toDate) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        ZoneId zone = ZoneId.of(centre != null ? centre.timezone() : "Asia/Kolkata");
        String currency = centre != null ? centre.currencyCode() : "INR";
        LocalDate end = toDate != null ? toDate : LocalDate.now(clock.withZone(zone));
        LocalDate start = fromDate != null ? fromDate : end.withDayOfMonth(1);

        List<StudentService.ReportStudentBrief> students = studentService.findAllStudentsSummaryForTenant(tenantId);
        long totalStudents = students.size();
        long activeStudents = students.stream().filter(s -> s.status() == StudentStatus.ACTIVE).count();
        long admissions = students.stream()
                .filter(s -> s.joiningDate() != null && !s.joiningDate().isBefore(start) && !s.joiningDate().isAfter(end))
                .count();
        long withdrawals = students.stream()
                .filter(s -> s.status() == StudentStatus.INACTIVE || s.status() == StudentStatus.ARCHIVED)
                .count();

        List<FeeInvoice> allInvoices = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId);
        List<FeeInvoice> rangeInvoices = allInvoices.stream()
                .filter(i -> !i.getIssueDate().isBefore(start) && !i.getIssueDate().isAfter(end) && i.getStatus() != InvoiceStatus.VOID)
                .toList();

        BigDecimal expected = rangeInvoices.stream().map(FeeInvoice::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal outstanding = allInvoices.stream()
                .filter(i -> i.getStatus() != InvoiceStatus.VOID && i.getStatus() != InvoiceStatus.WAIVED)
                .map(FeeInvoice::getBalanceAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Payment> allPayments = paymentRepository.findByTenantIdOrderByPaymentDateDescCreatedAtDesc(tenantId);
        BigDecimal collected = allPayments.stream()
                .filter(p -> !p.getPaymentDate().isBefore(start) && !p.getPaymentDate().isAfter(end))
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<CentreExpense> expenses = expenseRepository
                .findByTenantIdAndExpenseDateBetweenOrderByExpenseDateDescCreatedAtDesc(tenantId, start, end);
        BigDecimal salaries = expenses.stream()
                .filter(e -> "SALARY".equalsIgnoreCase(e.getCategory()))
                .map(CentreExpense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal opExpenses = expenses.stream()
                .filter(e -> !"SALARY".equalsIgnoreCase(e.getCategory()))
                .map(CentreExpense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal profit = collected.subtract(salaries).subtract(opExpenses);

        // Last 6 months monthly trends
        Map<YearMonth, BigDecimal> payByYm = new LinkedHashMap<>();
        Map<YearMonth, BigDecimal> salByYm = new LinkedHashMap<>();
        Map<YearMonth, BigDecimal> opByYm = new LinkedHashMap<>();
        YearMonth endYm = YearMonth.from(end);
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = endYm.minusMonths(i);
            payByYm.put(ym, BigDecimal.ZERO);
            salByYm.put(ym, BigDecimal.ZERO);
            opByYm.put(ym, BigDecimal.ZERO);
        }
        for (Payment p : allPayments) {
            YearMonth ym = YearMonth.from(p.getPaymentDate());
            if (payByYm.containsKey(ym)) {
                payByYm.put(ym, payByYm.get(ym).add(p.getAmount()));
            }
        }
        List<CentreExpense> recentExp = expenseRepository
                .findByTenantIdAndExpenseDateBetweenOrderByExpenseDateDescCreatedAtDesc(
                        tenantId, endYm.minusMonths(5).atDay(1), endYm.atEndOfMonth());
        for (CentreExpense ce : recentExp) {
            YearMonth ym = YearMonth.from(ce.getExpenseDate());
            if ("SALARY".equalsIgnoreCase(ce.getCategory())) {
                salByYm.computeIfPresent(ym, (k, v) -> v.add(ce.getAmount()));
            } else {
                opByYm.computeIfPresent(ym, (k, v) -> v.add(ce.getAmount()));
            }
        }
        List<MonthlyFinancialTrendDto> trends = new ArrayList<>();
        for (YearMonth ym : payByYm.keySet()) {
            BigDecimal c = payByYm.get(ym);
            BigDecimal s = salByYm.get(ym);
            BigDecimal o = opByYm.get(ym);
            trends.add(new MonthlyFinancialTrendDto(ym.toString(), c, s, o, c.subtract(s).subtract(o)));
        }

        return new BusinessAnalyticsDto(
                start, end, currency, totalStudents, activeStudents, admissions, withdrawals,
                expected, collected, outstanding, salaries, opExpenses, profit, trends
        );
    }
}
