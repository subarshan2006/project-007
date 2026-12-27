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

import com.tutorflow.academic.domain.DailyStudyActivity;
import com.tutorflow.academic.domain.DailyStudyImport;
import com.tutorflow.academic.domain.DailyStudyInputMethod;
import com.tutorflow.academic.domain.DailyStudyVerificationStatus;
import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.SessionUpdateEntry;
import com.tutorflow.academic.domain.SessionUpdateEntryStatus;
import com.tutorflow.academic.domain.SessionUpdateMode;
import com.tutorflow.academic.domain.SessionUpdateStatus;
import com.tutorflow.academic.repository.DailyStudyImportRepository;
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
import com.tutorflow.student.service.StudentDailyStudyTabPort;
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
public class SessionUpdateService implements StudentDailyStudyTabPort {

    private static final String SESSION_UPDATE_TEMPLATE_CODE = "SESSION_UPDATE_V1";
    private static final String SESSION_UPDATE_BODY_EN =
            "Hello, Session Update for {{1}} ({{2}} - {{3}}): Topics: {{4}}. Covered: {{5}}.{{6}} ({{7}})";

    private final SessionUpdateRepository updateRepository;
    private final SessionUpdateEntryRepository entryRepository;
    private final DailyStudyImportRepository importRepository;
    private final SessionImageExtractorService imageExtractorService;
    private final DailyStudyMessageParserService messageParserService;
    private final DailyStudyRegisterPdfExporter registerPdfExporter;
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
            DailyStudyImportRepository importRepository,
            SessionImageExtractorService imageExtractorService,
            DailyStudyMessageParserService messageParserService,
            DailyStudyRegisterPdfExporter registerPdfExporter,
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
        this.importRepository = importRepository;
        this.imageExtractorService = imageExtractorService;
        this.messageParserService = messageParserService;
        this.registerPdfExporter = registerPdfExporter;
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
        if (imageBytes == null || imageBytes.length == 0) {
            throw validationError("file", "Uploaded image file is empty.");
        }
        return extractFromUploadedPages(
                List.of(new SessionImageExtractorService.UploadedPage(imageBytes, mimeType, "sheet", 1)),
                batchId
        );
    }

    public SessionImageExtractorService.ExtractionResult extractFromUploadedPages(
            List<SessionImageExtractorService.UploadedPage> pages,
            UUID batchId
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (pages == null || pages.isEmpty()) {
            throw validationError("file", "At least one sheet image or PDF page is required.");
        }

        record ImageCandidateContext(
                Set<UUID> preferredBatchStudentIds,
                List<SessionImageExtractorService.StudentCandidate> candidates
        ) {
        }

        ImageCandidateContext candidateCtx = readOnlyTxTemplate.execute(status -> {
            Set<UUID> preferredIds = Set.of();
            Set<UUID> allowedIds = null;
            if (batchId != null) {
                batchService.requireAccessibleBatch(tenantId, batchId);
                preferredIds = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId);
                allowedIds = preferredIds;
            } else if (!ctx.hasPermission("ACADEMICS_MANAGE") && !ctx.hasPermission("STUDENT_VIEW_ALL")) {
                List<UUID> assignedBatches = batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId());
                Set<UUID> collected = new LinkedHashSet<>();
                for (UUID bId : assignedBatches) {
                    collected.addAll(batchService.findActiveEnrolledStudentIdsForBatch(tenantId, bId));
                }
                allowedIds = collected;
            }

            Set<UUID> finalAllowed = allowedIds;
            List<StudentService.ReportStudentBrief> allActive = studentService.findAllStudentsSummaryForTenant(tenantId)
                    .stream()
                    .filter(s -> s.status() == StudentStatus.ACTIVE)
                    .filter(s -> finalAllowed == null || finalAllowed.contains(s.studentId()))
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

        SessionImageExtractorService.ExtractionResult extracted = imageExtractorService.extractFromPages(
                pages,
                candidateCtx.candidates(),
                candidateCtx.preferredBatchStudentIds()
        );

        String duplicateNotice = txTemplate.execute(status -> {
            String dupWarning = null;
            for (SessionImageExtractorService.UploadedPage p : pages) {
                String sha = SessionImageExtractorService.computeSha256Hex(p.bytes());
                var existingOpt = importRepository.findFirstByTenantIdAndFileSha256OrderByCreatedAtDesc(tenantId, sha);
                if (existingOpt.isPresent() && dupWarning == null) {
                    dupWarning = "Duplicate sheet detected (page " + p.pageNumber()
                            + " matches a file already uploaded at " + existingOpt.get().getCreatedAt()
                            + "). Verify rows carefully before sending.";
                }
                DailyStudyImport imp = new DailyStudyImport();
                imp.setTenantId(tenantId);
                imp.setBatchId(batchId);
                imp.setUploadedByUserId(ctx.userId());
                imp.setFileSha256(sha);
                imp.setFileName(p.fileName());
                imp.setMimeType(StringUtils.hasText(p.mimeType()) ? p.mimeType() : "image/jpeg");
                imp.setFileSizeBytes(p.bytes().length);
                imp.setPageNumber(p.pageNumber());
                imp.setExtractionMode(extracted.extractionMode());
                imp.setExtractedRowsCount(extracted.rows().size());
                importRepository.save(imp);
            }
            return dupWarning;
        });

        return new SessionImageExtractorService.ExtractionResult(
                extracted.extractionMode(),
                extracted.warning(),
                extracted.rows(),
                extracted.pageCount(),
                duplicateNotice != null,
                duplicateNotice,
                extracted.fileHashes()
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportRegisterTemplatePdf(UUID batchId, LocalDate overrideDate) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
        LocalDate effectiveDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());

        String batchName = null;
        List<DailyStudyRegisterPdfExporter.StudentRow> rosterRows = List.of();
        if (batchId != null) {
            Batch b = batchService.requireAccessibleBatch(tenantId, batchId);
            batchName = b.getName();
            Set<UUID> enrolled = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId);
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, enrolled);
            rosterRows = briefs.values().stream()
                    .filter(s -> s.status() == StudentStatus.ACTIVE)
                    .sorted((a, c) -> a.fullName().compareToIgnoreCase(c.fullName()))
                    .map(s -> new DailyStudyRegisterPdfExporter.StudentRow(s.admissionNumber(), s.fullName()))
                    .toList();
        }
        return registerPdfExporter.renderTemplatePdf(centre.name(), batchName, effectiveDate, rosterRows);
    }

    public DailyStudyDtos.ParseMessageResponseDto parseDailyStudyMessage(
            String messageText,
            UUID batchId,
            LocalDate overrideDate,
            String defaultSubject
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        LocalDate effectiveDate = readOnlyTxTemplate.execute(status -> {
            TenantProfileDto centre = tenantService.getCurrentCentre();
            return overrideDate != null ? overrideDate : todayInZone(centre.timezone());
        });

        record RosterContext(
                Set<UUID> preferredBatchIds,
                List<DailyStudyMessageParserService.AuthorizedStudentCandidate> candidates
        ) {
        }

        RosterContext rosterCtx = readOnlyTxTemplate.execute(status -> {
            Set<UUID> preferredIds = Set.of();
            Set<UUID> allowedIds = null;
            if (batchId != null) {
                batchService.requireAccessibleBatch(tenantId, batchId);
                preferredIds = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId);
                allowedIds = preferredIds;
            } else if (!ctx.hasPermission("ACADEMICS_MANAGE") && !ctx.hasPermission("STUDENT_VIEW_ALL")) {
                List<UUID> assignedBatches = batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId());
                Set<UUID> collected = new LinkedHashSet<>();
                for (UUID bId : assignedBatches) {
                    collected.addAll(batchService.findActiveEnrolledStudentIdsForBatch(tenantId, bId));
                }
                allowedIds = collected;
            }

            Set<UUID> finalAllowed = allowedIds;
            List<StudentService.ReportStudentBrief> allActive = studentService.findAllStudentsSummaryForTenant(tenantId)
                    .stream()
                    .filter(s -> s.status() == StudentStatus.ACTIVE)
                    .filter(s -> finalAllowed == null || finalAllowed.contains(s.studentId()))
                    .toList();

            List<DailyStudyMessageParserService.AuthorizedStudentCandidate> cands = new ArrayList<>(allActive.size());
            for (StudentService.ReportStudentBrief sb : allActive) {
                cands.add(new DailyStudyMessageParserService.AuthorizedStudentCandidate(
                        sb.studentId(),
                        sb.fullName(),
                        sb.admissionNumber(),
                        resolvePreferredLanguageForStudent(tenantId, sb.studentId())
                ));
            }
            return new RosterContext(preferredIds, cands);
        });

        if (rosterCtx == null) {
            throw new IllegalStateException("Failed to load authorised student roster.");
        }

        return messageParserService.parseMessage(
                messageText,
                effectiveDate,
                defaultSubject,
                rosterCtx.candidates(),
                rosterCtx.preferredBatchIds()
        );
    }

    public DailyStudyDtos.AudioTranscriptionResponseDto transcribeDailyStudyAudio(
            byte[] audioBytes,
            String mimeType,
            String languageHint
    ) {
        requireContext();
        return messageParserService.transcribeAudio(audioBytes, mimeType, languageHint);
    }

    @Transactional(readOnly = true)
    public List<DailyStudyDtos.ParentMessagePreviewDto> previewParentMessages(
            LocalDate overrideDate,
            List<DailyStudyDtos.ParentPreviewEntryCommand> entries
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
        LocalDate effectiveDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = entries.stream()
                .map(DailyStudyDtos.ParentPreviewEntryCommand::studentId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, studentIds);

        List<DailyStudyDtos.ParentMessagePreviewDto> out = new ArrayList<>(entries.size());
        for (DailyStudyDtos.ParentPreviewEntryCommand e : entries) {
            StudentDtos.StudentBrief sb = e.studentId() != null ? briefs.get(e.studentId()) : null;
            String name = StringUtils.hasText(e.studentName())
                    ? e.studentName().trim()
                    : (sb != null ? sb.fullName() : "Student");
            String lang = StringUtils.hasText(e.preferredLanguage())
                    ? e.preferredLanguage().trim()
                    : (e.studentId() != null ? resolvePreferredLanguageForStudent(tenantId, e.studentId()) : "en");
            String formatted = messageParserService.formatParentDailyStudyMessage(
                    name,
                    effectiveDate,
                    lang,
                    centre.name(),
                    e.activities(),
                    e.topics(),
                    e.sessionCovered(),
                    e.homework(),
                    e.remarks()
            );
            out.add(new DailyStudyDtos.ParentMessagePreviewDto(e.studentId(), name, lang, formatted));
        }
        return out;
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
                entryCmds,
                false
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
        DailyStudyInputMethod defaultMethod = resolveDefaultInputMethod(mode);

        List<StudentEntryCommand> normalized = new ArrayList<>(cmd.entries().size());
        for (StudentEntryCommand e : cmd.entries()) {
            if (e.studentId() == null) {
                throw validationError("entries", "Each entry must be matched to a student.");
            }
            List<DailyStudyActivity> acts = e.activities() != null ? e.activities() : List.of();
            String topics = StringUtils.hasText(e.topics())
                    ? e.topics().trim()
                    : (!acts.isEmpty() ? DailyStudyMessageParserService.buildSummaryTopics(acts) : "");
            String covered = StringUtils.hasText(e.sessionCovered())
                    ? e.sessionCovered().trim()
                    : (!acts.isEmpty() ? DailyStudyMessageParserService.buildSummaryCovered(acts) : "");
            if (!StringUtils.hasText(topics) || !StringUtils.hasText(covered)) {
                throw validationError("entries", "Topics and session covered (or at least one structured activity) are required for each student.");
            }
            String taTopics = StringUtils.hasText(e.tamilTopics()) ? e.tamilTopics().trim() : null;
            String taCovered = StringUtils.hasText(e.tamilSessionCovered()) ? e.tamilSessionCovered().trim() : null;
            if (!cmd.saveAsDraft() && "ta".equalsIgnoreCase(resolvePreferredLanguageForStudent(tenantId, e.studentId()))) {
                if (!StringUtils.hasText(taTopics)) {
                    taTopics = tamilTranslationService.translateToTamil(topics);
                }
                if (!StringUtils.hasText(taCovered)) {
                    taCovered = tamilTranslationService.translateToTamil(covered);
                }
            }
            DailyStudyVerificationStatus verStatus = cmd.saveAsDraft()
                    ? DailyStudyVerificationStatus.DRAFT
                    : (e.verificationStatus() != null ? e.verificationStatus() : DailyStudyVerificationStatus.VERIFIED);
            normalized.add(new StudentEntryCommand(
                    e.studentId(),
                    StringUtils.hasText(e.extractedStudentName()) ? e.extractedStudentName().trim() : null,
                    topics,
                    covered,
                    StringUtils.hasText(e.homework()) ? e.homework().trim() : null,
                    taTopics,
                    taCovered,
                    e.confidenceScore(),
                    acts,
                    verStatus,
                    e.inputMethod() != null ? e.inputMethod() : defaultMethod,
                    StringUtils.hasText(e.remarks()) ? e.remarks().trim() : null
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
                normalized,
                cmd.saveAsDraft()
        );
    }

    public SessionUpdateDto dispatchDraftUpdate(UUID sessionUpdateId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        PreparedDispatch prepared = txTemplate.execute(status -> {
            SessionUpdate header = updateRepository.findByIdAndTenantId(sessionUpdateId, tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Daily study draft not found."));
            if (header.getStatus() == SessionUpdateStatus.DISPATCHED) {
                throw new ApiException(ErrorCode.CONFLICT, "This daily study update has already been sent to parents.");
            }
            TenantProfileDto centre = tenantService.findSummary(tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
            String batchLabel = header.getBatchId() != null
                    ? batchService.findBatchNamesByIds(tenantId, List.of(header.getBatchId())).getOrDefault(header.getBatchId(), "Class Session")
                    : "Class Session";
            List<SessionUpdateEntry> entries = entryRepository
                    .findByTenantIdAndSessionUpdateIdOrderByCreatedAtAsc(tenantId, header.getId());
            Set<UUID> studentIds = entries.stream().map(SessionUpdateEntry::getStudentId).collect(Collectors.toSet());
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);

            List<QueuedEntryWork> queuedWork = new ArrayList<>(entries.size());
            for (SessionUpdateEntry entry : entries) {
                if (entry.getDeliveryStatus() == SessionUpdateEntryStatus.SENT) {
                    continue;
                }
                entry.setVerificationStatus(DailyStudyVerificationStatus.VERIFIED);
                entry.setDeliveryStatus(SessionUpdateEntryStatus.QUEUED);
                if ("ta".equalsIgnoreCase(resolvePreferredLanguageForStudent(tenantId, entry.getStudentId()))) {
                    if (!StringUtils.hasText(entry.getTamilTopics())) {
                        entry.setTamilTopics(tamilTranslationService.translateToTamil(entry.getTopics()));
                    }
                    if (!StringUtils.hasText(entry.getTamilSessionCovered())) {
                        entry.setTamilSessionCovered(tamilTranslationService.translateToTamil(entry.getSessionCovered()));
                    }
                }
                entryRepository.saveAndFlush(entry);

                String studentName = briefs.containsKey(entry.getStudentId())
                        ? briefs.get(entry.getStudentId()).fullName()
                        : "Student";
                UUID outboxId = enqueueEntryNotification(
                        tenantId, centre.name(), batchLabel, header.getUpdateDate(),
                        studentName, entry
                );
                queuedWork.add(new QueuedEntryWork(entry.getId(), outboxId));
            }
            return new PreparedDispatch(header.getId(), queuedWork);
        });
        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare draft dispatch.");
        }
        return finishDispatch(tenantId, ctx.userId(), prepared);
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
            List<StudentEntryCommand> entryCmds,
            boolean saveAsDraft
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
            DailyStudyInputMethod defaultMethod = resolveDefaultInputMethod(mode);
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
                entry.setActivities(ec.activities() != null ? ec.activities() : List.of());
                entry.setVerificationStatus(saveAsDraft
                        ? DailyStudyVerificationStatus.DRAFT
                        : (ec.verificationStatus() != null ? ec.verificationStatus() : DailyStudyVerificationStatus.VERIFIED));
                entry.setInputMethod(ec.inputMethod() != null ? ec.inputMethod() : defaultMethod);
                entry.setRemarks(ec.remarks());
                entry.setDeliveryStatus(saveAsDraft ? SessionUpdateEntryStatus.PENDING : SessionUpdateEntryStatus.QUEUED);
                SessionUpdateEntry savedEntry = entryRepository.saveAndFlush(entry);

                if (!saveAsDraft) {
                    String studentName = briefs.get(ec.studentId()).fullName();
                    UUID outboxId = enqueueEntryNotification(
                            tenantId, centre.name(), batchLabel, updateDate, studentName, savedEntry
                    );
                    queuedWork.add(new QueuedEntryWork(savedEntry.getId(), outboxId));
                }
            }

            if (saveAsDraft) {
                auditRecorder.record(
                        tenantId,
                        actorUserId,
                        "SESSION_UPDATE_DRAFT_SAVED",
                        "SESSION_UPDATE",
                        savedHeader.getId().toString(),
                        null,
                        Map.of("mode", mode.name(), "entriesCount", entryCmds.size())
                );
            }

            return new PreparedDispatch(savedHeader.getId(), queuedWork);
        });

        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare session update dispatch.");
        }

        if (saveAsDraft) {
            return readOnlyTxTemplate.execute(status -> {
                SessionUpdate header = updateRepository.findByIdAndTenantId(prepared.updateId(), tenantId).orElseThrow();
                List<SessionUpdateEntry> entries = entryRepository
                        .findByTenantIdAndSessionUpdateIdOrderByCreatedAtAsc(tenantId, header.getId());
                Map<UUID, String> batchNames = header.getBatchId() != null
                        ? batchService.findBatchNamesByIds(tenantId, List.of(header.getBatchId()))
                        : Map.of();
                Set<UUID> studentIds = entries.stream().map(SessionUpdateEntry::getStudentId).collect(Collectors.toSet());
                Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
                return toDto(header, entries, batchNames, students);
            });
        }

        return finishDispatch(tenantId, actorUserId, prepared);
    }

    private UUID enqueueEntryNotification(
            UUID tenantId,
            String centreName,
            String batchLabel,
            LocalDate updateDate,
            String studentName,
            SessionUpdateEntry savedEntry
    ) {
        String remarkSuffixEn = StringUtils.hasText(savedEntry.getRemarks()) ? " Remarks: " + savedEntry.getRemarks().trim() : "";
        String remarkSuffixTa = StringUtils.hasText(savedEntry.getRemarks())
                ? " குறிப்பு: " + tamilTranslationService.translateToTamil(savedEntry.getRemarks().trim())
                : "";
        String hwEn = (StringUtils.hasText(savedEntry.getHomework()) ? " Homework: " + savedEntry.getHomework().trim() : "") + remarkSuffixEn;
        String hwTa = (StringUtils.hasText(savedEntry.getHomework())
                ? " வீட்டுப்பாடம்: " + tamilTranslationService.translateToTamil(savedEntry.getHomework().trim())
                : "") + remarkSuffixTa;

        List<String> enParams = List.of(
                studentName,
                batchLabel,
                updateDate.toString(),
                savedEntry.getTopics(),
                savedEntry.getSessionCovered(),
                hwEn,
                centreName
        );
        List<String> taParams = List.of(
                studentName,
                batchLabel,
                updateDate.toString(),
                StringUtils.hasText(savedEntry.getTamilTopics()) ? savedEntry.getTamilTopics() : savedEntry.getTopics(),
                StringUtils.hasText(savedEntry.getTamilSessionCovered()) ? savedEntry.getTamilSessionCovered() : savedEntry.getSessionCovered(),
                hwTa,
                centreName
        );

        return notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                tenantId,
                savedEntry.getStudentId(),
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
    }

    private SessionUpdateDto finishDispatch(UUID tenantId, UUID actorUserId, PreparedDispatch prepared) {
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
                } else if (entry.getDeliveryStatus() == SessionUpdateEntryStatus.SENT) {
                    sentCount++;
                }
            }

            header.setSentCount(sentCount);
            header.setFailedCount(failedCount);
            header.setStatus(failedCount > 0 ? SessionUpdateStatus.PARTIALLY_DISPATCHED : SessionUpdateStatus.DISPATCHED);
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

    private static DailyStudyInputMethod resolveDefaultInputMethod(SessionUpdateMode mode) {
        if (mode == null) return DailyStudyInputMethod.MANUAL;
        return switch (mode) {
            case MESSAGE_NLP -> DailyStudyInputMethod.MESSAGE;
            case IMAGE_SHEET -> DailyStudyInputMethod.SCANNER;
            case VOICE -> DailyStudyInputMethod.VOICE;
            case BATCH_WISE, STUDENT_WISE -> DailyStudyInputMethod.MANUAL;
        };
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
                            e.getFailureReason(),
                            e.getActivities(),
                            e.getVerificationStatus(),
                            e.getInputMethod(),
                            e.getRemarks()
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
            BigDecimal confidenceScore,
            List<DailyStudyActivity> activities,
            DailyStudyVerificationStatus verificationStatus,
            DailyStudyInputMethod inputMethod,
            String remarks
    ) {
        public StudentEntryCommand(
                UUID studentId,
                String extractedStudentName,
                String topics,
                String sessionCovered,
                String homework,
                String tamilTopics,
                String tamilSessionCovered,
                BigDecimal confidenceScore
        ) {
            this(studentId, extractedStudentName, topics, sessionCovered, homework,
                    tamilTopics, tamilSessionCovered, confidenceScore, null, null, null, null);
        }
    }

    public record StudentUpdatesCommand(
            UUID batchId,
            UUID classSessionId,
            LocalDate updateDate,
            SessionUpdateMode mode,
            List<StudentEntryCommand> entries,
            boolean saveAsDraft
    ) {
        public StudentUpdatesCommand(
                UUID batchId,
                UUID classSessionId,
                LocalDate updateDate,
                SessionUpdateMode mode,
                List<StudentEntryCommand> entries
        ) {
            this(batchId, classSessionId, updateDate, mode, entries, false);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.DailyStudyTabSection buildDailyStudyTabForStudent(UUID tenantId, UUID studentId) {
        List<SessionUpdateEntry> entries = entryRepository
                .findTop50ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (entries.isEmpty()) {
            return new StudentDtos.DailyStudyTabSection(0, List.of());
        }
        Set<UUID> updateIds = entries.stream()
                .map(SessionUpdateEntry::getSessionUpdateId)
                .collect(Collectors.toSet());
        Map<UUID, LocalDate> updateDates = updateRepository.findAllById(updateIds).stream()
                .collect(Collectors.toMap(SessionUpdate::getId, SessionUpdate::getUpdateDate));

        List<StudentDtos.MapItem> items = entries.stream()
                .map(e -> {
                    LocalDate date = updateDates.get(e.getSessionUpdateId());
                    String title = e.getTopics() + " — " + e.getSessionCovered();
                    String ts = date != null ? date.toString() : e.getCreatedAt().toString();
                    return new StudentDtos.MapItem(
                            e.getId().toString(),
                            title,
                            e.getDeliveryStatus().name(),
                            ts
                    );
                })
                .toList();
        return new StudentDtos.DailyStudyTabSection(items.size(), items);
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
            String failureReason,
            List<DailyStudyActivity> activities,
            DailyStudyVerificationStatus verificationStatus,
            DailyStudyInputMethod inputMethod,
            String remarks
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
