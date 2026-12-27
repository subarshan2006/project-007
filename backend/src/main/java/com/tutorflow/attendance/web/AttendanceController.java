package com.tutorflow.attendance.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.service.AttendanceDtos;
import com.tutorflow.attendance.service.AttendanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sprint 5 Attendance Management API for session roster loading, draft saving,
 * atomic idempotent finalization, audited corrections, and attendance histories.
 */
@RestController
@RequestMapping("/api/v1/attendance")
@Tag(name = "Attendance", description = "Session-based attendance marking, finalization, audited corrections, and histories")
public class AttendanceController {

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @GetMapping("/sessions/{sessionId}")
    @PreAuthorize("hasAuthority('ATTENDANCE_MARK') or hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "Load session attendance sheet with eligible enrolled students, saved statuses, and correction log")
    public ResponseEntity<AttendanceDtos.SessionAttendanceSheetDto> getSessionSheet(
            @PathVariable UUID sessionId
    ) {
        return ResponseEntity.ok(attendanceService.getSessionSheet(sessionId));
    }

    @PutMapping("/sessions/{sessionId}/draft")
    @PreAuthorize("hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Save draft attendance marks without finalizing or emitting absent notification events")
    public ResponseEntity<AttendanceDtos.SubmitSessionAttendanceResponse> saveDraft(
            @PathVariable UUID sessionId,
            @Valid @RequestBody SubmitAttendanceRequest request
    ) {
        return ResponseEntity.ok(attendanceService.saveDraft(sessionId, toCommand(request)));
    }

    @PostMapping("/sessions/{sessionId}/finalize")
    @PreAuthorize("hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Finalize attendance for a session idempotently and queue durable outbox events for absent students")
    public ResponseEntity<AttendanceDtos.SubmitSessionAttendanceResponse> finalizeSession(
            @PathVariable UUID sessionId,
            @Valid @RequestBody SubmitAttendanceRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        return ResponseEntity.ok(attendanceService.finalizeSession(sessionId, toCommand(request), idempotencyKey));
    }

    @PostMapping("/records/{recordId}/correct")
    @PreAuthorize("hasAuthority('ATTENDANCE_CORRECT')")
    @Operation(summary = "Record an audited attendance correction after finalization with reason and alert reconciliation")
    public ResponseEntity<AttendanceDtos.CorrectionResultDto> correctRecord(
            @PathVariable UUID recordId,
            @Valid @RequestBody CorrectRecordRequest request
    ) {
        return ResponseEntity.ok(attendanceService.correctRecord(
                recordId,
                new AttendanceService.CorrectRecordCommand(
                        request.expectedVersion(),
                        request.newStatus(),
                        request.remarks(),
                        request.reason()
                )
        ));
    }

    @GetMapping("/history/daily")
    @PreAuthorize("hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('ATTENDANCE_MARK')")
    @Operation(summary = "Get daily attendance summary across scheduled/completed sessions in centre timezone")
    public ResponseEntity<AttendanceDtos.DailyAttendanceSummaryDto> getDailySummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResponseEntity.ok(attendanceService.getDailySummary(date));
    }

    @GetMapping("/history/batches/{batchId}")
    @PreAuthorize("hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('BATCH_VIEW_ASSIGNED')")
    @Operation(summary = "Get attendance history and summary for a batch across a date range")
    public ResponseEntity<AttendanceDtos.BatchAttendanceHistoryDto> getBatchHistory(
            @PathVariable UUID batchId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(attendanceService.getBatchHistory(batchId, fromDate, toDate));
    }

    @GetMapping("/history/students/{studentId}")
    @PreAuthorize("hasAuthority('ATTENDANCE_VIEW_ALL') or hasAuthority('STUDENT_VIEW_ASSIGNED')")
    @Operation(summary = "Get attendance history, policy-weighted percentage, and corrections for a student")
    public ResponseEntity<AttendanceDtos.StudentAttendanceHistoryDto> getStudentHistory(
            @PathVariable UUID studentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(attendanceService.getStudentHistory(studentId, fromDate, toDate));
    }

    private static AttendanceService.SubmitAttendanceCommand toCommand(SubmitAttendanceRequest request) {
        List<AttendanceService.EntryCommand> entries = request.entries() == null
                ? List.of()
                : request.entries().stream()
                .map(e -> new AttendanceService.EntryCommand(
                        e.studentId(),
                        e.status(),
                        e.remarks(),
                        e.arrivalTime(),
                        e.departureTime(),
                        e.earlyDeparture(),
                        e.lateArrival(),
                        e.notifyArrivalDeparture()
                ))
                .toList();
        return new AttendanceService.SubmitAttendanceCommand(
                request.expectedVersion(),
                request.bulkStatus(),
                request.confirmBulkMark(),
                entries
        );
    }

    public record AttendanceEntryRequest(
            @NotNull UUID studentId,
            @NotNull AttendanceStatus status,
            @Size(max = 300) String remarks,
            @Size(max = 8) String arrivalTime,
            @Size(max = 8) String departureTime,
            Boolean earlyDeparture,
            Boolean lateArrival,
            Boolean notifyArrivalDeparture
    ) {
    }

    public record SubmitAttendanceRequest(
            Long expectedVersion,
            AttendanceStatus bulkStatus,
            Boolean confirmBulkMark,
            @Valid List<AttendanceEntryRequest> entries
    ) {
    }

    public record CorrectRecordRequest(
            Long expectedVersion,
            @NotNull AttendanceStatus newStatus,
            @Size(max = 300) String remarks,
            @NotBlank @Size(min = 3, max = 500) String reason
    ) {
    }
}
