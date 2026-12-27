package com.tutorflow.academic.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.ParentMeeting;
import com.tutorflow.academic.domain.StaffMeetingSlot;
import com.tutorflow.academic.repository.ParentMeetingRepository;
import com.tutorflow.academic.repository.StaffMeetingSlotRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.TamilTranslationService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class ParentMeetingService {

    private static final String MEETING_TEMPLATE_CODE = "PARENT_MEETING_V1";
    private static final String MEETING_BODY_EN =
            "Hello, Parent Meeting update for {{1}}: Date {{2}} ({{3}}-{{4}}), Status: {{5}}. {{6}} ({{7}})";

    private final ParentMeetingRepository meetingRepository;
    private final StaffMeetingSlotRepository slotRepository;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final TamilTranslationService tamilTranslationService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public ParentMeetingService(
            ParentMeetingRepository meetingRepository,
            StaffMeetingSlotRepository slotRepository,
            StudentService studentService,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            TamilTranslationService tamilTranslationService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.meetingRepository = meetingRepository;
        this.slotRepository = slotRepository;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.tamilTranslationService = tamilTranslationService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    public record MeetingDto(
            UUID id,
            UUID studentId,
            String studentName,
            String admissionNumber,
            UUID tutorUserId,
            String requestedBy,
            LocalDate scheduledDate,
            String startTime,
            String endTime,
            String status,
            String agenda,
            String privateNotes
    ) {
    }

    public record SlotDto(UUID id, UUID tutorUserId, String dayOfWeek, String startTime, String endTime, boolean active) {
    }

    public record CreateMeetingCommand(
            UUID studentId,
            String requestedBy,
            LocalDate scheduledDate,
            String startTime,
            String endTime,
            String agenda,
            String privateNotes,
            boolean sendReminder
    ) {
    }

    public record UpdateMeetingCommand(
            String status,
            LocalDate scheduledDate,
            String startTime,
            String endTime,
            String privateNotes,
            boolean sendNotification
    ) {
    }

    @Transactional(readOnly = true)
    public List<MeetingDto> listMeetings(String statusFilter) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<ParentMeeting> rows = meetingRepository.findTop100ByTenantIdOrderByScheduledDateDescStartTimeAsc(tenantId)
                .stream()
                .filter(m -> !StringUtils.hasText(statusFilter) || statusFilter.equalsIgnoreCase(m.getStatus()))
                .toList();
        Set<UUID> studentIds = rows.stream().map(ParentMeeting::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, studentIds);

        return rows.stream().map(m -> toDto(m, briefs.get(m.getStudentId()))).toList();
    }

    @Transactional
    public MeetingDto createMeeting(CreateMeetingCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.studentId() == null || cmd.scheduledDate() == null || !StringUtils.hasText(cmd.startTime())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Student, date, and start time are required.");
        }
        StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(cmd.studentId()))
                .get(cmd.studentId());
        if (sb == null) {
            throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found.");
        }

        ParentMeeting m = new ParentMeeting();
        m.setTenantId(tenantId);
        m.setStudentId(cmd.studentId());
        m.setTutorUserId(ctx.userId());
        m.setRequestedBy("PARENT".equalsIgnoreCase(cmd.requestedBy()) ? "PARENT" : "STAFF");
        m.setScheduledDate(cmd.scheduledDate());
        m.setStartTime(cmd.startTime().trim());
        m.setEndTime(StringUtils.hasText(cmd.endTime()) ? cmd.endTime().trim() : cmd.startTime().trim());
        m.setStatus("STAFF".equals(m.getRequestedBy()) ? "APPROVED" : "REQUESTED");
        m.setAgenda(StringUtils.hasText(cmd.agenda()) ? cmd.agenda().trim() : null);
        m.setPrivateNotes(StringUtils.hasText(cmd.privateNotes()) ? cmd.privateNotes().trim() : null);
        ParentMeeting saved = meetingRepository.saveAndFlush(m);

        if (cmd.sendReminder()) {
            sendMeetingWhatsApp(tenantId, saved, sb.fullName());
            saved.setReminderSentAt(clock.instant());
            saved = meetingRepository.save(saved);
        }

        auditRecorder.record(tenantId, ctx.userId(), "PARENT_MEETING_CREATED", "PARENT_MEETING",
                saved.getId().toString(), null, Map.of("status", saved.getStatus()));
        return toDto(saved, sb);
    }

    @Transactional
    public MeetingDto updateMeeting(UUID meetingId, UpdateMeetingCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        ParentMeeting m = meetingRepository.findByIdAndTenantId(meetingId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Meeting not found."));
        if (StringUtils.hasText(cmd.status())) {
            m.setStatus(cmd.status().trim().toUpperCase());
        }
        if (cmd.scheduledDate() != null) m.setScheduledDate(cmd.scheduledDate());
        if (StringUtils.hasText(cmd.startTime())) m.setStartTime(cmd.startTime().trim());
        if (StringUtils.hasText(cmd.endTime())) m.setEndTime(cmd.endTime().trim());
        if (cmd.privateNotes() != null) m.setPrivateNotes(cmd.privateNotes().trim());

        StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(m.getStudentId()))
                .get(m.getStudentId());
        if (cmd.sendNotification() && sb != null) {
            sendMeetingWhatsApp(tenantId, m, sb.fullName());
            m.setReminderSentAt(clock.instant());
        }
        ParentMeeting saved = meetingRepository.save(m);
        return toDto(saved, sb);
    }

    @Transactional(readOnly = true)
    public List<SlotDto> listSlots() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return slotRepository.findByTenantIdOrderByDayOfWeekAscStartTimeAsc(tenantId).stream()
                .map(s -> new SlotDto(s.getId(), s.getTutorUserId(), s.getDayOfWeek(), s.getStartTime(), s.getEndTime(), s.isActive()))
                .toList();
    }

    @Transactional
    public SlotDto createSlot(String dayOfWeek, String startTime, String endTime) {
        TenantContext ctx = requireContext();
        StaffMeetingSlot slot = new StaffMeetingSlot();
        slot.setTenantId(ctx.tenantId());
        slot.setTutorUserId(ctx.userId());
        slot.setDayOfWeek(dayOfWeek.trim().toUpperCase());
        slot.setStartTime(startTime.trim());
        slot.setEndTime(endTime.trim());
        slot.setActive(true);
        StaffMeetingSlot saved = slotRepository.save(slot);
        return new SlotDto(saved.getId(), saved.getTutorUserId(), saved.getDayOfWeek(), saved.getStartTime(), saved.getEndTime(), saved.isActive());
    }

    private void sendMeetingWhatsApp(UUID tenantId, ParentMeeting m, String studentName) {
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        String centreName = centre != null ? centre.name() : "TutorFlow Centre";
        String agenda = StringUtils.hasText(m.getAgenda()) ? "Agenda: " + m.getAgenda() : "Parent-Tutor review";
        String taAgenda = tamilTranslationService.translateToTamil(agenda);
        UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                tenantId,
                m.getStudentId(),
                "PARENT_MEETING",
                "PARENT_MEETING",
                MEETING_TEMPLATE_CODE,
                "Parent Meeting Update",
                MEETING_BODY_EN,
                List.of(studentName, m.getScheduledDate().toString(), m.getStartTime(), m.getEndTime(), m.getStatus(), agenda, centreName),
                List.of(studentName, m.getScheduledDate().toString(), m.getStartTime(), m.getEndTime(), m.getStatus(), taAgenda, centreName),
                "PARENT_MEETING",
                m.getId()
        ));
        workerService.processOutboxEventAndDeliverNow(outboxId);
    }

    private static MeetingDto toDto(ParentMeeting m, StudentDtos.StudentBrief sb) {
        return new MeetingDto(
                m.getId(),
                m.getStudentId(),
                sb != null ? sb.fullName() : "Student",
                sb != null ? sb.admissionNumber() : "",
                m.getTutorUserId(),
                m.getRequestedBy(),
                m.getScheduledDate(),
                m.getStartTime(),
                m.getEndTime(),
                m.getStatus(),
                m.getAgenda(),
                m.getPrivateNotes()
        );
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
