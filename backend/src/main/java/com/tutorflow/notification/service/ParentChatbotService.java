package com.tutorflow.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.config.WhatsAppProperties;
import com.tutorflow.notification.domain.ChatbotSession;
import com.tutorflow.notification.domain.StudentLeaveRequest;
import com.tutorflow.notification.repository.ChatbotSessionRepository;
import com.tutorflow.notification.repository.StudentLeaveRequestRepository;
import com.tutorflow.student.domain.Guardian;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.domain.PhoneValidator;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.repository.GuardianRepository;
import com.tutorflow.student.repository.StudentGuardianRepository;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Verifies registered parent/guardian identity by WhatsApp phone, handles multi-child disambiguation,
 * serves the 10 parent self-service commands in English / Tamil / Tanglish, handles STOP opt-out,
 * and supports staff handover & leave/meeting capture. Never leaks data to unverified phone numbers.
 */
@Service
public class ParentChatbotService {

    public enum ChatbotCommand {
        MENU,
        SELECT_CHILD,
        SWITCH_CHILD,
        ATTENDANCE,
        FEES,
        HOMEWORK,
        TODAY_STUDY,
        MONTHLY_REPORT,
        EXAM_RESULTS,
        TIMETABLE,
        LEAVE_REQUEST,
        MEETING_REQUEST,
        CONTACT_TUTOR,
        TAMIL_AUDIO_SUMMARY,
        OPT_OUT,
        UNVERIFIED
    }

    public record InboundReplyDto(
            String senderPhone,
            boolean guardianVerified,
            String guardianName,
            UUID studentId,
            String studentName,
            ChatbotCommand command,
            String replyText,
            String tamilVoiceSummaryScript,
            boolean handoverOpened
    ) {
    }

    public record HandoverItemDto(
            UUID sessionId,
            UUID guardianId,
            String guardianName,
            String guardianPhone,
            UUID studentId,
            String studentName,
            String state,
            String lastCommand,
            String note,
            boolean handoverOpen,
            Instant updatedAt
    ) {
    }

    public record LeaveRequestItemDto(
            UUID id,
            UUID studentId,
            String studentName,
            LocalDate leaveDate,
            String reason,
            String status,
            Instant createdAt
    ) {
    }

    public record ChatbotInboxDto(
            List<HandoverItemDto> openHandovers,
            List<LeaveRequestItemDto> leaveRequests
    ) {
    }

    private final GuardianRepository guardianRepository;
    private final StudentGuardianRepository studentGuardianRepository;
    private final StudentService studentService;
    private final BatchService batchService;
    private final AttendanceRecordRepository attendanceRepository;
    private final ClassSessionRepository classSessionRepository;
    private final ChatbotSessionRepository sessionRepository;
    private final StudentLeaveRequestRepository leaveRequestRepository;
    private final TenantService tenantService;
    private final ObjectProvider<ChatbotFeePort> feePortProvider;
    private final ObjectProvider<ChatbotAcademicPort> academicPortProvider;
    private final WhatsAppRoutingGateway routingGateway;
    private final WhatsAppProperties whatsAppProperties;
    private final AuditRecorder auditRecorder;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ParentChatbotService(
            GuardianRepository guardianRepository,
            StudentGuardianRepository studentGuardianRepository,
            StudentService studentService,
            BatchService batchService,
            AttendanceRecordRepository attendanceRepository,
            ClassSessionRepository classSessionRepository,
            ChatbotSessionRepository sessionRepository,
            StudentLeaveRequestRepository leaveRequestRepository,
            TenantService tenantService,
            ObjectProvider<ChatbotFeePort> feePortProvider,
            ObjectProvider<ChatbotAcademicPort> academicPortProvider,
            WhatsAppRoutingGateway routingGateway,
            WhatsAppProperties whatsAppProperties,
            AuditRecorder auditRecorder,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.guardianRepository = guardianRepository;
        this.studentGuardianRepository = studentGuardianRepository;
        this.studentService = studentService;
        this.batchService = batchService;
        this.attendanceRepository = attendanceRepository;
        this.classSessionRepository = classSessionRepository;
        this.sessionRepository = sessionRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.tenantService = tenantService;
        this.feePortProvider = feePortProvider;
        this.academicPortProvider = academicPortProvider;
        this.routingGateway = routingGateway;
        this.whatsAppProperties = whatsAppProperties;
        this.auditRecorder = auditRecorder;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public InboundReplyDto handleInboundMessage(UUID tenantId, String senderPhone, String rawMessage, boolean dispatchViaGateway) {
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));

        Optional<Guardian> guardianOpt = findRegisteredGuardian(tenantId, senderPhone);
        if (guardianOpt.isEmpty() || guardianOpt.get().getStatus() != GuardianStatus.ACTIVE) {
            String unverifiedText = "Welcome to " + centre.name()
                    + ". This mobile number is not registered as a verified guardian. Please ask the tuition office to link your WhatsApp number.";
            return new InboundReplyDto(senderPhone, false, null, null, null,
                    ChatbotCommand.UNVERIFIED, unverifiedText, null, false);
        }

        Guardian guardian = guardianOpt.get();
        String lang = StringUtils.hasText(guardian.getPreferredLanguage())
                ? guardian.getPreferredLanguage().trim().toLowerCase(Locale.ROOT)
                : "en";
        String text = rawMessage != null ? rawMessage.trim() : "";

        // Handle opt-out explicitly
        if (isOptOut(text)) {
            guardian.setConsentStatus(GuardianConsentStatus.WITHDRAWN);
            guardian.setWhatsappEnabled(false);
            guardianRepository.save(guardian);
            String optOutMsg = "ta".equals(lang)
                    ? "உங்கள் வாட்ஸ்அப் அறிவிப்புகள் நிறுத்தப்பட்டுள்ளன. மீண்டும் தொடங்க அலுவலகத்தைத் தொடர்பு கொள்ளவும்."
                    : "You have opted out of automated WhatsApp alerts from " + centre.name() + ". Reply MENU anytime to talk to staff.";
            return maybeSendAndReturn(tenantId, guardian, null, null, ChatbotCommand.OPT_OUT, optOutMsg, null, false, dispatchViaGateway);
        }

        List<UUID> linkedStudentIds = studentGuardianRepository
                .findByTenantIdAndGuardianIdOrderByCreatedAtAsc(tenantId, guardian.getId())
                .stream()
                .map(sg -> sg.getStudentId())
                .distinct()
                .toList();
        Map<UUID, StudentDtos.StudentBrief> studentMap = linkedStudentIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, Set.copyOf(linkedStudentIds));
        List<StudentDtos.StudentBrief> activeChildren = linkedStudentIds.stream()
                .map(studentMap::get)
                .filter(b -> b != null && b.status() == StudentStatus.ACTIVE)
                .toList();

        if (activeChildren.isEmpty()) {
            String noneMsg = "Hello " + guardian.getFullName() + ", no active student profiles are currently linked to this number.";
            return maybeSendAndReturn(tenantId, guardian, null, null, ChatbotCommand.UNVERIFIED, noneMsg, null, false, dispatchViaGateway);
        }

        ChatbotSession session = sessionRepository.findByTenantIdAndGuardianId(tenantId, guardian.getId()).orElseGet(() -> {
            ChatbotSession s = new ChatbotSession();
            s.setTenantId(tenantId);
            s.setGuardianId(guardian.getId());
            s.setGuardianPhone(senderPhone);
            return s;
        });

        // Multi-child selection flow
        if (activeChildren.size() > 1) {
            if ("AWAITING_CHILD_PICK".equals(session.getState())) {
                Integer idx = tryParseOneBasedIndex(text);
                if (idx != null && idx >= 1 && idx <= activeChildren.size()) {
                    StudentDtos.StudentBrief picked = activeChildren.get(idx - 1);
                    session.setSelectedStudentId(picked.id());
                    session.setState("MENU");
                    session.setLastCommand("SELECT_CHILD");
                    sessionRepository.save(session);
                    String pickedReply = "Selected child: " + picked.fullName() + "\n\n" + buildMenuText(picked.fullName(), lang, centre.name());
                    return maybeSendAndReturn(tenantId, guardian, picked.id(), picked.fullName(), ChatbotCommand.SELECT_CHILD, pickedReply, null, false, dispatchViaGateway);
                }
            }
            if (isSwitchChildCommand(text) || session.getSelectedStudentId() == null
                    || activeChildren.stream().noneMatch(c -> c.id().equals(session.getSelectedStudentId()))) {
                session.setState("AWAITING_CHILD_PICK");
                session.setLastCommand("SWITCH_CHILD");
                sessionRepository.save(session);
                String pickMsg = buildMultiChildPrompt(guardian.getFullName(), activeChildren, lang);
                return maybeSendAndReturn(tenantId, guardian, null, null, ChatbotCommand.SWITCH_CHILD, pickMsg, null, false, dispatchViaGateway);
            }
        } else {
            session.setSelectedStudentId(activeChildren.getFirst().id());
        }

        StudentDtos.StudentBrief child = activeChildren.stream()
                .filter(c -> c.id().equals(session.getSelectedStudentId()))
                .findFirst()
                .orElse(activeChildren.getFirst());

        ChatbotCommand cmd = detectCommand(text);
        session.setLastCommand(cmd.name());

        ZoneId zone = ZoneId.of(centre.timezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        String reply;
        String voiceScript = null;
        boolean handover = false;

        switch (cmd) {
            case ATTENDANCE -> reply = buildAttendanceSummary(tenantId, child, today, lang);
            case FEES -> {
                ChatbotFeePort fp = feePortProvider.getIfAvailable();
                String feeText = fp != null ? fp.summarizeStudentFees(tenantId, child.id(), lang) : "Fee records unavailable.";
                reply = child.fullName() + " — " + feeText;
            }
            case HOMEWORK -> {
                ChatbotAcademicPort ap = academicPortProvider.getIfAvailable();
                String hw = ap != null ? ap.summarizeHomework(tenantId, child.id(), lang) : "No homework found.";
                reply = child.fullName() + " Homework:\n" + hw;
            }
            case TODAY_STUDY -> {
                ChatbotAcademicPort ap = academicPortProvider.getIfAvailable();
                String study = ap != null ? ap.summarizeTodayStudy(tenantId, child.id(), lang) : "No daily study recorded.";
                reply = child.fullName() + " Study Update:\n" + study;
            }
            case MONTHLY_REPORT -> {
                ChatbotAcademicPort ap = academicPortProvider.getIfAvailable();
                String rep = ap != null ? ap.summarizeMonthlyReport(tenantId, child.id(), lang) : "Monthly report unavailable.";
                reply = child.fullName() + " Monthly Summary:\n" + rep;
            }
            case EXAM_RESULTS -> {
                ChatbotAcademicPort ap = academicPortProvider.getIfAvailable();
                String ex = ap != null ? ap.summarizeExamResults(tenantId, child.id(), lang) : "No exam results found.";
                reply = child.fullName() + " Examination Results:\n" + ex;
            }
            case TIMETABLE -> reply = buildTimetableSummary(tenantId, child, today, lang);
            case LEAVE_REQUEST -> {
                StudentLeaveRequest lr = new StudentLeaveRequest();
                lr.setTenantId(tenantId);
                lr.setStudentId(child.id());
                lr.setGuardianId(guardian.getId());
                lr.setLeaveDate(today);
                lr.setReason(StringUtils.hasText(text) ? text : "Leave requested via WhatsApp");
                lr.setStatus("PENDING");
                leaveRequestRepository.save(lr);
                reply = "ta".equals(lang)
                        ? child.fullName() + " மாணவருக்கான விடுப்பு விண்ணப்பம் (" + today + ") பதிவு செய்யப்பட்டது. ஆசிரியர் பரிசீலிப்பார்."
                        : "Leave request logged for " + child.fullName() + " (" + today + "). Tuition staff will review shortly.";
            }
            case MEETING_REQUEST -> {
                handover = true;
                session.setHandoverOpen(true);
                session.setHandoverNote("Meeting request for " + child.fullName() + ": " + text);
                reply = "ta".equals(lang)
                        ? "ஆசிரியருடன் சந்திப்பு கோரிக்கை பதிவு செய்யப்பட்டது. விரைவில் நேரம் உறுதி செய்யப்படும்."
                        : "Parent meeting request logged for " + child.fullName() + ". Tuition staff will confirm a time slot shortly.";
            }
            case CONTACT_TUTOR -> {
                handover = true;
                session.setHandoverOpen(true);
                session.setHandoverNote("Handover requested for " + child.fullName() + ": " + text);
                reply = "ta".equals(lang)
                        ? "உங்கள் செய்தி ஆசிரியருக்கு அனுப்பப்பட்டது. விரைவில் தொடர்பு கொள்வார்கள்."
                        : "Your message has been forwarded to tuition staff for " + child.fullName() + ". A tutor will respond shortly.";
            }
            case TAMIL_AUDIO_SUMMARY -> {
                ChatbotAcademicPort ap = academicPortProvider.getIfAvailable();
                String studyTa = ap != null ? ap.summarizeTodayStudy(tenantId, child.id(), "ta") : "இன்றைய பாடம் பதிவு செய்யப்படவில்லை.";
                voiceScript = "வணக்கம். " + child.fullName() + " மாணவரின் இன்றைய கல்வி சுருக்கம்: " + studyTa;
                reply = "Tamil Voice Summary Script Ready:\n" + voiceScript;
            }
            default -> reply = buildMenuText(child.fullName(), lang, centre.name());
        }

        if (activeChildren.size() > 1) {
            reply += "\n\n(Reply SWITCH to change child)";
        }

        sessionRepository.save(session);
        auditRecorder.record(tenantId, null, "WHATSAPP_CHATBOT_COMMAND", "CHATBOT_SESSION",
                session.getId().toString(), null, Map.of("command", cmd.name(), "studentId", child.id().toString()));

        return maybeSendAndReturn(tenantId, guardian, child.id(), child.fullName(), cmd, reply, voiceScript, handover, dispatchViaGateway);
    }

    @Transactional
    public List<InboundReplyDto> handleInboundWebhookMessages(byte[] rawPayloadBytes) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawPayloadBytes);
        } catch (Exception ex) {
            return List.of();
        }
        List<TenantProfileDto> active = tenantService.listActiveCentres();
        if (active.isEmpty()) {
            return List.of();
        }
        UUID singleTenantId = active.getFirst().id();
        List<InboundReplyDto> out = new ArrayList<>();

        JsonNode entries = root.path("entry");
        if (!entries.isArray()) return out;
        for (JsonNode entry : entries) {
            for (JsonNode change : entry.path("changes")) {
                JsonNode msgs = change.path("value").path("messages");
                if (!msgs.isArray()) continue;
                for (JsonNode msg : msgs) {
                    String from = msg.path("from").asText("");
                    String body = msg.path("text").path("body").asText("");
                    if (!StringUtils.hasText(from) || !StringUtils.hasText(body)) continue;
                    // Never transmit external WhatsApp messages when running in TEST/SANDBOX dev mode automatically unless connected
                    boolean allowLiveReply = !"SANDBOX".equalsIgnoreCase(whatsAppProperties.mode());
                    out.add(handleInboundMessage(singleTenantId, from, body, allowLiveReply));
                }
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public ChatbotInboxDto getInbox() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<ChatbotSession> sessions = sessionRepository.findByTenantIdAndHandoverOpenOrderByUpdatedAtDesc(tenantId, true);
        List<StudentLeaveRequest> leaves = leaveRequestRepository.findTop50ByTenantIdOrderByCreatedAtDesc(tenantId);

        Set<UUID> guardianIds = sessions.stream().map(ChatbotSession::getGuardianId).collect(java.util.stream.Collectors.toSet());
        Map<UUID, Guardian> gMap = guardianIds.isEmpty()
                ? Map.of()
                : guardianRepository.findByTenantIdAndIdIn(tenantId, guardianIds).stream()
                        .collect(java.util.stream.Collectors.toMap(Guardian::getId, g -> g));

        Set<UUID> stuIds = new java.util.LinkedHashSet<>();
        sessions.stream().map(ChatbotSession::getSelectedStudentId).filter(id -> id != null).forEach(stuIds::add);
        leaves.stream().map(StudentLeaveRequest::getStudentId).forEach(stuIds::add);
        Map<UUID, StudentDtos.StudentBrief> sMap = stuIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, stuIds);

        List<HandoverItemDto> handovers = sessions.stream()
                .map(s -> {
                    Guardian g = gMap.get(s.getGuardianId());
                    StudentDtos.StudentBrief sb = s.getSelectedStudentId() != null ? sMap.get(s.getSelectedStudentId()) : null;
                    return new HandoverItemDto(
                            s.getId(),
                            s.getGuardianId(),
                            g != null ? g.getFullName() : "Guardian",
                            s.getGuardianPhone(),
                            s.getSelectedStudentId(),
                            sb != null ? sb.fullName() : null,
                            s.getState(),
                            s.getLastCommand(),
                            s.getHandoverNote(),
                            s.isHandoverOpen(),
                            s.getUpdatedAt()
                    );
                })
                .toList();

        List<LeaveRequestItemDto> leaveDtos = leaves.stream()
                .map(l -> {
                    StudentDtos.StudentBrief sb = sMap.get(l.getStudentId());
                    return new LeaveRequestItemDto(
                            l.getId(),
                            l.getStudentId(),
                            sb != null ? sb.fullName() : "Student",
                            l.getLeaveDate(),
                            l.getReason(),
                            l.getStatus(),
                            l.getCreatedAt()
                    );
                })
                .toList();

        return new ChatbotInboxDto(handovers, leaveDtos);
    }

    @Transactional
    public HandoverItemDto resolveHandover(UUID sessionId, String replyText) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        UUID userId = TenantContextHolder.get().map(c -> c.userId()).orElse(null);
        ChatbotSession s = sessionRepository.findByIdAndTenantId(sessionId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Chatbot session not found."));
        s.setHandoverOpen(false);
        s.setHandoverResolvedByUserId(userId);
        s.setHandoverResolvedAt(clock.instant());
        if (StringUtils.hasText(replyText)) {
            s.setHandoverNote((s.getHandoverNote() != null ? s.getHandoverNote() + "\nStaff reply: " : "Staff reply: ") + replyText.trim());
        }
        ChatbotSession saved = sessionRepository.save(s);
        return new HandoverItemDto(saved.getId(), saved.getGuardianId(), "Guardian", saved.getGuardianPhone(),
                saved.getSelectedStudentId(), null, saved.getState(), saved.getLastCommand(),
                saved.getHandoverNote(), saved.isHandoverOpen(), saved.getUpdatedAt());
    }

    private InboundReplyDto maybeSendAndReturn(
            UUID tenantId,
            Guardian guardian,
            UUID studentId,
            String studentName,
            ChatbotCommand cmd,
            String replyText,
            String voiceScript,
            boolean handoverOpened,
            boolean dispatchViaGateway
    ) {
        String targetPhone = StringUtils.hasText(guardian.getWhatsappNumber())
                ? guardian.getWhatsappNumber()
                : guardian.getPrimaryPhone();
        if (dispatchViaGateway && routingGateway != null && StringUtils.hasText(targetPhone)) {
            try {
                routingGateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                        tenantId,
                        UUID.randomUUID(),
                        targetPhone,
                        "CHATBOT_REPLY",
                        guardian.getPreferredLanguage() != null ? guardian.getPreferredLanguage() : "en",
                        List.of(replyText),
                        replyText
                ));
            } catch (Exception ignored) {
                // Chatbot webhook gracefully returns response even if async dispatch fails
            }
        }
        return new InboundReplyDto(
                guardian.getPrimaryPhone(),
                true,
                guardian.getFullName(),
                studentId,
                studentName,
                cmd,
                replyText,
                voiceScript,
                handoverOpened
        );
    }

    static ChatbotCommand detectCommand(String raw) {
        String lower = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.equals("hi") || lower.equals("hello") || lower.equals("menu") || lower.equals("help")) {
            return ChatbotCommand.MENU;
        }
        if (lower.equals("1") || lower.contains("attendance") || lower.contains("varugai") || lower.contains("வருகை")) {
            return ChatbotCommand.ATTENDANCE;
        }
        if (lower.equals("2") || lower.contains("fee") || lower.contains("kattanam") || lower.contains("கட்டணம்")) {
            return ChatbotCommand.FEES;
        }
        if (lower.equals("3") || lower.contains("homework") || lower.equals("hw") || lower.contains("veettupadam") || lower.contains("வீட்டுப்பாடம்")) {
            return ChatbotCommand.HOMEWORK;
        }
        if (lower.equals("4") || lower.contains("study") || lower.contains("today") || lower.contains("padippu") || lower.contains("பாடம்")) {
            return ChatbotCommand.TODAY_STUDY;
        }
        if (lower.equals("5") || lower.contains("report") || lower.contains("monthly") || lower.contains("arikkai") || lower.contains("அறிக்கை")) {
            return ChatbotCommand.MONTHLY_REPORT;
        }
        if (lower.equals("6") || lower.contains("exam") || lower.contains("marks") || lower.contains("result") || lower.contains("தேர்வு")) {
            return ChatbotCommand.EXAM_RESULTS;
        }
        if (lower.equals("7") || lower.contains("timetable") || lower.contains("schedule") || lower.contains("class") || lower.contains("அட்டவணை")) {
            return ChatbotCommand.TIMETABLE;
        }
        if (lower.equals("8") || lower.contains("leave") || lower.contains("absent") || lower.contains("விடுப்பு")) {
            return ChatbotCommand.LEAVE_REQUEST;
        }
        if (lower.equals("9") || lower.contains("meeting") || lower.contains("appointment") || lower.contains("சந்திப்பு")) {
            return ChatbotCommand.MEETING_REQUEST;
        }
        if (lower.equals("10") || lower.contains("tutor") || lower.contains("human") || lower.contains("contact") || lower.contains("ஆசிரியர்")) {
            return ChatbotCommand.CONTACT_TUTOR;
        }
        if (lower.contains("audio") || lower.contains("voice") || lower.contains("குரல்")) {
            return ChatbotCommand.TAMIL_AUDIO_SUMMARY;
        }
        return ChatbotCommand.MENU;
    }

    private static boolean isOptOut(String raw) {
        if (!StringUtils.hasText(raw)) return false;
        String t = raw.trim().toUpperCase(Locale.ROOT);
        return t.equals("STOP") || t.equals("UNSUBSCRIBE") || t.equals("OPTOUT");
    }

    private static boolean isSwitchChildCommand(String raw) {
        if (!StringUtils.hasText(raw)) return false;
        String l = raw.trim().toLowerCase(Locale.ROOT);
        return l.equals("switch") || l.contains("switch child") || l.contains("change child");
    }

    private static Integer tryParseOneBasedIndex(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Optional<Guardian> findRegisteredGuardian(UUID tenantId, String senderPhone) {
        if (!StringUtils.hasText(senderPhone)) return Optional.empty();
        String digits = senderPhone.replaceAll("\\D", "");
        List<String> candidates = new ArrayList<>();
        PhoneValidator.tryNormalize(senderPhone).ifPresent(candidates::add);
        if (!digits.isEmpty()) {
            candidates.add("+" + digits);
            candidates.add(digits);
            if (digits.length() > 10) {
                String last10 = digits.substring(digits.length() - 10);
                candidates.add(last10);
                candidates.add("+91" + last10);
                candidates.add("91" + last10);
            }
        }
        for (String c : candidates) {
            Optional<Guardian> found = guardianRepository.findByTenantIdAndNormalizedPrimaryPhone(tenantId, c);
            if (found.isPresent()) return found;
        }
        return Optional.empty();
    }

    private String buildAttendanceSummary(UUID tenantId, StudentDtos.StudentBrief child, LocalDate today, String lang) {
        List<AttendanceRecord> records = attendanceRepository
                .findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
                        tenantId, child.id(), today.minusDays(30), today);
        long present = records.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count();
        long absent = records.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count();
        long late = records.stream().filter(r -> r.getStatus() == AttendanceStatus.LATE).count();
        if ("ta".equals(lang)) {
            return child.fullName() + " வருகை (கடந்த 30 நாட்கள்): வருகை " + present + ", விடுப்பு " + absent + ", தாமதம் " + late + ".";
        }
        return child.fullName() + " Attendance (Last 30 days): Present " + present + ", Absent " + absent + ", Late " + late + ".";
    }

    private String buildTimetableSummary(UUID tenantId, StudentDtos.StudentBrief child, LocalDate today, String lang) {
        List<ClassSession> upcoming = classSessionRepository
                .findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(tenantId, today, today.plusDays(3));
        if (upcoming.isEmpty()) {
            return "ta".equals(lang)
                    ? "அடுத்த 3 நாட்களில் வகுப்புகள் எதுவும் திட்டமிடப்படவில்லை."
                    : "No classes scheduled over the next 3 days.";
        }
        StringBuilder sb = new StringBuilder(child.fullName() + " Upcoming Classes:\n");
        for (ClassSession cs : upcoming.stream().limit(4).toList()) {
            sb.append("- ").append(cs.getSessionDate()).append(" ").append(cs.getSubject() != null ? cs.getSubject() : "Class").append("\n");
        }
        return sb.toString().trim();
    }

    private static String buildMultiChildPrompt(String guardianName, List<StudentDtos.StudentBrief> children, String lang) {
        StringBuilder sb = new StringBuilder("Hello " + guardianName + ", please reply with a number to select a child:\n");
        for (int i = 0; i < children.size(); i++) {
            sb.append(i + 1).append(". ").append(children.get(i).fullName())
                    .append(" (Std ").append(children.get(i).grade()).append(")\n");
        }
        return sb.toString().trim();
    }

    private static String buildMenuText(String childName, String lang, String centreName) {
        if ("ta".equals(lang)) {
            return centreName + " — " + childName + "\n"
                    + "எண்ணை அனுப்பவும்:\n"
                    + "1. வருகை (Attendance)\n2. கட்டணம் (Fees)\n3. வீட்டுப்பாடம் (Homework)\n"
                    + "4. இன்றைய பாடம் (Today's Study)\n5. மாத அறிக்கை (Monthly Report)\n"
                    + "6. தேர்வு முடிவு (Exam Results)\n7. நேர அட்டவணை (Timetable)\n"
                    + "8. விடுப்பு (Leave Request)\n9. சந்திப்பு (Meeting Request)\n10. ஆசிரியர் தொடர்பு (Contact Tutor)\n"
                    + "(AUDIO - குரல் சுருக்கம் | STOP - நிறுத்த)";
        }
        return centreName + " Parent Menu (" + childName + ")\n"
                + "Reply with a number or keyword:\n"
                + "1. Attendance\n2. Fees\n3. Homework\n4. Today's Study\n5. Monthly Report\n"
                + "6. Exam Results\n7. Timetable\n8. Leave Request\n9. Meeting Request\n10. Contact Tutor\n"
                + "(Reply AUDIO for Tamil voice script, or STOP to opt out)";
    }
}
