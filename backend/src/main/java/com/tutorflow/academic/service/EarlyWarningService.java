package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.EarlyWarningConfig;
import com.tutorflow.academic.domain.HomeworkAssignment;
import com.tutorflow.academic.domain.HomeworkStatus;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.domain.TestAttendanceStatus;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.EarlyWarningConfigRepository;
import com.tutorflow.academic.repository.HomeworkAssignmentRepository;
import com.tutorflow.academic.repository.HomeworkSubmissionRepository;
import com.tutorflow.academic.repository.TestResultRepository;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Private, strictly deterministic rule-based Early-Warning Alerts for Admin and authorised tutors.
 * Evaluates factual thresholds only (no AI weakness detection or negative student labels).
 */
@Service
public class EarlyWarningService {

    public enum AlertRuleType {
        CONTINUOUS_ABSENCE,
        REPEATED_LATE_ARRIVAL,
        INCOMPLETE_HOMEWORK,
        DECLINING_EXAM_MARKS
    }

    public record AlertConfigDto(
            int continuousAbsenceDays,
            int repeatedLateCount,
            int incompleteHomeworkCount,
            int marksDeclinePct,
            int lookbackDays
    ) {
        public static AlertConfigDto defaults() {
            return new AlertConfigDto(3, 3, 3, 15, 30);
        }
    }

    public record StudentAlertDto(
            UUID studentId,
            String studentName,
            String admissionNumber,
            AlertRuleType ruleType,
            String title,
            String detail,
            int metricValue,
            int thresholdValue
    ) {
    }

    private final EarlyWarningConfigRepository configRepository;
    private final AttendanceRecordRepository attendanceRepository;
    private final HomeworkAssignmentRepository homeworkAssignmentRepository;
    private final HomeworkSubmissionRepository homeworkSubmissionRepository;
    private final AcademicTestRepository testRepository;
    private final TestResultRepository testResultRepository;
    private final StudentService studentService;
    private final BatchService batchService;
    private final TenantService tenantService;
    private final Clock clock;

    public EarlyWarningService(
            EarlyWarningConfigRepository configRepository,
            AttendanceRecordRepository attendanceRepository,
            HomeworkAssignmentRepository homeworkAssignmentRepository,
            HomeworkSubmissionRepository homeworkSubmissionRepository,
            AcademicTestRepository testRepository,
            TestResultRepository testResultRepository,
            StudentService studentService,
            BatchService batchService,
            TenantService tenantService,
            Clock clock
    ) {
        this.configRepository = configRepository;
        this.attendanceRepository = attendanceRepository;
        this.homeworkAssignmentRepository = homeworkAssignmentRepository;
        this.homeworkSubmissionRepository = homeworkSubmissionRepository;
        this.testRepository = testRepository;
        this.testResultRepository = testResultRepository;
        this.studentService = studentService;
        this.batchService = batchService;
        this.tenantService = tenantService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AlertConfigDto getConfig() {
        TenantContext ctx = requireContext();
        return configRepository.findByTenantId(ctx.tenantId())
                .map(c -> new AlertConfigDto(
                        c.getContinuousAbsenceDays(),
                        c.getRepeatedLateCount(),
                        c.getIncompleteHomeworkCount(),
                        c.getMarksDeclinePct(),
                        c.getLookbackDays()
                ))
                .orElseGet(AlertConfigDto::defaults);
    }

    @Transactional
    public AlertConfigDto updateConfig(AlertConfigDto req) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        EarlyWarningConfig entity = configRepository.findByTenantId(tenantId).orElseGet(() -> {
            EarlyWarningConfig fresh = new EarlyWarningConfig();
            fresh.setTenantId(tenantId);
            return fresh;
        });
        entity.setContinuousAbsenceDays(Math.max(1, req.continuousAbsenceDays()));
        entity.setRepeatedLateCount(Math.max(1, req.repeatedLateCount()));
        entity.setIncompleteHomeworkCount(Math.max(1, req.incompleteHomeworkCount()));
        entity.setMarksDeclinePct(Math.max(1, req.marksDeclinePct()));
        entity.setLookbackDays(Math.max(7, Math.min(180, req.lookbackDays())));
        EarlyWarningConfig saved = configRepository.save(entity);
        return new AlertConfigDto(
                saved.getContinuousAbsenceDays(),
                saved.getRepeatedLateCount(),
                saved.getIncompleteHomeworkCount(),
                saved.getMarksDeclinePct(),
                saved.getLookbackDays()
        );
    }

    @Transactional(readOnly = true)
    public List<StudentAlertDto> evaluateAlerts() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        AlertConfigDto cfg = getConfig();

        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        ZoneId zone = ZoneId.of(centre != null ? centre.timezone() : "Asia/Kolkata");
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate fromDate = today.minusDays(cfg.lookbackDays());

        boolean viewAll = ctx.hasPermission("ACADEMICS_MANAGE") || ctx.hasPermission("STUDENT_VIEW_ALL");
        Set<UUID> allowedStudentIds = null;
        if (!viewAll) {
            List<UUID> assignedBatches = batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId());
            Set<UUID> collected = new LinkedHashSet<>();
            for (UUID bId : assignedBatches) {
                collected.addAll(batchService.findActiveEnrolledStudentIdsForBatch(tenantId, bId));
            }
            allowedStudentIds = collected;
        }

        Set<UUID> finalAllowed = allowedStudentIds;
        Map<UUID, StudentService.ReportStudentBrief> activeStudents = studentService.findAllStudentsSummaryForTenant(tenantId)
                .stream()
                .filter(s -> s.status() == StudentStatus.ACTIVE)
                .filter(s -> finalAllowed == null || finalAllowed.contains(s.studentId()))
                .collect(Collectors.toMap(StudentService.ReportStudentBrief::studentId, s -> s));

        if (activeStudents.isEmpty()) {
            return List.of();
        }

        List<AttendanceRecord> attendance = attendanceRepository
                .findByTenantIdAndSessionDateBetweenOrderBySessionDateAscCreatedAtAsc(tenantId, fromDate, today);

        List<HomeworkSubmission> submissions = homeworkSubmissionRepository.findByTenantId(tenantId);
        Set<UUID> hwIds = submissions.stream().map(HomeworkSubmission::getHomeworkId).collect(Collectors.toSet());
        Map<UUID, HomeworkAssignment> hwById = hwIds.isEmpty()
                ? Map.of()
                : homeworkAssignmentRepository.findAllById(hwIds).stream()
                        .collect(Collectors.toMap(HomeworkAssignment::getId, h -> h));

        List<AcademicTest> publishedTests = testRepository.findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId)
                .stream()
                .filter(t -> t.getStatus() == TestStatus.PUBLISHED && !t.getTestDate().isBefore(today.minusDays(120)))
                .toList();
        List<UUID> testIds = publishedTests.stream().map(AcademicTest::getId).toList();
        List<TestResult> results = testIds.isEmpty() ? List.of() : testResultRepository.findByTenantIdAndTestIdIn(tenantId, testIds);

        return evaluateDeterministicAlerts(cfg, today, activeStudents, attendance, submissions, hwById, publishedTests, results);
    }

    List<StudentAlertDto> evaluateDeterministicAlerts(
            AlertConfigDto cfg,
            LocalDate today,
            Map<UUID, StudentService.ReportStudentBrief> activeStudents,
            List<AttendanceRecord> attendance,
            List<HomeworkSubmission> submissions,
            Map<UUID, HomeworkAssignment> hwById,
            List<AcademicTest> publishedTests,
            List<TestResult> results
    ) {
        List<StudentAlertDto> alerts = new ArrayList<>();

        Map<UUID, List<AttendanceRecord>> attByStudent = attendance.stream()
                .filter(a -> activeStudents.containsKey(a.getStudentId()))
                .collect(Collectors.groupingBy(AttendanceRecord::getStudentId));

        Map<UUID, List<HomeworkSubmission>> hwByStudent = submissions.stream()
                .filter(s -> activeStudents.containsKey(s.getStudentId()))
                .collect(Collectors.groupingBy(HomeworkSubmission::getStudentId));

        Map<UUID, AcademicTest> testById = publishedTests.stream().collect(Collectors.toMap(AcademicTest::getId, t -> t));
        Map<UUID, List<TestResult>> resultsByStudent = results.stream()
                .filter(r -> activeStudents.containsKey(r.getStudentId()) && r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getPercentage() != null)
                .collect(Collectors.groupingBy(TestResult::getStudentId));

        for (StudentService.ReportStudentBrief stu : activeStudents.values()) {
            UUID sId = stu.studentId();

            // Rule 1 & 2: Continuous Absence & Repeated Late Arrival
            List<AttendanceRecord> stuAtt = attByStudent.getOrDefault(sId, List.of()).stream()
                    .sorted(Comparator.comparing(AttendanceRecord::getSessionDate).reversed())
                    .toList();

            int consecutiveAbsent = 0;
            LocalDate lastCountedDate = null;
            for (AttendanceRecord rec : stuAtt) {
                if (rec.getSessionDate().equals(lastCountedDate)) continue;
                lastCountedDate = rec.getSessionDate();
                if (rec.getStatus() == AttendanceStatus.ABSENT) {
                    consecutiveAbsent++;
                } else {
                    break;
                }
            }
            if (consecutiveAbsent >= cfg.continuousAbsenceDays()) {
                alerts.add(new StudentAlertDto(
                        sId, stu.fullName(), stu.admissionNumber(),
                        AlertRuleType.CONTINUOUS_ABSENCE,
                        "Continuous absence",
                        consecutiveAbsent + " consecutive absent day(s) in recent sessions.",
                        consecutiveAbsent, cfg.continuousAbsenceDays()
                ));
            }

            int lateCount = (int) stuAtt.stream()
                    .filter(r -> r.getStatus() == AttendanceStatus.LATE || r.isLateArrival())
                    .count();
            if (lateCount >= cfg.repeatedLateCount()) {
                alerts.add(new StudentAlertDto(
                        sId, stu.fullName(), stu.admissionNumber(),
                        AlertRuleType.REPEATED_LATE_ARRIVAL,
                        "Repeated late arrivals",
                        lateCount + " late arrival(s) in the last " + cfg.lookbackDays() + " days.",
                        lateCount, cfg.repeatedLateCount()
                ));
            }

            // Rule 3: Repeated Incomplete / Overdue Homework
            int incompleteHw = 0;
            for (HomeworkSubmission sub : hwByStudent.getOrDefault(sId, List.of())) {
                HomeworkAssignment hw = hwById.get(sub.getHomeworkId());
                boolean overduePending = hw != null && hw.getDueDate().isBefore(today)
                        && (sub.getStatus() == HomeworkStatus.ASSIGNED || sub.getStatus() == HomeworkStatus.PENDING);
                if (sub.getStatus() == HomeworkStatus.OVERDUE
                        || sub.getStatus() == HomeworkStatus.PARTIALLY_COMPLETED
                        || overduePending) {
                    incompleteHw++;
                }
            }
            if (incompleteHw >= cfg.incompleteHomeworkCount()) {
                alerts.add(new StudentAlertDto(
                        sId, stu.fullName(), stu.admissionNumber(),
                        AlertRuleType.INCOMPLETE_HOMEWORK,
                        "Incomplete or overdue homework",
                        incompleteHw + " homework task(s) remain partially completed or overdue.",
                        incompleteHw, cfg.incompleteHomeworkCount()
                ));
            }

            // Rule 4: Declining Marks in Comparable Tests (same subject)
            Map<String, List<TestResult>> bySubject = new LinkedHashMap<>();
            for (TestResult r : resultsByStudent.getOrDefault(sId, List.of())) {
                AcademicTest t = testById.get(r.getTestId());
                if (t == null) continue;
                bySubject.computeIfAbsent(t.getSubjectName(), k -> new ArrayList<>()).add(r);
            }
            for (Map.Entry<String, List<TestResult>> entry : bySubject.entrySet()) {
                List<TestResult> subjRes = entry.getValue().stream()
                        .sorted(Comparator.comparing(r -> testById.get(r.getTestId()).getTestDate()))
                        .toList();
                if (subjRes.size() < 2) continue;
                BigDecimal prevPct = subjRes.get(subjRes.size() - 2).getPercentage();
                BigDecimal latestPct = subjRes.get(subjRes.size() - 1).getPercentage();
                int drop = prevPct.subtract(latestPct).intValue();
                if (drop >= cfg.marksDeclinePct()) {
                    alerts.add(new StudentAlertDto(
                            sId, stu.fullName(), stu.admissionNumber(),
                            AlertRuleType.DECLINING_EXAM_MARKS,
                            "Declining marks in " + entry.getKey(),
                            "Score changed from " + prevPct + "% to " + latestPct + "% (" + drop + "% drop).",
                            drop, cfg.marksDeclinePct()
                    ));
                }
            }
        }

        return alerts;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
