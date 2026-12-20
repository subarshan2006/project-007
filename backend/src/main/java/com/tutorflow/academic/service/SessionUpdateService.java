package com.tutorflow.academic.service;

import java.math.BigDecimal;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.SessionUpdateEntry;
import com.tutorflow.academic.domain.SessionUpdateEntryStatus;
import com.tutorflow.academic.domain.SessionUpdateMode;
import com.tutorflow.academic.domain.SessionUpdateStatus;
import com.tutorflow.academic.repository.SessionUpdateEntryRepository;
import com.tutorflow.academic.repository.SessionUpdateRepository;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.TamilTranslationService;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.GuardianService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Owns end-of-session updates (batch-wise, per-student, and extracted from uploaded sheet images),
 * delivering personalized WhatsApp updates to each parent in their preferred language (English/Tamil).
 */
@Service
public class SessionUpdateService {

    private static final String SESSION_UPDATE_TEMPLATE_CODE = "SESSION_UPDATE_V1";
    private static final String SESSION_UPDATE_BODY_EN =
            "Hello, Session Update for {{1}} ({{2}} - {{3}}): Topics: {{4}}. Covered: {{5}}.{{6}} ({{7}})";

    private final SessionUpdateRepository updateRepository;
    private final SessionUpdateEntryRepository entryRepository;
    private final SessionImageExtractorService imageExtractorService;
    private final BatchService batchService;
    private final StudentService studentService;
    private final GuardianService guardianService;
    private final ClassSessionRepository classSessionRepository;
    private final AttendanceRecordRepository attendanceRecordRepository;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final TamilTranslationService tamilTranslationService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final TransactionTemplate readOnlyTxTemplate;
    private final Clock clock;

    public SessionUpdateService(
            SessionUpdateRepository updateRepository,
            SessionUpdateEntryRepository entryRepository,
            SessionImageExtractorService imageExtractorService,
            BatchService batchService,
            StudentService studentService,
            GuardianService guardianService,
            ClassSessionRepository classSessionRepository,
            AttendanceRecordRepository attendanceRecordRepository,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            TamilTranslationService tamilTranslationService,
            AuditRecorder auditRecorder,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.updateRepository = updateRepository;
        this.entryRepository = entryRepository;
        this.imageExtractorService = imageExtractorService;
        this.batchService = batchService;
        this.studentService = studentService;
        this.guardianService = guardianService;
        this.classSessionRepository = classSessionRepository;
        this.attendanceRecordRepository = attendanceRecordRepository;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.tamilTranslationService = tamilTranslationService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = new TransactionTemplate(transactionManager);
        TransactionTemplate readTt = new TransactionTemplate(transactionManager);
        readTt.setReadOnly(true);
        this.readOnlyTxTemplate = readTt;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SessionUpdateContextDto getContext(UUID batchId, UUID classSessionId, LocalDate overrideDate) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate targetDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());

        List<ClassSession> daySessions = classSessionRepository
                .findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, targetDate, targetDate)
                .stream()
                .filter(s -> s.getStatus() != SessionStatus.CANCELLED)
                .toList();

        boolean viewAllBatches = ctx.hasPermission("BATCH_VIEW_ALL") || ctx.hasPermission("ACADEMICS_MANAGE");
        Set<UUID> assignedBatchIds = viewAllBatches
                ? null
                : new LinkedHashSet<>(batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId()));

        List<ClassSession> visibleSessions = assignedBatchIds == null
                ? daySessions
                : daySessions.stream().filter(s -> assignedBatchIds.contains(s.getBatchId())).toList();

        Set<UUID> sessionBatchIds = visibleSessions.stream().map(ClassSession::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, sessionBatchIds);

        List<TodaySessionSummary> sessionsOut = visibleSessions.stream()
                .map(s -> new TodaySessionSummary(
                        s.getId(),
                        s.getBatchId(),
                        batchNames.getOrDefault(s.getBatchId(), "Batch"),
                        s.getSubject(),
                        s.getSessionDate(),
                        s.getStartsAt(),
                        s.getEndsAt()
                ))
                .toList();

        UUID effectiveBatchId = batchId;
        if (effectiveBatchId == null && classSessionId != null) {
            effectiveBatchId = visibleSessions.stream()
                    .filter(s -> classSessionId.equals(s.getId()))
                    .map(ClassSession::getBatchId)
                    .findFirst()
                    .orElse(null);
        }

        List<SessionStudentRosterItem> roster = List.of();
        if (effectiveBatchId != null) {
            batchService.requireAccessibleBatch(tenantId, effectiveBatchId);
            Set<UUID> enrolledIds = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, effectiveBatchId);
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, enrolledIds);

            Map<UUID, AttendanceStatus> attStatusByStudent = new LinkedHashMap<>();
            if (classSessionId != null) {
                for (AttendanceRecord rec : attendanceRecordRepository.findByTenantIdAndClassSessionId(tenantId, classSessionId)) {
                    attStatusByStudent.put(rec.getStudentId(), rec.getStatus());
                }
            } else {
                for (AttendanceRecord rec : attendanceRecordRepository
                        .findByTenantIdAndBatchIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                                tenantId, effectiveBatchId, targetDate, targetDate)) {
                    attStatusByStudent.putIfAbsent(rec.getStudentId(), rec.getStatus());
                }
            }

            List<SessionStudentRosterItem> temp = new ArrayList<>();
            for (UUID sId : enrolledIds) {
                StudentDtos.StudentBrief sb = briefs.get(sId);
                if (sb == null || sb.status() != StudentStatus.ACTIVE) {
                    continue;
                }
                String lang = resolvePreferredLanguageForStudent(tenantId, sId);
                AttendanceStatus attStatus = attStatusByStudent.get(sId);
                temp.add(new SessionStudentRosterItem(
                        sId,
                        sb.fullName(),
                        sb.admissionNumber(),
                        lang,
                        attStatus != null ? attStatus.name() : null
                ));
            }
            temp.sort((a, b) -> a.fullName().compareToIgnoreCase(b.fullName()));
            roster = temp;
        }

        return new SessionUpdateContextDto(targetDate, sessionsOut, roster);
    }

    public SessionImageExtractorService.ExtractionResult extractFromUploadedImage(
            byte[] imageBytes,
            String mimeType,
            UUID batchId
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (imageBytes == null || imageBytes.length == 0) {
            throw validationError("file", "Uploaded image file is empty.");
        }

        record ImageCandidateContext(
                Set<UUID> preferredBatchStudentIds,
                List<SessionImageExtractorService.StudentCandidate> candidates
        ) {
        }

        ImageCandidateContext candidateCtx = readOnlyTxTemplate.execute(status -> {
            Set<UUID> preferredIds = Set.of();
            if (batchId != null) {
                batchService.requireAccessibleBatch(tenantId, batchId);
                preferredIds = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId);
            }

            List<StudentService.ReportStudentBrief> allActive = studentService.findAllStudentsSummaryForTenant(tenantId)
                    .stream()
                    .filter(s -> s.status() == StudentStatus.ACTIVE)
                    .toList();

            List<SessionImageExtractorService.StudentCandidate> candidates = new ArrayList<>(allActive.size());
            for (StudentService.ReportStudentBrief sb : allActive) {
                candidates.add(new SessionImageExtractorService.StudentCandidate(
                        sb.studentId(),
                        sb.fullName(),
                        resolvePreferredLanguageForStudent(tenantId, sb.studentId())
                ));
            }
            return new ImageCandidateContext(preferredIds, candidates);
        });

        if (candidateCtx == null) {
            throw new IllegalStateException("Failed to load student candidates for image extraction.");
        }

        return imageExtractorService.extractFromImage(
                imageBytes,
                mimeType,
                candidateCtx.candidates(),
                candidateCtx.preferredBatchStudentIds()
        );
    }

    public SessionUpdateDto createAndDispatchBatchUpdate(BatchUpdateCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.batchId() == null) {
            throw validationError("batchId", "Batch is required for batch-wise session update.");
        }
        if (!StringUtils.hasText(cmd.topics())) {
            throw validationError("topics", "Topics covered is required.");
        }
        if (!StringUtils.hasText(cmd.sessionCovered())) {
            throw validationError("sessionCovered", "Session covered summary is required.");
        }

        Batch batch = batchService.requireAccessibleBatch(tenantId, cmd.batchId());
        Set<UUID> enrolledIds = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, cmd.batchId());
        List<UUID> targetStudentIds = (cmd.studentIds() != null && !cmd.studentIds().isEmpty())
                ? cmd.studentIds().stream().filter(id -> id != null).distinct().toList()
                : new ArrayList<>(enrolledIds);

        if (targetStudentIds.isEmpty()) {
            throw validationError("studentIds", "No active students selected for this batch update.");
        }

        String topics = cmd.topics().trim();
        String covered = cmd.sessionCovered().trim();
        String homework = StringUtils.hasText(cmd.homework()) ? cmd.homework().trim() : null;
        String taTopics = StringUtils.hasText(cmd.tamilTopics()) ? cmd.tamilTopics().trim() : null;
        String taCovered = StringUtils.hasText(cmd.tamilSessionCovered()) ? cmd.tamilSessionCovered().trim() : null;

        if (!StringUtils.hasText(taTopics) || !StringUtils.hasText(taCovered)) {
            boolean hasTamilParent = targetStudentIds.stream()
                    .anyMatch(sId -> "ta".equalsIgnoreCase(resolvePreferredLanguageForStudent(tenantId, sId)));
            if (hasTamilParent) {
                if (!StringUtils.hasText(taTopics)) {
                    taTopics = tamilTranslationService.translateToTamil(topics);
                }
                if (!StringUtils.hasText(taCovered)) {
                    taCovered = tamilTranslationService.translateToTamil(covered);
                }
            }
        }

        List<StudentEntryCommand> entryCmds = new ArrayList<>(targetStudentIds.size());
        for (UUID sId : targetStudentIds) {
            entryCmds.add(new StudentEntryCommand(
                    sId, null, topics, covered, homework, taTopics, taCovered, null
            ));
        }

        return persistAndDispatch(
                tenantId,
                ctx.userId(),
                SessionUpdateMode.BATCH_WISE,
                batch.getId(),
                cmd.classSessionId(),
                cmd.updateDate(),
                topics,
                covered,
                homework,
                taTopics,
                taCovered,
                entryCmds
        );
    }

    public SessionUpdateDto createAndDispatchStudentUpdates(StudentUpdatesCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.entries() == null || cmd.entries().isEmpty()) {
            throw validationError("entries", "At least one student session update entry is required.");
        }
        if (cmd.batchId() != null) {
            batchService.requireAccessibleBatch(tenantId, cmd.batchId());
        }
        SessionUpdateMode mode = cmd.mode() != null ? cmd.mode() : SessionUpdateMode.STUDENT_WISE;

        List<StudentEntryCommand> normalized = new ArrayList<>(cmd.entries().size());
        for (StudentEntryCommand e : cmd.entries()) {
            if (e.studentId() == null) {
                throw validationError("entries", "Each entry must be matched to a student.");
            }
            if (!StringUtils.hasText(e.topics()) || !StringUtils.hasText(e.sessionCovered())) {
                throw validationError("entries", "Topics and session covered are required for each student.");
            }
            String taTopics = StringUtils.hasText(e.tamilTopics()) ? e.tamilTopics().trim() : null;
            String taCovered = StringUtils.hasText(e.tamilSessionCovered()) ? e.tamilSessionCovered().trim() : null;
            if ("ta".equalsIgnoreCase(resolvePreferredLanguageForStudent(tenantId, e.studentId()))) {
                if (!StringUtils.hasText(taTopics)) {
                    taTopics = tamilTranslationService.translateToTamil(e.topics().trim());
                }
                if (!StringUtils.hasText(taCovered)) {
                    taCovered = tamilTranslationService.translateToTamil(e.sessionCovered().trim());
                }
            }
            normalized.add(new StudentEntryCommand(
                    e.studentId(),
                    StringUtils.hasText(e.extractedStudentName()) ? e.extractedStudentName().trim() : null,
                    e.topics().trim(),
                    e.sessionCovered().trim(),
                    StringUtils.hasText(e.homework()) ? e.homework().trim() : null,
                    taTopics,
                    taCovered,
                    e.confidenceScore()
            ));
        }

        return persistAndDispatch(
                tenantId,
                ctx.userId(),
                mode,
                cmd.batchId(),
                cmd.classSessionId(),
                cmd.updateDate(),
                normalized.getFirst().topics(),
                normalized.getFirst().sessionCovered(),
                normalized.getFirst().homework(),
                normalized.getFirst().tamilTopics(),
                normalized.getFirst().tamilSessionCovered(),
                normalized
        );
    }

    public TamilPreviewDto previewTamil(String topics, String sessionCovered, String homework) {
        requireContext();
        String taTopics = StringUtils.hasText(topics) ? tamilTranslationService.translateToTamil(topics) : "";
        String taCovered = StringUtils.hasText(sessionCovered) ? tamilTranslationService.translateToTamil(sessionCovered) : "";
        String taHw = StringUtils.hasText(homework) ? tamilTranslationService.translateToTamil(homework) : "";
        String sampleMessage = "வணக்கம், [மாணவர்] மாணவரின் இன்றைய வகுப்பு விவரம்: தலைப்புகள்: "
                + (StringUtils.hasText(taTopics) ? taTopics : "...")
                + ". நடத்தப்பட்ட பாடம்: "
                + (StringUtils.hasText(taCovered) ? taCovered : "...")
                + (StringUtils.hasText(taHw) ? ". வீட்டுப்பாடம்: " + taHw : ".");
        return new TamilPreviewDto(taTopics, taCovered, taHw, sampleMessage);
    }

    @Transactional(readOnly = true)
    public List<SessionUpdateDto> listRecentUpdates() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        List<SessionUpdate> headers = updateRepository.findTop30ByTenantIdOrderByUpdateDateDescCreatedAtDesc(tenantId);
        if (headers.isEmpty()) {
            return List.of();
        }
        List<UUID> updateIds = headers.stream().map(SessionUpdate::getId).toList();
        Map<UUID, List<SessionUpdateEntry>> entriesByUpdate = entryRepository
                .findByTenantIdAndSessionUpdateIdInOrderByCreatedAtAsc(tenantId, updateIds)
                .stream()
                .collect(Collectors.groupingBy(SessionUpdateEntry::getSessionUpdateId));

        Set<UUID> batchIds = headers.stream().map(SessionUpdate::getBatchId).filter(id -> id != null).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);

        Set<UUID> studentIds = entriesByUpdate.values().stream()
                .flatMap(List::stream)
                .map(SessionUpdateEntry::getStudentId)
                .collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);

        return headers.stream()
                .map(h -> toDto(h, entriesByUpdate.getOrDefault(h.getId(), List.of()), batchNames, students))
                .toList();
    }

    private SessionUpdateDto persistAndDispatch(
            UUID tenantId,
            UUID actorUserId,
            SessionUpdateMode mode,
            UUID batchId,
            UUID classSessionId,
            LocalDate overrideDate,
            String defaultTopics,
            String defaultSummary,
            String defaultHomework,
            String defaultTamilTopics,
            String defaultTamilSummary,
            List<StudentEntryCommand> entryCmds
    ) {
        PreparedDispatch prepared = txTemplate.execute(status -> {
            TenantProfileDto centre = tenantService.findSummary(tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
            LocalDate updateDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());

            Set<UUID> studentIds = entryCmds.stream().map(StudentEntryCommand::studentId).collect(Collectors.toSet());
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
            for (UUID sId : studentIds) {
                StudentDtos.StudentBrief sb = briefs.get(sId);
                if (sb == null) {
                    throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found: " + sId);
                }
                if (sb.status() != StudentStatus.ACTIVE) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Cannot send session update for inactive/archived student: " + sb.fullName()
                    );
                }
            }

            String batchLabel = "Class Session";
            if (batchId != null) {
                batchLabel = batchService.findBatchNamesByIds(tenantId, List.of(batchId))
                        .getOrDefault(batchId, "Class Session");
            }

            SessionUpdate header = new SessionUpdate();
            header.setTenantId(tenantId);
            header.setBatchId(batchId);
            header.setClassSessionId(classSessionId);
            header.setCreatedByUserId(actorUserId);
            header.setUpdateDate(updateDate);
            header.setMode(mode);
            header.setDefaultTopics(defaultTopics);
            header.setDefaultSummary(defaultSummary);
            header.setHomework(defaultHomework);
            header.setTamilTopics(defaultTamilTopics);
            header.setTamilSummary(defaultTamilSummary);
            header.setStatus(SessionUpdateStatus.DRAFT);
            SessionUpdate savedHeader = updateRepository.saveAndFlush(header);

            List<QueuedEntryWork> queuedWork = new ArrayList<>(entryCmds.size());
            for (StudentEntryCommand ec : entryCmds) {
                SessionUpdateEntry entry = new SessionUpdateEntry();
                entry.setTenantId(tenantId);
                entry.setSessionUpdateId(savedHeader.getId());
                entry.setStudentId(ec.studentId());
                entry.setExtractedStudentName(ec.extractedStudentName());
                entry.setTopics(ec.topics());
                entry.setSessionCovered(ec.sessionCovered());
                entry.setHomework(ec.homework());
                entry.setTamilTopics(ec.tamilTopics());
                entry.setTamilSessionCovered(ec.tamilSessionCovered());
                entry.setConfidenceScore(ec.confidenceScore());
                entry.setDeliveryStatus(SessionUpdateEntryStatus.QUEUED);
                SessionUpdateEntry savedEntry = entryRepository.saveAndFlush(entry);

                String studentName = briefs.get(ec.studentId()).fullName();
                String hwEn = StringUtils.hasText(ec.homework()) ? " Homework: " + ec.homework() : "";
                String hwTa = StringUtils.hasText(ec.homework())
                        ? " வீட்டுப்பாடம்: " + tamilTranslationService.translateToTamil(ec.homework())
                        : "";

                List<String> enParams = List.of(
                        studentName,
                        batchLabel,
                        updateDate.toString(),
                        ec.topics(),
                        ec.sessionCovered(),
                        hwEn,
                        centre.name()
                );
                List<String> taParams = List.of(
                        studentName,
                        batchLabel,
                        updateDate.toString(),
                        StringUtils.hasText(ec.tamilTopics()) ? ec.tamilTopics() : ec.topics(),
                        StringUtils.hasText(ec.tamilSessionCovered()) ? ec.tamilSessionCovered() : ec.sessionCovered(),
                        hwTa,
                        centre.name()
                );

                UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                        tenantId,
                        ec.studentId(),
                        NotificationService.EVENT_SESSION_UPDATE,
                        NotificationService.EVENT_SESSION_UPDATE,
                        SESSION_UPDATE_TEMPLATE_CODE,
                        "End-of-Session Parent Update",
                        SESSION_UPDATE_BODY_EN,
                        enParams,
                        taParams,
                        "SESSION_UPDATE",
                        savedEntry.getId()
                ));
                queuedWork.add(new QueuedEntryWork(savedEntry.getId(), outboxId));
            }

            return new PreparedDispatch(savedHeader.getId(), queuedWork);
        });

        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare session update dispatch.");
        }

        Map<UUID, NotificationWorkerService.ImmediateDispatchResult> dispatchResults = new LinkedHashMap<>();
        for (QueuedEntryWork w : prepared.work()) {
            dispatchResults.put(w.entryId(), workerService.processOutboxEventAndDeliverNow(w.outboxId()));
        }

        return txTemplate.execute(status -> {
            SessionUpdate header = updateRepository.findByIdAndTenantId(prepared.updateId(), tenantId).orElseThrow();
            List<SessionUpdateEntry> entries = entryRepository
                    .findByTenantIdAndSessionUpdateIdOrderByCreatedAtAsc(tenantId, header.getId());

            int sentCount = 0;
            int failedCount = 0;
            for (SessionUpdateEntry entry : entries) {
                NotificationWorkerService.ImmediateDispatchResult res = dispatchResults.get(entry.getId());
                if (res != null) {
                    entry.setNotificationId(res.notificationId());
                    if (res.sent()) {
                        entry.setDeliveryStatus(SessionUpdateEntryStatus.SENT);
                        sentCount++;
                    } else if (res.queuedForRetry()) {
                        entry.setDeliveryStatus(SessionUpdateEntryStatus.QUEUED);
                    } else {
                        entry.setDeliveryStatus(SessionUpdateEntryStatus.FAILED);
                        entry.setFailureReason(res.failureReason());
                        failedCount++;
                    }
                    entryRepository.save(entry);
                }
            }

            header.setSentCount(sentCount);
            header.setFailedCount(failedCount);
            header.setStatus(failedCount > 0 && sentCount == 0
                    ? SessionUpdateStatus.PARTIALLY_DISPATCHED
                    : (failedCount > 0 ? SessionUpdateStatus.PARTIALLY_DISPATCHED : SessionUpdateStatus.DISPATCHED));
            SessionUpdate savedHeader = updateRepository.save(header);

            auditRecorder.record(
                    tenantId,
                    actorUserId,
                    "SESSION_UPDATE_DISPATCHED",
                    "SESSION_UPDATE",
                    savedHeader.getId().toString(),
                    null,
                    Map.of(
                            "mode", savedHeader.getMode().name(),
                            "entriesCount", entries.size(),
                            "sentCount", sentCount,
                            "failedCount", failedCount
                    )
            );

            Map<UUID, String> batchNames = savedHeader.getBatchId() != null
                    ? batchService.findBatchNamesByIds(tenantId, List.of(savedHeader.getBatchId()))
                    : Map.of();
            Set<UUID> studentIds = entries.stream().map(SessionUpdateEntry::getStudentId).collect(Collectors.toSet());
            Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
            return toDto(savedHeader, entries, batchNames, students);
        });
    }

    private String resolvePreferredLanguageForStudent(UUID tenantId, UUID studentId) {
        List<GuardianService.GuardianMessagingTarget> targets =
                guardianService.findMessagingTargetsForStudent(tenantId, studentId);
        if (targets.isEmpty()) {
            return "en";
        }
        for (GuardianService.GuardianMessagingTarget t : targets) {
            if (t.status() == GuardianStatus.ACTIVE
                    && t.receivesNotifications()
                    && t.whatsappEnabled()
                    && t.consentStatus() == GuardianConsentStatus.OPTED_IN) {
                return StringUtils.hasText(t.preferredLanguage())
                        ? t.preferredLanguage().trim().toLowerCase(Locale.ROOT)
                        : "en";
            }
        }
        String fallback = targets.getFirst().preferredLanguage();
        return StringUtils.hasText(fallback) ? fallback.trim().toLowerCase(Locale.ROOT) : "en";
    }

    private SessionUpdateDto toDto(
            SessionUpdate header,
            List<SessionUpdateEntry> entries,
            Map<UUID, String> batchNames,
            Map<UUID, StudentDtos.StudentBrief> students
    ) {
        List<SessionUpdateEntryDto> entryDtos = entries.stream()
                .map(e -> {
                    StudentDtos.StudentBrief sb = students.get(e.getStudentId());
                    return new SessionUpdateEntryDto(
                            e.getId(),
                            e.getStudentId(),
                            sb != null ? sb.fullName() : "Student",
                            sb != null ? sb.admissionNumber() : "",
                            e.getExtractedStudentName(),
                            e.getTopics(),
                            e.getSessionCovered(),
                            e.getHomework(),
                            e.getTamilTopics(),
                            e.getTamilSessionCovered(),
                            e.getConfidenceScore(),
                            e.getDeliveryStatus(),
                            e.getNotificationId(),
                            e.getFailureReason()
                    );
                })
                .toList();

        return new SessionUpdateDto(
                header.getId(),
                header.getBatchId(),
                header.getBatchId() != null ? batchNames.getOrDefault(header.getBatchId(), "Batch") : null,
                header.getClassSessionId(),
                header.getUpdateDate(),
                header.getMode(),
                header.getDefaultTopics(),
                header.getDefaultSummary(),
                header.getHomework(),
                header.getStatus(),
                header.getSentCount(),
                header.getFailedCount(),
                header.getCreatedAt(),
                entryDtos
        );
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    private record QueuedEntryWork(UUID entryId, UUID outboxId) {
    }

    private record PreparedDispatch(UUID updateId, List<QueuedEntryWork> work) {
    }

    public record BatchUpdateCommand(
            UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            String topics,
            String sessionCovered,
            String homework,
            String tamilTopics,
            String tamilSessionCovered,
            List<UUID> studentIds
    ) {
    }

    public record StudentEntryCommand(
            UUID studentId,
            String extractedStudentName,
            String topics,
            String sessionCovered,
            String homework,
            String tamilTopics,
            String tamilSessionCovered,
            BigDecimal confidenceScore
    ) {
    }

    public record StudentUpdatesCommand(
            UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            SessionUpdateMode mode,
            List<StudentEntryCommand> entries
    ) {
    }

    public record TodaySessionSummary(
            UUID id,
            UUID batchId,
            String batchName,
            String subject,
            LocalDate sessionDate,
            Instant startsAt,
            Instant endsAt
    ) {
    }

    public record SessionStudentRosterItem(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String parentLanguage,
            String attendanceStatus
    ) {
    }

    public record SessionUpdateContextDto(
            LocalDate date,
            List<TodaySessionSummary> todaySessions,
            List<SessionStudentRosterItem> batchRoster
    ) {
    }

    public record SessionUpdateEntryDto(
            UUID id,
            UUID studentId,
            String studentName,
            String admissionNumber,
            String extractedStudentName,
            String topics,
            String sessionCovered,
            String homework,
            String tamilTopics,
            String tamilSessionCovered,
            BigDecimal confidenceScore,
            SessionUpdateEntryStatus deliveryStatus,
            UUID notificationId,
            String failureReason
    ) {
    }

    public record TamilPreviewDto(
            String tamilTopics,
            String tamilSessionCovered,
            String tamilHomework,
            String sampleMessage
    ) {
    }

    public record SessionUpdateDto(
            UUID id,
            UUID batchId,
            String batchName,
            UUID classSessionId,
            LocalDate updateDate,
            SessionUpdateMode mode,
            String defaultTopics,
            String defaultSummary,
            String homework,
            SessionUpdateStatus status,
            int sentCount,
            int failedCount,
            Instant createdAt,
            List<SessionUpdateEntryDto> entries
    ) {
    }
}
