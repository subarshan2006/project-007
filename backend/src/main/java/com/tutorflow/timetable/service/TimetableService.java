package com.tutorflow.timetable.service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.batch.service.TutorSessionCleanupPort;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSchedule;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.Holiday;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.domain.SessionType;
import com.tutorflow.timetable.repository.ClassScheduleRepository;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import com.tutorflow.timetable.repository.HolidayRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Owns recurring weekly schedules, deterministic class session generation in centre timezone,
 * historical schedule preservation, holidays, one-off sessions, cancellations, and rescheduling.
 */
@Service
public class TimetableService implements TutorSessionCleanupPort {

    private static final int MAX_GENERATION_DAYS = 180;

    private final ClassScheduleRepository scheduleRepository;
    private final ClassSessionRepository sessionRepository;
    private final HolidayRepository holidayRepository;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public TimetableService(
            ClassScheduleRepository scheduleRepository,
            ClassSessionRepository sessionRepository,
            HolidayRepository holidayRepository,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.scheduleRepository = scheduleRepository;
        this.sessionRepository = sessionRepository;
        this.holidayRepository = holidayRepository;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional
    public TimetableDtos.ScheduleDto createSchedule(UUID batchId, CreateScheduleCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Batch batch = batchService.requireBatch(tenantId, batchId);
        if (batch.getStatus() != BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Cannot add a schedule to an inactive batch.");
        }

        boolean spansNextDay = Boolean.TRUE.equals(cmd.spansNextDay());
        TimeWindowHelper.validateTimePair(cmd.startTime(), cmd.endTime(), spansNextDay);

        LocalDate effectiveFrom = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : todayInCentreZone();
        if (cmd.effectiveTo() != null && cmd.effectiveTo().isBefore(effectiveFrom)) {
            throw validationError("effectiveTo", "effectiveTo cannot be before effectiveFrom.");
        }

        ClassSchedule candidate = new ClassSchedule();
        candidate.setTenantId(tenantId);
        candidate.setBatchId(batchId);
        candidate.setDayOfWeek(cmd.dayOfWeek());
        candidate.setStartTime(cmd.startTime());
        candidate.setEndTime(cmd.endTime());
        candidate.setSpansNextDay(spansNextDay);
        candidate.setEffectiveFrom(effectiveFrom);
        candidate.setEffectiveTo(cmd.effectiveTo());
        candidate.setRoom(StringUtils.hasText(cmd.room()) ? cmd.room().trim() : batch.getDefaultRoom());
        candidate.setActive(true);

        assertNoScheduleOverlaps(tenantId, batch, candidate, null);

        ClassSchedule saved = scheduleRepository.save(candidate);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "SCHEDULE_CREATED",
                "CLASS_SCHEDULE",
                saved.getId().toString(),
                null,
                Map.of(
                        "batchId", batchId.toString(),
                        "dayOfWeek", saved.getDayOfWeek().name(),
                        "startTime", saved.getStartTime().toString(),
                        "endTime", saved.getEndTime().toString(),
                        "effectiveFrom", saved.getEffectiveFrom().toString()
                )
        );
        return TimetableDtos.ScheduleDto.from(saved);
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.ScheduleDto> listBatchSchedules(UUID batchId, boolean includeInactive) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        batchService.requireAccessibleBatch(tenantId, batchId);
        List<ClassSchedule> rows = includeInactive
                ? scheduleRepository.findByTenantIdAndBatchIdOrderByDayOfWeekAscStartTimeAsc(tenantId, batchId)
                : scheduleRepository.findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(tenantId, batchId);
        return rows.stream().map(TimetableDtos.ScheduleDto::from).toList();
    }

    /**
     * Updates a recurring timetable rule while keeping ALL historical/past sessions
     * and any attended/non-scheduled sessions untouched.
     */
    @Transactional
    public TimetableDtos.ScheduleDto updateSchedule(UUID scheduleId, UpdateScheduleCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        ClassSchedule schedule = scheduleRepository.findByIdAndTenantId(scheduleId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Class schedule not found."));
        Batch batch = batchService.requireBatch(tenantId, schedule.getBatchId());

        Map<String, Object> before = Map.of(
                "dayOfWeek", schedule.getDayOfWeek().name(),
                "startTime", schedule.getStartTime().toString(),
                "endTime", schedule.getEndTime().toString(),
                "active", schedule.isActive()
        );

        if (cmd.dayOfWeek() != null) {
            schedule.setDayOfWeek(cmd.dayOfWeek());
        }
        if (cmd.startTime() != null) {
            schedule.setStartTime(cmd.startTime());
        }
        if (cmd.endTime() != null) {
            schedule.setEndTime(cmd.endTime());
        }
        if (cmd.spansNextDay() != null) {
            schedule.setSpansNextDay(cmd.spansNextDay());
        }
        TimeWindowHelper.validateTimePair(schedule.getStartTime(), schedule.getEndTime(), schedule.isSpansNextDay());

        if (cmd.effectiveFrom() != null) {
            schedule.setEffectiveFrom(cmd.effectiveFrom());
        }
        if (cmd.clearEffectiveTo()) {
            schedule.setEffectiveTo(null);
        } else if (cmd.effectiveTo() != null) {
            schedule.setEffectiveTo(cmd.effectiveTo());
        }
        if (schedule.getEffectiveTo() != null && schedule.getEffectiveTo().isBefore(schedule.getEffectiveFrom())) {
            throw validationError("effectiveTo", "effectiveTo cannot be before effectiveFrom.");
        }
        if (cmd.room() != null) {
            schedule.setRoom(StringUtils.hasText(cmd.room()) ? cmd.room().trim() : null);
        }
        if (cmd.active() != null) {
            schedule.setActive(cmd.active());
        }

        if (schedule.isActive()) {
            assertNoScheduleOverlaps(tenantId, batch, schedule, scheduleId);
        }

        ClassSchedule saved = scheduleRepository.save(schedule);

        // Preserve ALL historical/past sessions (< today or already started) and attended/non-SCHEDULED sessions.
        // Only remove untouched future SCHEDULED sessions belonging to this schedule when requested or deactivated.
        if (Boolean.TRUE.equals(cmd.regenerateFuture()) || !saved.isActive()) {
            ZoneId zone = currentCentreZone();
            LocalDate today = LocalDate.now(clock.withZone(zone));
            LocalDate cutoffDate = saved.getEffectiveFrom().isAfter(today) ? saved.getEffectiveFrom() : today;
            Instant now = clock.instant();

            List<ClassSession> futureUntouched = sessionRepository
                    .findByTenantIdAndScheduleIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
                            tenantId, saved.getId(), cutoffDate, SessionStatus.SCHEDULED
                    )
                    .stream()
                    .filter(s -> s.getStartsAt().isAfter(now))
                    .toList();

            if (!futureUntouched.isEmpty()) {
                sessionRepository.deleteAll(futureUntouched);
                sessionRepository.flush();
            }
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "SCHEDULE_UPDATED",
                "CLASS_SCHEDULE",
                saved.getId().toString(),
                before,
                Map.of(
                        "dayOfWeek", saved.getDayOfWeek().name(),
                        "startTime", saved.getStartTime().toString(),
                        "endTime", saved.getEndTime().toString(),
                        "active", saved.isActive()
                )
        );
        return TimetableDtos.ScheduleDto.from(saved);
    }

    /**
     * Deterministically materializes class sessions from active recurring schedules in the centre's timezone.
     * Re-running over an overlapping date range is idempotent and skips existing or holiday dates cleanly.
     */
    @Transactional
    public TimetableDtos.SessionGenerationResult generateSessions(
            UUID batchId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)) {
            throw validationError("toDate", "End date must be on or after start date.");
        }
        long spanDays = ChronoUnit.DAYS.between(fromDate, toDate) + 1;
        if (spanDays > MAX_GENERATION_DAYS) {
            throw validationError("toDate", "Generation range cannot exceed " + MAX_GENERATION_DAYS + " days.");
        }

        Batch batch = batchService.requireBatch(tenantId, batchId);
        if (batch.getStatus() != BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Cannot generate sessions for an inactive batch.");
        }

        ZoneId centreZone = currentCentreZone();
        List<ClassSchedule> activeSchedules = scheduleRepository
                .findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(tenantId, batchId);

        Set<LocalDate> holidayDates = holidayRepository
                .findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(tenantId, fromDate, toDate)
                .stream()
                .filter(h -> h.getBatchId() == null || h.getBatchId().equals(batchId))
                .map(Holiday::getHolidayDate)
                .collect(Collectors.toSet());

        int createdCount = 0;
        int alreadyExistingCount = 0;
        int skippedHolidayCount = 0;
        List<ClassSession> resultingSessions = new ArrayList<>();

        for (LocalDate date = fromDate; !date.isAfter(toDate); date = date.plusDays(1)) {
            DayOfWeek dow = date.getDayOfWeek();
            boolean isHoliday = holidayDates.contains(date);

            for (ClassSchedule schedule : activeSchedules) {
                if (schedule.getDayOfWeek() != dow) {
                    continue;
                }
                if (date.isBefore(schedule.getEffectiveFrom())) {
                    continue;
                }
                if (schedule.getEffectiveTo() != null && date.isAfter(schedule.getEffectiveTo())) {
                    continue;
                }

                var existingOpt = sessionRepository.findByTenantIdAndScheduleIdAndSessionDate(
                        tenantId, schedule.getId(), date
                );
                if (existingOpt.isPresent()) {
                    alreadyExistingCount++;
                    resultingSessions.add(existingOpt.get());
                    continue;
                }

                if (isHoliday) {
                    skippedHolidayCount++;
                    continue;
                }

                TimeWindowHelper.UtcTimeBounds bounds = TimeWindowHelper.computeUtcBounds(
                        date,
                        schedule.getStartTime(),
                        schedule.getEndTime(),
                        schedule.isSpansNextDay(),
                        centreZone
                );

                if (batch.getAssignedTutorId() != null) {
                    List<ClassSession> tutorCollisions = sessionRepository
                            .findByTenantIdAndTutorIdAndStatusAndEndsAtAfterAndStartsAtBefore(
                                    tenantId,
                                    batch.getAssignedTutorId(),
                                    SessionStatus.SCHEDULED,
                                    bounds.startsAt(),
                                    bounds.endsAt()
                            );
                    if (!tutorCollisions.isEmpty()) {
                        throw new ApiException(
                                ErrorCode.CONFLICT,
                                "Tutor has a conflicting scheduled session on " + date + "."
                        );
                    }
                }

                ClassSession session = new ClassSession();
                session.setTenantId(tenantId);
                session.setBatchId(batchId);
                session.setScheduleId(schedule.getId());
                session.setTutorId(batch.getAssignedTutorId());
                session.setSessionDate(date);
                session.setStartsAt(bounds.startsAt());
                session.setEndsAt(bounds.endsAt());
                session.setTimezone(centreZone.getId());
                session.setSubject(batch.getSubjects().isEmpty() ? null : String.join(", ", batch.getSubjects()));
                session.setRoom(StringUtils.hasText(schedule.getRoom()) ? schedule.getRoom() : batch.getDefaultRoom());
                session.setSessionType(SessionType.RECURRING);
                session.setStatus(SessionStatus.SCHEDULED);
                session.setHasAttendance(false);

                ClassSession saved = sessionRepository.save(session);
                resultingSessions.add(saved);
                createdCount++;
            }
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "SESSIONS_GENERATED",
                "BATCH",
                batchId.toString(),
                null,
                Map.of(
                        "fromDate", fromDate.toString(),
                        "toDate", toDate.toString(),
                        "createdCount", createdCount,
                        "alreadyExistingCount", alreadyExistingCount,
                        "skippedHolidayCount", skippedHolidayCount
                )
        );

        return new TimetableDtos.SessionGenerationResult(
                batchId,
                fromDate,
                toDate,
                createdCount,
                alreadyExistingCount,
                skippedHolidayCount,
                mapSessions(tenantId, resultingSessions)
        );
    }

    @Transactional
    public TimetableDtos.ClassSessionDto createOneOffSession(UUID batchId, CreateOneOffSessionCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Batch batch = batchService.requireBatch(tenantId, batchId);
        if (batch.getStatus() != BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Cannot schedule a one-off session for an inactive batch.");
        }

        boolean spansNextDay = Boolean.TRUE.equals(cmd.spansNextDay());
        ZoneId zone = currentCentreZone();
        TimeWindowHelper.UtcTimeBounds bounds = TimeWindowHelper.computeUtcBounds(
                cmd.sessionDate(), cmd.startTime(), cmd.endTime(), spansNextDay, zone
        );

        if (!Boolean.TRUE.equals(cmd.overrideHoliday()) && isHolidayOnDate(tenantId, batchId, cmd.sessionDate())) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Date " + cmd.sessionDate() + " is marked as a holiday. Set overrideHoliday=true to schedule anyway."
            );
        }

        UUID effectiveTutorId = cmd.tutorId() != null ? cmd.tutorId() : batch.getAssignedTutorId();
        if (effectiveTutorId != null) {
            tutorDirectoryService.requireActiveTutor(tenantId, effectiveTutorId);
        }

        assertNoSessionCollisions(tenantId, batchId, effectiveTutorId, bounds.startsAt(), bounds.endsAt(), null);

        ClassSession session = new ClassSession();
        session.setTenantId(tenantId);
        session.setBatchId(batchId);
        session.setScheduleId(null);
        session.setTutorId(effectiveTutorId);
        session.setSessionDate(cmd.sessionDate());
        session.setStartsAt(bounds.startsAt());
        session.setEndsAt(bounds.endsAt());
        session.setTimezone(zone.getId());
        session.setSubject(StringUtils.hasText(cmd.subject())
                ? cmd.subject().trim()
                : (batch.getSubjects().isEmpty() ? null : String.join(", ", batch.getSubjects())));
        session.setRoom(StringUtils.hasText(cmd.room()) ? cmd.room().trim() : batch.getDefaultRoom());
        session.setSessionType(SessionType.ONE_OFF);
        session.setStatus(SessionStatus.SCHEDULED);
        session.setHasAttendance(false);

        ClassSession saved = sessionRepository.save(session);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "ONE_OFF_SESSION_CREATED",
                "CLASS_SESSION",
                saved.getId().toString(),
                null,
                Map.of(
                        "batchId", batchId.toString(),
                        "sessionDate", saved.getSessionDate().toString(),
                        "startsAt", saved.getStartsAt().toString()
                )
        );
        return mapSessions(tenantId, List.of(saved)).getFirst();
    }

    @Transactional
    public TimetableDtos.ClassSessionDto cancelSession(UUID sessionId, String reason) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        ClassSession session = requireSession(tenantId, sessionId);

        if (session.isHasAttendance()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Cannot cancel a class session that already has recorded attendance."
            );
        }
        if (session.getStatus() == SessionStatus.CANCELLED) {
            throw new ApiException(ErrorCode.CONFLICT, "Class session is already cancelled.");
        }
        if (session.getStatus() == SessionStatus.RESCHEDULED) {
            throw new ApiException(ErrorCode.CONFLICT, "Class session was already rescheduled.");
        }

        SessionStatus prevStatus = session.getStatus();
        session.setStatus(SessionStatus.CANCELLED);
        session.setCancellationReason(StringUtils.hasText(reason) ? reason.trim() : "Cancelled by centre admin");
        ClassSession saved = sessionRepository.save(session);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "SESSION_CANCELLED",
                "CLASS_SESSION",
                saved.getId().toString(),
                Map.of("status", prevStatus.name()),
                Map.of("status", SessionStatus.CANCELLED.name(), "reason", saved.getCancellationReason())
        );
        return mapSessions(tenantId, List.of(saved)).getFirst();
    }

    @Transactional
    public TimetableDtos.ClassSessionDto rescheduleSession(UUID sessionId, RescheduleSessionCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        ClassSession original = requireSession(tenantId, sessionId);

        if (original.isHasAttendance()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Cannot reschedule a class session that already has recorded attendance."
            );
        }
        if (original.getStatus() == SessionStatus.CANCELLED || original.getStatus() == SessionStatus.RESCHEDULED) {
            throw new ApiException(ErrorCode.CONFLICT, "Only active scheduled sessions can be rescheduled.");
        }

        boolean spansNextDay = Boolean.TRUE.equals(cmd.spansNextDay());
        ZoneId zone = currentCentreZone();
        TimeWindowHelper.UtcTimeBounds bounds = TimeWindowHelper.computeUtcBounds(
                cmd.newDate(), cmd.newStartTime(), cmd.newEndTime(), spansNextDay, zone
        );

        if (!Boolean.TRUE.equals(cmd.overrideHoliday())
                && isHolidayOnDate(tenantId, original.getBatchId(), cmd.newDate())) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Target date " + cmd.newDate() + " is a holiday. Set overrideHoliday=true to reschedule onto a holiday."
            );
        }

        assertNoSessionCollisions(
                tenantId,
                original.getBatchId(),
                original.getTutorId(),
                bounds.startsAt(),
                bounds.endsAt(),
                original.getId()
        );

        original.setStatus(SessionStatus.RESCHEDULED);
        original.setCancellationReason("Rescheduled to " + cmd.newDate() + " " + cmd.newStartTime()
                + (StringUtils.hasText(cmd.reason()) ? " (" + cmd.reason().trim() + ")" : ""));
        sessionRepository.save(original);

        ClassSession replacement = new ClassSession();
        replacement.setTenantId(tenantId);
        replacement.setBatchId(original.getBatchId());
        replacement.setScheduleId(null);
        replacement.setTutorId(original.getTutorId());
        replacement.setSessionDate(cmd.newDate());
        replacement.setStartsAt(bounds.startsAt());
        replacement.setEndsAt(bounds.endsAt());
        replacement.setTimezone(zone.getId());
        replacement.setSubject(original.getSubject());
        replacement.setRoom(StringUtils.hasText(cmd.room()) ? cmd.room().trim() : original.getRoom());
        replacement.setSessionType(SessionType.RESCHEDULED_REPLACEMENT);
        replacement.setStatus(SessionStatus.SCHEDULED);
        replacement.setRescheduledFromSessionId(original.getId());
        replacement.setHasAttendance(false);

        ClassSession savedReplacement = sessionRepository.save(replacement);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "SESSION_RESCHEDULED",
                "CLASS_SESSION",
                original.getId().toString(),
                Map.of("sessionDate", original.getSessionDate().toString(), "startsAt", original.getStartsAt().toString()),
                Map.of(
                        "replacementSessionId", savedReplacement.getId().toString(),
                        "newDate", savedReplacement.getSessionDate().toString(),
                        "newStartsAt", savedReplacement.getStartsAt().toString()
                )
        );
        return mapSessions(tenantId, List.of(savedReplacement)).getFirst();
    }

    @Transactional
    public TimetableDtos.HolidayDto createHoliday(CreateHolidayCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        if (cmd.batchId() != null) {
            batchService.requireBatch(tenantId, cmd.batchId());
            if (holidayRepository.findByTenantIdAndHolidayDateAndBatchId(
                    tenantId, cmd.holidayDate(), cmd.batchId()).isPresent()) {
                throw new ApiException(ErrorCode.CONFLICT, "Holiday already exists for this batch on this date.");
            }
        } else {
            if (holidayRepository.findByTenantIdAndHolidayDateAndBatchIdIsNull(
                    tenantId, cmd.holidayDate()).isPresent()) {
                throw new ApiException(ErrorCode.CONFLICT, "Centre-wide holiday already exists on this date.");
            }
        }

        List<ClassSession> affected = cmd.batchId() != null
                ? sessionRepository.findByTenantIdAndBatchIdAndSessionDateAndStatus(
                        tenantId, cmd.batchId(), cmd.holidayDate(), SessionStatus.SCHEDULED)
                : sessionRepository.findByTenantIdAndSessionDateAndStatus(
                        tenantId, cmd.holidayDate(), SessionStatus.SCHEDULED);

        for (ClassSession s : affected) {
            if (s.isHasAttendance()) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Cannot declare holiday on " + cmd.holidayDate() + ": attendance is already recorded."
                );
            }
        }

        for (ClassSession s : affected) {
            s.setStatus(SessionStatus.CANCELLED);
            s.setCancellationReason("Holiday: " + cmd.name().trim());
        }
        sessionRepository.saveAll(affected);

        Holiday holiday = new Holiday();
        holiday.setTenantId(tenantId);
        holiday.setHolidayDate(cmd.holidayDate());
        holiday.setName(cmd.name().trim());
        holiday.setBatchId(cmd.batchId());
        holiday.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);

        Holiday saved = holidayRepository.save(holiday);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "HOLIDAY_CREATED",
                "HOLIDAY",
                saved.getId().toString(),
                null,
                Map.of(
                        "holidayDate", saved.getHolidayDate().toString(),
                        "name", saved.getName(),
                        "cancelledSessionsCount", affected.size()
                )
        );
        return TimetableDtos.HolidayDto.from(saved, affected.size());
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.HolidayDto> listHolidays(LocalDate fromDate, LocalDate toDate) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        LocalDate from = fromDate != null ? fromDate : todayInCentreZone().minusDays(30);
        LocalDate to = toDate != null ? toDate : from.plusDays(180);
        return holidayRepository.findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(tenantId, from, to)
                .stream()
                .map(h -> TimetableDtos.HolidayDto.from(h, 0))
                .toList();
    }

    @Transactional
    public void deleteHoliday(UUID holidayId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Holiday holiday = holidayRepository.findByIdAndTenantId(holidayId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Holiday not found."));
        holidayRepository.delete(holiday);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "HOLIDAY_DELETED",
                "HOLIDAY",
                holidayId.toString(),
                Map.of("holidayDate", holiday.getHolidayDate().toString(), "name", holiday.getName()),
                null
        );
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.ClassSessionDto> listSessions(
            UUID batchId,
            UUID tutorId,
            SessionStatus status,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        return listSessions(batchId, tutorId, status, fromDate, toDate, null);
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.ClassSessionDto> listSessions(
            UUID batchId,
            UUID tutorId,
            SessionStatus status,
            LocalDate fromDate,
            LocalDate toDate,
            String scope
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        LocalDate from = fromDate != null ? fromDate : todayInCentreZone();
        LocalDate to = toDate != null ? toDate : from.plusDays(30);

        boolean restrictToAssigned = !ctx.hasPermission("BATCH_VIEW_ALL")
                || "ASSIGNED".equalsIgnoreCase(scope);
        UUID effectiveTutorFilter = tutorId;
        if (restrictToAssigned) {
            UUID callerTutorId = batchService.resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
            if (!ctx.hasPermission("BATCH_VIEW_ALL")
                    && tutorId != null
                    && (callerTutorId == null || !callerTutorId.equals(tutorId))) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "You can only view class sessions assigned to you."
                );
            }
            if (batchId != null) {
                batchService.requireAccessibleBatch(tenantId, batchId);
            }
            if (callerTutorId == null) {
                return List.of();
            }
            effectiveTutorFilter = callerTutorId;
        }
        final UUID finalTutorFilter = effectiveTutorFilter;

        List<ClassSession> raw = batchId != null
                ? sessionRepository.findByTenantIdAndBatchIdAndSessionDateBetweenOrderByStartsAtAsc(
                        tenantId, batchId, from, to)
                : sessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, from, to);

        List<ClassSession> filtered = raw.stream()
                .filter(s -> finalTutorFilter == null || finalTutorFilter.equals(s.getTutorId()))
                .filter(s -> status == null || status == s.getStatus())
                .toList();

        return mapSessions(tenantId, filtered);
    }

    @Transactional(readOnly = true)
    public TimetableDtos.ClassSessionDto getSession(UUID sessionId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        ClassSession session = requireAccessibleSession(tenantId, sessionId);
        return mapSessions(tenantId, List.of(session)).getFirst();
    }

    @Transactional(readOnly = true)
    public List<BatchDtos.EligibleStudentDto> getSessionEligibleStudents(UUID sessionId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        ClassSession session = requireAccessibleSession(tenantId, sessionId);
        return batchService.findEligibleStudentsForBatchOnDate(tenantId, session.getBatchId(), session.getSessionDate());
    }

    @Override
    @Transactional
    public int reassignOrClearFutureUnmarkedSessions(
            UUID tenantId,
            UUID oldTutorId,
            UUID replacementTutorId,
            LocalDate effectiveFromDate
    ) {
        if (oldTutorId == null) {
            return 0;
        }
        List<ClassSession> pending = sessionRepository
                .findByTenantIdAndTutorIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
                        tenantId,
                        oldTutorId,
                        effectiveFromDate,
                        SessionStatus.SCHEDULED
                );
        if (pending.isEmpty()) {
            return 0;
        }
        for (ClassSession session : pending) {
            session.setTutorId(replacementTutorId);
        }
        sessionRepository.saveAll(pending);
        return pending.size();
    }

    @Override
    @Transactional
    public int assignBatchFutureUnmarkedSessions(
            UUID tenantId,
            UUID batchId,
            UUID newTutorId,
            LocalDate effectiveFromDate
    ) {
        if (batchId == null) {
            return 0;
        }
        List<ClassSession> pending = sessionRepository
                .findByTenantIdAndBatchIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
                        tenantId,
                        batchId,
                        effectiveFromDate,
                        SessionStatus.SCHEDULED
                );
        if (pending.isEmpty()) {
            return 0;
        }
        for (ClassSession session : pending) {
            session.setTutorId(newTutorId);
        }
        sessionRepository.saveAll(pending);
        return pending.size();
    }

    @Override
    @Transactional(readOnly = true)
    public long countFutureScheduledSessionsForTutor(UUID tenantId, UUID tutorId, LocalDate fromDate) {
        if (tutorId == null) {
            return 0L;
        }
        return sessionRepository
                .countByTenantIdAndTutorIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
                        tenantId,
                        tutorId,
                        fromDate,
                        SessionStatus.SCHEDULED
                );
    }

    @Transactional(readOnly = true)
    public ClassSession requireAccessibleSessionForAttendance(UUID tenantId, UUID sessionId) {
        ClassSession session = requireSession(tenantId, sessionId);
        TenantContext ctx = TenantContextHolder.get().orElse(null);
        if (ctx != null
                && !ctx.hasPermission("ATTENDANCE_VIEW_ALL")
                && !ctx.hasPermission("BATCH_VIEW_ALL")) {
            assertCallerOwnsSession(tenantId, ctx, session);
        }
        return session;
    }

    @Transactional
    public ClassSession markSessionAttendanceState(
            UUID tenantId,
            UUID sessionId,
            Long expectedVersion,
            boolean finalized,
            UUID actorUserId,
            Instant now
    ) {
        ClassSession session = requireSession(tenantId, sessionId);
        if (session.getStatus() == SessionStatus.CANCELLED || session.getStatus() == SessionStatus.RESCHEDULED) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Attendance cannot be marked for a " + session.getStatus().name().toLowerCase() + " session."
            );
        }
        if (expectedVersion != null && expectedVersion != session.getAttendanceVersion()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Attendance for this session was modified concurrently. Please refresh and try again."
            );
        }
        if (session.isAttendanceFinalized()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Attendance has already been finalized for this session. Use audited correction instead."
            );
        }

        session.setHasAttendance(true);
        session.setAttendanceVersion(session.getAttendanceVersion() + 1);
        if (finalized) {
            session.setAttendanceFinalized(true);
            session.setAttendanceFinalizedAt(now);
            session.setAttendanceFinalizedByUserId(actorUserId);
            if (session.getStatus() == SessionStatus.SCHEDULED) {
                session.setStatus(SessionStatus.COMPLETED);
            }
        }
        return sessionRepository.save(session);
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.ClassSessionDto> listSessionsForDateScope(
            UUID tenantId,
            LocalDate date,
            UUID restrictedTutorId
    ) {
        List<ClassSession> raw = sessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(
                tenantId, date, date
        );
        List<ClassSession> filtered = restrictedTutorId == null
                ? raw
                : raw.stream().filter(s -> restrictedTutorId.equals(s.getTutorId())).toList();
        return mapSessions(tenantId, filtered);
    }

    @Transactional(readOnly = true)
    public TimetableDtos.ClassSessionDto toSessionDto(UUID tenantId, ClassSession session) {
        return mapSessions(tenantId, List.of(session)).getFirst();
    }

    @Transactional(readOnly = true)
    public Map<UUID, ClassSession> findSessionsMapByIds(UUID tenantId, java.util.Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return sessionRepository.findByTenantIdAndIdIn(tenantId, ids).stream()
                .collect(Collectors.toMap(ClassSession::getId, s -> s));
    }

    @Transactional(readOnly = true)
    public List<TimetableDtos.ClassSessionDto> listBatchSessionsInRange(
            UUID tenantId,
            UUID batchId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        List<ClassSession> rows = sessionRepository
                .findByTenantIdAndBatchIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, batchId, fromDate, toDate);
        return mapSessions(tenantId, rows);
    }

    private ClassSession requireAccessibleSession(UUID tenantId, UUID sessionId) {
        ClassSession session = requireSession(tenantId, sessionId);
        TenantContext ctx = TenantContextHolder.get().orElse(null);
        if (ctx != null && !ctx.hasPermission("BATCH_VIEW_ALL")) {
            assertCallerOwnsSession(tenantId, ctx, session);
        }
        return session;
    }

    private void assertCallerOwnsSession(UUID tenantId, TenantContext ctx, ClassSession session) {
        UUID callerTutorId = batchService.resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
        Batch batch = batchService.requireBatch(tenantId, session.getBatchId());
        boolean ownsSession = callerTutorId != null
                && (callerTutorId.equals(session.getTutorId())
                        || callerTutorId.equals(batch.getAssignedTutorId()));
        if (!ownsSession) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "You can only access class sessions assigned to you."
            );
        }
    }

    private void assertNoScheduleOverlaps(
            UUID tenantId,
            Batch batch,
            ClassSchedule candidate,
            UUID excludedScheduleId
    ) {
        // 1. Self-batch schedule overlap check
        List<ClassSchedule> sameBatch = scheduleRepository
                .findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(tenantId, batch.getId());
        for (ClassSchedule existing : sameBatch) {
            if (!existing.getId().equals(excludedScheduleId)
                    && TimeWindowHelper.schedulesOverlap(candidate, existing, null)) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Schedule overlaps with another active slot in this batch ("
                                + existing.getDayOfWeek() + " " + existing.getStartTime() + "-" + existing.getEndTime() + ")."
                );
            }
        }

        // 2. Tutor schedule overlap across all batches assigned to the same tutor
        if (batch.getAssignedTutorId() != null) {
            List<UUID> tutorBatchIds = batchService.findBatchIdsForTutor(tenantId, batch.getAssignedTutorId())
                    .stream()
                    .filter(id -> !id.equals(batch.getId()))
                    .toList();
            if (!tutorBatchIds.isEmpty()) {
                List<ClassSchedule> tutorSchedules =
                        scheduleRepository.findByTenantIdAndBatchIdInAndActiveTrue(tenantId, tutorBatchIds);
                for (ClassSchedule existing : tutorSchedules) {
                    if (TimeWindowHelper.schedulesOverlap(candidate, existing, null)) {
                        throw new ApiException(
                                ErrorCode.CONFLICT,
                                "Tutor schedule overlap: assigned tutor already teaches another batch on "
                                        + existing.getDayOfWeek() + " (" + existing.getStartTime()
                                        + " - " + existing.getEndTime() + ")."
                        );
                    }
                }
            }
        }
    }

    private void assertNoSessionCollisions(
            UUID tenantId,
            UUID batchId,
            UUID tutorId,
            Instant startsAt,
            Instant endsAt,
            UUID excludedSessionId
    ) {
        List<ClassSession> batchCollisions = sessionRepository
                .findByTenantIdAndBatchIdAndStatusAndEndsAtAfterAndStartsAtBefore(
                        tenantId, batchId, SessionStatus.SCHEDULED, startsAt, endsAt
                )
                .stream()
                .filter(s -> !s.getId().equals(excludedSessionId))
                .toList();
        if (!batchCollisions.isEmpty()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Batch already has an overlapping scheduled session during this time window."
            );
        }

        if (tutorId != null) {
            List<ClassSession> tutorCollisions = sessionRepository
                    .findByTenantIdAndTutorIdAndStatusAndEndsAtAfterAndStartsAtBefore(
                            tenantId, tutorId, SessionStatus.SCHEDULED, startsAt, endsAt
                    )
                    .stream()
                    .filter(s -> !s.getId().equals(excludedSessionId))
                    .toList();
            if (!tutorCollisions.isEmpty()) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Assigned tutor already has an overlapping scheduled session during this time window."
                );
            }
        }
    }

    private boolean isHolidayOnDate(UUID tenantId, UUID batchId, LocalDate date) {
        return holidayRepository.findByTenantIdAndHolidayDateOrderByCreatedAtAsc(tenantId, date).stream()
                .anyMatch(h -> h.getBatchId() == null || h.getBatchId().equals(batchId));
    }

    private List<TimetableDtos.ClassSessionDto> mapSessions(UUID tenantId, List<ClassSession> sessions) {
        if (sessions.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> batchNames = new HashMap<>();
        Set<UUID> batchIds = sessions.stream().map(ClassSession::getBatchId).collect(Collectors.toSet());
        for (UUID bId : batchIds) {
            batchNames.put(bId, batchService.requireBatch(tenantId, bId).getName());
        }

        Map<UUID, String> tutorNames = new HashMap<>();
        for (BatchDtos.TutorDto t : tutorDirectoryService.listTutors(null)) {
            tutorNames.put(t.id(), t.fullName());
        }

        return sessions.stream()
                .map(s -> TimetableDtos.ClassSessionDto.from(
                        s,
                        batchNames.getOrDefault(s.getBatchId(), ""),
                        s.getTutorId() != null ? tutorNames.get(s.getTutorId()) : null
                ))
                .toList();
    }

    private ClassSession requireSession(UUID tenantId, UUID sessionId) {
        return sessionRepository.findByIdAndTenantId(sessionId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Class session not found."));
    }

    private ZoneId currentCentreZone() {
        return ZoneId.of(tenantService.getCurrentCentre().timezone());
    }

    private LocalDate todayInCentreZone() {
        return LocalDate.now(clock.withZone(currentCentreZone()));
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

    public record CreateScheduleCommand(
            DayOfWeek dayOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            Boolean spansNextDay,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String room
    ) {
    }

    public record UpdateScheduleCommand(
            DayOfWeek dayOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            Boolean spansNextDay,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean clearEffectiveTo,
            String room,
            Boolean active,
            Boolean regenerateFuture
    ) {
    }

    public record CreateOneOffSessionCommand(
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            Boolean spansNextDay,
            UUID tutorId,
            String subject,
            String room,
            Boolean overrideHoliday
    ) {
    }

    public record RescheduleSessionCommand(
            LocalDate newDate,
            LocalTime newStartTime,
            LocalTime newEndTime,
            Boolean spansNextDay,
            String room,
            String reason,
            Boolean overrideHoliday
    ) {
    }

    public record CreateHolidayCommand(
            LocalDate holidayDate,
            String name,
            UUID batchId,
            String notes
    ) {
    }
}
