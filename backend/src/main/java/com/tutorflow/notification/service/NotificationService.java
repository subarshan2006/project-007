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
    public static final String EVENT_WHATSAPP_NOTIFICATION_REQUESTED = "WHATSAPP_NOTIFICATION_REQUESTED";
    public static final String EVENT_FEE_REMINDER = "FEE_REMINDER";
    public static final String EVENT_FEE_REMINDER_UPCOMING = "FEE_REMINDER_UPCOMING";
    public static final String EVENT_FEE_REMINDER_DUE_DATE = "FEE_REMINDER_DUE_DATE";
    public static final String EVENT_FEE_REMINDER_OVERDUE = "FEE_REMINDER_OVERDUE";
    public static final String EVENT_ACADEMIC_REMARK = "ACADEMIC_REMARK";
    public static final String EVENT_ANNOUNCEMENT = "ANNOUNCEMENT";
    public static final String EVENT_PAYMENT_CONFIRMATION = "PAYMENT_CONFIRMATION";
    public static final String EVENT_TEST_RESULT_PUBLISHED = "TEST_RESULT_PUBLISHED";
    public static final String EVENT_MANUAL_STUDENT_MESSAGE = "MANUAL_STUDENT_MESSAGE";
    public static final String EVENT_SESSION_UPDATE = "SESSION_UPDATE";
    public static final String DEFAULT_FEE_TEMPLATE_CODE = "FEE_REMINDER_V1";
    private static final String DEFAULT_TEMPLATE_CODE = "ABSENT_ALERT_V1";
    private static final String LANG_TAMIL = "ta";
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
    private final List<NotificationPreDispatchGuard> preDispatchGuards;
    private final TamilTranslationService tamilTranslationService;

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
            Clock clock,
            List<NotificationPreDispatchGuard> preDispatchGuards,
            TamilTranslationService tamilTranslationService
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
        this.preDispatchGuards = preDispatchGuards != null ? preDispatchGuards : List.of();
        this.tamilTranslationService = tamilTranslationService;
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
        return getDeliveryDashboard(statusFilter, studentId, null, page, size);
    }

    @Transactional(readOnly = true)
    public NotificationDtos.DeliveryDashboardResponse getDeliveryDashboard(
            NotificationStatus statusFilter,
            UUID studentId,
            String eventTypeFilter,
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
            if (StringUtils.hasText(eventTypeFilter)) {
                String normalized = eventTypeFilter.trim().toUpperCase(Locale.ROOT);
                predicates.add(cb.or(
                        cb.equal(root.get("eventType"), normalized),
                        cb.like(root.get("eventType"), normalized + "_%")
                ));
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

        // Re-evaluate pre-dispatch business guards, guardian & template eligibility across all event types
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Centre not found."));
        if (!centre.whatsappEnabled()) {
            throw new ApiException(ErrorCode.CONFLICT, "WhatsApp notifications are disabled for this centre.");
        }

        if (n.getAttendanceRecordId() != null && EVENT_ABSENT_FINALIZED.equals(n.getEventType())) {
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
        } else {
            Optional<FailureDetail> guardCancel = evaluatePreDispatchGuards(
                    tenantId, n.getEventType(), n.getReferenceType(), n.getReferenceId()
            );
            if (guardCancel.isPresent()) {
                n.setStatus(NotificationStatus.CANCELLED);
                n.setFailureCode(guardCancel.get().code());
                n.setFailureReason(guardCancel.get().reason());
                n.setCancelledAt(clock.instant());
                notificationRepository.save(n);
                return hydrateNotifications(tenantId, List.of(n)).getFirst().dto();
            }
        }

        ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, n.getStudentId());
        if (!guardianRes.eligible()) {
            throw new ApiException(ErrorCode.CONFLICT, guardianRes.failureReason());
        }
        ResolvedTemplateResult templateRes = resolveApprovedTemplateForRetry(
                tenantId, n.getEventType(), guardianRes.languageCode()
        );
        if (!templateRes.approved()) {
            throw new ApiException(ErrorCode.CONFLICT, templateRes.failureReason());
        }
        n.setGuardianId(guardianRes.guardianId());
        n.setRecipientPhone(guardianRes.phone());
        n.setTemplateId(templateRes.template().getId());
        n.setTemplateName(templateRes.template().getProviderTemplateName());
        n.setLanguageCode(templateRes.template().getLanguageCode());
        n.setRenderedMessage(renderBody(templateRes.template().getBodyTemplate(), n.getTemplateParams()));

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

        if (EVENT_WHATSAPP_NOTIFICATION_REQUESTED.equals(event.getEventType())) {
            OutboxConsumeOutcome outcome = handleGenericWhatsAppOutbox(event, tenantId, payload);
            event.setStatus(OutboxStatus.DISPATCHED);
            outboxEventRepository.save(event);
            return outcome;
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

        // Guard against race with post-finalization edits or settled business state right before Meta API call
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
        } else {
            Optional<FailureDetail> guardCancel = evaluatePreDispatchGuards(
                    notification.getTenantId(),
                    notification.getEventType(),
                    notification.getReferenceType(),
                    notification.getReferenceId()
            );
            if (guardCancel.isPresent()) {
                notification.setStatus(NotificationStatus.CANCELLED);
                notification.setFailureCode(guardCancel.get().code());
                notification.setFailureReason(guardCancel.get().reason());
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
                notification.getTemplateParams(),
                notification.getRenderedMessage()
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

    // --- Unified Outbox Enqueueing (Sprints 7, 9, 11+) ---

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueueStudentWhatsApp(EnqueueWhatsAppCommand cmd) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("studentId", cmd.studentId().toString());
        payload.put("eventType", cmd.eventType());
        payload.put("templateEventType", StringUtils.hasText(cmd.templateEventType())
                ? cmd.templateEventType()
                : resolveTemplateFamily(cmd.eventType()));
        payload.put("defaultTemplateCode", cmd.defaultTemplateCode());
        payload.put("defaultTemplateName", cmd.defaultTemplateName());
        payload.put("defaultBodyTemplate", cmd.defaultBodyTemplate());
        payload.put("params", cmd.params() != null ? cmd.params() : List.of());
        if (cmd.tamilParams() != null && !cmd.tamilParams().isEmpty()) {
            payload.put("tamilParams", cmd.tamilParams());
        }
        if (StringUtils.hasText(cmd.referenceType())) {
            payload.put("referenceType", cmd.referenceType());
        }
        if (cmd.referenceId() != null) {
            payload.put("referenceId", cmd.referenceId().toString());
        }
        String aggType = StringUtils.hasText(cmd.referenceType()) ? cmd.referenceType() : "STUDENT";
        String aggId = (cmd.referenceId() != null ? cmd.referenceId() : cmd.studentId()).toString();
        return auditRecorder.enqueueOutboxEvent(
                cmd.tenantId(),
                aggType,
                aggId,
                EVENT_WHATSAPP_NOTIFICATION_REQUESTED,
                payload
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueueFeeReminderOutbox(
            UUID tenantId,
            UUID studentId,
            UUID invoiceId,
            String reminderType,
            String invoiceNumber,
            BigDecimal amountDue,
            String currencyCode,
            LocalDate dueDate,
            String centreName
    ) {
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
                centreName
        );
        String stage = reminderType != null ? reminderType.trim().toUpperCase(Locale.ROOT) : "UPCOMING";
        String stageEventType = EVENT_FEE_REMINDER + "_" + stage;
        FeeReminderStageSpec spec = resolveFeeReminderSpec(stage);
        return enqueueStudentWhatsApp(new EnqueueWhatsAppCommand(
                tenantId,
                studentId,
                stageEventType,
                stageEventType,
                spec.templateCode(),
                spec.templateName(),
                spec.defaultEnglishBody(),
                params,
                "FEE_INVOICE",
                invoiceId
        ));
    }

    private static FeeReminderStageSpec resolveFeeReminderSpec(String stage) {
        return switch (stage) {
            case "UPCOMING" -> new FeeReminderStageSpec(
                    "FEE_REMINDER_UPCOMING_V1",
                    "Fee Upcoming Reminder (2 Days Early)",
                    "Hello, Reminder for {{1}}: Monthly fee invoice {{2}} of {{3}} {{4}} is due in 2 days on {{5}} ({{6}})."
            );
            case "DUE_DATE" -> new FeeReminderStageSpec(
                    "FEE_REMINDER_DUE_DATE_V1",
                    "Fee Paying Day Reminder",
                    "Hello, Fee Paying Day for {{1}}: Today ({{5}}) is the due date for invoice {{2}} of {{3}} {{4}}. Please pay today ({{6}})."
            );
            case "OVERDUE" -> new FeeReminderStageSpec(
                    "FEE_REMINDER_OVERDUE_V1",
                    "Fee Overdue Notice",
                    "Hello, Overdue Fee Notice for {{1}}: Invoice {{2}} of {{3}} {{4}} was due on {{5}} and is now overdue. Please pay at the earliest ({{6}})."
            );
            default -> new FeeReminderStageSpec(
                    DEFAULT_FEE_TEMPLATE_CODE,
                    "Fee Due & Overdue Reminder",
                    "Hello, Fee Reminder for {{1}}: Invoice {{2}} for {{3}} {{4}} is due on {{5}} ({{6}})."
            );
        };
    }

    private record FeeReminderStageSpec(String templateCode, String templateName, String defaultEnglishBody) {
    }

    @Transactional
    public List<UUID> enqueueManualStudentMessages(List<UUID> studentIds, String rawMessage) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (studentIds == null || studentIds.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Select at least one student.");
        }
        if (!StringUtils.hasText(rawMessage)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Message body is required.");
        }

        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "WhatsApp automation is disabled. Enable it before queueing student messages."
            );
        }

        List<UUID> uniqueIds = studentIds.stream()
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (uniqueIds.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Select at least one valid student.");
        }

        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, uniqueIds);
        for (UUID studentId : uniqueIds) {
            if (!briefs.containsKey(studentId)) {
                throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found in this centre.");
            }
        }

        String templateText = rawMessage.trim();
        String centreName = centre.name();
        List<UUID> outboxIds = new ArrayList<>(uniqueIds.size());

        for (UUID studentId : uniqueIds) {
            StudentDtos.StudentBrief brief = briefs.get(studentId);
            String studentName = brief != null ? brief.fullName() : "Student";
            String guardianName = resolvePreferredGuardianDisplayName(tenantId, studentId);
            String personalized = personalizeStudentMessage(templateText, studentName, guardianName, centreName);

            UUID outboxId = enqueueStudentWhatsApp(new EnqueueWhatsAppCommand(
                    tenantId,
                    studentId,
                    EVENT_MANUAL_STUDENT_MESSAGE,
                    EVENT_MANUAL_STUDENT_MESSAGE,
                    "MANUAL_STUDENT_MESSAGE_V1",
                    "Direct Student Parent Message",
                    "{{1}}",
                    List.of(personalized),
                    "STUDENT_DIRECT",
                    studentId
            ));
            outboxIds.add(outboxId);
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "MANUAL_WHATSAPP_MESSAGES_QUEUED",
                "NOTIFICATION",
                tenantId.toString(),
                null,
                Map.of("studentCount", uniqueIds.size())
        );
        return outboxIds;
    }

    private String resolvePreferredGuardianDisplayName(UUID tenantId, UUID studentId) {
        List<GuardianService.GuardianMessagingTarget> targets =
                guardianService.findMessagingTargetsForStudent(tenantId, studentId);
        if (targets.isEmpty()) {
            return "Parent";
        }
        for (GuardianService.GuardianMessagingTarget t : targets) {
            if (t.status() == GuardianStatus.ACTIVE
                    && t.receivesNotifications()
                    && t.whatsappEnabled()
                    && t.consentStatus() == GuardianConsentStatus.OPTED_IN) {
                return t.fullName();
            }
        }
        return targets.getFirst().fullName();
    }

    private static String personalizeStudentMessage(
            String template,
            String studentName,
            String guardianName,
            String centreName
    ) {
        return template
                .replace("{{student}}", studentName)
                .replace("{{STUDENT}}", studentName)
                .replace("{{guardian}}", guardianName)
                .replace("{{GUARDIAN}}", guardianName)
                .replace("{{centre}}", centreName)
                .replace("{{CENTRE}}", centreName);
    }

    private NotificationTemplate ensureApprovedSystemTemplate(
            UUID tenantId,
            String eventType,
            String code,
            String name,
            String bodyTemplate
    ) {
        return ensureApprovedSystemTemplate(tenantId, eventType, code, name, bodyTemplate, "en");
    }

    private NotificationTemplate ensureApprovedSystemTemplate(
            UUID tenantId,
            String eventType,
            String code,
            String name,
            String bodyTemplate,
            String languageCode
    ) {
        String lang = StringUtils.hasText(languageCode) ? languageCode.trim().toLowerCase(Locale.ROOT) : "en";
        String family = resolveTemplateFamily(eventType);
        Optional<NotificationTemplate> existingByEvent = templateRepository
                .findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                        tenantId, eventType, lang
                );
        if (existingByEvent.isPresent()) {
            return existingByEvent.get();
        }
        if (!family.equals(eventType)) {
            Optional<NotificationTemplate> existingByFamily = templateRepository
                    .findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                            tenantId, family, lang
                    );
            if (existingByFamily.isPresent()) {
                return existingByFamily.get();
            }
        }
        Optional<NotificationTemplate> existingByCode = templateRepository
                .findByTenantIdAndCodeIgnoreCaseAndLanguageCode(tenantId, code, lang);
        if (existingByCode.isPresent()) {
            return existingByCode.get();
        }

        NotificationTemplate t = new NotificationTemplate();
        t.setTenantId(tenantId);
        t.setCode(code);
        t.setName(name);
        t.setProviderTemplateName("tutorflow_" + code.toLowerCase(Locale.ROOT));
        t.setLanguageCode(lang);
        t.setEventType(eventType);
        t.setBodyTemplate(bodyTemplate);
        t.setApprovalStatus(TemplateApprovalStatus.APPROVED);
        t.setActive(true);
        try {
            return templateRepository.saveAndFlush(t);
        } catch (DataIntegrityViolationException ex) {
            return templateRepository.findByTenantIdAndCodeIgnoreCaseAndLanguageCode(tenantId, code, lang)
                    .orElseThrow(() -> ex);
        }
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

    public record EnqueueWhatsAppCommand(
            UUID tenantId,
            UUID studentId,
            String eventType,
            String templateEventType,
            String defaultTemplateCode,
            String defaultTemplateName,
            String defaultBodyTemplate,
            List<String> params,
            List<String> tamilParams,
            String referenceType,
            UUID referenceId
    ) {
        public EnqueueWhatsAppCommand(
                UUID tenantId,
                UUID studentId,
                String eventType,
                String templateEventType,
                String defaultTemplateCode,
                String defaultTemplateName,
                String defaultBodyTemplate,
                List<String> params,
                String referenceType,
                UUID referenceId
        ) {
            this(tenantId, studentId, eventType, templateEventType, defaultTemplateCode,
                    defaultTemplateName, defaultBodyTemplate, params, null, referenceType, referenceId);
        }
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
                        event, tenantId, studentId, EVENT_ABSENT_FINALIZED,
                        attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
                        List.of(), NotificationStatus.CANCELLED, "ATTENDANCE_CORRECTED",
                        "Attendance updated before WhatsApp queue creation."
                );
            }
        }

        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            return saveDeduplicatedNoGuardianFailure(
                    event, tenantId, studentId, EVENT_ABSENT_FINALIZED,
                    attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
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
                        event, tenantId, studentId, EVENT_ABSENT_FINALIZED,
                        attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
                        params, NotificationStatus.FAILED, guardianRes.failureCode(), guardianRes.failureReason()
                );
            }
            return saveDeduplicatedGuardianNotification(
                    event, tenantId, null, studentId, guardianRes.guardianId(), EVENT_ABSENT_FINALIZED,
                    attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
                    guardianRes.phone(), null, guardianRes.languageCode(),
                    params, null, NotificationStatus.FAILED,
                    guardianRes.failureCode(), guardianRes.failureReason()
            );
        }

        ResolvedTemplateResult templateRes =
                resolveApprovedTemplate(tenantId, EVENT_ABSENT_FINALIZED, guardianRes.languageCode());
        if (!templateRes.approved()) {
            return saveDeduplicatedGuardianNotification(
                    event, tenantId, templateRes.template() != null ? templateRes.template().getId() : null,
                    studentId, guardianRes.guardianId(), EVENT_ABSENT_FINALIZED,
                    attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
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
                event, tenantId, template.getId(), studentId, guardianRes.guardianId(), EVENT_ABSENT_FINALIZED,
                attendanceRecordId, classSessionId, "ATTENDANCE_RECORD", attendanceRecordId,
                guardianRes.phone(), template.getProviderTemplateName(), template.getLanguageCode(),
                params, rendered, NotificationStatus.QUEUED, null, null
        );
    }

    private OutboxConsumeOutcome handleGenericWhatsAppOutbox(
            OutboxEvent event,
            UUID tenantId,
            Map<String, Object> payload
    ) {
        UUID studentId = parseUuid(payload.get("studentId"));
        String eventType = payload.get("eventType") != null ? payload.get("eventType").toString() : "GENERIC_ALERT";
        String templateEventType = payload.get("templateEventType") != null
                ? payload.get("templateEventType").toString()
                : resolveTemplateFamily(eventType);
        String defaultTemplateCode = payload.get("defaultTemplateCode") != null
                ? payload.get("defaultTemplateCode").toString()
                : null;
        String defaultTemplateName = payload.get("defaultTemplateName") != null
                ? payload.get("defaultTemplateName").toString()
                : null;
        String defaultBodyTemplate = payload.get("defaultBodyTemplate") != null
                ? payload.get("defaultBodyTemplate").toString()
                : null;
        String referenceType = payload.get("referenceType") != null ? payload.get("referenceType").toString() : null;
        UUID referenceId = parseUuid(payload.get("referenceId"));
        List<String> params = extractStringList(payload.get("params"));
        List<String> tamilParams = extractStringList(payload.get("tamilParams"));

        if (studentId == null) {
            return new OutboxConsumeOutcome(0, 0);
        }

        Optional<FailureDetail> guardCancel = evaluatePreDispatchGuards(
                tenantId, eventType, referenceType, referenceId
        );
        if (guardCancel.isPresent()) {
            int created = saveDeduplicatedNoGuardianFailure(
                    event, tenantId, studentId, eventType,
                    null, null, referenceType, referenceId,
                    params, NotificationStatus.CANCELLED, guardCancel.get().code(), guardCancel.get().reason()
            );
            return new OutboxConsumeOutcome(0, created);
        }

        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null || !centre.whatsappEnabled()) {
            int created = saveDeduplicatedNoGuardianFailure(
                    event, tenantId, studentId, eventType,
                    null, null, referenceType, referenceId,
                    params, NotificationStatus.CANCELLED, "WHATSAPP_DISABLED",
                    "WhatsApp notifications are disabled in Centre Settings."
            );
            return new OutboxConsumeOutcome(0, created);
        }

        ResolvedGuardianResult guardianRes = resolveGuardianTarget(tenantId, studentId);
        if (!guardianRes.eligible()) {
            if (guardianRes.guardianId() == null) {
                int created = saveDeduplicatedNoGuardianFailure(
                        event, tenantId, studentId, eventType,
                        null, null, referenceType, referenceId,
                        params, NotificationStatus.FAILED, guardianRes.failureCode(), guardianRes.failureReason()
                );
                return new OutboxConsumeOutcome(created, 0);
            }
            int created = saveDeduplicatedGuardianNotification(
                    event, tenantId, null, studentId, guardianRes.guardianId(), eventType,
                    null, null, referenceType, referenceId,
                    guardianRes.phone(), null, guardianRes.languageCode(),
                    params, null, NotificationStatus.FAILED,
                    guardianRes.failureCode(), guardianRes.failureReason()
            );
            return new OutboxConsumeOutcome(created, 0);
        }

        ResolvedTemplateResult templateRes = resolveApprovedTemplateWithDefaults(
                tenantId,
                eventType,
                templateEventType,
                defaultTemplateCode,
                defaultTemplateName,
                defaultBodyTemplate,
                guardianRes.languageCode()
        );
        if (!templateRes.approved()) {
            int created = saveDeduplicatedGuardianNotification(
                    event, tenantId, templateRes.template() != null ? templateRes.template().getId() : null,
                    studentId, guardianRes.guardianId(), eventType,
                    null, null, referenceType, referenceId,
                    guardianRes.phone(),
                    templateRes.template() != null ? templateRes.template().getProviderTemplateName() : defaultTemplateCode,
                    guardianRes.languageCode(),
                    params, null, NotificationStatus.FAILED,
                    "UNAPPROVED_TEMPLATE", templateRes.failureReason()
            );
            return new OutboxConsumeOutcome(created, 0);
        }

        NotificationTemplate template = templateRes.template();
        List<String> effectiveParams = resolveLocalizedParams(
                template.getLanguageCode(), templateEventType, eventType, params, tamilParams
        );
        String rendered = renderBody(template.getBodyTemplate(), effectiveParams);
        int created = saveDeduplicatedGuardianNotification(
                event, tenantId, template.getId(), studentId, guardianRes.guardianId(), eventType,
                null, null, referenceType, referenceId,
                guardianRes.phone(), template.getProviderTemplateName(), template.getLanguageCode(),
                effectiveParams, rendered, NotificationStatus.QUEUED, null, null
        );
        return new OutboxConsumeOutcome(created, 0);
    }

    private List<String> resolveLocalizedParams(
            String languageCode,
            String templateEventType,
            String eventType,
            List<String> params,
            List<String> tamilParams
    ) {
        if (!LANG_TAMIL.equalsIgnoreCase(languageCode)) {
            return params;
        }
        if (tamilParams != null && !tamilParams.isEmpty()) {
            return tamilParams;
        }
        if (tamilTranslationService == null || params == null || params.isEmpty()) {
            return params;
        }
        String family = StringUtils.hasText(templateEventType) ? templateEventType : resolveTemplateFamily(eventType);
        List<String> out = new ArrayList<>(params);
        switch (family) {
            case EVENT_MANUAL_STUDENT_MESSAGE -> out.set(0, tamilTranslationService.translateToTamil(out.get(0)));
            case EVENT_ANNOUNCEMENT -> {
                if (out.size() > 1) out.set(1, tamilTranslationService.translateToTamil(out.get(1)));
                if (out.size() > 2) out.set(2, tamilTranslationService.translateToTamil(out.get(2)));
            }
            case EVENT_ACADEMIC_REMARK -> {
                if (out.size() > 2) out.set(2, tamilTranslationService.translateToTamil(out.get(2)));
            }
            case "SCHEDULE_REMINDER" -> {
                if (out.size() > 1) out.set(1, tamilTranslationService.translateToTamil(out.get(1)));
            }
            case EVENT_SESSION_UPDATE -> {
                if (out.size() > 3) out.set(3, tamilTranslationService.translateToTamil(out.get(3)));
                if (out.size() > 4) out.set(4, tamilTranslationService.translateToTamil(out.get(4)));
                if (out.size() > 5 && StringUtils.hasText(out.get(5))) {
                    out.set(5, " வீட்டுப்பாடம்: " + tamilTranslationService.translateToTamil(out.get(5).replaceFirst("^\\s*Homework:\\s*", "")));
                }
            }
            default -> {
            }
        }
        return out;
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
            String eventType,
            UUID attendanceRecordId,
            UUID classSessionId,
            String referenceType,
            UUID referenceId,
            List<String> params,
            NotificationStatus status,
            String failureCode,
            String failureReason
    ) {
        if (notificationRepository.existsBySourceOutboxEventIdAndGuardianIdIsNull(event.getId())) {
            return 0;
        }
        Notification n = buildBaseNotification(event, tenantId, null, studentId, null, eventType,
                attendanceRecordId, classSessionId, referenceType, referenceId,
                null, null, "en", params, null, status, failureCode, failureReason);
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
            String eventType,
            UUID attendanceRecordId,
            UUID classSessionId,
            String referenceType,
            UUID referenceId,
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
        Notification n = buildBaseNotification(event, tenantId, templateId, studentId, guardianId, eventType,
                attendanceRecordId, classSessionId, referenceType, referenceId,
                phone, templateName, languageCode, params, rendered,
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
            String eventType,
            UUID attendanceRecordId,
            UUID classSessionId,
            String referenceType,
            UUID referenceId,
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
        n.setReferenceType(referenceType);
        n.setReferenceId(referenceId);
        n.setSourceOutboxEventId(event.getId());
        n.setChannel("WHATSAPP");
        n.setEventType(StringUtils.hasText(eventType) ? eventType : EVENT_ABSENT_FINALIZED);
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
        String targetLang = StringUtils.hasText(lang) ? lang.trim().toLowerCase(Locale.ROOT) : "en";
        if (LANG_TAMIL.equals(targetLang) && EVENT_ABSENT_FINALIZED.equals(eventType)) {
            ensureTamilAbsentTemplateIfMissing(tenantId);
        }
        return resolveApprovedTemplateForEventType(tenantId, eventType, targetLang);
    }

    private ResolvedTemplateResult resolveApprovedTemplateForRetry(UUID tenantId, String eventType, String lang) {
        if (EVENT_ABSENT_FINALIZED.equals(eventType)) {
            return resolveApprovedTemplate(tenantId, eventType, lang);
        }
        ResolvedTemplateResult exact = resolveApprovedTemplateForEventType(tenantId, eventType, lang);
        if (exact.approved() || exact.template() != null) {
            return exact;
        }
        String family = resolveTemplateFamily(eventType);
        if (!family.equals(eventType)) {
            return resolveApprovedTemplateForEventType(tenantId, family, lang);
        }
        return exact;
    }

    private ResolvedTemplateResult resolveApprovedTemplateWithDefaults(
            UUID tenantId,
            String eventType,
            String templateEventType,
            String defaultTemplateCode,
            String defaultTemplateName,
            String defaultBodyTemplate,
            String lang
    ) {
        String targetLang = StringUtils.hasText(lang) ? lang.trim().toLowerCase(Locale.ROOT) : "en";
        String family = StringUtils.hasText(templateEventType) ? templateEventType : resolveTemplateFamily(eventType);

        Optional<ResolvedTemplateResult> exactLangMatch = findExactLanguageTemplate(tenantId, eventType, targetLang);
        if (exactLangMatch.isPresent()) {
            return exactLangMatch.get();
        }
        if (!family.equals(eventType)) {
            Optional<ResolvedTemplateResult> familyLangMatch = findExactLanguageTemplate(tenantId, family, targetLang);
            if (familyLangMatch.isPresent()) {
                return familyLangMatch.get();
            }
        }

        if (LANG_TAMIL.equals(targetLang)) {
            String tamilBody = resolveDefaultTamilBody(family, eventType, defaultBodyTemplate);
            if (StringUtils.hasText(defaultTemplateCode) && StringUtils.hasText(tamilBody)) {
                ensureApprovedSystemTemplate(
                        tenantId,
                        family,
                        defaultTemplateCode,
                        (StringUtils.hasText(defaultTemplateName) ? defaultTemplateName : defaultTemplateCode) + " (Tamil)",
                        tamilBody,
                        LANG_TAMIL
                );
                Optional<ResolvedTemplateResult> afterTamilSeed = findExactLanguageTemplate(tenantId, family, LANG_TAMIL);
                if (afterTamilSeed.isPresent()) {
                    return afterTamilSeed.get();
                }
            }
        }

        if (StringUtils.hasText(defaultTemplateCode) && StringUtils.hasText(defaultBodyTemplate)) {
            ensureApprovedSystemTemplate(
                    tenantId,
                    family,
                    defaultTemplateCode,
                    StringUtils.hasText(defaultTemplateName) ? defaultTemplateName : defaultTemplateCode,
                    defaultBodyTemplate,
                    "en"
            );
            Optional<ResolvedTemplateResult> afterEnglishSeed = findExactLanguageTemplate(tenantId, family, targetLang);
            if (afterEnglishSeed.isPresent()) {
                return afterEnglishSeed.get();
            }
        }

        ResolvedTemplateResult fallback = resolveApprovedTemplateForEventType(tenantId, eventType, targetLang);
        if (fallback.approved() || fallback.template() != null) {
            return fallback;
        }
        if (!family.equals(eventType)) {
            return resolveApprovedTemplateForEventType(tenantId, family, targetLang);
        }
        return fallback;
    }

    private Optional<ResolvedTemplateResult> findExactLanguageTemplate(UUID tenantId, String eventType, String lang) {
        Optional<NotificationTemplate> langMatch = templateRepository
                .findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                        tenantId, eventType, lang
                );
        if (langMatch.isEmpty()) {
            return Optional.empty();
        }
        NotificationTemplate t = langMatch.get();
        if (t.getApprovalStatus() == TemplateApprovalStatus.APPROVED) {
            return Optional.of(new ResolvedTemplateResult(true, t, null));
        }
        return Optional.of(new ResolvedTemplateResult(
                false, t,
                "WhatsApp template '" + t.getCode() + "' is " + t.getApprovalStatus() + " (not APPROVED)."
        ));
    }

    private static String resolveDefaultTamilBody(String family, String eventType, String fallbackEnglish) {
        String key = StringUtils.hasText(family) ? family : eventType;
        return switch (key) {
            case EVENT_FEE_REMINDER_UPCOMING ->
                    "வணக்கம், {{1}} மாணவரின் கட்டண நினைவூட்டல்: ரசீது {{2}}, தொகை {{3}} {{4}} செலுத்த வேண்டிய கடைசி தேதி {{5}} (இன்னும் 2 நாட்கள் உள்ளன) — {{6}}.";
            case EVENT_FEE_REMINDER_DUE_DATE ->
                    "வணக்கம், {{1}} மாணவரின் கட்டணம் செலுத்தும் நாள்: ரசீது {{2}}, தொகை {{3}} {{4}} செலுத்த வேண்டிய கடைசி தேதி இன்று ({{5}}). தயவுசெய்து இன்று கட்டணத்தைச் செலுத்தவும் — {{6}}.";
            case EVENT_FEE_REMINDER_OVERDUE ->
                    "வணக்கம், {{1}} மாணவரின் கட்டணம் தாமத அறிவிப்பு: ரசீது {{2}}, தொகை {{3}} {{4}} செலுத்த வேண்டிய தேதி {{5}} கடந்துவிட்டது. தயவுசெய்து விரைவில் கட்டணத்தைச் செலுத்தவும் — {{6}}.";
            case EVENT_FEE_REMINDER ->
                    "வணக்கம், {{1}} மாணவரின் கட்டண நினைவூட்டல்: ரசீது {{2}}, தொகை {{3}} {{4}} செலுத்த வேண்டிய தேதி {{5}} ({{6}}).";
            case EVENT_PAYMENT_CONFIRMATION ->
                    "வணக்கம், {{3}} மாணவரின் கட்டணம் {{1}} {{2}} பெறப்பட்டது (ரசீது {{4}}). மீதித் தொகை: {{5}} {{6}} ({{7}}).";
            case EVENT_ABSENT_FINALIZED ->
                    "வணக்கம், {{1}} மாணவர் {{3}} அன்று {{2}} வகுப்பிற்கு வரவில்லை ({{4}}).";
            case EVENT_TEST_RESULT_PUBLISHED ->
                    "வணக்கம், {{1}} மாணவர் {{6}} - {{7}} தேர்வில் {{2}}/{{3}} ({{4}}%, தரம் {{5}}) மதிப்பெண் பெற்றுள்ளார் ({{8}}).";
            case EVENT_ACADEMIC_REMARK ->
                    "வணக்கம், {{1}} மாணவரின் கல்வி அறிக்கை ({{2}}): {{3}}";
            case EVENT_ANNOUNCEMENT ->
                    "{{1}} அறிவிப்பு ({{2}}): {{3}}";
            case "SCHEDULE_REMINDER" ->
                    "{{1}} நினைவூட்டல்: {{2}}";
            case EVENT_MANUAL_STUDENT_MESSAGE ->
                    "{{1}}";
            case EVENT_SESSION_UPDATE ->
                    "வணக்கம், {{1}} மாணவரின் இன்றைய வகுப்பு விவரம் ({{2}} - {{3}}): தலைப்புகள்: {{4}}. நடத்தப்பட்ட பாடம்: {{5}}.{{6}} ({{7}})";
            default -> fallbackEnglish;
        };
    }

    private void ensureTamilAbsentTemplateIfMissing(UUID tenantId) {
        if (templateRepository.findFirstByTenantIdAndEventTypeAndLanguageCodeAndActiveTrueOrderByUpdatedAtDesc(
                tenantId, EVENT_ABSENT_FINALIZED, LANG_TAMIL).isPresent()) {
            return;
        }
        if (templateRepository.existsByTenantIdAndCodeIgnoreCaseAndLanguageCode(
                tenantId, DEFAULT_TEMPLATE_CODE, LANG_TAMIL)) {
            return;
        }
        ensureApprovedSystemTemplate(
                tenantId,
                EVENT_ABSENT_FINALIZED,
                DEFAULT_TEMPLATE_CODE,
                "Absent Attendance Alert (Tamil)",
                resolveDefaultTamilBody(EVENT_ABSENT_FINALIZED, EVENT_ABSENT_FINALIZED, null),
                LANG_TAMIL
        );
    }

    private ResolvedTemplateResult resolveApprovedTemplateForEventType(UUID tenantId, String eventType, String lang) {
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

    private Optional<FailureDetail> evaluatePreDispatchGuards(
            UUID tenantId,
            String eventType,
            String referenceType,
            UUID referenceId
    ) {
        if (!StringUtils.hasText(referenceType) || referenceId == null) {
            return Optional.empty();
        }
        for (NotificationPreDispatchGuard guard : preDispatchGuards) {
            Optional<String> reasonOpt = guard.checkCancellationReason(tenantId, eventType, referenceType, referenceId);
            if (reasonOpt.isPresent() && StringUtils.hasText(reasonOpt.get())) {
                String raw = reasonOpt.get().trim();
                int idx = raw.indexOf(':');
                if (idx > 0 && idx < 48) {
                    String code = raw.substring(0, idx).trim();
                    String detail = raw.substring(idx + 1).trim();
                    return Optional.of(new FailureDetail(code, StringUtils.hasText(detail) ? detail : raw));
                }
                return Optional.of(new FailureDetail("PRE_DISPATCH_CANCELLED", raw));
            }
        }
        return Optional.empty();
    }

    private static String resolveTemplateFamily(String eventType) {
        if (!StringUtils.hasText(eventType)) {
            return EVENT_ABSENT_FINALIZED;
        }
        if (EVENT_FEE_REMINDER_UPCOMING.equals(eventType)
                || EVENT_FEE_REMINDER_DUE_DATE.equals(eventType)
                || EVENT_FEE_REMINDER_OVERDUE.equals(eventType)) {
            return eventType;
        }
        if (eventType.startsWith(EVENT_FEE_REMINDER + "_")) {
            return EVENT_FEE_REMINDER;
        }
        if (eventType.startsWith(EVENT_ANNOUNCEMENT + "_")) {
            return EVENT_ANNOUNCEMENT;
        }
        if (eventType.startsWith("SCHEDULE_REMINDER_") || "SCHEDULED_FEE_REMINDER".equals(eventType)) {
            return "SCHEDULE_REMINDER";
        }
        return eventType;
    }

    private static List<String> extractStringList(Object raw) {
        if (!(raw instanceof Collection<?> col)) {
            return List.of();
        }
        List<String> out = new ArrayList<>(col.size());
        for (Object item : col) {
            out.add(item != null ? item.toString() : "");
        }
        return out;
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

    private record FailureDetail(String code, String reason) {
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
