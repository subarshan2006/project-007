package com.tutorflow.report.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.attendance.service.AttendanceService;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.service.FeeBillingService;
import com.tutorflow.notification.domain.Notification;
import com.tutorflow.notification.domain.NotificationStatus;
import com.tutorflow.notification.repository.NotificationRepository;
import com.tutorflow.report.domain.ReportType;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates reconcilable, timezone-aligned, and permission-scoped reports
 * directly from authoritative Sprint 2–7 tables within repeatable point-in-time read transactions.
 */
@Service
public class ReportAggregationService {

    private final TenantService tenantService;
    private final StudentService studentService;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final ClassSessionRepository sessionRepository;
    private final AttendanceRecordRepository attendanceRepository;
    private final NotificationRepository notificationRepository;
    private final FeeInvoiceRepository invoiceRepository;
    private final Clock clock;

    public ReportAggregationService(
            TenantService tenantService,
            StudentService studentService,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            ClassSessionRepository sessionRepository,
            AttendanceRecordRepository attendanceRepository,
            NotificationRepository notificationRepository,
            FeeInvoiceRepository invoiceRepository,
            Clock clock
    ) {
        this.tenantService = tenantService;
        this.studentService = studentService;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.sessionRepository = sessionRepository;
        this.attendanceRepository = attendanceRepository;
        this.notificationRepository = notificationRepository;
        this.invoiceRepository = invoiceRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReportDtos.DailyAttendanceReportDto getDailyAttendanceReport(
            LocalDate overrideDate,
            UUID batchIdFilter,
            String requestedScope
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate targetDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());

        ScopeContext scopeCtx = resolveScope(ctx, tenantId, requestedScope);
        if (batchIdFilter != null && scopeCtx.assignedOnly() && !scopeCtx.allowedBatchIds().contains(batchIdFilter)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "You can only generate reports for your assigned batches."
            );
        }

        List<ClassSession> allDaySessions = batchIdFilter != null
                ? sessionRepository.findByTenantIdAndBatchIdAndSessionDateBetweenOrderByStartsAtAsc(
                        tenantId, batchIdFilter, targetDate, targetDate)
                : sessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(
                        tenantId, targetDate, targetDate);

        List<ClassSession> visibleSessions = allDaySessions.stream()
                .filter(s -> !scopeCtx.assignedOnly() || scopeCtx.allowedBatchIds().contains(s.getBatchId()))
                .toList();

        Set<UUID> batchIds = visibleSessions.stream().map(ClassSession::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);
        Map<UUID, String> tutorNames = buildTutorNamesMap(tenantId);

        List<UUID> sessionIds = visibleSessions.stream().map(ClassSession::getId).toList();
        Map<UUID, List<AttendanceRecord>> recordsBySession = sessionIds.isEmpty()
                ? Map.of()
                : attendanceRepository.findByTenantIdAndClassSessionIdIn(tenantId, sessionIds).stream()
                        .collect(Collectors.groupingBy(AttendanceRecord::getClassSessionId));
        Map<UUID, List<Notification>> notifsBySession = sessionIds.isEmpty()
                ? Map.of()
                : notificationRepository.findByTenantIdAndClassSessionIdIn(tenantId, sessionIds).stream()
                        .filter(n -> n.getClassSessionId() != null)
                        .collect(Collectors.groupingBy(Notification::getClassSessionId));

        int scheduledCount = 0;
        int finalizedCount = 0;
        int cancelledCount = 0;
        int totalEligible = 0;
        int totalPresent = 0;
        int totalAbsent = 0;
        int totalLate = 0;
        int totalLeave = 0;

        int notifTotal = 0;
        int notifSent = 0;
        int notifDelivered = 0;
        int notifRead = 0;
        int notifFailed = 0;
        int notifQueued = 0;
        int notifCancelled = 0;

        List<ReportDtos.DailySessionReportRow> sessionRows = new ArrayList<>();
        Map<UUID, List<ClassSession>> sessionsByBatch = visibleSessions.stream()
                .collect(Collectors.groupingBy(ClassSession::getBatchId, LinkedHashMap::new, Collectors.toList()));

        for (ClassSession s : visibleSessions) {
            boolean cancelled = s.getStatus() == SessionStatus.CANCELLED;
            if (cancelled) {
                cancelledCount++;
            } else {
                scheduledCount++;
                if (s.isAttendanceFinalized()) {
                    finalizedCount++;
                }
            }

            int eligible = cancelled
                    ? 0
                    : batchService.findEligibleStudentsForBatchOnDate(tenantId, s.getBatchId(), s.getSessionDate()).size();
            List<AttendanceRecord> recs = recordsBySession.getOrDefault(s.getId(), List.of());
            int present = countAttendance(recs, AttendanceStatus.PRESENT);
            int absent = countAttendance(recs, AttendanceStatus.ABSENT);
            int late = countAttendance(recs, AttendanceStatus.LATE);
            int leave = countAttendance(recs, AttendanceStatus.LEAVE);
            int unmarked = cancelled ? 0 : Math.max(0, eligible - recs.size());
            double rate = AttendanceService.computePercentage(
                    present, absent, late, leave,
                    centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
            );

            List<Notification> sNotifs = notifsBySession.getOrDefault(s.getId(), List.of());
            ReportDtos.NotificationBreakdownDto sNotifBreakdown = toNotificationBreakdown(sNotifs);

            if (!cancelled) {
                totalEligible += eligible;
                totalPresent += present;
                totalAbsent += absent;
                totalLate += late;
                totalLeave += leave;
            }
            notifTotal += sNotifBreakdown.totalAbsentAlerts();
            notifSent += sNotifBreakdown.sentCount();
            notifDelivered += sNotifBreakdown.deliveredCount();
            notifRead += sNotifBreakdown.readCount();
            notifFailed += sNotifBreakdown.failedCount();
            notifQueued += sNotifBreakdown.queuedCount();
            notifCancelled += sNotifBreakdown.cancelledCount();

            String batchName = batchNames.getOrDefault(s.getBatchId(), "Batch");
            String tutorName = s.getTutorId() != null ? tutorNames.getOrDefault(s.getTutorId(), "Unassigned") : "Unassigned";

            sessionRows.add(new ReportDtos.DailySessionReportRow(
                    s.getId(), s.getBatchId(), batchName, s.getSubject(), tutorName,
                    s.getStartsAt(), s.getEndsAt(), s.getStatus().name(), s.isAttendanceFinalized(),
                    eligible, present, absent, late, leave, unmarked, rate, sNotifBreakdown
            ));
        }

        List<ReportDtos.DailyBatchBreakdownRow> batchRows = new ArrayList<>();
        for (Map.Entry<UUID, List<ClassSession>> entry : sessionsByBatch.entrySet()) {
            UUID bId = entry.getKey();
            String bName = batchNames.getOrDefault(bId, "Batch");
            int bScheduled = 0;
            int bFinalized = 0;
            int bCancelled = 0;
            int bElig = 0;
            int bPres = 0;
            int bAbs = 0;
            int bLate = 0;
            int bLeave = 0;

            for (ClassSession s : entry.getValue()) {
                if (s.getStatus() == SessionStatus.CANCELLED) {
                    bCancelled++;
                    continue;
                }
                bScheduled++;
                if (s.isAttendanceFinalized()) bFinalized++;
                bElig += batchService.findEligibleStudentsForBatchOnDate(tenantId, bId, s.getSessionDate()).size();
                List<AttendanceRecord> recs = recordsBySession.getOrDefault(s.getId(), List.of());
                bPres += countAttendance(recs, AttendanceStatus.PRESENT);
                bAbs += countAttendance(recs, AttendanceStatus.ABSENT);
                bLate += countAttendance(recs, AttendanceStatus.LATE);
                bLeave += countAttendance(recs, AttendanceStatus.LEAVE);
            }
            double bRate = AttendanceService.computePercentage(
                    bPres, bAbs, bLate, bLeave,
                    centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
            );
            batchRows.add(new ReportDtos.DailyBatchBreakdownRow(
                    bId, bName, bScheduled, bFinalized, bCancelled,
                    bElig, bPres, bAbs, bLate, bLeave, bRate
            ));
        }

        double overallRate = AttendanceService.computePercentage(
                totalPresent, totalAbsent, totalLate, totalLeave,
                centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
        );

        return new ReportDtos.DailyAttendanceReportDto(
                targetDate,
                centre.timezone(),
                scopeCtx.scopeLabel(),
                centre.attendanceLatePolicy(),
                centre.attendanceLeavePolicy(),
                scheduledCount,
                finalizedCount,
                cancelledCount,
                totalEligible,
                totalPresent,
                totalAbsent,
                totalLate,
                totalLeave,
                overallRate,
                new ReportDtos.NotificationBreakdownDto(
                        notifTotal, notifSent, notifDelivered, notifRead, notifFailed, notifQueued, notifCancelled
                ),
                sessionRows,
                batchRows
        );
    }

    @Transactional(readOnly = true)
    public ReportDtos.MonthlyAttendanceReportDto getMonthlyAttendanceReport(
            String monthRaw,
            UUID batchIdFilter,
            String requestedScope
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        YearMonth ym = parseYearMonthOrDefault(monthRaw, todayInZone(centre.timezone()));
        LocalDate fromDate = ym.atDay(1);
        LocalDate toDate = ym.atEndOfMonth();

        ScopeContext scopeCtx = resolveScope(ctx, tenantId, requestedScope);
        if (batchIdFilter != null && scopeCtx.assignedOnly() && !scopeCtx.allowedBatchIds().contains(batchIdFilter)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "You can only view monthly attendance for your assigned batches."
            );
        }

        List<ClassSession> rawSessions = batchIdFilter != null
                ? sessionRepository.findByTenantIdAndBatchIdAndSessionDateBetweenOrderByStartsAtAsc(
                        tenantId, batchIdFilter, fromDate, toDate)
                : sessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(
                        tenantId, fromDate, toDate);

        List<ClassSession> scopedSessions = rawSessions.stream()
                .filter(s -> !scopeCtx.assignedOnly() || scopeCtx.allowedBatchIds().contains(s.getBatchId()))
                .toList();

        int cancelledCount = 0;
        List<ClassSession> activeSessions = new ArrayList<>();
        for (ClassSession s : scopedSessions) {
            if (s.getStatus() == SessionStatus.CANCELLED) {
                cancelledCount++;
            } else {
                activeSessions.add(s);
            }
        }

        List<UUID> activeSessionIds = activeSessions.stream().map(ClassSession::getId).toList();
        List<AttendanceRecord> monthRecords = activeSessionIds.isEmpty()
                ? List.of()
                : attendanceRepository.findByTenantIdAndClassSessionIdIn(tenantId, activeSessionIds);

        int totalPres = countAttendance(monthRecords, AttendanceStatus.PRESENT);
        int totalAbs = countAttendance(monthRecords, AttendanceStatus.ABSENT);
        int totalLate = countAttendance(monthRecords, AttendanceStatus.LATE);
        int totalLeave = countAttendance(monthRecords, AttendanceStatus.LEAVE);
        double overallRate = AttendanceService.computePercentage(
                totalPres, totalAbs, totalLate, totalLeave,
                centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
        );

        // Daily absence trend
        Map<LocalDate, List<ClassSession>> sessionsByDate = activeSessions.stream()
                .collect(Collectors.groupingBy(ClassSession::getSessionDate, TreeMap::new, Collectors.toList()));
        Map<LocalDate, List<AttendanceRecord>> recordsByDate = monthRecords.stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getSessionDate, TreeMap::new, Collectors.toList()));

        Set<LocalDate> allDates = new TreeMap<LocalDate, Boolean>().keySet();
        TreeMap<LocalDate, Boolean> sortedDates = new TreeMap<>();
        sessionsByDate.keySet().forEach(d -> sortedDates.put(d, true));
        recordsByDate.keySet().forEach(d -> sortedDates.put(d, true));

        List<ReportDtos.DailyTrendPoint> trend = new ArrayList<>();
        for (LocalDate d : sortedDates.keySet()) {
            List<AttendanceRecord> dRecs = recordsByDate.getOrDefault(d, List.of());
            int dp = countAttendance(dRecs, AttendanceStatus.PRESENT);
            int da = countAttendance(dRecs, AttendanceStatus.ABSENT);
            int dl = countAttendance(dRecs, AttendanceStatus.LATE);
            int dlv = countAttendance(dRecs, AttendanceStatus.LEAVE);
            trend.add(new ReportDtos.DailyTrendPoint(
                    d,
                    sessionsByDate.getOrDefault(d, List.of()).size(),
                    dp, da, dl, dlv,
                    AttendanceService.computePercentage(dp, da, dl, dlv,
                            centre.attendanceLatePolicy(), centre.attendanceLeavePolicy())
            ));
        }

        // Batch comparison
        Set<UUID> batchIds = activeSessions.stream().map(ClassSession::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);
        Map<UUID, List<ClassSession>> activeByBatch = activeSessions.stream()
                .collect(Collectors.groupingBy(ClassSession::getBatchId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AttendanceRecord>> recsByBatch = monthRecords.stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getBatchId));

        List<ReportDtos.BatchComparisonRow> batchComparison = new ArrayList<>();
        for (Map.Entry<UUID, List<ClassSession>> e : activeByBatch.entrySet()) {
            UUID bId = e.getKey();
            List<AttendanceRecord> br = recsByBatch.getOrDefault(bId, List.of());
            int bp = countAttendance(br, AttendanceStatus.PRESENT);
            int ba = countAttendance(br, AttendanceStatus.ABSENT);
            int bl = countAttendance(br, AttendanceStatus.LATE);
            int blv = countAttendance(br, AttendanceStatus.LEAVE);
            batchComparison.add(new ReportDtos.BatchComparisonRow(
                    bId, batchNames.getOrDefault(bId, "Batch"), e.getValue().size(),
                    br.size(), bp, ba, bl, blv,
                    AttendanceService.computePercentage(bp, ba, bl, blv,
                            centre.attendanceLatePolicy(), centre.attendanceLeavePolicy())
            ));
        }

        // Student comparison
        Set<UUID> studentIds = monthRecords.stream().map(AttendanceRecord::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> studentMap = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        Map<UUID, List<AttendanceRecord>> recsByStudent = monthRecords.stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getStudentId));

        List<ReportDtos.StudentAttendanceComparisonRow> studentComparison = new ArrayList<>();
        for (Map.Entry<UUID, List<AttendanceRecord>> e : recsByStudent.entrySet()) {
            UUID sId = e.getKey();
            List<AttendanceRecord> sr = e.getValue();
            StudentDtos.StudentBrief sb = studentMap.get(sId);
            int sp = countAttendance(sr, AttendanceStatus.PRESENT);
            int sa = countAttendance(sr, AttendanceStatus.ABSENT);
            int sl = countAttendance(sr, AttendanceStatus.LATE);
            int slv = countAttendance(sr, AttendanceStatus.LEAVE);
            studentComparison.add(new ReportDtos.StudentAttendanceComparisonRow(
                    sId,
                    sb != null ? sb.fullName() : "Student",
                    sb != null ? sb.admissionNumber() : "",
                    sb != null ? sb.grade() : "",
                    sr.size(), sp, sa, sl, slv,
                    AttendanceService.computePercentage(sp, sa, sl, slv,
                            centre.attendanceLatePolicy(), centre.attendanceLeavePolicy())
            ));
        }
        studentComparison.sort(Comparator.comparing(ReportDtos.StudentAttendanceComparisonRow::fullName));

        return new ReportDtos.MonthlyAttendanceReportDto(
                ym.toString(),
                fromDate,
                toDate,
                centre.timezone(),
                scopeCtx.scopeLabel(),
                centre.attendanceLatePolicy(),
                centre.attendanceLeavePolicy(),
                activeSessions.size(),
                cancelledCount,
                monthRecords.size(),
                overallRate,
                trend,
                batchComparison,
                studentComparison
        );
    }

    @Transactional(readOnly = true)
    public ReportDtos.FinanceReportDto getFinanceReport(LocalDate fromOverride, LocalDate toOverride) {
        TenantContext ctx = requireContext();
        assertCentreWideReportPermission(ctx);
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());
        LocalDate toDate = toOverride != null ? toOverride : today;
        LocalDate fromDate = fromOverride != null ? fromOverride : toDate.withDayOfMonth(1);

        List<FeeInvoice> filteredInvoices = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId).stream()
                .filter(inv -> inv.getStatus() != InvoiceStatus.VOID
                        && !inv.getIssueDate().isBefore(fromDate)
                        && !inv.getIssueDate().isAfter(toDate))
                .toList();

        Set<UUID> studentIds = filteredInvoices.stream().map(FeeInvoice::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);

        BigDecimal totalBilled = zero();
        BigDecimal totalDiscounts = zero();
        BigDecimal totalLateFees = zero();
        BigDecimal totalWaived = zero();
        BigDecimal totalCollectedGross = zero();
        BigDecimal totalRefunded = zero();
        BigDecimal totalOutstanding = zero();
        BigDecimal overdueAmount = zero();
        int overdueCount = 0;

        Map<String, List<FeeInvoice>> byBillingMonth = new TreeMap<>();
        List<ReportDtos.InvoiceReportRow> rows = new ArrayList<>();

        for (FeeInvoice inv : filteredInvoices) {
            totalBilled = totalBilled.add(inv.getTotalAmount());
            totalDiscounts = totalDiscounts.add(inv.getDiscountAmount());
            totalLateFees = totalLateFees.add(inv.getLateFeeAmount());
            totalWaived = totalWaived.add(inv.getWaivedAmount());
            totalCollectedGross = totalCollectedGross.add(inv.getPaidAmount());
            totalRefunded = totalRefunded.add(inv.getRefundedAmount());
            totalOutstanding = totalOutstanding.add(inv.getBalanceAmount());

            if (inv.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0
                    && (inv.getStatus() == InvoiceStatus.OVERDUE || today.isAfter(inv.getDueDate()))) {
                overdueCount++;
                overdueAmount = overdueAmount.add(inv.getBalanceAmount());
            }

            byBillingMonth.computeIfAbsent(inv.getBillingMonth(), k -> new ArrayList<>()).add(inv);

            BigDecimal netCollectedInv = inv.getPaidAmount().subtract(inv.getRefundedAmount()).max(zero());
            StudentDtos.StudentBrief sb = students.get(inv.getStudentId());
            rows.add(new ReportDtos.InvoiceReportRow(
                    inv.getId(),
                    inv.getInvoiceNumber(),
                    inv.getStudentId(),
                    sb != null ? sb.fullName() : "Student",
                    inv.getBillingMonth(),
                    inv.getIssueDate(),
                    inv.getDueDate(),
                    inv.getStatus().name(),
                    inv.getTotalAmount(),
                    inv.getDiscountAmount(),
                    inv.getLateFeeAmount(),
                    inv.getWaivedAmount(),
                    netCollectedInv,
                    inv.getRefundedAmount(),
                    inv.getBalanceAmount()
            ));
        }

        BigDecimal netCollected = totalCollectedGross.subtract(totalRefunded);
        BigDecimal expectedOutstanding = totalBilled.subtract(totalWaived).subtract(netCollected).max(zero());
        boolean reconciled = expectedOutstanding.compareTo(totalOutstanding) == 0;

        List<ReportDtos.CollectionTrendPoint> trend = new ArrayList<>();
        for (Map.Entry<String, List<FeeInvoice>> entry : byBillingMonth.entrySet()) {
            BigDecimal mBilled = zero();
            BigDecimal mNet = zero();
            BigDecimal mRefund = zero();
            for (FeeInvoice inv : entry.getValue()) {
                mBilled = mBilled.add(inv.getTotalAmount());
                mNet = mNet.add(inv.getPaidAmount().subtract(inv.getRefundedAmount()));
                mRefund = mRefund.add(inv.getRefundedAmount());
            }
            trend.add(new ReportDtos.CollectionTrendPoint(
                    entry.getKey(), entry.getValue().size(), mBilled, mNet, mRefund
            ));
        }

        return new ReportDtos.FinanceReportDto(
                fromDate, toDate, centre.timezone(), centre.currencyCode(),
                filteredInvoices.size(), overdueCount,
                totalBilled, totalDiscounts, totalLateFees, totalWaived,
                totalCollectedGross, totalRefunded, netCollected,
                totalOutstanding, overdueAmount, reconciled, trend, rows
        );
    }

    @Transactional(readOnly = true)
    public ReportDtos.CentreAdminReportDto getCentreAdminReport(LocalDate fromOverride, LocalDate toOverride) {
        TenantContext ctx = requireContext();
        assertCentreWideReportPermission(ctx);
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());
        LocalDate toDate = toOverride != null ? toOverride : today;
        LocalDate fromDate = fromOverride != null ? fromOverride : toDate.withDayOfMonth(1);

        List<StudentService.ReportStudentBrief> students = studentService.findAllStudentsSummaryForTenant(tenantId);
        int activeStu = 0;
        int newAdmissions = 0;
        int inactiveStu = 0;
        int archivedStu = 0;
        for (StudentService.ReportStudentBrief s : students) {
            switch (s.status()) {
                case ACTIVE -> activeStu++;
                case INACTIVE -> inactiveStu++;
                case ARCHIVED -> archivedStu++;
            }
            if (!s.joiningDate().isBefore(fromDate) && !s.joiningDate().isAfter(toDate)) {
                newAdmissions++;
            }
        }

        List<BatchDtos.BatchDto> allBatches = batchService.listBatches(null, null, null, null, null, 0, 100).items();
        int activeBatches = 0;
        int inactiveBatches = 0;
        int unassignedActive = 0;
        List<ReportDtos.BatchAdminReportRow> batchRows = new ArrayList<>();
        for (BatchDtos.BatchDto b : allBatches) {
            if (b.status() == BatchStatus.ACTIVE) {
                activeBatches++;
                if (b.assignedTutor() == null) unassignedActive++;
            } else {
                inactiveBatches++;
            }
            batchRows.add(new ReportDtos.BatchAdminReportRow(
                    b.id(), b.name(), b.grade(),
                    b.assignedTutor() != null ? b.assignedTutor().fullName() : "Unassigned",
                    b.status().name(), b.capacity(), b.activeEnrollmentCount()
            ));
        }

        List<BatchDtos.TutorDto> tutors = tutorDirectoryService.listTutors(null);
        int activeTutors = (int) tutors.stream().filter(t -> t.status() == TutorStatus.ACTIVE).count();

        List<ClassSession> periodSessions = sessionRepository
                .findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, fromDate, toDate);
        List<UUID> sessionIds = periodSessions.stream().map(ClassSession::getId).toList();
        List<AttendanceRecord> periodAttendance = sessionIds.isEmpty()
                ? List.of()
                : attendanceRepository.findByTenantIdAndClassSessionIdIn(tenantId, sessionIds);

        Map<UUID, Long> assignedBatchCounts = allBatches.stream()
                .filter(b -> b.status() == BatchStatus.ACTIVE && b.assignedTutor() != null)
                .collect(Collectors.groupingBy(b -> b.assignedTutor().id(), Collectors.counting()));
        Map<UUID, List<ClassSession>> sessionsByTutor = periodSessions.stream()
                .filter(s -> s.getTutorId() != null)
                .collect(Collectors.groupingBy(ClassSession::getTutorId));
        Map<UUID, UUID> sessionToTutor = periodSessions.stream()
                .filter(s -> s.getTutorId() != null)
                .collect(Collectors.toMap(ClassSession::getId, ClassSession::getTutorId));

        Map<UUID, Integer> markedByTutor = new HashMap<>();
        for (AttendanceRecord ar : periodAttendance) {
            UUID tId = sessionToTutor.get(ar.getClassSessionId());
            if (tId != null) {
                markedByTutor.merge(tId, 1, Integer::sum);
            }
        }

        List<ReportDtos.TutorActivityReportRow> tutorRows = new ArrayList<>();
        for (BatchDtos.TutorDto t : tutors) {
            List<ClassSession> ts = sessionsByTutor.getOrDefault(t.id(), List.of());
            int completed = (int) ts.stream().filter(s -> s.getStatus() == SessionStatus.COMPLETED || s.isAttendanceFinalized()).count();
            int cancelled = (int) ts.stream().filter(s -> s.getStatus() == SessionStatus.CANCELLED).count();
            tutorRows.add(new ReportDtos.TutorActivityReportRow(
                    t.id(),
                    t.fullName(),
                    t.status().name(),
                    assignedBatchCounts.getOrDefault(t.id(), 0L).intValue(),
                    ts.size(),
                    completed,
                    cancelled,
                    markedByTutor.getOrDefault(t.id(), 0)
            ));
        }

        return new ReportDtos.CentreAdminReportDto(
                fromDate, toDate, centre.timezone(),
                students.size(), activeStu, newAdmissions, inactiveStu, archivedStu,
                activeBatches, inactiveBatches, unassignedActive, activeTutors,
                batchRows, tutorRows
        );
    }

    @Transactional(readOnly = true)
    public ReportDtos.StudentIndividualReportDto getStudentReport(
            UUID studentId,
            LocalDate fromOverride,
            LocalDate toOverride,
            String requestedScope
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());
        LocalDate toDate = toOverride != null ? toOverride : today;
        LocalDate fromDate = fromOverride != null ? fromOverride : toDate.minusDays(90);

        ScopeContext scopeCtx = resolveScope(ctx, tenantId, requestedScope);
        if (scopeCtx.assignedOnly()) {
            Set<UUID> allowedStudents = batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId());
            if (!allowedStudents.contains(studentId)) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "You can only generate individual reports for students in your assigned batches."
                );
            }
        }

        StudentDtos.StudentProfileResponse profile = studentService.getStudentProfile(studentId);
        List<AttendanceRecord> rangeAttendance = attendanceRepository
                .findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                        tenantId, studentId, fromDate, toDate
                );

        int pres = countAttendance(rangeAttendance, AttendanceStatus.PRESENT);
        int abs = countAttendance(rangeAttendance, AttendanceStatus.ABSENT);
        int late = countAttendance(rangeAttendance, AttendanceStatus.LATE);
        int leave = countAttendance(rangeAttendance, AttendanceStatus.LEAVE);
        double pct = AttendanceService.computePercentage(
                pres, abs, late, leave,
                centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
        );

        List<FeeInvoice> stuInvoices = invoiceRepository
                .findByTenantIdAndStudentIdOrderByIssueDateDescCreatedAtDesc(tenantId, studentId)
                .stream()
                .filter(i -> i.getStatus() != InvoiceStatus.VOID)
                .toList();
        List<ReportDtos.InvoiceReportRow> invoiceRows = stuInvoices.stream()
                .map(inv -> new ReportDtos.InvoiceReportRow(
                        inv.getId(), inv.getInvoiceNumber(), studentId, profile.student().fullName(),
                        inv.getBillingMonth(), inv.getIssueDate(), inv.getDueDate(), inv.getStatus().name(),
                        inv.getTotalAmount(), inv.getDiscountAmount(), inv.getLateFeeAmount(),
                        inv.getWaivedAmount(),
                        inv.getPaidAmount().subtract(inv.getRefundedAmount()).max(zero()),
                        inv.getRefundedAmount(),
                        inv.getBalanceAmount()
                ))
                .toList();

        List<String> batchNames = profile.batches().items().stream()
                .map(StudentDtos.MapItem::title)
                .toList();

        return new ReportDtos.StudentIndividualReportDto(
                studentId,
                profile.student().fullName(),
                profile.student().admissionNumber(),
                profile.student().grade(),
                profile.student().status().name(),
                profile.student().joiningDate(),
                fromDate,
                toDate,
                centre.timezone(),
                centre.currencyCode(),
                rangeAttendance.size(),
                pres, abs, late, leave, pct,
                profile.fees().totalBilled(),
                profile.fees().totalPaid(),
                profile.fees().outstandingBalance(),
                profile.academics().testsCount(),
                profile.academics().remarks().size(),
                profile.communications().notificationsCount(),
                batchNames,
                invoiceRows
        );
    }

    @Transactional(readOnly = true)
    public ReportDtos.ExportTableModel buildExportTable(
            ReportType type,
            LocalDate date,
            String month,
            LocalDate fromDate,
            LocalDate toDate,
            UUID batchId,
            UUID studentId,
            String requestedScope
    ) {
        TenantProfileDto centre = tenantService.getCurrentCentre();
        return switch (type) {
            case DAILY_ATTENDANCE -> {
                ReportDtos.DailyAttendanceReportDto r = getDailyAttendanceReport(date, batchId, requestedScope);
                yield new ReportDtos.ExportTableModel(
                        "Daily Attendance Report (" + r.date() + ")",
                        "Scope: " + r.scope() + " | Policies: " + r.latePolicy() + " / " + r.leavePolicy(),
                        centre.name(), r.timezone(),
                        List.of(
                                "Scheduled: " + r.scheduledSessions() + " | Finalized: " + r.finalizedSessions() + " | Cancelled: " + r.cancelledSessions(),
                                "Present: " + r.totalPresent() + " | Absent: " + r.totalAbsent() + " | Late: " + r.totalLate() + " | Leave: " + r.totalLeave() + " | Rate: " + r.overallAttendanceRate() + "%",
                                "WhatsApp Alerts — Sent: " + r.notificationSummary().sentCount() + " | Delivered: " + r.notificationSummary().deliveredCount() + " | Read: " + r.notificationSummary().readCount() + " | Failed: " + r.notificationSummary().failedCount()
                        ),
                        List.of("Batch", "Subject", "Tutor", "Status", "Eligible", "Present", "Absent", "Late", "Leave", "Rate %", "WA Sent/Failed"),
                        r.sessions().stream().<List<Object>>map(s -> List.of(
                                s.batchName(),
                                s.subject() != null ? s.subject() : "",
                                s.tutorName(),
                                s.sessionStatus() + (s.finalized() ? " (Final)" : ""),
                                s.eligibleCount(), s.presentCount(), s.absentCount(), s.lateCount(), s.leaveCount(),
                                s.attendanceRate(),
                                s.notifications().sentCount() + s.notifications().deliveredCount() + s.notifications().readCount() + "/" + s.notifications().failedCount()
                        )).toList()
                );
            }
            case MONTHLY_ATTENDANCE -> {
                ReportDtos.MonthlyAttendanceReportDto r = getMonthlyAttendanceReport(month, batchId, requestedScope);
                yield new ReportDtos.ExportTableModel(
                        "Monthly Attendance Report (" + r.billingMonth() + ")",
                        "Window: " + r.fromDate() + " to " + r.toDate() + " | Scope: " + r.scope(),
                        centre.name(), r.timezone(),
                        List.of(
                                "Active Sessions: " + r.totalActiveSessions() + " | Cancelled: " + r.cancelledSessions() + " | Marked Records: " + r.totalMarkedRecords(),
                                "Overall Attendance Rate: " + r.overallAttendanceRate() + "%"
                        ),
                        List.of("Student Name", "Admission No", "Grade", "Marked", "Present", "Absent", "Late", "Leave", "Rate %"),
                        r.studentComparison().stream().<List<Object>>map(st -> List.of(
                                st.fullName(), st.admissionNumber(), st.grade(),
                                st.eligibleMarkedCount(), st.presentCount(), st.absentCount(), st.lateCount(), st.leaveCount(),
                                st.attendanceRate()
                        )).toList()
                );
            }
            case FINANCE -> {
                ReportDtos.FinanceReportDto r = getFinanceReport(fromDate, toDate);
                yield new ReportDtos.ExportTableModel(
                        "Finance & Collection Report",
                        "Period: " + r.fromDate() + " to " + r.toDate() + " | Currency: " + r.currencyCode() + " | Reconciled: " + r.reconciled(),
                        centre.name(), r.timezone(),
                        List.of(
                                "Total Billed: " + r.currencyCode() + " " + r.totalBilled().toPlainString() + " | Net Collected: " + r.currencyCode() + " " + r.netCollected().toPlainString(),
                                "Outstanding: " + r.currencyCode() + " " + r.totalOutstanding().toPlainString() + " | Overdue: " + r.currencyCode() + " " + r.overdueAmount().toPlainString() + " | Refunded: " + r.currencyCode() + " " + r.totalRefunded().toPlainString()
                        ),
                        List.of("Invoice No", "Student Name", "Month", "Due Date", "Status", "Total", "Discount", "Waived", "Net Paid", "Refunded", "Balance"),
                        r.invoices().stream().<List<Object>>map(inv -> List.of(
                                inv.invoiceNumber(), inv.studentName(), inv.billingMonth(), inv.dueDate().toString(),
                                inv.status(), inv.totalAmount(), inv.discountAmount(), inv.waivedAmount(),
                                inv.netCollectedAmount(), inv.refundedAmount(), inv.balanceAmount()
                        )).toList()
                );
            }
            case CENTRE_ADMIN -> {
                ReportDtos.CentreAdminReportDto r = getCentreAdminReport(fromDate, toDate);
                yield new ReportDtos.ExportTableModel(
                        "Centre Administration Report",
                        "Period: " + r.fromDate() + " to " + r.toDate(),
                        centre.name(), r.timezone(),
                        List.of(
                                "Students — Total: " + r.totalStudents() + " | Active: " + r.activeStudents() + " | New Admissions: " + r.newAdmissionsInPeriod() + " | Inactive/Archived: " + (r.inactiveStudents() + r.archivedStudents()),
                                "Batches — Active: " + r.activeBatches() + " (Unassigned: " + r.unassignedActiveBatches() + ") | Active Tutors: " + r.activeTutors()
                        ),
                        List.of("Tutor Name", "Status", "Assigned Batches", "Sessions in Period", "Completed", "Cancelled", "Attendance Marked"),
                        r.tutorActivity().stream().<List<Object>>map(t -> List.of(
                                t.tutorName(), t.status(), t.assignedBatchesCount(),
                                t.totalSessionsInPeriod(), t.completedSessionsInPeriod(), t.cancelledSessionsInPeriod(),
                                t.attendanceRecordsMarked()
                        )).toList()
                );
            }
            case STUDENT_REPORT -> {
                if (studentId == null) {
                    throw new ApiException(ErrorCode.VALIDATION_ERROR, "studentId is required for STUDENT_REPORT.");
                }
                ReportDtos.StudentIndividualReportDto r = getStudentReport(studentId, fromDate, toDate, requestedScope);
                yield new ReportDtos.ExportTableModel(
                        "Individual Student Report — " + r.fullName(),
                        "Admission: " + r.admissionNumber() + " | Grade: " + r.grade() + " | Period: " + r.fromDate() + " to " + r.toDate(),
                        centre.name(), r.timezone(),
                        List.of(
                                "Attendance: " + r.attendancePresent() + " Present, " + r.attendanceAbsent() + " Absent, " + r.attendanceLate() + " Late, " + r.attendanceLeave() + " Leave (" + r.attendancePercentage() + "%)",
                                "Fees (" + r.currencyCode() + "): Billed " + r.totalBilled().toPlainString() + " | Paid " + r.totalPaid().toPlainString() + " | Balance " + r.outstandingBalance().toPlainString() + " | WhatsApp Sent: " + r.whatsappNotificationsSent()
                        ),
                        List.of("Invoice No", "Billing Month", "Due Date", "Status", "Total", "Net Paid", "Balance"),
                        r.invoices().stream().<List<Object>>map(inv -> List.of(
                                inv.invoiceNumber(), inv.billingMonth(), inv.dueDate().toString(),
                                inv.status(), inv.totalAmount(), inv.netCollectedAmount(), inv.balanceAmount()
                        )).toList()
                );
            }
        };
    }

    // --- Scope & Helper Methods ---

    public void assertCanCreateReport(ReportType type, String requestedScope) {
        TenantContext ctx = requireContext();
        if (type == ReportType.FINANCE || type == ReportType.CENTRE_ADMIN) {
            assertCentreWideReportPermission(ctx);
        }
        resolveScope(ctx, ctx.tenantId(), requestedScope);
    }

    private ScopeContext resolveScope(TenantContext ctx, UUID tenantId, String requestedScope) {
        boolean canViewAll = ctx.hasPermission("REPORTS_VIEW_ALL");
        boolean canViewAssigned = ctx.hasPermission("REPORTS_VIEW_ASSIGNED");
        if (!canViewAll && !canViewAssigned) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Missing report viewing permission.");
        }
        if ("ALL".equalsIgnoreCase(requestedScope) && !canViewAll) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Tutors without REPORTS_VIEW_ALL permission cannot request centre-wide reports."
            );
        }
        boolean assignedOnly = !canViewAll || "ASSIGNED".equalsIgnoreCase(requestedScope);
        Set<UUID> allowedBatchIds = assignedOnly
                ? batchService.resolveTutorIdForUser(tenantId, ctx.userId())
                        .map(tid -> new HashSet<>(batchService.findBatchIdsForTutor(tenantId, tid)))
                        .orElseGet(HashSet::new)
                : Set.of();
        return new ScopeContext(assignedOnly, allowedBatchIds, assignedOnly ? "ASSIGNED" : "ALL");
    }

    private static void assertCentreWideReportPermission(TenantContext ctx) {
        if (!ctx.hasPermission("REPORTS_VIEW_ALL")) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "REPORTS_VIEW_ALL permission is required for centre-wide finance or administration reports."
            );
        }
    }

    private Map<UUID, String> buildTutorNamesMap(UUID tenantId) {
        return tutorDirectoryService.listTutors(null).stream()
                .collect(Collectors.toMap(BatchDtos.TutorDto::id, BatchDtos.TutorDto::fullName, (a, b) -> a));
    }

    private static ReportDtos.NotificationBreakdownDto toNotificationBreakdown(List<Notification> rows) {
        int sent = 0;
        int delivered = 0;
        int read = 0;
        int failed = 0;
        int queued = 0;
        int cancelled = 0;
        for (Notification n : rows) {
            switch (n.getStatus()) {
                case SENT -> sent++;
                case DELIVERED -> delivered++;
                case READ -> read++;
                case FAILED -> failed++;
                case PENDING, QUEUED -> queued++;
                case CANCELLED -> cancelled++;
            }
        }
        return new ReportDtos.NotificationBreakdownDto(
                rows.size(), sent, delivered, read, failed, queued, cancelled
        );
    }

    private static int countAttendance(List<AttendanceRecord> list, AttendanceStatus status) {
        int count = 0;
        for (AttendanceRecord r : list) {
            if (r.getStatus() == status) count++;
        }
        return count;
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static YearMonth parseYearMonthOrDefault(String raw, LocalDate today) {
        if (raw == null || raw.isBlank()) {
            return YearMonth.from(today);
        }
        try {
            return YearMonth.parse(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "month parameter must use YYYY-MM format.");
        }
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private record ScopeContext(boolean assignedOnly, Set<UUID> allowedBatchIds, String scopeLabel) {
    }
}
