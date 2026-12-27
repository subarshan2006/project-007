package com.tutorflow.attendance.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.attendance.domain.AttendanceCorrection;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceCorrectionRepository;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.audit.domain.OutboxEvent;
import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.OutboxEventRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.audit.service.IdempotencyService;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.student.service.StudentAttendanceTabPort;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.service.TimetableDtos;
import com.tutorflow.timetable.service.TimetableService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Sprint 5 Attendance Management service handling eligible-student validation,
 * draft saves, atomic idempotent finalization, policy-aware attendance percentages,
 * audited corrections, and post-finalization absent-notification outbox events.
 */
@Service
public class AttendanceService implements StudentAttendanceTabPort {

    private static final String OP_FINALIZE_ATTENDANCE = "FINALIZE_ATTENDANCE";
    private static final String AGGREGATE_ATTENDANCE_RECORD = "ATTENDANCE_RECORD";
    private static final String EVENT_ABSENT_FINALIZED = "ATTENDANCE_ABSENT_FINALIZED";
    private static final String EVENT_ABSENT_SUPERSEDED = "ATTENDANCE_ABSENT_SUPERSEDED";

    private final AttendanceRecordRepository recordRepository;
    private final AttendanceCorrectionRepository correctionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final TimetableService timetableService;
    private final BatchService batchService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final IdempotencyService idempotencyService;
    private final Clock clock;

    public AttendanceService(
            AttendanceRecordRepository recordRepository,
            AttendanceCorrectionRepository correctionRepository,
            OutboxEventRepository outboxEventRepository,
            TimetableService timetableService,
            BatchService batchService,
            StudentService studentService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            IdempotencyService idempotencyService,
            Clock clock
    ) {
        this.recordRepository = recordRepository;
        this.correctionRepository = correctionRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.timetableService = timetableService;
        this.batchService = batchService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.idempotencyService = idempotencyService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AttendanceDtos.SessionAttendanceSheetDto getSessionSheet(UUID sessionId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        ClassSession session = timetableService.requireAccessibleSessionForAttendance(tenantId, sessionId);
        return buildSessionSheet(tenantId, ctx, session);
    }

    @Transactional
    public AttendanceDtos.SubmitSessionAttendanceResponse saveDraft(
            UUID sessionId,
            SubmitAttendanceCommand cmd
    ) {
        return saveOrFinalizeSession(sessionId, cmd, false, null);
    }

    @Transactional
    public AttendanceDtos.SubmitSessionAttendanceResponse finalizeSession(
            UUID sessionId,
            SubmitAttendanceCommand cmd,
            String idempotencyKey
    ) {
        return saveOrFinalizeSession(sessionId, cmd, true, idempotencyKey);
    }

    private AttendanceDtos.SubmitSessionAttendanceResponse saveOrFinalizeSession(
            UUID sessionId,
            SubmitAttendanceCommand cmd,
            boolean finalize,
            String idempotencyKey
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        if (finalize && StringUtils.hasText(idempotencyKey)) {
            Optional<AttendanceDtos.SubmitSessionAttendanceResponse> replay = idempotencyService.findReplayResponse(
                    tenantId,
                    OP_FINALIZE_ATTENDANCE,
                    idempotencyKey,
                    new IdempotencyRequestFingerprint(sessionId, cmd),
                    AttendanceDtos.SubmitSessionAttendanceResponse.class
            );
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        ClassSession session = timetableService.requireAccessibleSessionForAttendance(tenantId, sessionId);
        if (session.getStatus() == SessionStatus.CANCELLED || session.getStatus() == SessionStatus.RESCHEDULED) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Attendance cannot be marked for a " + session.getStatus().name().toLowerCase() + " class session."
            );
        }

        List<BatchDtos.EligibleStudentDto> eligibleStudents = batchService.findEligibleStudentsForBatchOnDate(
                tenantId, session.getBatchId(), session.getSessionDate()
        );
        Map<UUID, BatchDtos.EligibleStudentDto> eligibleByStudentId = eligibleStudents.stream()
                .collect(Collectors.toMap(
                        BatchDtos.EligibleStudentDto::studentId,
                        e -> e,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));

        Map<UUID, EntryCommand> resolvedEntries = new LinkedHashMap<>();
        if (cmd.bulkStatus() != null) {
            if (!Boolean.TRUE.equals(cmd.confirmBulkMark())) {
                throw validationError(
                        "confirmBulkMark",
                        "Confirmation is required when applying a bulk attendance status."
                );
            }
            for (BatchDtos.EligibleStudentDto eligible : eligibleStudents) {
                resolvedEntries.put(
                        eligible.studentId(),
                        new EntryCommand(eligible.studentId(), cmd.bulkStatus(), null)
                );
            }
        }

        if (cmd.entries() != null) {
            Set<UUID> seenInRequest = new LinkedHashSet<>();
            for (EntryCommand entry : cmd.entries()) {
                if (entry == null || entry.studentId() == null || entry.status() == null) {
                    throw validationError("entries", "Each attendance entry requires studentId and status.");
                }
                if (!seenInRequest.add(entry.studentId())) {
                    throw validationError("entries", "Duplicate studentId in request: " + entry.studentId());
                }
                resolvedEntries.put(entry.studentId(), entry);
            }
        }

        for (UUID submittedStudentId : resolvedEntries.keySet()) {
            if (!eligibleByStudentId.containsKey(submittedStudentId)) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Student " + submittedStudentId + " is not eligible for this batch on session date "
                                + session.getSessionDate() + "."
                );
            }
        }

        if (finalize) {
            for (UUID eligibleId : eligibleByStudentId.keySet()) {
                if (!resolvedEntries.containsKey(eligibleId)) {
                    throw validationError(
                            "entries",
                            "Every eligible student must have an attendance status before finalizing."
                    );
                }
            }
        }

        Instant now = clock.instant();
        ClassSession updatedSession = timetableService.markSessionAttendanceState(
                tenantId,
                sessionId,
                cmd.expectedVersion(),
                finalize,
                ctx.userId(),
                now
        );

        Map<UUID, AttendanceRecord> existingByStudent = recordRepository
                .findByTenantIdAndClassSessionId(tenantId, sessionId)
                .stream()
                .collect(Collectors.toMap(AttendanceRecord::getStudentId, r -> r));

        // Clean any stale draft records for students no longer eligible on finalization
        if (finalize) {
            List<AttendanceRecord> obsoleteDrafts = existingByStudent.values().stream()
                    .filter(r -> !r.isFinalized() && !resolvedEntries.containsKey(r.getStudentId()))
                    .toList();
            if (!obsoleteDrafts.isEmpty()) {
                recordRepository.deleteAll(obsoleteDrafts);
            }
        }

        List<AttendanceRecord> toSave = new ArrayList<>(resolvedEntries.size());
        for (EntryCommand entry : resolvedEntries.values()) {
            AttendanceRecord rec = existingByStudent.getOrDefault(entry.studentId(), new AttendanceRecord());
            if (rec.getId() == null) {
                rec.setTenantId(tenantId);
                rec.setClassSessionId(sessionId);
                rec.setBatchId(session.getBatchId());
                rec.setStudentId(entry.studentId());
                rec.setSessionDate(session.getSessionDate());
            }
            rec.setStatus(entry.status());
            rec.setRemarks(StringUtils.hasText(entry.remarks()) ? entry.remarks().trim() : null);
            rec.setArrivalTime(StringUtils.hasText(entry.arrivalTime()) ? entry.arrivalTime().trim() : null);
            rec.setDepartureTime(StringUtils.hasText(entry.departureTime()) ? entry.departureTime().trim() : null);
            rec.setEarlyDeparture(Boolean.TRUE.equals(entry.earlyDeparture()));
            rec.setLateArrival(Boolean.TRUE.equals(entry.lateArrival()) || entry.status() == AttendanceStatus.LATE);
            rec.setMarkedByUserId(ctx.userId());
            rec.setMarkedAt(now);
            rec.setFinalized(finalize);
            rec.setFinalizedAt(finalize ? now : null);
            toSave.add(rec);
        }

        List<AttendanceRecord> savedRecords = recordRepository.saveAll(toSave);
        recordRepository.flush();

        int absentOutboxEventsQueued = 0;
        if (finalize) {
            List<OutboxEvent> outboxEvents = new ArrayList<>();
            Map<UUID, StudentDtos.StudentBrief> studentBriefs = studentService.findStudentBriefs(
                    savedRecords.stream().map(AttendanceRecord::getStudentId).toList()
            );
            String centreName = tenantService.getCurrentCentre().name();
            for (AttendanceRecord rec : savedRecords) {
                if (rec.getStatus() == AttendanceStatus.ABSENT) {
                    outboxEvents.add(buildAbsentOutboxEvent(tenantId, updatedSession, rec));
                }
                EntryCommand entryCmd = resolvedEntries.get(rec.getStudentId());
                if (entryCmd != null
                        && Boolean.TRUE.equals(entryCmd.notifyArrivalDeparture())
                        && (StringUtils.hasText(rec.getArrivalTime()) || StringUtils.hasText(rec.getDepartureTime()))) {
                    boolean alreadyQueued = outboxEventRepository
                            .findByTenantIdAndAggregateTypeAndAggregateIdOrderByCreatedAtDesc(
                                    tenantId, AGGREGATE_ATTENDANCE_RECORD, rec.getId().toString())
                            .stream()
                            .anyMatch(ev -> "WHATSAPP_NOTIFICATION_REQUESTED".equals(ev.getEventType()));
                    if (!alreadyQueued) {
                        String studentName = studentBriefs.containsKey(rec.getStudentId())
                                ? studentBriefs.get(rec.getStudentId()).fullName()
                                : "Student";
                        outboxEvents.add(buildArrivalDepartureOutboxEvent(
                                tenantId, updatedSession, rec, studentName, centreName
                        ));
                    }
                }
            }
            if (!outboxEvents.isEmpty()) {
                outboxEventRepository.saveAll(outboxEvents);
                absentOutboxEventsQueued = (int) outboxEvents.stream()
                        .filter(ev -> EVENT_ABSENT_FINALIZED.equals(ev.getEventType()))
                        .count();
            }
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                finalize ? "ATTENDANCE_FINALIZED" : "ATTENDANCE_DRAFT_SAVED",
                "CLASS_SESSION",
                sessionId.toString(),
                null,
                Map.of(
                        "sessionDate", updatedSession.getSessionDate().toString(),
                        "totalProcessed", savedRecords.size(),
                        "absentOutboxEventsQueued", absentOutboxEventsQueued,
                        "attendanceVersion", updatedSession.getAttendanceVersion()
                )
        );

        AttendanceDtos.SessionAttendanceSheetDto sheet = buildSessionSheet(tenantId, ctx, updatedSession);
        int presentCount = countStatus(savedRecords, AttendanceStatus.PRESENT);
        int absentCount = countStatus(savedRecords, AttendanceStatus.ABSENT);
        int lateCount = countStatus(savedRecords, AttendanceStatus.LATE);
        int leaveCount = countStatus(savedRecords, AttendanceStatus.LEAVE);

        AttendanceDtos.SubmitSessionAttendanceResponse response =
                new AttendanceDtos.SubmitSessionAttendanceResponse(
                        sessionId,
                        finalize,
                        updatedSession.getAttendanceVersion(),
                        now,
                        savedRecords.size(),
                        presentCount,
                        absentCount,
                        lateCount,
                        leaveCount,
                        absentOutboxEventsQueued,
                        sheet
                );

        if (finalize && StringUtils.hasText(idempotencyKey)) {
            idempotencyService.recordResponse(
                    tenantId,
                    OP_FINALIZE_ATTENDANCE,
                    idempotencyKey,
                    new IdempotencyRequestFingerprint(sessionId, cmd),
                    200,
                    response
            );
        }

        return response;
    }

    @Transactional
    public AttendanceDtos.CorrectionResultDto correctRecord(
            UUID recordId,
            CorrectRecordCommand cmd
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (!StringUtils.hasText(cmd.reason())) {
            throw validationError("reason", "A reason is required for audited attendance corrections.");
        }

        AttendanceRecord record = recordRepository.findByIdAndTenantId(recordId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Attendance record not found."));

        // Enforce session-level access scope even for delegated ATTENDANCE_CORRECT holders
        ClassSession session = timetableService.requireAccessibleSessionForAttendance(
                tenantId, record.getClassSessionId()
        );

        if (!record.isFinalized()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Draft attendance does not require correction audit; edit and save draft instead."
            );
        }
        if (cmd.expectedVersion() != null && cmd.expectedVersion() != record.getVersion()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Attendance record was modified concurrently. Please refresh and try again."
            );
        }

        AttendanceStatus oldStatus = record.getStatus();
        String oldRemarks = record.getRemarks();
        String nextRemarks = cmd.remarks() != null
                ? (StringUtils.hasText(cmd.remarks()) ? cmd.remarks().trim() : null)
                : oldRemarks;

        if (oldStatus == cmd.newStatus() && java.util.Objects.equals(oldRemarks, nextRemarks)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Correction does not change attendance status or remarks."
            );
        }

        Instant now = clock.instant();
        record.setStatus(cmd.newStatus());
        record.setRemarks(nextRemarks);
        AttendanceRecord savedRecord = recordRepository.saveAndFlush(record);

        boolean outboxQueued = false;
        boolean alertSuperseded = false;
        List<OutboxEvent> existingEvents = outboxEventRepository
                .findByTenantIdAndAggregateTypeAndAggregateIdOrderByCreatedAtDesc(
                        tenantId, AGGREGATE_ATTENDANCE_RECORD, savedRecord.getId().toString()
                );

        if (oldStatus == AttendanceStatus.ABSENT && cmd.newStatus() != AttendanceStatus.ABSENT) {
            for (OutboxEvent ev : existingEvents) {
                if (EVENT_ABSENT_FINALIZED.equals(ev.getEventType())) {
                    if (ev.getStatus() == OutboxStatus.PENDING) {
                        ev.setStatus(OutboxStatus.CANCELLED);
                        outboxEventRepository.save(ev);
                        alertSuperseded = true;
                    } else if (ev.getStatus() == OutboxStatus.PROCESSING
                            || ev.getStatus() == OutboxStatus.DISPATCHED) {
                        alertSuperseded = true;
                    }
                }
            }
            if (alertSuperseded) {
                OutboxEvent supEvent = new OutboxEvent();
                supEvent.setTenantId(tenantId);
                supEvent.setAggregateType(AGGREGATE_ATTENDANCE_RECORD);
                supEvent.setAggregateId(savedRecord.getId().toString());
                supEvent.setEventType(EVENT_ABSENT_SUPERSEDED);
                supEvent.setStatus(OutboxStatus.PENDING);
                supEvent.setPayload(Map.of(
                        "tenantId", tenantId.toString(),
                        "attendanceRecordId", savedRecord.getId().toString(),
                        "classSessionId", savedRecord.getClassSessionId().toString(),
                        "studentId", savedRecord.getStudentId().toString(),
                        "oldStatus", oldStatus.name(),
                        "newStatus", cmd.newStatus().name(),
                        "reason", cmd.reason().trim()
                ));
                outboxEventRepository.save(supEvent);
            }
        } else if (oldStatus != AttendanceStatus.ABSENT && cmd.newStatus() == AttendanceStatus.ABSENT) {
            outboxEventRepository.save(buildAbsentOutboxEvent(tenantId, session, savedRecord));
            outboxQueued = true;
        }

        AttendanceCorrection correction = new AttendanceCorrection();
        correction.setTenantId(tenantId);
        correction.setAttendanceRecordId(savedRecord.getId());
        correction.setClassSessionId(savedRecord.getClassSessionId());
        correction.setStudentId(savedRecord.getStudentId());
        correction.setOldStatus(oldStatus);
        correction.setNewStatus(cmd.newStatus());
        correction.setOldRemarks(oldRemarks);
        correction.setNewRemarks(nextRemarks);
        correction.setActorUserId(ctx.userId());
        correction.setReason(cmd.reason().trim());
        correction.setAlertSuperseded(alertSuperseded);
        correction.setCorrectedAt(now);
        AttendanceCorrection savedCorrection = correctionRepository.save(correction);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "ATTENDANCE_CORRECTED",
                AGGREGATE_ATTENDANCE_RECORD,
                savedRecord.getId().toString(),
                Map.of("status", oldStatus.name(), "remarks", oldRemarks != null ? oldRemarks : ""),
                Map.of(
                        "status", savedRecord.getStatus().name(),
                        "remarks", savedRecord.getRemarks() != null ? savedRecord.getRemarks() : "",
                        "reason", savedCorrection.getReason(),
                        "alertSuperseded", alertSuperseded
                )
        );

        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefs(List.of(savedRecord.getStudentId()));
        String studentName = briefs.containsKey(savedRecord.getStudentId())
                ? briefs.get(savedRecord.getStudentId()).fullName()
                : "Unknown Student";

        return new AttendanceDtos.CorrectionResultDto(
                AttendanceDtos.AttendanceRecordDto.from(savedRecord),
                AttendanceDtos.CorrectionDto.from(savedCorrection, studentName),
                outboxQueued,
                alertSuperseded
        );
    }

    @Transactional(readOnly = true)
    public AttendanceDtos.DailyAttendanceSummaryDto getDailySummary(LocalDate date) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate targetDate = date != null
                ? date
                : LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));

        UUID restrictedTutorId = ctx.hasPermission("ATTENDANCE_VIEW_ALL") || ctx.hasPermission("BATCH_VIEW_ALL")
                ? null
                : batchService.resolveTutorIdForUser(tenantId, ctx.userId()).orElse(UUID.randomUUID());

        List<TimetableDtos.ClassSessionDto> sessions = timetableService.listSessionsForDateScope(
                tenantId, targetDate, restrictedTutorId
        );
        List<AttendanceDtos.DailySessionSummaryRow> rows = buildSessionSummaryRows(tenantId, sessions);

        int finalized = (int) rows.stream().filter(r -> r.session().attendanceFinalized()).count();
        int draft = (int) rows.stream()
                .filter(r -> r.session().hasAttendance() && !r.session().attendanceFinalized())
                .count();
        int cancelled = (int) rows.stream()
                .filter(r -> r.session().status() == SessionStatus.CANCELLED
                        || r.session().status() == SessionStatus.RESCHEDULED)
                .count();
        int pending = (int) rows.stream().filter(AttendanceDtos.DailySessionSummaryRow::missingAttendance).count();

        return new AttendanceDtos.DailyAttendanceSummaryDto(
                targetDate,
                rows.size(),
                finalized,
                draft,
                pending,
                cancelled,
                rows
        );
    }

    @Transactional(readOnly = true)
    public AttendanceDtos.BatchAttendanceHistoryDto getBatchHistory(
            UUID batchId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        BatchDtos.BatchDto batchDto = batchService.getBatch(batchId);
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));
        LocalDate from = fromDate != null ? fromDate : today.minusDays(30);
        LocalDate to = toDate != null ? toDate : today;
        if (to.isBefore(from)) {
            throw validationError("toDate", "toDate must be on or after fromDate.");
        }

        List<TimetableDtos.ClassSessionDto> sessions =
                timetableService.listBatchSessionsInRange(tenantId, batchId, from, to);
        List<AttendanceDtos.DailySessionSummaryRow> sessionRows = buildSessionSummaryRows(tenantId, sessions);

        List<AttendanceRecord> records = recordRepository
                .findByTenantIdAndBatchIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                        tenantId, batchId, from, to
                );
        AttendanceDtos.AttendanceSummaryStats stats = calculateSummaryStats(records, centre);

        return new AttendanceDtos.BatchAttendanceHistoryDto(batchDto, from, to, stats, sessionRows);
    }

    @Transactional(readOnly = true)
    public AttendanceDtos.StudentAttendanceHistoryDto getStudentHistory(
            UUID studentId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        StudentDtos.StudentDto student = studentService.getStudent(studentId);
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));
        LocalDate from = fromDate != null ? fromDate : today.minusDays(90);
        LocalDate to = toDate != null ? toDate : today;
        if (to.isBefore(from)) {
            throw validationError("toDate", "toDate must be on or after fromDate.");
        }

        List<AttendanceRecord> records = recordRepository
                .findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                        tenantId, studentId, from, to
                );
        AttendanceDtos.AttendanceSummaryStats stats = calculateSummaryStats(records, centre);

        Set<UUID> batchIds = records.stream().map(AttendanceRecord::getBatchId).collect(Collectors.toSet());
        Set<UUID> sessionIds = records.stream().map(AttendanceRecord::getClassSessionId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);
        Map<UUID, ClassSession> sessionsById = timetableService.findSessionsMapByIds(tenantId, sessionIds);

        List<AttendanceDtos.StudentAttendanceRecordRow> rows = records.stream()
                .map(r -> {
                    ClassSession s = sessionsById.get(r.getClassSessionId());
                    return new AttendanceDtos.StudentAttendanceRecordRow(
                            r.getId(),
                            r.getClassSessionId(),
                            r.getBatchId(),
                            batchNames.getOrDefault(r.getBatchId(), "Batch"),
                            r.getSessionDate(),
                            s != null ? s.getStartsAt() : null,
                            s != null ? s.getEndsAt() : null,
                            r.getStatus(),
                            r.getRemarks(),
                            r.isFinalized(),
                            r.getFinalizedAt(),
                            r.getVersion()
                    );
                })
                .toList();

        List<AttendanceDtos.CorrectionDto> corrections = correctionRepository
                .findByTenantIdAndStudentIdOrderByCorrectedAtDesc(tenantId, studentId)
                .stream()
                .map(c -> AttendanceDtos.CorrectionDto.from(c, student.fullName()))
                .toList();

        return new AttendanceDtos.StudentAttendanceHistoryDto(
                student.id(),
                student.fullName(),
                student.admissionNumber(),
                student.grade(),
                from,
                to,
                stats,
                rows,
                corrections
        );
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.AttendanceTabSection buildAttendanceTabForStudent(UUID tenantId, UUID studentId) {
        List<AttendanceRecord> allRecords = recordRepository
                .findByTenantIdAndStudentIdOrderBySessionDateDescCreatedAtDesc(tenantId, studentId);
        if (allRecords.isEmpty()) {
            return new StudentDtos.AttendanceTabSection("Sprint 5", 0, 0, 0, 0, 0, List.of());
        }

        int present = countStatus(allRecords, AttendanceStatus.PRESENT);
        int absent = countStatus(allRecords, AttendanceStatus.ABSENT);
        int late = countStatus(allRecords, AttendanceStatus.LATE);
        int leave = countStatus(allRecords, AttendanceStatus.LEAVE);

        Set<UUID> batchIds = allRecords.stream().map(AttendanceRecord::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);

        List<StudentDtos.MapItem> items = allRecords.stream()
                .limit(30)
                .map(r -> new StudentDtos.MapItem(
                        r.getId().toString(),
                        batchNames.getOrDefault(r.getBatchId(), "Class Session") + " (" + r.getSessionDate() + ")",
                        r.getStatus().name() + (r.isFinalized() ? "" : " (Draft)"),
                        r.getFinalizedAt() != null ? r.getFinalizedAt().toString() : r.getMarkedAt().toString()
                ))
                .toList();

        return new StudentDtos.AttendanceTabSection(
                "Sprint 5",
                allRecords.size(),
                present,
                absent,
                late,
                leave,
                items
        );
    }

    private AttendanceDtos.SessionAttendanceSheetDto buildSessionSheet(
            UUID tenantId,
            TenantContext ctx,
            ClassSession session
    ) {
        TenantProfileDto centre = tenantService.getCurrentCentre();
        TimetableDtos.ClassSessionDto sessionDto = timetableService.toSessionDto(tenantId, session);
        List<BatchDtos.EligibleStudentDto> eligible = batchService.findEligibleStudentsForBatchOnDate(
                tenantId, session.getBatchId(), session.getSessionDate()
        );
        List<AttendanceRecord> existingRecords = recordRepository
                .findByTenantIdAndClassSessionId(tenantId, session.getId());
        Map<UUID, AttendanceRecord> recordByStudent = existingRecords.stream()
                .collect(Collectors.toMap(AttendanceRecord::getStudentId, r -> r));

        List<AttendanceDtos.SessionStudentRowDto> rows = new ArrayList<>();
        Set<UUID> addedStudentIds = new LinkedHashSet<>();

        for (BatchDtos.EligibleStudentDto el : eligible) {
            AttendanceRecord rec = recordByStudent.get(el.studentId());
            rows.add(new AttendanceDtos.SessionStudentRowDto(
                    rec != null ? rec.getId() : null,
                    el.studentId(),
                    el.fullName(),
                    el.admissionNumber(),
                    el.grade(),
                    el.enrolledFrom(),
                    el.enrolledTo(),
                    rec != null ? rec.getStatus() : null,
                    rec != null ? rec.getRemarks() : null,
                    rec != null ? rec.getArrivalTime() : null,
                    rec != null ? rec.getDepartureTime() : null,
                    rec != null && rec.isEarlyDeparture(),
                    rec != null && rec.isLateArrival(),
                    rec != null && rec.isFinalized(),
                    rec != null ? rec.getVersion() : null,
                    rec != null ? rec.getMarkedAt() : null,
                    rec != null ? rec.getFinalizedAt() : null
            ));
            addedStudentIds.add(el.studentId());
        }

        // Preserve visibility of historical marked records if enrollment bounds changed post-marking
        List<UUID> extraIds = existingRecords.stream()
                .map(AttendanceRecord::getStudentId)
                .filter(id -> !addedStudentIds.contains(id))
                .toList();
        if (!extraIds.isEmpty()) {
            Map<UUID, StudentDtos.StudentBrief> extraBriefs = studentService.findStudentBriefs(extraIds);
            for (AttendanceRecord rec : existingRecords) {
                if (!addedStudentIds.contains(rec.getStudentId())) {
                    StudentDtos.StudentBrief brief = extraBriefs.get(rec.getStudentId());
                    rows.add(new AttendanceDtos.SessionStudentRowDto(
                            rec.getId(),
                            rec.getStudentId(),
                            brief != null ? brief.fullName() : "Former Student",
                            brief != null ? brief.admissionNumber() : "",
                            brief != null ? brief.grade() : "",
                            rec.getSessionDate(),
                            null,
                            rec.getStatus(),
                            rec.getRemarks(),
                            rec.getArrivalTime(),
                            rec.getDepartureTime(),
                            rec.isEarlyDeparture(),
                            rec.isLateArrival(),
                            rec.isFinalized(),
                            rec.getVersion(),
                            rec.getMarkedAt(),
                            rec.getFinalizedAt()
                    ));
                }
            }
        }

        Map<UUID, String> studentNamesById = rows.stream()
                .collect(Collectors.toMap(
                        AttendanceDtos.SessionStudentRowDto::studentId,
                        AttendanceDtos.SessionStudentRowDto::fullName,
                        (a, b) -> a
                ));

        List<AttendanceDtos.CorrectionDto> corrections = correctionRepository
                .findByTenantIdAndClassSessionIdOrderByCorrectedAtDesc(tenantId, session.getId())
                .stream()
                .map(c -> AttendanceDtos.CorrectionDto.from(
                        c, studentNamesById.getOrDefault(c.getStudentId(), "Student")
                ))
                .toList();

        long absentOutboxQueued = 0L;
        for (AttendanceRecord rec : existingRecords) {
            if (rec.isFinalized()) {
                absentOutboxQueued += outboxEventRepository
                        .findByTenantIdAndAggregateTypeAndAggregateIdOrderByCreatedAtDesc(
                                tenantId, AGGREGATE_ATTENDANCE_RECORD, rec.getId().toString()
                        )
                        .stream()
                        .filter(ev -> EVENT_ABSENT_FINALIZED.equals(ev.getEventType())
                                && ev.getStatus() != OutboxStatus.CANCELLED)
                        .count();
            }
        }

        int presentCount = countStatus(existingRecords, AttendanceStatus.PRESENT);
        int absentCount = countStatus(existingRecords, AttendanceStatus.ABSENT);
        int lateCount = countStatus(existingRecords, AttendanceStatus.LATE);
        int leaveCount = countStatus(existingRecords, AttendanceStatus.LEAVE);
        int unmarkedCount = (int) rows.stream().filter(r -> r.status() == null).count();

        boolean sessionCancelled = session.getStatus() == SessionStatus.CANCELLED
                || session.getStatus() == SessionStatus.RESCHEDULED;

        return new AttendanceDtos.SessionAttendanceSheetDto(
                sessionDto,
                centre.attendanceLatePolicy(),
                centre.attendanceLeavePolicy(),
                session.getAttendanceVersion(),
                session.isAttendanceFinalized(),
                session.getAttendanceFinalizedAt(),
                session.getAttendanceFinalizedByUserId(),
                ctx.hasPermission("ATTENDANCE_MARK") && !session.isAttendanceFinalized() && !sessionCancelled,
                ctx.hasPermission("ATTENDANCE_CORRECT") && session.isAttendanceFinalized(),
                eligible.size(),
                presentCount,
                absentCount,
                lateCount,
                leaveCount,
                unmarkedCount,
                absentOutboxQueued,
                rows,
                corrections
        );
    }

    private List<AttendanceDtos.DailySessionSummaryRow> buildSessionSummaryRows(
            UUID tenantId,
            List<TimetableDtos.ClassSessionDto> sessions
    ) {
        if (sessions.isEmpty()) {
            return List.of();
        }
        List<UUID> sessionIds = sessions.stream().map(TimetableDtos.ClassSessionDto::id).toList();
        Map<UUID, List<AttendanceRecord>> recordsBySession = recordRepository
                .findByTenantIdAndClassSessionIdIn(tenantId, sessionIds)
                .stream()
                .collect(Collectors.groupingBy(AttendanceRecord::getClassSessionId));

        List<AttendanceDtos.DailySessionSummaryRow> rows = new ArrayList<>(sessions.size());
        for (TimetableDtos.ClassSessionDto s : sessions) {
            List<AttendanceRecord> recs = recordsBySession.getOrDefault(s.id(), List.of());
            int eligibleCount = batchService
                    .findEligibleStudentsForBatchOnDate(tenantId, s.batchId(), s.sessionDate())
                    .size();
            boolean missing = s.status() == SessionStatus.SCHEDULED && !s.attendanceFinalized();
            rows.add(new AttendanceDtos.DailySessionSummaryRow(
                    s,
                    eligibleCount,
                    recs.size(),
                    countStatus(recs, AttendanceStatus.PRESENT),
                    countStatus(recs, AttendanceStatus.ABSENT),
                    countStatus(recs, AttendanceStatus.LATE),
                    countStatus(recs, AttendanceStatus.LEAVE),
                    missing
            ));
        }
        return rows;
    }

    private AttendanceDtos.AttendanceSummaryStats calculateSummaryStats(
            List<AttendanceRecord> records,
            TenantProfileDto centre
    ) {
        int present = countStatus(records, AttendanceStatus.PRESENT);
        int absent = countStatus(records, AttendanceStatus.ABSENT);
        int late = countStatus(records, AttendanceStatus.LATE);
        int leave = countStatus(records, AttendanceStatus.LEAVE);

        String latePolicy = centre.attendanceLatePolicy() != null
                ? centre.attendanceLatePolicy() : "COUNT_AS_PRESENT";
        String leavePolicy = centre.attendanceLeavePolicy() != null
                ? centre.attendanceLeavePolicy() : "EXCLUDE_FROM_ABSENCE";
        double percentage = computePercentage(present, absent, late, leave, latePolicy, leavePolicy);

        return new AttendanceDtos.AttendanceSummaryStats(
                records.size(),
                present,
                absent,
                late,
                leave,
                percentage,
                latePolicy,
                leavePolicy
        );
    }

    private OutboxEvent buildAbsentOutboxEvent(UUID tenantId, ClassSession session, AttendanceRecord record) {
        OutboxEvent event = new OutboxEvent();
        event.setTenantId(tenantId);
        event.setAggregateType(AGGREGATE_ATTENDANCE_RECORD);
        event.setAggregateId(record.getId().toString());
        event.setEventType(EVENT_ABSENT_FINALIZED);
        event.setStatus(OutboxStatus.PENDING);
        event.setPayload(Map.of(
                "tenantId", tenantId.toString(),
                "attendanceRecordId", record.getId().toString(),
                "classSessionId", session.getId().toString(),
                "batchId", session.getBatchId().toString(),
                "studentId", record.getStudentId().toString(),
                "sessionDate", session.getSessionDate().toString(),
                "startsAt", session.getStartsAt().toString(),
                "endsAt", session.getEndsAt().toString(),
                "timezone", session.getTimezone(),
                "status", AttendanceStatus.ABSENT.name()
        ));
        return event;
    }

    private static int countStatus(Collection<AttendanceRecord> records, AttendanceStatus target) {
        int count = 0;
        for (AttendanceRecord r : records) {
            if (r.getStatus() == target) {
                count++;
            }
        }
        return count;
    }

    public static double computePercentage(
            int present,
            int absent,
            int late,
            int leave,
            String latePolicy,
            String leavePolicy
    ) {
        String lp = latePolicy != null ? latePolicy : "COUNT_AS_PRESENT";
        String lvp = leavePolicy != null ? leavePolicy : "EXCLUDE_FROM_ABSENCE";
        double lateWeight = switch (lp) {
            case "HALF_DAY" -> 0.5;
            case "COUNT_AS_ABSENT" -> 0.0;
            default -> 1.0;
        };
        int denominator = present + absent + late + ("COUNT_AS_ABSENT".equals(lvp) ? leave : 0);
        double numerator = present + (late * lateWeight);
        return denominator == 0 ? 0.0 : Math.round((numerator / denominator) * 1000.0) / 10.0;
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

    private record IdempotencyRequestFingerprint(UUID sessionId, SubmitAttendanceCommand cmd) {
    }

    private OutboxEvent buildArrivalDepartureOutboxEvent(
            UUID tenantId,
            ClassSession session,
            AttendanceRecord record,
            String studentName,
            String centreName
    ) {
        String timingInfo = (StringUtils.hasText(record.getArrivalTime()) ? "Arrived: " + record.getArrivalTime() : "")
                + (StringUtils.hasText(record.getArrivalTime()) && StringUtils.hasText(record.getDepartureTime()) ? ", " : "")
                + (StringUtils.hasText(record.getDepartureTime()) ? "Departed: " + record.getDepartureTime() : "");
        if (record.isLateArrival()) {
            timingInfo += " (Late arrival)";
        }
        if (record.isEarlyDeparture()) {
            timingInfo += " (Early departure)";
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantId", tenantId.toString());
        payload.put("studentId", record.getStudentId().toString());
        payload.put("eventType", "ATTENDANCE_ARRIVAL_DEPARTURE");
        payload.put("defaultTemplateCode", "ARRIVAL_DEPARTURE_V1");
        payload.put("defaultTemplateName", "Arrival & Departure Update");
        payload.put("defaultBodyTemplate", "Hello, {{1}} attendance timing on {{2}}: {{3}}. ({{4}})");
        payload.put("params", List.of(
                studentName,
                session.getSessionDate().toString(),
                timingInfo.trim(),
                centreName
        ));
        payload.put("referenceType", AGGREGATE_ATTENDANCE_RECORD);
        payload.put("referenceId", record.getId().toString());

        OutboxEvent event = new OutboxEvent();
        event.setTenantId(tenantId);
        event.setAggregateType(AGGREGATE_ATTENDANCE_RECORD);
        event.setAggregateId(record.getId().toString());
        event.setEventType("WHATSAPP_NOTIFICATION_REQUESTED");
        event.setStatus(OutboxStatus.PENDING);
        event.setPayload(payload);
        return event;
    }

    public record EntryCommand(
            UUID studentId,
            AttendanceStatus status,
            String remarks,
            String arrivalTime,
            String departureTime,
            Boolean earlyDeparture,
            Boolean lateArrival,
            Boolean notifyArrivalDeparture
    ) {
        public EntryCommand(UUID studentId, AttendanceStatus status, String remarks) {
            this(studentId, status, remarks, null, null, Boolean.FALSE, Boolean.FALSE, Boolean.FALSE);
        }
    }

    public record SubmitAttendanceCommand(
            Long expectedVersion,
            AttendanceStatus bulkStatus,
            Boolean confirmBulkMark,
            List<EntryCommand> entries
    ) {
    }

    public record CorrectRecordCommand(
            Long expectedVersion,
            AttendanceStatus newStatus,
            String remarks,
            String reason
    ) {
    }
}
