package com.tutorflow.notification.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.attendance.repository.AttendanceRecordRepository;
import com.tutorflow.audit.domain.OutboxEvent;
import com.tutorflow.audit.domain.OutboxStatus;
import com.tutorflow.audit.repository.OutboxEventRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.config.WhatsAppProperties;
import com.tutorflow.notification.domain.AttemptOutcome;
import com.tutorflow.notification.domain.Notification;
import com.tutorflow.notification.domain.NotificationAttempt;
import com.tutorflow.notification.domain.NotificationStatus;
import com.tutorflow.notification.domain.NotificationTemplate;
import com.tutorflow.notification.domain.TemplateApprovalStatus;
import com.tutorflow.notification.domain.WebhookEvent;
import com.tutorflow.notification.repository.NotificationAttemptRepository;
import com.tutorflow.notification.repository.NotificationRepository;
import com.tutorflow.notification.repository.NotificationTemplateRepository;
import com.tutorflow.notification.repository.WebhookEventRepository;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.domain.PhoneValidator;
import com.tutorflow.student.service.GuardianService;
import com.tutorflow.student.service.StudentCommunicationTabPort;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Owns Sprint 6 WhatsApp templates, durable outbox-to-notification conversion,
 * delivery attempts with exponential backoff retries, webhook HMAC verification & idempotency,
 * and Student Profile / Admin Dashboard communication summaries.
 */
@Service
public class NotificationService implements StudentCommunicationTabPort {

    public static final String EVENT_ABSENT_FINALIZED = "ATTENDANCE_ABSENT_FINALIZED";
    public static final String EVENT_ABSENT_SUPERSEDED = "ATTENDANCE_ABSENT_SUPERSEDED";
    public static final String EVENT_FEE_REMINDER = "FEE_REMINDER";
    private static final String DEFAULT_TEMPLATE_CODE = "ABSENT_ALERT_V1";
    private static final String DEFAULT_FEE_TEMPLATE_CODE = "FEE_REMINDER_V1";
    private static final String PROVIDER_NAME = "WHATSAPP_CLOUD_API";

    private final NotificationTemplateRepository templateRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final AttendanceRecordRepository attendanceRecordRepository;
    private final StudentService studentService;
    private final GuardianService guardianService;
    private final BatchService batchService;
    private final TenantService tenantService;
    private final WhatsAppGateway whatsAppGateway;
    private final WhatsAppProperties properties;
    private final AuditRecorder auditRecorder;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public NotificationService(
            NotificationTemplateRepository templateRepository,
            NotificationRepository notificationRepository,
            NotificationAttemptRepository attemptRepository,
            WebhookEventRepository webhookEventRepository,
            OutboxEventRepository outboxEventRepository,
            AttendanceRecordRepository attendanceRecordRepository,
            StudentService studentService,
            GuardianService guardianService,
            BatchService batchService,
            TenantService tenantService,
            WhatsAppGateway whatsAppGateway,
            WhatsAppProperties properties,
            AuditRecorder auditRecorder,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.templateRepository = templateRepository;
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.attendanceRecordRepository = attendanceRecordRepository;
        this.studentService = studentService;
        this.guardianService = guardianService;
        this.batchService = batchService;
        this.tenantService = tenantService;
        this.whatsAppGateway = whatsAppGateway;
        this.properties = properties;
        this.auditRecorder = auditRecorder;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    // --- Template Management ---

    @Transactional
    public List<NotificationDtos.TemplateDto> listTemplates() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        ensureDefaultAbsentTemplateIfEmpty(tenantId);
        return templateRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(NotificationDtos.TemplateDto::from)
                .toList();
    }

    @Transactional
    public NotificationDtos.TemplateDto createTemplate(CreateTemplateCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        String code = cmd.code().trim().toUpperCase(Locale.ROOT);
        String lang = StringUtils.hasText(cmd.languageCode())
                ? cmd.languageCode().trim().toLowerCase(Locale.ROOT)
                : "en";

        if (templateRepository.existsByTenantIdAndCodeIgnoreCaseAndLanguageCode(tenantId, code, lang)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "A notification template with code '" + code + "' and language '" + lang + "' already exists."
            );
        }

        NotificationTemplate template = new NotificationTemplate();
        template.setTenantId(tenantId);
        template.setCode(code);
        template.setName(cmd.name().trim());
        template.setProviderTemplateName(cmd.providerTemplateName().trim());
        template.setLanguageCode(lang);
        template.setEventType(StringUtils.hasText(cmd.eventType())
                ? cmd.eventType().trim().toUpperCase(Locale.ROOT)
                : EVENT_ABSENT_FINALIZED);
        template.setBodyTemplate(cmd.bodyTemplate().trim());
        template.setApprovalStatus(cmd.approvalStatus() != null
                ? cmd.approvalStatus()
                : TemplateApprovalStatus.DRAFT);
        template.setActive(cmd.active() == null || cmd.active());

        NotificationTemplate saved = templateRepository.save(template);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "NOTIFICATION_TEMPLATE_CREATED",
                "NOTIFICATION_TEMPLATE",
                saved.getId().toString(),
                null,
                Map.of(
                        "code", saved.getCode(),
                        "approvalStatus", saved.getApprovalStatus().name(),
                        "active", saved.isActive()
                )
        );
        return NotificationDtos.TemplateDto.from(saved);
    }

    @Transactional
    public NotificationDtos.TemplateDto updateTemplate(UUID templateId, UpdateTemplateCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        NotificationTemplate template = templateRepository.findByIdAndTenantId(templateId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Notification template not found."));

        Map<String, Object> before = Map.of(
                "approvalStatus", template.getApprovalStatus().name(),
                "active", template.isActive()
        );

        if (StringUtils.hasText(cmd.name())) {
            template.setName(cmd.name().trim());
        }
        if (StringUtils.hasText(cmd.providerTemplateName())) {
            template.setProviderTemplateName(cmd.providerTemplateName().trim());
        }
        if (StringUtils.hasText(cmd.bodyTemplate())) {
            template.setBodyTemplate(cmd.bodyTemplate().trim());
        }
        if (cmd.approvalStatus() != null) {
            template.setApprovalStatus(cmd.approvalStatus());
        }
        if (cmd.active() != null) {
            template.setActive(cmd.active());
        }

        NotificationTemplate saved = templateRepository.save(template);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "NOTIFICATION_TEMPLATE_UPDATED",
                "NOTIFICATION_TEMPLATE",
                saved.getId().toString(),
                before,
                Map.of(
                        "approvalStatus", saved.getApprovalStatus().name(),
                        "active", saved.isActive()
                )
        );
        return NotificationDtos.TemplateDto.from(saved);
    }

    // --- Delivery Dashboard & Manual Retry ---

    @Transactional(readOnly = true)
    public NotificationDtos.DeliveryDashboardResponse getDeliveryDashboard(
            NotificationStatus statusFilter,
            UUID studentId,
            int page,
            int size
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        Specification<Notification> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if (studentId != null) {
                predicates.add(cb.equal(root.get("studentId"), studentId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<Notification> notifPage = notificationRepository.findAll(spec, pageable);
        List<NotificationDtoProjection> hydrated = hydrateNotifications(tenantId, notifPage.getContent());

        NotificationDtos.DeliveryStatusCounts counts = computeStatusCounts(tenantId);

        return new NotificationDtos.DeliveryDashboardResponse(
                centre.whatsappEnabled(),
                counts,
                hydrated.stream().map(NotificationDtoProjection::dto).toList(),
                notifPage.getNumber(),
                notifPage.getSize(),
                notifPage.getTotalElements(),
                notifPage.getTotalPages(),
                notifPage.hasNext(),
                notifPage.hasPrevious()
        );
    }

    @Transactional(readOnly = true)
    public NotificationDtos.DeliveryStatusCounts computeStatusCounts(UUID tenantId) {
        return new NotificationDtos.DeliveryStatusCounts(
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.PENDING),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.QUEUED),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.SENT),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.DELIVERED),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.READ),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.FAILED),
                notificationRepository.countByTenantIdAndStatus(tenantId, NotificationStatus.CANCELLED)
        );
    }

    @Transactional
    public NotificationDtos.NotificationDto retryFailedNotification(UUID notificationId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Notification n = notificationRepository.findByIdAndTenantId(notificationId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Notification record not found."));
        if (n.getStatus() != NotificationStatus.FAILED) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Only FAILED notifications can be queued for manual retry."
            );
        }

        // Re-evaluate guardian & template eligibility in case phone, consent, or approval was fixed
        if (n.getAttendanceRecordId() != null && EVENT_ABSENT_FINALIZED.equals(n.getEventType())) {
            TenantProfileDto centre = tenantService.findSummary(tenantId).orElseThrow();
            if (!centre.whatsappEnabled()) {
                throw new ApiException(ErrorCode.CONFLICT, "WhatsApp notifications are disabled for this centre.");
            }
            Optional<AttendanceRecord> recOpt =
                    attendanceRecordRepository.findByIdAndTenantId(n.getAttendanceRecordId(), tenantId);
            if (recOpt.isPresent() && recOpt.get().getStatus() != AttendanceStatus.ABSENT) {
                n.setStatus(NotificationStatus.CANCELLED);
                n.setFailureCode("ATTENDANCE_CORRECTED");
                n.setFailureReason("Attendance was updated before retry.");
                n.setCancelledAt(clock.instant());
                notificationRepository.save(n);
                return hydrateNotifications(tenantId, List.of(n)).getFirst().dto();
            }

            ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, n.getStudentId());
            if (!guardianRes.eligible()) {
                throw new ApiException(ErrorCode.CONFLICT, guardianRes.failureReason());
            }
            ResolvedTemplateResult templateRes = resolveApprovedTemplate(tenantId, n.getEventType(), guardianRes.languageCode());
            if (!templateRes.approved()) {
                throw new ApiException(ErrorCode.CONFLICT, templateRes.failureReason());
            }
            n.setGuardianId(guardianRes.guardianId());
            n.setRecipientPhone(guardianRes.phone());
            n.setTemplateId(templateRes.template().getId());
            n.setTemplateName(templateRes.template().getProviderTemplateName());
            n.setLanguageCode(templateRes.template().getLanguageCode());
            n.setRenderedMessage(renderBody(templateRes.template().getBodyTemplate(), n.getTemplateParams()));
        }

        Instant now = clock.instant();
        n.setStatus(NotificationStatus.QUEUED);
        n.setFailureCode(null);
        n.setFailureReason(null);
        n.setNextAttemptAt(now);
        if (n.getRetryCount() >= n.getMaxRetries()) {
            n.setMaxRetries(n.getRetryCount() + 1);
        }
        Notification saved = notificationRepository.save(n);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "NOTIFICATION_RETRY_REQUESTED",
                "NOTIFICATION",
                saved.getId().toString(),
                null,
                Map.of("status", saved.getStatus().name(), "retryCount", saved.getRetryCount())
        );

        return hydrateNotifications(tenantId, List.of(saved)).getFirst().dto();
    }

    // --- Transactional Outbox Ingestion & Delivery Worker Methods ---

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OutboxConsumeOutcome processSingleOutboxEvent(UUID outboxEventId) {
        OutboxEvent event = outboxEventRepository.findById(outboxEventId).orElse(null);
        if (event == null || event.getStatus() == OutboxStatus.DISPATCHED
                || event.getStatus() == OutboxStatus.CANCELLED) {
            return new OutboxConsumeOutcome(0, 0);
        }

        UUID tenantId = event.getTenantId();
        Map<String, Object> payload = event.getPayload() != null ? event.getPayload() : Map.of();

        if (EVENT_ABSENT_FINALIZED.equals(event.getEventType())) {
            int created = handleAbsentFinalizedOutbox(event, tenantId, payload);
            event.setStatus(OutboxStatus.DISPATCHED);
            outboxEventRepository.save(event);
            return new OutboxConsumeOutcome(created, 0);
        }

        if (EVENT_ABSENT_SUPERSEDED.equals(event.getEventType())) {
            int cancelled = handleAbsentSupersededOutbox(tenantId, payload);
            event.setStatus(OutboxStatus.DISPATCHED);
            outboxEventRepository.save(event);
            return new OutboxConsumeOutcome(0, cancelled);
        }

        return new OutboxConsumeOutcome(0, 0);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DeliveryStepOutcome deliverSingleNotification(UUID notificationId) {
        Notification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification == null) {
            return DeliveryStepOutcome.SKIPPED;
        }
        if (notification.getStatus() != NotificationStatus.PENDING
                && notification.getStatus() != NotificationStatus.QUEUED) {
            return DeliveryStepOutcome.SKIPPED;
        }

        Instant now = clock.instant();
        if (notification.getNextAttemptAt() != null && notification.getNextAttemptAt().isAfter(now)) {
            return DeliveryStepOutcome.SKIPPED;
        }

        // Guard against race with post-finalization attendance edit right before Meta API call
        if (notification.getAttendanceRecordId() != null) {
            Optional<AttendanceRecord> recOpt = attendanceRecordRepository
                    .findByIdAndTenantId(notification.getAttendanceRecordId(), notification.getTenantId());
            if (recOpt.isPresent() && recOpt.get().getStatus() != AttendanceStatus.ABSENT) {
                notification.setStatus(NotificationStatus.CANCELLED);
                notification.setFailureCode("ATTENDANCE_CORRECTED");
                notification.setFailureReason("Cancelled automatically: student is no longer marked ABSENT.");
                notification.setCancelledAt(now);
                notificationRepository.save(notification);
                return DeliveryStepOutcome.CANCELLED;
            }
        }

        int attemptNumber = notification.getRetryCount() + 1;
        WhatsAppGateway.SendResult result = whatsAppGateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                notification.getTenantId(),
                notification.getId(),
                notification.getRecipientPhone(),
                notification.getTemplateName(),
                notification.getLanguageCode(),
                notification.getTemplateParams()
        ));

        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setTenantId(notification.getTenantId());
        attempt.setNotificationId(notification.getId());
        attempt.setAttemptNumber(attemptNumber);
        attempt.setProviderName(PROVIDER_NAME);
        attempt.setHttpStatus(result.httpStatus());
        attempt.setProviderMessageId(result.providerMessageId());
        attempt.setErrorCode(result.errorCode());
        attempt.setErrorMessage(result.errorMessage());
        attempt.setAttemptedAt(now);

        if (result.accepted()) {
            attempt.setOutcome(AttemptOutcome.ACCEPTED);
            attemptRepository.save(attempt);

            notification.setStatus(NotificationStatus.SENT);
            notification.setProviderMessageId(result.providerMessageId());
            notification.setSentAt(now);
            notification.setFailureCode(null);
            notification.setFailureReason(null);
            notificationRepository.save(notification);
            return DeliveryStepOutcome.SENT;
        }

        if (!result.retryable()) {
            attempt.setOutcome(AttemptOutcome.PERMANENT_FAILURE);
            attemptRepository.save(attempt);

            notification.setStatus(NotificationStatus.FAILED);
            notification.setFailureCode(result.errorCode() != null ? result.errorCode() : "PROVIDER_REJECTED");
            notification.setFailureReason(result.errorMessage());
            notificationRepository.save(notification);
            return DeliveryStepOutcome.FAILED;
        }

        attempt.setOutcome(AttemptOutcome.TRANSIENT_FAILURE);
        attemptRepository.save(attempt);

        notification.setRetryCount(attemptNumber);
        if (attemptNumber >= notification.getMaxRetries()) {
            notification.setStatus(NotificationStatus.FAILED);
            notification.setFailureCode("RETRY_EXHAUSTED");
            notification.setFailureReason("Retries exhausted after " + attemptNumber + " attempts ("
                    + result.errorCode() + "): " + result.errorMessage());
            notificationRepository.save(notification);
            return DeliveryStepOutcome.FAILED;
        }

        long backoffSeconds = properties.resolvedBaseDelaySeconds() * (1L << Math.max(attemptNumber - 1, 0));
        Instant nextAttempt = result.retryAfterAt() != null
                ? result.retryAfterAt()
                : now.plusSeconds(backoffSeconds);

        notification.setStatus(NotificationStatus.QUEUED);
        notification.setFailureCode(result.errorCode());
        notification.setFailureReason(result.errorMessage());
        notification.setNextAttemptAt(nextAttempt);
        notificationRepository.save(notification);
        return DeliveryStepOutcome.RETRY_SCHEDULED;
    }

    // --- Webhook Verification & Idempotent Status Ingestion ---

    public boolean verifyWebhookSignature(byte[] rawPayload, String signatureHeader) {
        if (rawPayload == null || !StringUtils.hasText(signatureHeader)
                || !StringUtils.hasText(properties.appSecret())) {
            return false;
        }
        String trimmed = signatureHeader.trim();
        if (!trimmed.startsWith("sha256=")) {
            return false;
        }
        String providedHex = trimmed.substring("sha256=".length()).trim().toLowerCase(Locale.ROOT);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.appSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] computed = mac.doFinal(rawPayload);
            byte[] expectedHexBytes = HexFormat.of().formatHex(computed).getBytes(StandardCharsets.US_ASCII);
            byte[] providedBytes = providedHex.getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expectedHexBytes, providedBytes);
        } catch (Exception ex) {
            return false;
        }
    }

    public boolean verifyChallengeToken(String mode, String verifyToken) {
        return "subscribe".equals(mode)
                && StringUtils.hasText(properties.verifyToken())
                && properties.verifyToken().equals(verifyToken);
    }

    @Transactional
    public NotificationDtos.WebhookProcessingSummary ingestWebhookPayload(byte[] rawPayloadBytes) {
        JsonNode root;
        Map<String, Object> rawMap;
        try {
            root = objectMapper.readTree(rawPayloadBytes);
            rawMap = objectMapper.convertValue(root, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Malformed WhatsApp webhook JSON payload.");
        }

        int totalUpdates = 0;
        int appliedUpdates = 0;
        int duplicateSkipped = 0;
        Instant now = clock.instant();

        JsonNode entries = root.path("entry");
        if (entries.isArray()) {
            for (JsonNode entry : entries) {
                JsonNode changes = entry.path("changes");
                if (!changes.isArray()) continue;
                for (JsonNode change : changes) {
                    JsonNode statuses = change.path("value").path("statuses");
                    if (!statuses.isArray()) continue;
                    for (JsonNode statusNode : statuses) {
                        totalUpdates++;
                        String wamid = statusNode.path("id").asText("");
                        String rawStatus = statusNode.path("status").asText("").toLowerCase(Locale.ROOT);
                        String timestamp = statusNode.path("timestamp").asText("");
                        if (!StringUtils.hasText(wamid) || !StringUtils.hasText(rawStatus)) {
                            continue;
                        }
                        String eventKey = wamid + ":" + rawStatus + ":" + timestamp;

                        if (webhookEventRepository.existsByProviderAndProviderEventKey(PROVIDER_NAME, eventKey)) {
                            duplicateSkipped++;
                            continue;
                        }

                        WebhookEvent we = new WebhookEvent();
                        we.setProvider(PROVIDER_NAME);
                        we.setProviderEventKey(eventKey);
                        we.setProviderMessageId(wamid);
                        we.setEventStatus(rawStatus);
                        we.setSignatureValid(true);
                        we.setRawPayload(rawMap);
                        we.setProcessed(true);
                        we.setProcessedAt(now);

                        try {
                            webhookEventRepository.saveAndFlush(we);
                        } catch (DataIntegrityViolationException ex) {
                            duplicateSkipped++;
                            continue;
                        }

                        if (applyWebhookStatusToNotification(wamid, rawStatus, statusNode, now)) {
                            appliedUpdates++;
                        }
                    }
                }
            }
        }

        return new NotificationDtos.WebhookProcessingSummary(totalUpdates, appliedUpdates, duplicateSkipped);
    }

    // --- Student Profile Communications Tab Port ---

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.CommunicationTabSection buildCommunicationTabForStudent(UUID tenantId, UUID studentId) {
        List<Notification> rows = notificationRepository
                .findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (rows.isEmpty()) {
            return new StudentDtos.CommunicationTabSection("Sprint 6", 0, List.of());
        }
        List<StudentDtos.MapItem> items = rows.stream()
                .limit(25)
                .map(n -> new StudentDtos.MapItem(
                        n.getId().toString(),
                        n.getRenderedMessage() != null ? n.getRenderedMessage() : n.getEventType(),
                        n.getStatus().name() + (n.getFailureCode() != null ? " (" + n.getFailureCode() + ")" : ""),
                        n.getReadAt() != null ? n.getReadAt().toString()
                                : n.getDeliveredAt() != null ? n.getDeliveredAt().toString()
                                : n.getSentAt() != null ? n.getSentAt().toString()
                                : n.getCreatedAt().toString()
                ))
                .toList();

        long sentOrBeyond = rows.stream()
                .filter(n -> n.getStatus() == NotificationStatus.SENT
                        || n.getStatus() == NotificationStatus.DELIVERED
                        || n.getStatus() == NotificationStatus.READ)
                .count();

        return new StudentDtos.CommunicationTabSection("Sprint 6", (int) sentOrBeyond, items);
    }

    // --- Sprint 7 Fee Reminder Dispatch Hook ---

    @Transactional
    public FeeReminderDispatchOutcome sendFeeReminderNotification(
            UUID tenantId,
            UUID studentId,
            String reminderType,
            String invoiceNumber,
            BigDecimal amountDue,
            String currencyCode,
            LocalDate dueDate
    ) {
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, null, "WHATSAPP_DISABLED",
                    "WhatsApp notifications are disabled in Centre Settings."
            );
        }

        ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, studentId);
        if (!guardianRes.eligible()) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, guardianRes.guardianId(),
                    guardianRes.failureCode(), guardianRes.failureReason()
            );
        }

        NotificationTemplate template = ensureFeeReminderTemplate(tenantId);
        if (template.getApprovalStatus() != TemplateApprovalStatus.APPROVED) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, guardianRes.guardianId(),
                    "UNAPPROVED_TEMPLATE",
                    "Fee reminder template '" + template.getCode() + "' is not APPROVED."
            );
        }

        StudentDtos.StudentBrief studentBrief = studentService
                .findStudentBriefsForTenant(tenantId, List.of(studentId))
                .get(studentId);
        String studentName = studentBrief != null ? studentBrief.fullName() : "Student";
        List<String> params = List.of(
                studentName,
                invoiceNumber,
                currencyCode,
                amountDue.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                dueDate != null ? dueDate.toString() : "",
                centre.name()
        );
        return dispatchTemplateNow(
                tenantId, studentId, guardianRes, template,
                EVENT_FEE_REMINDER + "_" + reminderType, params
        );
    }

    @Transactional
    public FeeReminderDispatchOutcome sendDirectStudentWhatsApp(
            UUID tenantId,
            UUID studentId,
            String eventType,
            String templateCode,
            String templateName,
            String bodyTemplate,
            List<String> params
    ) {
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, null, "WHATSAPP_DISABLED",
                    "WhatsApp notifications are disabled in Centre Settings."
            );
        }

        ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, studentId);
        if (!guardianRes.eligible()) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, guardianRes.guardianId(),
                    guardianRes.failureCode(), guardianRes.failureReason()
            );
        }

        NotificationTemplate template = ensureApprovedSystemTemplate(
                tenantId, eventType, templateCode, templateName, bodyTemplate
        );
        if (template.getApprovalStatus() != TemplateApprovalStatus.APPROVED) {
            return new FeeReminderDispatchOutcome(
                    false, false, null, guardianRes.guardianId(),
                    "UNAPPROVED_TEMPLATE",
                    "Notification template '" + template.getCode() + "' is not APPROVED."
            );
        }

        return dispatchTemplateNow(tenantId, studentId, guardianRes, template, eventType, params);
    }

    private FeeReminderDispatchOutcome dispatchTemplateNow(
            UUID tenantId,
            UUID studentId,
            ResolvedGuardianResult guardianRes,
            NotificationTemplate template,
            String fullEventType,
            List<String> params
    ) {
        String rendered = renderBody(template.getBodyTemplate(), params);
        Instant now = clock.instant();

        Notification n = new Notification();
        n.setTenantId(tenantId);
        n.setTemplateId(template.getId());
        n.setStudentId(studentId);
        n.setGuardianId(guardianRes.guardianId());
        n.setChannel("WHATSAPP");
        n.setEventType(fullEventType);
        n.setRecipientPhone(guardianRes.phone());
        n.setTemplateName(template.getProviderTemplateName());
        n.setLanguageCode(template.getLanguageCode());
        n.setTemplateParams(params);
        n.setRenderedMessage(rendered);
        n.setStatus(NotificationStatus.QUEUED);
        n.setMaxRetries(properties.resolvedMaxRetries());
        n.setNextAttemptAt(now);
        Notification saved = notificationRepository.saveAndFlush(n);

        WhatsAppGateway.SendResult result = whatsAppGateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                tenantId, saved.getId(), saved.getRecipientPhone(),
                saved.getTemplateName(), saved.getLanguageCode(), params
        ));

        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setTenantId(tenantId);
        attempt.setNotificationId(saved.getId());
        attempt.setAttemptNumber(1);
        attempt.setProviderName(PROVIDER_NAME);
        attempt.setHttpStatus(result.httpStatus());
        attempt.setProviderMessageId(result.providerMessageId());
        attempt.setErrorCode(result.errorCode());
        attempt.setErrorMessage(result.errorMessage());
        attempt.setAttemptedAt(now);

        if (result.accepted()) {
            attempt.setOutcome(AttemptOutcome.ACCEPTED);
            attemptRepository.save(attempt);
            saved.setStatus(NotificationStatus.SENT);
            saved.setProviderMessageId(result.providerMessageId());
            saved.setSentAt(now);
            notificationRepository.save(saved);
            return new FeeReminderDispatchOutcome(true, true, saved.getId(), guardianRes.guardianId(), null, null);
        }

        attempt.setOutcome(result.retryable() ? AttemptOutcome.TRANSIENT_FAILURE : AttemptOutcome.PERMANENT_FAILURE);
        attemptRepository.save(attempt);
        saved.setStatus(NotificationStatus.FAILED);
        saved.setFailureCode(result.errorCode() != null ? result.errorCode() : "PROVIDER_REJECTED");
        saved.setFailureReason(result.errorMessage());
        notificationRepository.save(saved);
        return new FeeReminderDispatchOutcome(
                true, false, saved.getId(), guardianRes.guardianId(), saved.getFailureCode(), saved.getFailureReason()
        );
    }

    private NotificationTemplate ensureFeeReminderTemplate(UUID tenantId) {
        return ensureApprovedSystemTemplate(
                tenantId,
                EVENT_FEE_REMINDER,
                DEFAULT_FEE_TEMPLATE_CODE,
                "Fee Due & Overdue Reminder",
                "Hello, Fee Reminder for {{1}}: Invoice {{2}} for {{3}} {{4}} is due on {{5}} ({{6}})."
        );
    }

    private NotificationTemplate ensureApprovedSystemTemplate(
            UUID tenantId,
            String eventType,
            String code,
            String name,
            String bodyTemplate
    ) {
        return templateRepository
                .findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                        tenantId, eventType, "en"
                )
                .orElseGet(() -> {
                    NotificationTemplate t = new NotificationTemplate();
                    t.setTenantId(tenantId);
                    t.setCode(code);
                    t.setName(name);
                    t.setProviderTemplateName("tutorflow_" + code.toLowerCase(Locale.ROOT));
                    t.setLanguageCode("en");
                    t.setEventType(eventType);
                    t.setBodyTemplate(bodyTemplate);
                    t.setApprovalStatus(TemplateApprovalStatus.APPROVED);
                    t.setActive(true);
                    return templateRepository.saveAndFlush(t);
                });
    }

    public record FeeReminderDispatchOutcome(
            boolean attempted,
            boolean sent,
            UUID notificationId,
            UUID guardianId,
            String failureCode,
            String failureReason
    ) {
    }

    // --- Private Helpers ---

    private int handleAbsentFinalizedOutbox(OutboxEvent event, UUID tenantId, Map<String, Object> payload) {
        UUID studentId = parseUuid(payload.get("studentId"));
        UUID attendanceRecordId = parseUuid(payload.get("attendanceRecordId"));
        UUID classSessionId = parseUuid(payload.get("classSessionId"));
        UUID batchId = parseUuid(payload.get("batchId"));
        String sessionDate = payload.get("sessionDate") != null ? payload.get("sessionDate").toString() : "";

        if (studentId == null) {
            return 0;
        }

        // Guard: if attendance was corrected from ABSENT before outbox worker ran, never emit alert
        if (attendanceRecordId != null) {
            Optional<AttendanceRecord> recOpt =
                    attendanceRecordRepository.findByIdAndTenantId(attendanceRecordId, tenantId);
            if (recOpt.isPresent() && recOpt.get().getStatus() != AttendanceStatus.ABSENT) {
                return saveDeduplicatedNoGuardianFailure(
                        event, tenantId, studentId, attendanceRecordId, classSessionId,
                        List.of(), NotificationStatus.CANCELLED, "ATTENDANCE_CORRECTED",
                        "Attendance updated before WhatsApp queue creation."
                );
            }
        }

        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            return saveDeduplicatedNoGuardianFailure(
                    event, tenantId, studentId, attendanceRecordId, classSessionId,
                    List.of(), NotificationStatus.CANCELLED, "WHATSAPP_DISABLED",
                    "WhatsApp notifications are disabled in Centre Settings."
            );
        }

        StudentDtos.StudentBrief studentBrief = studentService
                .findStudentBriefsForTenant(tenantId, List.of(studentId))
                .get(studentId);
        String studentName = studentBrief != null ? studentBrief.fullName() : "Student";
        String batchName = batchId != null
                ? batchService.findBatchNamesByIds(tenantId, List.of(batchId)).getOrDefault(batchId, "Class Batch")
                : "Class Batch";
        List<String> params = List.of(studentName, batchName, sessionDate, centre.name());

        ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, studentId);
        if (!guardianRes.eligible()) {
            if (guardianRes.guardianId() == null) {
                return saveDeduplicatedNoGuardianFailure(
                        event, tenantId, studentId, attendanceRecordId, classSessionId,
                        params, NotificationStatus.FAILED, guardianRes.failureCode(), guardianRes.failureReason()
                );
            }
            return saveDeduplicatedGuardianNotification(
                    event, tenantId, null, studentId, guardianRes.guardianId(), attendanceRecordId,
                    classSessionId, guardianRes.phone(), null, guardianRes.languageCode(),
                    params, null, NotificationStatus.FAILED,
                    guardianRes.failureCode(), guardianRes.failureReason()
            );
        }

        ResolvedTemplateResult templateRes =
                resolveApprovedTemplate(tenantId, EVENT_ABSENT_FINALIZED, guardianRes.languageCode());
        if (!templateRes.approved()) {
            return saveDeduplicatedGuardianNotification(
                    event, tenantId, templateRes.template() != null ? templateRes.template().getId() : null,
                    studentId, guardianRes.guardianId(), attendanceRecordId, classSessionId,
                    guardianRes.phone(),
                    templateRes.template() != null ? templateRes.template().getProviderTemplateName() : DEFAULT_TEMPLATE_CODE,
                    guardianRes.languageCode(),
                    params, null, NotificationStatus.FAILED,
                    "UNAPPROVED_TEMPLATE", templateRes.failureReason()
            );
        }

        NotificationTemplate template = templateRes.template();
        String rendered = renderBody(template.getBodyTemplate(), params);
        return saveDeduplicatedGuardianNotification(
                event, tenantId, template.getId(), studentId, guardianRes.guardianId(),
                attendanceRecordId, classSessionId, guardianRes.phone(),
                template.getProviderTemplateName(), template.getLanguageCode(),
                params, rendered, NotificationStatus.QUEUED, null, null
        );
    }

    private int handleAbsentSupersededOutbox(UUID tenantId, Map<String, Object> payload) {
        UUID attendanceRecordId = parseUuid(payload.get("attendanceRecordId"));
        if (attendanceRecordId == null) {
            return 0;
        }
        Instant now = clock.instant();
        List<Notification> related = notificationRepository.findByTenantIdAndAttendanceRecordId(
                tenantId, attendanceRecordId
        );
        int cancelledCount = 0;
        for (Notification n : related) {
            if (n.getStatus() == NotificationStatus.PENDING || n.getStatus() == NotificationStatus.QUEUED) {
                n.setStatus(NotificationStatus.CANCELLED);
                n.setFailureCode("ATTENDANCE_CORRECTED");
                n.setFailureReason("Absent alert cancelled after attendance correction.");
                n.setCancelledAt(now);
                notificationRepository.save(n);
                cancelledCount++;
            }
        }
        return cancelledCount;
    }

    private int saveDeduplicatedNoGuardianFailure(
            OutboxEvent event,
            UUID tenantId,
            UUID studentId,
            UUID attendanceRecordId,
            UUID classSessionId,
            List<String> params,
            NotificationStatus status,
            String failureCode,
            String failureReason
    ) {
        if (notificationRepository.existsBySourceOutboxEventIdAndGuardianIdIsNull(event.getId())) {
            return 0;
        }
        Notification n = buildBaseNotification(event, tenantId, null, studentId, null,
                attendanceRecordId, classSessionId, null, null, "en", params, null, status, failureCode, failureReason);
        try {
            notificationRepository.saveAndFlush(n);
            return 1;
        } catch (DataIntegrityViolationException ignored) {
            return 0;
        }
    }

    private int saveDeduplicatedGuardianNotification(
            OutboxEvent event,
            UUID tenantId,
            UUID templateId,
            UUID studentId,
            UUID guardianId,
            UUID attendanceRecordId,
            UUID classSessionId,
            String phone,
            String templateName,
            String languageCode,
            List<String> params,
            String rendered,
            NotificationStatus status,
            String failureCode,
            String failureReason
    ) {
        if (notificationRepository.existsBySourceOutboxEventIdAndGuardianId(event.getId(), guardianId)) {
            return 0;
        }
        Notification n = buildBaseNotification(event, tenantId, templateId, studentId, guardianId,
                attendanceRecordId, classSessionId, phone, templateName, languageCode, params, rendered,
                status, failureCode, failureReason);
        try {
            notificationRepository.saveAndFlush(n);
            return 1;
        } catch (DataIntegrityViolationException ignored) {
            return 0;
        }
    }

    private Notification buildBaseNotification(
            OutboxEvent event,
            UUID tenantId,
            UUID templateId,
            UUID studentId,
            UUID guardianId,
            UUID attendanceRecordId,
            UUID classSessionId,
            String phone,
            String templateName,
            String languageCode,
            List<String> params,
            String rendered,
            NotificationStatus status,
            String failureCode,
            String failureReason
    ) {
        Instant now = clock.instant();
        Notification n = new Notification();
        n.setTenantId(tenantId);
        n.setTemplateId(templateId);
        n.setStudentId(studentId);
        n.setGuardianId(guardianId);
        n.setAttendanceRecordId(attendanceRecordId);
        n.setClassSessionId(classSessionId);
        n.setSourceOutboxEventId(event.getId());
        n.setChannel("WHATSAPP");
        n.setEventType(EVENT_ABSENT_FINALIZED);
        n.setRecipientPhone(phone);
        n.setTemplateName(templateName);
        n.setLanguageCode(languageCode != null ? languageCode : "en");
        n.setTemplateParams(params);
        n.setRenderedMessage(rendered);
        n.setStatus(status);
        n.setFailureCode(failureCode);
        n.setFailureReason(failureReason);
        n.setMaxRetries(properties.resolvedMaxRetries());
        n.setNextAttemptAt(status == NotificationStatus.QUEUED ? now : null);
        if (status == NotificationStatus.CANCELLED) {
            n.setCancelledAt(now);
        }
        return n;
    }

    private ResolvedGuardianResult resolveGuardianTarget(UUID tenantId, UUID studentId) {
        List<GuardianService.GuardianMessagingTarget> targets =
                guardianService.findMessagingTargetsForStudent(tenantId, studentId);
        if (targets.isEmpty()) {
            return new ResolvedGuardianResult(
                    false, null, null, "en", "NO_ELIGIBLE_GUARDIAN",
                    "No guardian is linked to this student."
            );
        }

        // First look for primary or fallback eligible guardian satisfying ALL rules cleanly
        for (GuardianService.GuardianMessagingTarget t : targets) {
            if (t.status() == GuardianStatus.ACTIVE
                    && t.receivesNotifications()
                    && t.whatsappEnabled()
                    && t.consentStatus() == GuardianConsentStatus.OPTED_IN) {
                String rawPhone = StringUtils.hasText(t.whatsappNumber()) ? t.whatsappNumber() : t.primaryPhone();
                Optional<String> validPhone = PhoneValidator.tryNormalize(rawPhone);
                if (validPhone.isPresent()) {
                    return new ResolvedGuardianResult(
                            true, t.guardianId(), validPhone.get(),
                            StringUtils.hasText(t.preferredLanguage()) ? t.preferredLanguage() : "en",
                            null, null
                    );
                }
            }
        }

        // Classify exact failure code from highest-priority linked guardian
        GuardianService.GuardianMessagingTarget top = targets.getFirst();
        String rawPhone = StringUtils.hasText(top.whatsappNumber()) ? top.whatsappNumber() : top.primaryPhone();
        String lang = StringUtils.hasText(top.preferredLanguage()) ? top.preferredLanguage() : "en";

        if (top.status() != GuardianStatus.ACTIVE || !top.receivesNotifications()) {
            return new ResolvedGuardianResult(
                    false, top.guardianId(), rawPhone, lang, "NO_ELIGIBLE_GUARDIAN",
                    "Primary guardian notifications are disabled or inactive."
            );
        }
        if (top.consentStatus() != GuardianConsentStatus.OPTED_IN) {
            return new ResolvedGuardianResult(
                    false, top.guardianId(), rawPhone, lang, "NO_CONSENT",
                    "Guardian consent status is " + top.consentStatus() + " (must be OPTED_IN)."
            );
        }
        if (!top.whatsappEnabled()) {
            return new ResolvedGuardianResult(
                    false, top.guardianId(), rawPhone, lang, "NO_WHATSAPP_ACCOUNT",
                    "Guardian does not have WhatsApp enabled."
            );
        }
        return new ResolvedGuardianResult(
                false, top.guardianId(), rawPhone, lang, "INVALID_PHONE",
                "Guardian WhatsApp phone number '" + rawPhone + "' is not a valid 8-15 digit phone."
        );
    }

    private ResolvedTemplateResult resolveApprovedTemplate(UUID tenantId, String eventType, String lang) {
        ensureDefaultAbsentTemplateIfEmpty(tenantId);
        Optional<NotificationTemplate> langMatch = templateRepository
                .findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                        tenantId, eventType, lang
                );
        if (langMatch.isPresent()) {
            NotificationTemplate t = langMatch.get();
            if (t.getApprovalStatus() == TemplateApprovalStatus.APPROVED) {
                return new ResolvedTemplateResult(true, t, null);
            }
            return new ResolvedTemplateResult(
                    false, t,
                    "WhatsApp template '" + t.getCode() + "' is " + t.getApprovalStatus() + " (not APPROVED)."
            );
        }

        Optional<NotificationTemplate> approvedAny = templateRepository
                .findFirstByTenantIdAndEventTypeAndApprovalStatusAndActiveTrueOrderByUpdatedAtDesc(
                        tenantId, eventType, TemplateApprovalStatus.APPROVED
                );
        if (approvedAny.isPresent()) {
            return new ResolvedTemplateResult(true, approvedAny.get(), null);
        }

        return new ResolvedTemplateResult(
                false, null,
                "No active APPROVED WhatsApp template is configured for event " + eventType + "."
        );
    }

    private void ensureDefaultAbsentTemplateIfEmpty(UUID tenantId) {
        if (templateRepository.existsByTenantIdAndCodeIgnoreCaseAndLanguageCode(
                tenantId, DEFAULT_TEMPLATE_CODE, "en")) {
            return;
        }
        NotificationTemplate def = new NotificationTemplate();
        def.setTenantId(tenantId);
        def.setCode(DEFAULT_TEMPLATE_CODE);
        def.setName("Absent Attendance Alert");
        def.setProviderTemplateName("tutorflow_absent_alert");
        def.setLanguageCode("en");
        def.setEventType(EVENT_ABSENT_FINALIZED);
        def.setBodyTemplate("Hello, {{1}} was marked absent for {{2}} on {{3}} ({{4}}).");
        def.setApprovalStatus(TemplateApprovalStatus.APPROVED);
        def.setActive(true);
        try {
            templateRepository.saveAndFlush(def);
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent first-request creation safe
        }
    }

    private boolean applyWebhookStatusToNotification(
            String providerMessageId,
            String rawStatus,
            JsonNode statusNode,
            Instant now
    ) {
        Optional<Notification> notifOpt = notificationRepository.findByProviderMessageId(providerMessageId);
        if (notifOpt.isEmpty()) {
            return false;
        }
        Notification n = notifOpt.get();
        NotificationStatus current = n.getStatus();

        return switch (rawStatus) {
            case "sent" -> {
                if (current == NotificationStatus.PENDING || current == NotificationStatus.QUEUED) {
                    n.setStatus(NotificationStatus.SENT);
                    if (n.getSentAt() == null) n.setSentAt(now);
                    notificationRepository.save(n);
                    yield true;
                }
                yield false;
            }
            case "delivered" -> {
                if (current != NotificationStatus.READ && current != NotificationStatus.DELIVERED
                        && current != NotificationStatus.CANCELLED) {
                    n.setStatus(NotificationStatus.DELIVERED);
                    if (n.getDeliveredAt() == null) n.setDeliveredAt(now);
                    notificationRepository.save(n);
                    yield true;
                }
                yield false;
            }
            case "read" -> {
                if (current != NotificationStatus.READ && current != NotificationStatus.CANCELLED) {
                    n.setStatus(NotificationStatus.READ);
                    if (n.getDeliveredAt() == null) n.setDeliveredAt(now);
                    if (n.getReadAt() == null) n.setReadAt(now);
                    notificationRepository.save(n);
                    yield true;
                }
                yield false;
            }
            case "failed" -> {
                if (current != NotificationStatus.CANCELLED && current != NotificationStatus.READ) {
                    String errTitle = "PROVIDER_WEBHOOK_FAILED";
                    String errDetail = "Delivery failed according to provider webhook.";
                    JsonNode errs = statusNode.path("errors");
                    if (errs.isArray() && !errs.isEmpty()) {
                        errTitle = String.valueOf(errs.get(0).path("code").asText(errTitle));
                        errDetail = errs.get(0).path("title").asText(
                                errs.get(0).path("message").asText(errDetail)
                        );
                    }
                    n.setStatus(NotificationStatus.FAILED);
                    n.setFailureCode(errTitle);
                    n.setFailureReason(errDetail);
                    notificationRepository.save(n);
                    yield true;
                }
                yield false;
            }
            default -> false;
        };
    }

    private List<NotificationDtoProjection> hydrateNotifications(UUID tenantId, List<Notification> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = rows.stream().map(Notification::getStudentId).collect(Collectors.toSet());
        Set<UUID> notificationIds = rows.stream().map(Notification::getId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> studentMap = studentService.findStudentBriefsForTenant(tenantId, studentIds);

        Map<UUID, List<NotificationDtos.AttemptDto>> attemptsByNotif = attemptRepository
                .findByTenantIdAndNotificationIdInOrderByAttemptNumberDesc(tenantId, notificationIds)
                .stream()
                .collect(Collectors.groupingBy(
                        NotificationAttempt::getNotificationId,
                        Collectors.mapping(NotificationDtos.AttemptDto::from, Collectors.toList())
                ));

        // Load guardian names via GuardianService messaging lookups
        Map<UUID, String> guardianNames = new LinkedHashMap<>();
        for (UUID sId : studentIds) {
            for (GuardianService.GuardianMessagingTarget t : guardianService.findMessagingTargetsForStudent(tenantId, sId)) {
                guardianNames.put(t.guardianId(), t.fullName());
            }
        }

        List<NotificationDtoProjection> result = new ArrayList<>(rows.size());
        for (Notification n : rows) {
            StudentDtos.StudentBrief sb = studentMap.get(n.getStudentId());
            String sName = sb != null ? sb.fullName() : "Student";
            String gName = n.getGuardianId() != null
                    ? guardianNames.getOrDefault(n.getGuardianId(), "Guardian")
                    : null;
            result.add(new NotificationDtoProjection(NotificationDtos.NotificationDto.from(
                    n, sName, gName, attemptsByNotif.getOrDefault(n.getId(), List.of())
            )));
        }
        return result;
    }

    private static String renderBody(String template, List<String> params) {
        String rendered = template;
        for (int i = 0; i < params.size(); i++) {
            String placeholder = "{{" + (i + 1) + "}}";
            rendered = rendered.replace(placeholder, params.get(i) != null ? params.get(i) : "");
        }
        return rendered;
    }

    private static UUID parseUuid(Object raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw.toString());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private record NotificationDtoProjection(NotificationDtos.NotificationDto dto) {
    }

    private record ResolvedGuardianResult(
            boolean eligible,
            UUID guardianId,
            String phone,
            String languageCode,
            String failureCode,
            String failureReason
    ) {
    }

    private record ResolvedTemplateResult(
            boolean approved,
            NotificationTemplate template,
            String failureReason
    ) {
    }

    public record OutboxConsumeOutcome(int created, int cancelled) {
    }

    public enum DeliveryStepOutcome {
        SENT, FAILED, RETRY_SCHEDULED, CANCELLED, SKIPPED
    }

    public record CreateTemplateCommand(
            String code,
            String name,
            String providerTemplateName,
            String languageCode,
            String eventType,
            String bodyTemplate,
            TemplateApprovalStatus approvalStatus,
            Boolean active
    ) {
    }

    public record UpdateTemplateCommand(
            String name,
            String providerTemplateName,
            String bodyTemplate,
            TemplateApprovalStatus approvalStatus,
            Boolean active
    ) {
    }
}
