package com.tutorflow.academic.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.service.ParentMeetingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/meetings")
@Tag(name = "Parent Meetings", description = "Schedule, approve, reschedule, record private notes, and remind parents")
public class ParentMeetingController {

    private final ParentMeetingService meetingService;

    public ParentMeetingController(ParentMeetingService meetingService) {
        this.meetingService = meetingService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "List parent meeting requests and scheduled meetings")
    public ResponseEntity<List<ParentMeetingService.MeetingDto>> listMeetings(
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(meetingService.listMeetings(status));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Schedule or log a parent meeting")
    public ResponseEntity<ParentMeetingService.MeetingDto> createMeeting(@Valid @RequestBody CreateMeetingRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(meetingService.createMeeting(
                new ParentMeetingService.CreateMeetingCommand(
                        req.studentId(), req.requestedBy(), req.scheduledDate(), req.startTime(),
                        req.endTime(), req.agenda(), req.privateNotes(), Boolean.TRUE.equals(req.sendReminder())
                )
        ));
    }

    @PatchMapping("/{meetingId}")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Approve, reject, reschedule, update private notes, or send reminder for a meeting")
    public ResponseEntity<ParentMeetingService.MeetingDto> updateMeeting(
            @PathVariable UUID meetingId,
            @Valid @RequestBody UpdateMeetingRequest req
    ) {
        return ResponseEntity.ok(meetingService.updateMeeting(
                meetingId,
                new ParentMeetingService.UpdateMeetingCommand(
                        req.status(), req.scheduledDate(), req.startTime(), req.endTime(),
                        req.privateNotes(), Boolean.TRUE.equals(req.sendNotification())
                )
        ));
    }

    @GetMapping("/slots")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "List available staff meeting slots")
    public ResponseEntity<List<ParentMeetingService.SlotDto>> listSlots() {
        return ResponseEntity.ok(meetingService.listSlots());
    }

    @PostMapping("/slots")
    @PreAuthorize("hasAuthority('ACADEMICS_MANAGE') or hasAuthority('ATTENDANCE_MARK') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Add an available weekly staff meeting time slot")
    public ResponseEntity<ParentMeetingService.SlotDto> createSlot(@Valid @RequestBody CreateSlotRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(meetingService.createSlot(req.dayOfWeek(), req.startTime(), req.endTime()));
    }

    public record CreateMeetingRequest(
            @NotNull UUID studentId,
            String requestedBy,
            @NotNull LocalDate scheduledDate,
            @NotBlank String startTime,
            String endTime,
            @Size(max = 1000) String agenda,
            @Size(max = 1000) String privateNotes,
            Boolean sendReminder
    ) {
    }

    public record UpdateMeetingRequest(
            String status,
            LocalDate scheduledDate,
            String startTime,
            String endTime,
            @Size(max = 1000) String privateNotes,
            Boolean sendNotification
    ) {
    }

    public record CreateSlotRequest(@NotBlank String dayOfWeek, @NotBlank String startTime, @NotBlank String endTime) {
    }
}
