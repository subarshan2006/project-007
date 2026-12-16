package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.GradingPolicy;
import com.tutorflow.academic.domain.RemarkApprovalStatus;
import com.tutorflow.academic.domain.Subject;
import com.tutorflow.academic.domain.TestAttendanceStatus;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TestResultRevision;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.domain.TutorRemark;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.SubjectRepository;
import com.tutorflow.academic.repository.TestResultRepository;
import com.tutorflow.academic.repository.TestResultRevisionRepository;
import com.tutorflow.academic.repository.TutorRemarkRepository;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.attendance.service.AttendanceService;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorAcademicCleanupPort;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentAcademicTabPort;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Owns Sprint 9 academic subjects, tests, result recording with post-publish revision history,
 * cohort/student academic analytics, tutor remarks, and data-grounded AI summaries requiring human review.
 */
@Service
public class AcademicService implements StudentAcademicTabPort, TutorAcademicCleanupPort {

    private static final Logger log = LoggerFactory.getLogger(AcademicService.class);
    private static final String REMARK_TEMPLATE_CODE = "ACADEMIC_REMARK_V1";
    private static final String EVENT_ACADEMIC_REMARK = "ACADEMIC_REMARK";
    private static final String TEST_RESULT_TEMPLATE_CODE = "TEST_RESULT_V1";
    private static final String TEST_RESULT_BODY_TEMPLATE =
            "Hello, {{1}} scored {{2}}/{{3}} ({{4}}%, Grade {{5}}) in {{6}} - {{7}} ({{8}}).";

    private final SubjectRepository subjectRepository;
    private final AcademicTestRepository testRepository;
    private final TestResultRepository resultRepository;
    private final TestResultRevisionRepository revisionRepository;
    private final TutorRemarkRepository remarkRepository;
    private final AttendanceRecordRepository attendanceRepository;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public AcademicService(
            SubjectRepository subjectRepository,
            AcademicTestRepository testRepository,
            TestResultRepository resultRepository,
            TestResultRevisionRepository revisionRepository,
            TutorRemarkRepository remarkRepository,
            AttendanceRecordRepository attendanceRepository,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            StudentService studentService,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            AuditRecorder auditRecorder,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.subjectRepository = subjectRepository;
        this.testRepository = testRepository;
        this.resultRepository = resultRepository;
        this.revisionRepository = revisionRepository;
        this.remarkRepository = remarkRepository;
        this.attendanceRepository = attendanceRepository;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // --- Subjects ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.SubjectDto> listSubjects() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return subjectRepository.findByTenantIdOrderByNameAsc(tenantId).stream()
                .map(AcademicDtos.SubjectDto::from)
                .toList();
    }

    @Transactional
    public AcademicDtos.SubjectDto createSubject(String code, String name) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        String trimmedName = name.trim();
        if (subjectRepository.findByTenantIdAndNameIgnoreCase(tenantId, trimmedName).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "Subject '" + trimmedName + "' already exists in this centre.");
        }
        Subject subject = new Subject();
        subject.setTenantId(tenantId);
        subject.setCode(StringUtils.hasText(code) ? code.trim().toUpperCase(Locale.ROOT) : null);
        subject.setName(trimmedName);
        subject.setActive(true);
        Subject saved = subjectRepository.save(subject);
        auditRecorder.record(
                tenantId, ctx.userId(), "SUBJECT_CREATED", "SUBJECT",
                saved.getId().toString(), null, Map.of("name", saved.getName())
        );
        return AcademicDtos.SubjectDto.from(saved);
    }

    // --- Tests & Subject/Lifecycle Management ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.TestDto> listTests(UUID batchId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        List<AcademicTest> tests;
        if (batchId != null) {
            batchService.requireAccessibleBatch(tenantId, batchId);
            tests = testRepository.findByTenantIdAndBatchIdInOrderByTestDateDescCreatedAtDesc(tenantId, List.of(batchId));
        } else if (hasAllBatchAccess(ctx)) {
            tests = testRepository.findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId);
        } else {
            List<UUID> assignedBatchIds = batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId());
            tests = assignedBatchIds.isEmpty()
                    ? List.of()
                    : testRepository.findByTenantIdAndBatchIdInOrderByTestDateDescCreatedAtDesc(tenantId, assignedBatchIds);
        }

        if (tests.isEmpty()) {
            return List.of();
        }
        return hydrateTests(tenantId, tests);
    }

    @Transactional
    public AcademicDtos.TestDto createTest(CreateTestCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        BatchDtos.BatchDto batch = batchService.getBatch(cmd.batchId());
        validateMarksConfig(cmd.maxMarks(), cmd.passingMarks());

        ResolvedSubject resolvedSubject = resolveSubject(tenantId, cmd.subjectId(), cmd.subjectName());

        AcademicTest test = new AcademicTest();
        test.setTenantId(tenantId);
        test.setBatchId(batch.id());
        test.setSubjectId(resolvedSubject.subjectId());
        test.setSubjectName(resolvedSubject.subjectName());
        test.setTitle(cmd.title().trim());
        test.setTestDate(cmd.testDate());
        test.setMaxMarks(cmd.maxMarks().setScale(2, RoundingMode.HALF_UP));
        test.setPassingMarks(cmd.passingMarks() != null
                ? cmd.passingMarks().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        test.setGradingPolicy(cmd.gradingPolicy() != null ? cmd.gradingPolicy() : GradingPolicy.PERCENTAGE);
        test.setStatus(cmd.publishImmediately() ? TestStatus.PUBLISHED : TestStatus.DRAFT);
        test.setAssignedTutorId(batch.assignedTutor() != null ? batch.assignedTutor().id() : null);
        test.setCreatedByUserId(ctx.userId());
        if (cmd.publishImmediately()) {
            test.setPublishedAt(clock.instant());
        }

        AcademicTest saved = testRepository.save(test);
        auditRecorder.record(
                tenantId, ctx.userId(), "TEST_CREATED", "TEST",
                saved.getId().toString(), null, snapshotTest(saved)
        );
        return hydrateTests(tenantId, List.of(saved)).getFirst();
    }

    public AcademicDtos.TestDto updateTest(UUID testId, UpdateTestCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        UpdatedTestWork work = txTemplate.execute(status -> {
            AcademicTest test = requireAccessibleTest(tenantId, testId);
            if (test.getStatus() == TestStatus.CANCELLED) {
                throw new ApiException(ErrorCode.CONFLICT, "Cancelled tests cannot be modified.");
            }

            Map<String, Object> before = snapshotTest(test);
            boolean wasDraft = test.getStatus() == TestStatus.DRAFT;
            BigDecimal nextMax = cmd.maxMarks() != null ? cmd.maxMarks() : test.getMaxMarks();
            BigDecimal nextPass = cmd.passingMarks() != null ? cmd.passingMarks() : test.getPassingMarks();
            validateMarksConfig(nextMax, nextPass);

            if (StringUtils.hasText(cmd.title())) {
                test.setTitle(cmd.title().trim());
            }
            if (cmd.testDate() != null) {
                test.setTestDate(cmd.testDate());
            }
            if (cmd.subjectId() != null || StringUtils.hasText(cmd.subjectName())) {
                ResolvedSubject resolved = resolveSubject(tenantId, cmd.subjectId(), cmd.subjectName());
                test.setSubjectId(resolved.subjectId());
                test.setSubjectName(resolved.subjectName());
            }
            if (cmd.gradingPolicy() != null) {
                test.setGradingPolicy(cmd.gradingPolicy());
            }
            test.setMaxMarks(nextMax.setScale(2, RoundingMode.HALF_UP));
            test.setPassingMarks(nextPass.setScale(2, RoundingMode.HALF_UP));
            if (cmd.publish() && wasDraft) {
                test.setStatus(TestStatus.PUBLISHED);
                test.setPublishedAt(clock.instant());
            }

            AcademicTest saved = testRepository.save(test);

            List<TestResult> existingResults = resultRepository.findByTenantIdAndTestIdOrderByCreatedAtAsc(tenantId, testId);
            if (!existingResults.isEmpty()) {
                for (TestResult r : existingResults) {
                    if (r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getMarksObtained() != null) {
                        if (r.getMarksObtained().compareTo(saved.getMaxMarks()) > 0) {
                            throw new ApiException(
                                    ErrorCode.CONFLICT,
                                    "Cannot lower max marks below already recorded student score (" + r.getMarksObtained() + ")."
                            );
                        }
                        applyComputedScores(saved, r, r.getMarksObtained());
                    }
                }
                resultRepository.saveAll(existingResults);
            }

            List<UUID> outboxIds = List.of();
            if (wasDraft && saved.getStatus() == TestStatus.PUBLISHED && !existingResults.isEmpty()) {
                outboxIds = enqueueTestResultNotifications(tenantId, saved, existingResults);
            }

            auditRecorder.record(
                    tenantId, ctx.userId(), "TEST_UPDATED", "TEST",
                    saved.getId().toString(), before, snapshotTest(saved)
            );
            return new UpdatedTestWork(hydrateTests(tenantId, List.of(saved)).getFirst(), outboxIds);
        });

        if (work != null && !work.outboxIds().isEmpty()) {
            dispatchTestResultOutboxSafely(work.outboxIds());
        }
        return work != null ? work.test() : null;
    }

    @Transactional
    public AcademicDtos.TestDto cancelTest(UUID testId, String reason) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        AcademicTest test = requireAccessibleTest(tenantId, testId);
        if (test.getStatus() == TestStatus.CANCELLED) {
            throw new ApiException(ErrorCode.CONFLICT, "Test is already cancelled.");
        }
        if (!StringUtils.hasText(reason)) {
            throw validationError("reason", "Cancellation reason is required.");
        }

        Map<String, Object> before = snapshotTest(test);
        test.setStatus(TestStatus.CANCELLED);
        test.setCancelledAt(clock.instant());
        test.setCancelReason(reason.trim());
        AcademicTest saved = testRepository.save(test);
        auditRecorder.record(
                tenantId, ctx.userId(), "TEST_CANCELLED", "TEST",
                saved.getId().toString(), before, snapshotTest(saved)
        );
        return hydrateTests(tenantId, List.of(saved)).getFirst();
    }

    @Override
    @Transactional
    public int reassignTestsForDepartedTutor(UUID tenantId, UUID previousTutorId, UUID replacementTutorId) {
        if (previousTutorId == null) {
            return 0;
        }
        List<AcademicTest> openTests = testRepository.findByTenantIdAndAssignedTutorIdAndStatusNot(
                tenantId, previousTutorId, TestStatus.CANCELLED
        );
        if (openTests.isEmpty()) {
            return 0;
        }
        for (AcademicTest test : openTests) {
            test.setAssignedTutorId(replacementTutorId);
        }
        testRepository.saveAll(openTests);
        return openTests.size();
    }

    // --- Results & Post-Publish Revision History ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.TestResultDto> listTestResults(UUID testId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        AcademicTest test = requireAccessibleTest(tenantId, testId);
        List<TestResult> results = resultRepository.findByTenantIdAndTestIdOrderByCreatedAtAsc(tenantId, testId);
        if (results.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = results.stream().map(TestResult::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);

        return results.stream()
                .map(r -> {
                    StudentDtos.StudentBrief sb = briefs.get(r.getStudentId());
                    return AcademicDtos.TestResultDto.from(
                            r,
                            sb != null ? sb.fullName() : "Student",
                            sb != null ? sb.admissionNumber() : "",
                            test.getMaxMarks()
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AcademicDtos.TestResultRevisionDto> listTestRevisions(UUID testId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        requireAccessibleTest(tenantId, testId);
        List<TestResultRevision> revisions = revisionRepository.findByTenantIdAndTestIdOrderByCreatedAtDesc(tenantId, testId);
        if (revisions.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = revisions.stream().map(TestResultRevision::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        return revisions.stream()
                .map(rev -> {
                    StudentDtos.StudentBrief sb = briefs.get(rev.getStudentId());
                    return AcademicDtos.TestResultRevisionDto.from(rev, sb != null ? sb.fullName() : "Student");
                })
                .toList();
    }

    public List<AcademicDtos.TestResultDto> recordOrReviseResults(
            UUID testId,
            boolean publishTest,
            List<ResultEntryCommand> entries
    ) {
        return recordOrReviseResults(testId, publishTest, null, entries);
    }

    public List<AcademicDtos.TestResultDto> recordOrReviseResults(
            UUID testId,
            boolean publishTest,
            Boolean notifyParents,
            List<ResultEntryCommand> entries
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        RecordedResultsWork work = txTemplate.execute(status -> {
            AcademicTest test = requireAccessibleTest(tenantId, testId);
            if (test.getStatus() == TestStatus.CANCELLED) {
                throw new ApiException(ErrorCode.CONFLICT, "Cannot record or edit results on a cancelled test.");
            }
            if (entries == null || entries.isEmpty()) {
                throw validationError("entries", "At least one student result entry is required.");
            }

            boolean wasPublishedBefore = test.getStatus() == TestStatus.PUBLISHED;
            Set<UUID> targetStudentIds = entries.stream().map(ResultEntryCommand::studentId).collect(Collectors.toSet());
            Map<UUID, StudentDtos.StudentBrief> studentMap = studentService.findStudentBriefsForTenant(tenantId, targetStudentIds);

            List<TestResult> savedResults = new ArrayList<>();
            List<TestResult> changedOrNewResults = new ArrayList<>();
            for (ResultEntryCommand entry : entries) {
                if (!studentMap.containsKey(entry.studentId())) {
                    throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found in your centre.");
                }
                validateResultEntry(test, entry);

                TestResult existing = resultRepository
                        .findByTenantIdAndTestIdAndStudentId(tenantId, testId, entry.studentId())
                        .orElse(null);

                if (existing == null) {
                    TestResult created = new TestResult();
                    created.setTenantId(tenantId);
                    created.setTestId(testId);
                    created.setStudentId(entry.studentId());
                    applyEntryValues(test, created, entry, ctx.userId());
                    TestResult saved = resultRepository.save(created);
                    savedResults.add(saved);
                    changedOrNewResults.add(saved);
                    continue;
                }

                boolean marksChanged = !Objects.equals(
                        normalizeScale(existing.getMarksObtained()),
                        normalizeScale(entry.attendanceStatus() == TestAttendanceStatus.APPEARED ? entry.marksObtained() : null)
                );
                boolean statusChanged = existing.getAttendanceStatus() != entry.attendanceStatus();

                if (wasPublishedBefore && (marksChanged || statusChanged)) {
                    if (!StringUtils.hasText(entry.revisionReason())) {
                        throw validationError(
                                "revisionReason",
                                "Editing published test marks requires an explicit revision reason."
                        );
                    }
                    TestResultRevision revision = new TestResultRevision();
                    revision.setTenantId(tenantId);
                    revision.setTestResultId(existing.getId());
                    revision.setTestId(testId);
                    revision.setStudentId(entry.studentId());
                    revision.setPreviousMarks(existing.getMarksObtained());
                    revision.setPreviousAttendanceStatus(existing.getAttendanceStatus());
                    applyEntryValues(test, existing, entry, ctx.userId());
                    existing.setRevisionCount(existing.getRevisionCount() + 1);
                    revision.setNewMarks(existing.getMarksObtained());
                    revision.setNewAttendanceStatus(existing.getAttendanceStatus());
                    revision.setRevisionReason(entry.revisionReason().trim());
                    revision.setEditedByUserId(ctx.userId());
                    TestResult saved = resultRepository.save(existing);
                    savedResults.add(saved);
                    changedOrNewResults.add(saved);
                    revisionRepository.save(revision);
                } else {
                    applyEntryValues(test, existing, entry, ctx.userId());
                    savedResults.add(resultRepository.save(existing));
                }
            }

            if (publishTest && test.getStatus() == TestStatus.DRAFT) {
                test.setStatus(TestStatus.PUBLISHED);
                test.setPublishedAt(clock.instant());
                test = testRepository.save(test);
            }

            List<UUID> outboxIds = List.of();
            boolean shouldNotify = !Boolean.FALSE.equals(notifyParents);
            if (shouldNotify && test.getStatus() == TestStatus.PUBLISHED) {
                if (!wasPublishedBefore) {
                    // Transitioned DRAFT -> PUBLISHED: notify all recorded results on this test
                    List<TestResult> allTestResults =
                            resultRepository.findByTenantIdAndTestIdOrderByCreatedAtAsc(tenantId, testId);
                    outboxIds = enqueueTestResultNotifications(tenantId, test, allTestResults);
                } else if (!changedOrNewResults.isEmpty()) {
                    // Already PUBLISHED: notify only newly added or revised results
                    outboxIds = enqueueTestResultNotifications(tenantId, test, changedOrNewResults);
                }
            }

            auditRecorder.record(
                    tenantId, ctx.userId(), "TEST_RESULTS_RECORDED", "TEST",
                    testId.toString(), null,
                    Map.of(
                            "entriesProcessed", savedResults.size(),
                            "published", test.getStatus().name(),
                            "notificationsQueued", outboxIds.size()
                    )
            );

            return new RecordedResultsWork(listTestResults(testId), outboxIds);
        });

        if (work != null && !work.outboxIds().isEmpty()) {
            dispatchTestResultOutboxSafely(work.outboxIds());
        }
        return work != null ? work.results() : List.of();
    }

    public AcademicDtos.TestResultNotificationSummary notifyPublishedTestResults(UUID testId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        List<UUID> outboxIds = txTemplate.execute(status -> {
            AcademicTest test = requireAccessibleTest(tenantId, testId);
            if (test.getStatus() != TestStatus.PUBLISHED) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Only PUBLISHED tests can send result notifications to parents."
                );
            }
            List<TestResult> allResults =
                    resultRepository.findByTenantIdAndTestIdOrderByCreatedAtAsc(tenantId, testId);
            List<UUID> queued = enqueueTestResultNotifications(tenantId, test, allResults);
            auditRecorder.record(
                    tenantId, ctx.userId(), "TEST_RESULTS_NOTIFIED", "TEST",
                    testId.toString(), null, Map.of("notificationsQueued", queued.size())
            );
            return queued;
        });

        int sent = 0;
        int queued = 0;
        int skippedOrFailed = 0;
        if (outboxIds != null) {
            for (UUID outboxId : outboxIds) {
                try {
                    NotificationWorkerService.ImmediateDispatchResult res =
                            workerService.processOutboxEventAndDeliverNow(outboxId);
                    if (res.sent()) {
                        sent++;
                    } else if (res.queuedForRetry()) {
                        queued++;
                    } else {
                        skippedOrFailed++;
                    }
                } catch (Exception ex) {
                    log.warn("Immediate test result dispatch failed for outboxId={}", outboxId, ex);
                    queued++;
                }
            }
        }
        return new AcademicDtos.TestResultNotificationSummary(
                testId,
                outboxIds != null ? outboxIds.size() : 0,
                sent,
                queued,
                skippedOrFailed
        );
    }

    private List<UUID> enqueueTestResultNotifications(
            UUID tenantId,
            AcademicTest test,
            List<TestResult> results
    ) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = results.stream().map(TestResult::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        TenantProfileDto centre = tenantService.getCurrentCentre();

        List<UUID> outboxIds = new ArrayList<>();
        String maxMarksStr = test.getMaxMarks().setScale(2, RoundingMode.HALF_UP).toPlainString();
        for (TestResult r : results) {
            if (r.getAttendanceStatus() == TestAttendanceStatus.EXEMPT) {
                continue;
            }
            StudentDtos.StudentBrief sb = briefs.get(r.getStudentId());
            if (sb == null || sb.status() != StudentStatus.ACTIVE) {
                continue;
            }
            String marksStr = r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getMarksObtained() != null
                    ? r.getMarksObtained().setScale(2, RoundingMode.HALF_UP).toPlainString()
                    : "Absent";
            String pctStr = r.getPercentage() != null
                    ? r.getPercentage().setScale(2, RoundingMode.HALF_UP).toPlainString()
                    : "0.00";
            String gradeStr = StringUtils.hasText(r.getGradeLabel())
                    ? r.getGradeLabel()
                    : (r.getAttendanceStatus() == TestAttendanceStatus.ABSENT ? "ABSENT" : "N/A");

            UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                    tenantId,
                    sb.id(),
                    NotificationService.EVENT_TEST_RESULT_PUBLISHED,
                    NotificationService.EVENT_TEST_RESULT_PUBLISHED,
                    TEST_RESULT_TEMPLATE_CODE,
                    "Exam & Test Result Update",
                    TEST_RESULT_BODY_TEMPLATE,
                    List.of(
                            sb.fullName(),
                            marksStr,
                            maxMarksStr,
                            pctStr,
                            gradeStr,
                            test.getSubjectName(),
                            test.getTitle(),
                            centre.name()
                    ),
                    "TEST_RESULT",
                    r.getId()
            ));
            outboxIds.add(outboxId);
        }
        return outboxIds;
    }

    private void dispatchTestResultOutboxSafely(List<UUID> outboxIds) {
        for (UUID outboxId : outboxIds) {
            try {
                workerService.processOutboxEventAndDeliverNow(outboxId);
            } catch (Exception ex) {
                log.warn("Immediate test result dispatch failed for outboxId={}; background worker will retry.", outboxId, ex);
            }
        }
    }

    // --- Academic Progress & Cohort Analytics ---

    @Transactional(readOnly = true)
    public AcademicDtos.AcademicAnalyticsDto getAnalytics(UUID batchId, UUID studentId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();

        List<AcademicTest> scopedTests;
        if (batchId != null) {
            batchService.requireAccessibleBatch(tenantId, batchId);
            scopedTests = testRepository.findByTenantIdAndBatchIdInOrderByTestDateDescCreatedAtDesc(tenantId, List.of(batchId));
        } else if (hasAllBatchAccess(ctx)) {
            scopedTests = testRepository.findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId);
        } else {
            List<UUID> assignedBatchIds = batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId());
            scopedTests = assignedBatchIds.isEmpty()
                    ? List.of()
                    : testRepository.findByTenantIdAndBatchIdInOrderByTestDateDescCreatedAtDesc(tenantId, assignedBatchIds);
        }

        List<AcademicTest> activeTests = scopedTests.stream()
                .filter(t -> t.getStatus() != TestStatus.CANCELLED)
                .toList();
        int publishedCount = (int) activeTests.stream().filter(t -> t.getStatus() == TestStatus.PUBLISHED).count();
        if (activeTests.isEmpty()) {
            return new AcademicDtos.AcademicAnalyticsDto(batchId, 0, 0, 0.0, 0.0, List.of());
        }

        Map<UUID, AcademicTest> testMap = activeTests.stream().collect(Collectors.toMap(AcademicTest::getId, t -> t));
        List<TestResult> results = resultRepository.findByTenantIdAndTestIdIn(tenantId, testMap.keySet());
        if (studentId != null) {
            if (!hasAllBatchAccess(ctx) && !batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId()).contains(studentId)) {
                throw new ApiException(ErrorCode.FORBIDDEN, "You can only view academic analytics for students in your assigned batches.");
            }
            results = results.stream().filter(r -> r.getStudentId().equals(studentId)).toList();
        }

        Set<UUID> studentIds = new LinkedHashSet<>();
        if (batchId != null && studentId == null) {
            studentIds.addAll(batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId));
        }
        results.forEach(r -> studentIds.add(r.getStudentId()));

        if (studentIds.isEmpty()) {
            return new AcademicDtos.AcademicAnalyticsDto(batchId, publishedCount, 0, 0.0, 0.0, List.of());
        }

        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        Map<UUID, List<TestResult>> resultsByStudent = results.stream()
                .collect(Collectors.groupingBy(TestResult::getStudentId));

        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));
        LocalDate attendanceFrom = today.minusDays(90);
        Map<UUID, List<AttendanceRecord>> attendanceByStudent = attendanceRepository
                .findByTenantIdAndSessionDateBetweenOrderBySessionDateAscCreatedAtAsc(tenantId, attendanceFrom, today)
                .stream()
                .filter(ar -> studentIds.contains(ar.getStudentId()))
                .collect(Collectors.groupingBy(AttendanceRecord::getStudentId));

        int totalAppeared = 0;
        int totalPassed = 0;
        double sumPctAll = 0.0;
        List<AcademicDtos.StudentProgressSummaryRow> rows = new ArrayList<>();

        for (UUID sId : studentIds) {
            StudentDtos.StudentBrief sb = briefs.get(sId);
            if (sb == null) {
                continue;
            }
            List<TestResult> stuResults = resultsByStudent.getOrDefault(sId, List.of());
            List<AcademicDtos.StudentTestTrendPoint> points = new ArrayList<>();
            int appeared = 0;
            int absent = 0;
            int exempt = 0;
            int passed = 0;
            double pctSum = 0.0;

            List<TestResult> chronological = stuResults.stream()
                    .filter(r -> testMap.containsKey(r.getTestId()))
                    .sorted((a, b) -> testMap.get(a.getTestId()).getTestDate().compareTo(testMap.get(b.getTestId()).getTestDate()))
                    .toList();

            for (TestResult r : chronological) {
                AcademicTest test = testMap.get(r.getTestId());
                if (r.getAttendanceStatus() == TestAttendanceStatus.APPEARED) {
                    appeared++;
                    totalAppeared++;
                    if (r.getPercentage() != null) {
                        double p = r.getPercentage().doubleValue();
                        pctSum += p;
                        sumPctAll += p;
                    }
                    if (Boolean.TRUE.equals(r.getPassed())) {
                        passed++;
                        totalPassed++;
                    }
                } else if (r.getAttendanceStatus() == TestAttendanceStatus.ABSENT) {
                    absent++;
                } else {
                    exempt++;
                }

                points.add(new AcademicDtos.StudentTestTrendPoint(
                        test.getId(),
                        test.getTitle(),
                        test.getSubjectName(),
                        test.getTestDate(),
                        r.getAttendanceStatus(),
                        r.getMarksObtained(),
                        test.getMaxMarks(),
                        r.getPercentage(),
                        r.getGradeLabel(),
                        r.getPassed()
                ));
            }

            double avgPct = appeared > 0 ? roundTwoDecimals(pctSum / appeared) : 0.0;
            double attPct = computeStudentAttendancePct(attendanceByStudent.getOrDefault(sId, List.of()), centre);
            String trend = classifyTrend(chronological);

            rows.add(new AcademicDtos.StudentProgressSummaryRow(
                    sId,
                    sb.fullName(),
                    sb.admissionNumber(),
                    appeared,
                    absent,
                    exempt,
                    passed,
                    avgPct,
                    attPct,
                    trend,
                    points
            ));
        }

        double overallAvg = totalAppeared > 0 ? roundTwoDecimals(sumPctAll / totalAppeared) : 0.0;
        double passRate = totalAppeared > 0 ? roundTwoDecimals((totalPassed * 100.0) / totalAppeared) : 0.0;
        return new AcademicDtos.AcademicAnalyticsDto(batchId, publishedCount, totalAppeared, overallAvg, passRate, rows);
    }

    // --- Tutor Remarks & Guardrailed AI Summaries ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.TutorRemarkDto> listRemarks(UUID studentId, boolean approvedParentOnly) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (studentId != null && !hasAllBatchAccess(ctx)
                && !batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId()).contains(studentId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You can only view remarks for students in your assigned batches.");
        }

        List<TutorRemark> raw = studentId != null
                ? remarkRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId)
                : remarkRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);

        if (!hasAllBatchAccess(ctx) && studentId == null) {
            Set<UUID> allowed = batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId());
            raw = raw.stream().filter(r -> allowed.contains(r.getStudentId())).toList();
        }
        if (approvedParentOnly) {
            raw = raw.stream()
                    .filter(r -> r.getApprovalStatus() == RemarkApprovalStatus.APPROVED && r.isParentVisible())
                    .toList();
        }
        if (raw.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = raw.stream().map(TutorRemark::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        return raw.stream()
                .map(r -> {
                    StudentDtos.StudentBrief sb = briefs.get(r.getStudentId());
                    return AcademicDtos.TutorRemarkDto.from(r, sb != null ? sb.fullName() : "Student");
                })
                .toList();
    }

    @Transactional
    public AcademicDtos.TutorRemarkDto createManualRemark(UUID studentId, UUID batchId, String remarkText, boolean publishImmediately) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        StudentDtos.StudentBrief student = requireAccessibleStudent(ctx, tenantId, studentId);
        if (!StringUtils.hasText(remarkText)) {
            throw validationError("remarkText", "Tutor remark text cannot be blank.");
        }
        if (batchId != null) {
            batchService.requireAccessibleBatch(tenantId, batchId);
        }

        String actorName = resolveActorDisplayName(tenantId, ctx);
        TutorRemark remark = new TutorRemark();
        remark.setTenantId(tenantId);
        remark.setStudentId(studentId);
        remark.setBatchId(batchId);
        remark.setAuthorUserId(ctx.userId());
        remark.setAuthorName(actorName);
        remark.setRemarkText(remarkText.trim());
        remark.setAiGenerated(false);
        remark.setAiInsufficientData(false);
        remark.setAiDataPointsCount(0);
        if (publishImmediately) {
            remark.setApprovalStatus(RemarkApprovalStatus.APPROVED);
            remark.setApprovedByUserId(ctx.userId());
            remark.setApprovedByName(actorName);
            remark.setApprovedAt(clock.instant());
            remark.setParentVisible(true);
        } else {
            remark.setApprovalStatus(RemarkApprovalStatus.DRAFT);
            remark.setParentVisible(false);
        }

        TutorRemark saved = remarkRepository.save(remark);
        auditRecorder.record(
                tenantId, ctx.userId(), "TUTOR_REMARK_CREATED", "TUTOR_REMARK",
                saved.getId().toString(), null,
                Map.of("studentId", studentId.toString(), "aiGenerated", false, "status", saved.getApprovalStatus().name())
        );
        return AcademicDtos.TutorRemarkDto.from(saved, student.fullName());
    }

    @Transactional
    public AcademicDtos.TutorRemarkDto generateAiDraftRemark(UUID studentId, UUID batchId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        StudentDtos.StudentBrief student = requireAccessibleStudent(ctx, tenantId, studentId);
        if (batchId != null) {
            batchService.requireAccessibleBatch(tenantId, batchId);
        }

        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));

        List<TestResult> results = resultRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        Set<UUID> testIds = results.stream().map(TestResult::getTestId).collect(Collectors.toSet());
        Map<UUID, AcademicTest> testsMap = testIds.isEmpty()
                ? Map.of()
                : testRepository.findAllById(testIds).stream()
                        .filter(t -> t.getTenantId().equals(tenantId) && t.getStatus() != TestStatus.CANCELLED)
                        .collect(Collectors.toMap(AcademicTest::getId, t -> t));

        List<TestResult> appearedResults = results.stream()
                .filter(r -> testsMap.containsKey(r.getTestId()) && r.getAttendanceStatus() == TestAttendanceStatus.APPEARED)
                .toList();

        List<AttendanceRecord> attendanceRecords = attendanceRepository
                .findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                        tenantId, studentId, today.minusDays(90), today
                );

        int dataPoints = appearedResults.size() + attendanceRecords.size();
        boolean insufficient = dataPoints < 2;
        String trendFlag;
        String draftText;

        if (insufficient) {
            trendFlag = "INSUFFICIENT_DATA";
            draftText = "AI Draft (Insufficient Stored Data): Only " + appearedResults.size()
                    + " graded test result(s) and " + attendanceRecords.size()
                    + " attendance record(s) exist for " + student.fullName()
                    + ". Manual tutor observation is recommended before parent communication.";
        } else {
            double avgScore = appearedResults.stream()
                    .filter(r -> r.getPercentage() != null)
                    .mapToDouble(r -> r.getPercentage().doubleValue())
                    .average()
                    .orElse(-1.0);
            double attPct = computeStudentAttendancePct(attendanceRecords, centre);
            trendFlag = (avgScore >= 0 && avgScore < 50.0) || (!attendanceRecords.isEmpty() && attPct < 75.0)
                    ? "NEEDS_ATTENTION"
                    : "ON_TRACK";

            StringBuilder sb = new StringBuilder();
            sb.append("AI Summary for ").append(student.fullName()).append(": ");
            if (avgScore >= 0) {
                sb.append("Across ").append(appearedResults.size()).append(" recorded test(s), average score is ")
                        .append(String.format(Locale.US, "%.1f%%", avgScore)).append(". ");
            } else {
                sb.append("No graded tests recorded in window yet. ");
            }
            if (!attendanceRecords.isEmpty()) {
                sb.append("90-day attendance is ").append(String.format(Locale.US, "%.1f%%", attPct))
                        .append(" across ").append(attendanceRecords.size()).append(" session(s). ");
            }
            sb.append(trendFlag.equals("NEEDS_ATTENTION")
                    ? "Flagged for tutor follow-up on consistency and core concepts."
                    : "Performance is steady across stored records.");
            draftText = sb.toString();
        }

        String actorName = resolveActorDisplayName(tenantId, ctx);
        TutorRemark draft = new TutorRemark();
        draft.setTenantId(tenantId);
        draft.setStudentId(studentId);
        draft.setBatchId(batchId);
        draft.setAuthorUserId(ctx.userId());
        draft.setAuthorName("AI Academic Assistant (Drafted for " + actorName + ")");
        draft.setRemarkText(draftText);
        draft.setAiGenerated(true);
        draft.setAiInsufficientData(insufficient);
        draft.setAiDataPointsCount(dataPoints);
        draft.setAiTrendFlag(trendFlag);
        draft.setApprovalStatus(RemarkApprovalStatus.PENDING_REVIEW);
        draft.setParentVisible(false);

        TutorRemark saved = remarkRepository.save(draft);
        auditRecorder.record(
                tenantId, ctx.userId(), "AI_REMARK_DRAFT_GENERATED", "TUTOR_REMARK",
                saved.getId().toString(), null,
                Map.of("studentId", studentId.toString(), "insufficientData", insufficient, "dataPoints", dataPoints)
        );
        return AcademicDtos.TutorRemarkDto.from(saved, student.fullName());
    }

    @Transactional
    public AcademicDtos.TutorRemarkDto reviewRemark(
            UUID remarkId,
            boolean approve,
            String editedText,
            String rejectionReason
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TutorRemark remark = remarkRepository.findByIdAndTenantId(remarkId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tutor remark not found."));

        if (remark.isAiGenerated() && !ctx.hasPermission("ACADEMICS_APPROVE_AI")) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Human approval of AI-generated summaries requires ACADEMICS_APPROVE_AI permission."
            );
        }
        if (!approve && !StringUtils.hasText(rejectionReason)) {
            throw validationError("rejectionReason", "Rejection reason is required when rejecting a draft.");
        }

        Map<String, Object> before = Map.of(
                "status", remark.getApprovalStatus().name(),
                "parentVisible", remark.isParentVisible()
        );
        if (StringUtils.hasText(editedText)) {
            remark.setRemarkText(editedText.trim());
        }
        String reviewerName = resolveActorDisplayName(tenantId, ctx);
        if (approve) {
            remark.setApprovalStatus(RemarkApprovalStatus.APPROVED);
            remark.setApprovedByUserId(ctx.userId());
            remark.setApprovedByName(reviewerName);
            remark.setApprovedAt(clock.instant());
            remark.setRejectionReason(null);
            remark.setParentVisible(true);
        } else {
            remark.setApprovalStatus(RemarkApprovalStatus.REJECTED);
            remark.setApprovedByUserId(ctx.userId());
            remark.setApprovedByName(reviewerName);
            remark.setApprovedAt(clock.instant());
            remark.setRejectionReason(rejectionReason.trim());
            remark.setParentVisible(false);
        }

        TutorRemark saved = remarkRepository.save(remark);
        auditRecorder.record(
                tenantId, ctx.userId(),
                approve ? "REMARK_APPROVED" : "REMARK_REJECTED",
                "TUTOR_REMARK", saved.getId().toString(), before,
                Map.of("status", saved.getApprovalStatus().name(), "parentVisible", saved.isParentVisible())
        );
        StudentDtos.StudentBrief sb = studentService.requireStudentBrief(remark.getStudentId());
        return AcademicDtos.TutorRemarkDto.from(saved, sb.fullName());
    }

    public AcademicDtos.TutorRemarkDto sendRemarkToParent(UUID remarkId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        QueuedRemarkDispatch queued = txTemplate.execute(status -> {
            TutorRemark remark = remarkRepository.findByIdAndTenantId(remarkId, tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tutor remark not found."));

            if (remark.getApprovalStatus() != RemarkApprovalStatus.APPROVED) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        remark.isAiGenerated()
                                ? "Unapproved AI draft cannot be delivered to parents. Human review & approval is required first."
                                : "Remark must be approved before external delivery to parents."
                );
            }

            StudentDtos.StudentBrief student = studentService.requireStudentBrief(remark.getStudentId());
            if (student.status() != StudentStatus.ACTIVE) {
                throw new ApiException(ErrorCode.CONFLICT, "Cannot send academic updates for inactive or archived students.");
            }

            TenantProfileDto centre = tenantService.getCurrentCentre();
            UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                    tenantId,
                    student.id(),
                    EVENT_ACADEMIC_REMARK,
                    EVENT_ACADEMIC_REMARK,
                    REMARK_TEMPLATE_CODE,
                    "Academic Remark Dispatch",
                    "Hello, Academic update for {{1}} ({{2}}): {{3}}",
                    List.of(student.fullName(), centre.name(), remark.getRemarkText()),
                    "TUTOR_REMARK",
                    remark.getId()
            ));
            return new QueuedRemarkDispatch(remark.getId(), student.id(), student.fullName(), outboxId);
        });

        NotificationWorkerService.ImmediateDispatchResult outcome =
                workerService.processOutboxEventAndDeliverNow(queued.outboxId());

        if (!outcome.sent() && !outcome.queuedForRetry()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    outcome.failureReason() != null
                            ? outcome.failureReason()
                            : "Unable to send parent update because guardian WhatsApp/consent is unavailable."
            );
        }

        return txTemplate.execute(status -> {
            TutorRemark remark = remarkRepository.findByIdAndTenantId(queued.remarkId(), tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tutor remark not found."));
            if (outcome.sent()) {
                remark.setDeliveredAt(clock.instant());
                remark = remarkRepository.save(remark);
            }
            auditRecorder.record(
                    tenantId, ctx.userId(),
                    outcome.sent() ? "REMARK_SENT_TO_PARENT" : "REMARK_QUEUED_FOR_PARENT",
                    "TUTOR_REMARK",
                    remark.getId().toString(), null,
                    Map.of("studentId", queued.studentId().toString(), "notificationId", String.valueOf(outcome.notificationId()))
            );
            return AcademicDtos.TutorRemarkDto.from(remark, queued.studentName());
        });
    }

    private record QueuedRemarkDispatch(UUID remarkId, UUID studentId, String studentName, UUID outboxId) {
    }

    // --- Cross-Module Hooks (Student Profile & Dashboards) ---

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.AcademicTabSection buildAcademicTabForStudent(UUID tenantId, UUID studentId) {
        List<TestResult> results = resultRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        Set<UUID> testIds = results.stream().map(TestResult::getTestId).collect(Collectors.toSet());
        Map<UUID, AcademicTest> tests = testIds.isEmpty()
                ? Map.of()
                : testRepository.findAllById(testIds).stream()
                        .filter(t -> t.getTenantId().equals(tenantId) && t.getStatus() != TestStatus.CANCELLED)
                        .collect(Collectors.toMap(AcademicTest::getId, t -> t));

        List<StudentDtos.MapItem> resultItems = results.stream()
                .filter(r -> tests.containsKey(r.getTestId()))
                .limit(12)
                .map(r -> {
                    AcademicTest t = tests.get(r.getTestId());
                    String title = t.getTitle() + " (" + t.getSubjectName() + ") — "
                            + (r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getMarksObtained() != null
                            ? r.getMarksObtained() + "/" + t.getMaxMarks() + " (" + r.getPercentage() + "%)"
                            : r.getAttendanceStatus().name());
                    String status = r.getGradeLabel() != null ? r.getGradeLabel() : r.getAttendanceStatus().name();
                    return new StudentDtos.MapItem(r.getId().toString(), title, status, t.getTestDate().toString());
                })
                .toList();

        List<TutorRemark> remarks = remarkRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        List<StudentDtos.MapItem> remarkItems = remarks.stream()
                .filter(r -> r.getApprovalStatus() == RemarkApprovalStatus.APPROVED)
                .limit(10)
                .map(r -> new StudentDtos.MapItem(
                        r.getId().toString(),
                        r.getRemarkText(),
                        r.isAiGenerated() ? "AI_APPROVED" : "APPROVED",
                        r.getCreatedAt().toString()
                ))
                .toList();

        return new StudentDtos.AcademicTabSection("Sprint 9", resultItems.size(), resultItems, remarkItems);
    }

    @Transactional(readOnly = true)
    public AcademicDashboardSummary computeDashboardSummary(UUID tenantId) {
        int publishedTests = (int) testRepository.findByTenantIdOrderByTestDateDescCreatedAtDesc(tenantId).stream()
                .filter(t -> t.getStatus() == TestStatus.PUBLISHED)
                .count();
        int pendingAiReviews = (int) remarkRepository.countByTenantIdAndApprovalStatus(
                tenantId, RemarkApprovalStatus.PENDING_REVIEW
        );
        return new AcademicDashboardSummary(publishedTests, pendingAiReviews);
    }

    // --- Helpers ---

    private AcademicTest requireAccessibleTest(UUID tenantId, UUID testId) {
        AcademicTest test = testRepository.findByIdAndTenantId(testId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Test not found."));
        batchService.requireAccessibleBatch(tenantId, test.getBatchId());
        return test;
    }

    private StudentDtos.StudentBrief requireAccessibleStudent(TenantContext ctx, UUID tenantId, UUID studentId) {
        if (!hasAllBatchAccess(ctx) && !batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId()).contains(studentId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You can only manage remarks for students in your assigned batches.");
        }
        return studentService.requireStudentBrief(studentId);
    }

    private List<AcademicDtos.TestDto> hydrateTests(UUID tenantId, List<AcademicTest> tests) {
        Set<UUID> batchIds = tests.stream().map(AcademicTest::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);
        Set<UUID> testIds = tests.stream().map(AcademicTest::getId).collect(Collectors.toSet());
        Map<UUID, List<TestResult>> resultsByTest = resultRepository.findByTenantIdAndTestIdIn(tenantId, testIds)
                .stream()
                .collect(Collectors.groupingBy(TestResult::getTestId));

        return tests.stream()
                .map(t -> {
                    List<TestResult> rows = resultsByTest.getOrDefault(t.getId(), List.of());
                    List<TestResult> appeared = rows.stream()
                            .filter(r -> r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getPercentage() != null)
                            .toList();
                    int passed = (int) appeared.stream().filter(r -> Boolean.TRUE.equals(r.getPassed())).count();
                    double avg = appeared.isEmpty()
                            ? 0.0
                            : roundTwoDecimals(appeared.stream().mapToDouble(r -> r.getPercentage().doubleValue()).average().orElse(0.0));
                    return AcademicDtos.TestDto.from(
                            t,
                            batchNames.getOrDefault(t.getBatchId(), "Batch"),
                            rows.size(),
                            passed,
                            avg
                    );
                })
                .toList();
    }

    private ResolvedSubject resolveSubject(UUID tenantId, UUID subjectId, String subjectName) {
        if (subjectId != null) {
            Subject subject = subjectRepository.findByIdAndTenantId(subjectId, tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found."));
            return new ResolvedSubject(subject.getId(), subject.getName());
        }
        if (!StringUtils.hasText(subjectName)) {
            throw validationError("subjectName", "Subject ID or subject name is required.");
        }
        String trimmed = subjectName.trim();
        Subject existing = subjectRepository.findByTenantIdAndNameIgnoreCase(tenantId, trimmed)
                .orElseGet(() -> {
                    Subject created = new Subject();
                    created.setTenantId(tenantId);
                    created.setName(trimmed);
                    created.setActive(true);
                    return subjectRepository.save(created);
                });
        return new ResolvedSubject(existing.getId(), existing.getName());
    }

    private void validateMarksConfig(BigDecimal maxMarks, BigDecimal passingMarks) {
        if (maxMarks == null || maxMarks.compareTo(BigDecimal.ZERO) <= 0) {
            throw validationError("maxMarks", "Maximum marks must be greater than 0.");
        }
        if (passingMarks != null && (passingMarks.compareTo(BigDecimal.ZERO) < 0 || passingMarks.compareTo(maxMarks) > 0)) {
            throw validationError("passingMarks", "Passing marks must be between 0 and max marks.");
        }
    }

    private void validateResultEntry(AcademicTest test, ResultEntryCommand entry) {
        if (entry.attendanceStatus() == TestAttendanceStatus.APPEARED) {
            if (entry.marksObtained() == null) {
                throw validationError("marksObtained", "Marks are required when student appeared for the test.");
            }
            if (entry.marksObtained().compareTo(BigDecimal.ZERO) < 0 || entry.marksObtained().compareTo(test.getMaxMarks()) > 0) {
                throw validationError(
                        "marksObtained",
                        "Marks must be between 0 and test maximum (" + test.getMaxMarks() + ")."
                );
            }
        }
    }

    private void applyEntryValues(AcademicTest test, TestResult target, ResultEntryCommand entry, UUID editorUserId) {
        target.setAttendanceStatus(entry.attendanceStatus());
        target.setRemarks(StringUtils.hasText(entry.remarks()) ? entry.remarks().trim() : null);
        target.setLastEditedByUserId(editorUserId);

        if (entry.attendanceStatus() == TestAttendanceStatus.APPEARED) {
            BigDecimal obtained = entry.marksObtained().setScale(2, RoundingMode.HALF_UP);
            applyComputedScores(test, target, obtained);
        } else if (entry.attendanceStatus() == TestAttendanceStatus.ABSENT) {
            target.setMarksObtained(null);
            target.setPercentage(null);
            target.setGradeLabel("AB");
            target.setPassed(false);
        } else {
            target.setMarksObtained(null);
            target.setPercentage(null);
            target.setGradeLabel("EXEMPT");
            target.setPassed(null);
        }
    }

    private void applyComputedScores(AcademicTest test, TestResult target, BigDecimal obtained) {
        target.setMarksObtained(obtained);
        BigDecimal pct = obtained
                .multiply(BigDecimal.valueOf(100))
                .divide(test.getMaxMarks(), 2, RoundingMode.HALF_UP);
        target.setPercentage(pct);
        boolean passed = obtained.compareTo(test.getPassingMarks()) >= 0;
        target.setPassed(passed);
        target.setGradeLabel(computeGradeLabel(test.getGradingPolicy(), pct, passed));
    }

    private static String computeGradeLabel(GradingPolicy policy, BigDecimal pct, boolean passed) {
        if (policy == GradingPolicy.PASS_FAIL) {
            return passed ? "PASS" : "FAIL";
        }
        double p = pct.doubleValue();
        if (p >= 90.0) return "A+";
        if (p >= 80.0) return "A";
        if (p >= 70.0) return "B";
        if (p >= 60.0) return "C";
        if (p >= 40.0) return "D";
        return "F";
    }

    private static double computeStudentAttendancePct(List<AttendanceRecord> records, TenantProfileDto centre) {
        if (records.isEmpty()) {
            return 0.0;
        }
        int pres = (int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count();
        int abs = (int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count();
        int late = (int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.LATE).count();
        int leave = (int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.LEAVE).count();
        return AttendanceService.computePercentage(
                pres, abs, late, leave,
                centre.attendanceLatePolicy(), centre.attendanceLeavePolicy()
        );
    }

    private static String classifyTrend(List<TestResult> chronological) {
        List<TestResult> graded = chronological.stream()
                .filter(r -> r.getAttendanceStatus() == TestAttendanceStatus.APPEARED && r.getPercentage() != null)
                .toList();
        if (graded.size() < 2) {
            return graded.isEmpty() ? "INSUFFICIENT_DATA" : "BASELINE_RECORDED";
        }
        double first = graded.getFirst().getPercentage().doubleValue();
        double last = graded.getLast().getPercentage().doubleValue();
        double delta = last - first;
        if (delta >= 5.0) return "IMPROVING";
        if (delta <= -5.0) return "NEEDS_SUPPORT";
        return "STEADY";
    }

    private static Map<String, Object> snapshotTest(AcademicTest t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("batchId", t.getBatchId().toString());
        m.put("subjectName", t.getSubjectName());
        m.put("title", t.getTitle());
        m.put("testDate", t.getTestDate().toString());
        m.put("maxMarks", t.getMaxMarks());
        m.put("status", t.getStatus().name());
        return m;
    }

    private static boolean hasAllBatchAccess(TenantContext ctx) {
        return ctx.hasPermission("BATCH_VIEW_ALL") || ctx.hasPermission("REPORTS_VIEW_ALL");
    }

    private static BigDecimal normalizeScale(BigDecimal val) {
        return val != null ? val.setScale(2, RoundingMode.HALF_UP) : null;
    }

    private static double roundTwoDecimals(double val) {
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private String resolveActorDisplayName(UUID tenantId, TenantContext ctx) {
        BatchDtos.TutorDto tutor = tutorDirectoryService.mapTutorsByUserId(tenantId).get(ctx.userId());
        if (tutor != null && StringUtils.hasText(tutor.fullName())) {
            return tutor.fullName();
        }
        return ctx.hasRole("CENTRE_ADMIN") ? "Centre Admin" : "Author";
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                message,
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    private record UpdatedTestWork(AcademicDtos.TestDto test, List<UUID> outboxIds) {
    }

    private record RecordedResultsWork(List<AcademicDtos.TestResultDto> results, List<UUID> outboxIds) {
    }

    private record ResolvedSubject(UUID subjectId, String subjectName) {
    }

    public record AcademicDashboardSummary(int publishedTestsCount, int pendingAiReviewsCount) {
    }

    public record CreateTestCommand(
            UUID batchId,
            UUID subjectId,
            String subjectName,
            String title,
            LocalDate testDate,
            BigDecimal maxMarks,
            BigDecimal passingMarks,
            GradingPolicy gradingPolicy,
            boolean publishImmediately
    ) {
    }

    public record UpdateTestCommand(
            UUID subjectId,
            String subjectName,
            String title,
            LocalDate testDate,
            BigDecimal maxMarks,
            BigDecimal passingMarks,
            GradingPolicy gradingPolicy,
            boolean publish
    ) {
    }

    public record ResultEntryCommand(
            UUID studentId,
            TestAttendanceStatus attendanceStatus,
            BigDecimal marksObtained,
            String remarks,
            String revisionReason
    ) {
    }
}
