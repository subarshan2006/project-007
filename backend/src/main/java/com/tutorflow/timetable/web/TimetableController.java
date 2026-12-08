package com.tutorflow.timetable.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.service.TimetableDtos;
import com.tutorflow.timetable.service.TimetableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tenant-scoped API for recurring batch schedules, deterministic session generation,
 * holidays, one-off classes, cancellations, and rescheduling.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Timetable", description = "Recurring weekly schedules, session generation, holidays, cancellations, and rescheduling")
public class TimetableController {

    private final TimetableService timetableService;

    public TimetableController(TimetableService timetableService) {
        this.timetableService = timetableService;
    }

    @PostMapping("/batches/{batchId}/schedules")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Create a recurring weekly schedule slot for a batch")
    public ResponseEntity<TimetableDtos.ScheduleDto> createSchedule(
            @PathVariable UUID batchId,
            @Valid @RequestBody CreateScheduleRequest request
    ) {
        TimetableDtos.ScheduleDto created = timetableService.createSchedule(
                batchId,
                new TimetableService.CreateScheduleCommand(
                        request.dayOfWeek(),
                        request.startTime(),
                        request.endTime(),
                        request.spansNextDay(),
                        request.effectiveFrom(),
                        request.effectiveTo(),
                        request.room()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/batches/{batchId}/schedules")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List recurring weekly schedules for a batch")
    public ResponseEntity<List<TimetableDtos.ScheduleDto>> listBatchSchedules(
            @PathVariable UUID batchId,
            @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return ResponseEntity.ok(timetableService.listBatchSchedules(batchId, includeInactive));
    }

    @PatchMapping("/schedules/{scheduleId}")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Update a recurring schedule while keeping historical sessions intact")
    public ResponseEntity<TimetableDtos.ScheduleDto> updateSchedule(
            @PathVariable UUID scheduleId,
            @Valid @RequestBody UpdateScheduleRequest request
    ) {
        return ResponseEntity.ok(timetableService.updateSchedule(
                scheduleId,
                new TimetableService.UpdateScheduleCommand(
                        request.dayOfWeek(),
                        request.startTime(),
                        request.endTime(),
                        request.spansNextDay(),
                        request.effectiveFrom(),
                        request.effectiveTo(),
                        Boolean.TRUE.equals(request.clearEffectiveTo()),
                        request.room(),
                        request.active(),
                        request.regenerateFuture()
                )
        ));
    }

    @PostMapping("/batches/{batchId}/sessions/generate")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Deterministically generate class sessions from recurring schedules in centre timezone")
    public ResponseEntity<TimetableDtos.SessionGenerationResult> generateSessions(
            @PathVariable UUID batchId,
            @Valid @RequestBody GenerateSessionsRequest request
    ) {
        return ResponseEntity.ok(timetableService.generateSessions(
                batchId, request.fromDate(), request.toDate()
        ));
    }

    @PostMapping("/batches/{batchId}/sessions/one-off")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Schedule an extra one-off class session for a batch")
    public ResponseEntity<TimetableDtos.ClassSessionDto> createOneOffSession(
            @PathVariable UUID batchId,
            @Valid @RequestBody CreateOneOffSessionRequest request
    ) {
        TimetableDtos.ClassSessionDto created = timetableService.createOneOffSession(
                batchId,
                new TimetableService.CreateOneOffSessionCommand(
                        request.sessionDate(),
                        request.startTime(),
                        request.endTime(),
                        request.spansNextDay(),
                        request.tutorId(),
                        request.subject(),
                        request.room(),
                        request.overrideHoliday()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/class-sessions")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List scheduled class sessions filtered by batch, tutor, status, and date range")
    public ResponseEntity<List<TimetableDtos.ClassSessionDto>> listSessions(
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID tutorId,
            @RequestParam(required = false) SessionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String scope
    ) {
        return ResponseEntity.ok(timetableService.listSessions(batchId, tutorId, status, fromDate, toDate, scope));
    }

    @GetMapping("/class-sessions/{sessionId}")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "Get a single class session")
    public ResponseEntity<TimetableDtos.ClassSessionDto> getSession(@PathVariable UUID sessionId) {
        return ResponseEntity.ok(timetableService.getSession(sessionId));
    }

    @GetMapping("/class-sessions/{sessionId}/eligible-students")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List students eligible on the session's local date based on enrollment effective bounds")
    public ResponseEntity<List<BatchDtos.EligibleStudentDto>> getEligibleStudents(@PathVariable UUID sessionId) {
        return ResponseEntity.ok(timetableService.getSessionEligibleStudents(sessionId));
    }

    @PostMapping("/class-sessions/{sessionId}/cancel")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Cancel a scheduled class session (blocked if attendance already exists)")
    public ResponseEntity<TimetableDtos.ClassSessionDto> cancelSession(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) CancelSessionRequest request
    ) {
        return ResponseEntity.ok(timetableService.cancelSession(
                sessionId,
                request != null ? request.reason() : null
        ));
    }

    @PostMapping("/class-sessions/{sessionId}/reschedule")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Reschedule a class session with collision and holiday validation")
    public ResponseEntity<TimetableDtos.ClassSessionDto> rescheduleSession(
            @PathVariable UUID sessionId,
            @Valid @RequestBody RescheduleSessionRequest request
    ) {
        return ResponseEntity.ok(timetableService.rescheduleSession(
                sessionId,
                new TimetableService.RescheduleSessionCommand(
                        request.newDate(),
                        request.newStartTime(),
                        request.newEndTime(),
                        request.spansNextDay(),
                        request.room(),
                        request.reason(),
                        request.overrideHoliday()
                )
        ));
    }

    @PostMapping("/holidays")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Create a centre-wide or batch-specific holiday")
    public ResponseEntity<TimetableDtos.HolidayDto> createHoliday(@Valid @RequestBody CreateHolidayRequest request) {
        TimetableDtos.HolidayDto created = timetableService.createHoliday(
                new TimetableService.CreateHolidayCommand(
                        request.holidayDate(),
                        request.name(),
                        request.batchId(),
                        request.notes()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/holidays")
    @PreAuthorize("hasAuthority('BATCH_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "List holidays in the authenticated centre")
    public ResponseEntity<List<TimetableDtos.HolidayDto>> listHolidays(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(timetableService.listHolidays(fromDate, toDate));
    }

    @DeleteMapping("/holidays/{holidayId}")
    @PreAuthorize("hasAuthority('BATCH_MANAGE')")
    @Operation(summary = "Delete a holiday")
    public ResponseEntity<Void> deleteHoliday(@PathVariable UUID holidayId) {
        timetableService.deleteHoliday(holidayId);
        return ResponseEntity.noContent().build();
    }

    public record CreateScheduleRequest(
            @NotNull DayOfWeek dayOfWeek,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            Boolean spansNextDay,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @Size(max = 120) String room
    ) {
    }

    public record UpdateScheduleRequest(
            DayOfWeek dayOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            Boolean spansNextDay,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            Boolean clearEffectiveTo,
            @Size(max = 120) String room,
            Boolean active,
            Boolean regenerateFuture
    ) {
    }

    public record GenerateSessionsRequest(
            @NotNull LocalDate fromDate,
            @NotNull LocalDate toDate
    ) {
    }

    public record CreateOneOffSessionRequest(
            @NotNull LocalDate sessionDate,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            Boolean spansNextDay,
            UUID tutorId,
            @Size(max = 160) String subject,
            @Size(max = 120) String room,
            Boolean overrideHoliday
    ) {
    }

    public record CancelSessionRequest(@Size(max = 500) String reason) {
    }

    public record RescheduleSessionRequest(
            @NotNull LocalDate newDate,
            @NotNull LocalTime newStartTime,
            @NotNull LocalTime newEndTime,
            Boolean spansNextDay,
            @Size(max = 120) String room,
            @Size(max = 500) String reason,
            Boolean overrideHoliday
    ) {
    }

    public record CreateHolidayRequest(
            @NotNull LocalDate holidayDate,
            @NotBlank @Size(min = 2, max = 160) String name,
            UUID batchId,
            @Size(max = 500) String notes
    ) {
    }
}
