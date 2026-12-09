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
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.Announcement;
import com.tutorflow.academic.domain.AnnouncementCategory;
import com.tutorflow.academic.domain.AnnouncementRecipient;
import com.tutorflow.academic.domain.AnnouncementScope;
import com.tutorflow.academic.domain.AnnouncementStatus;
import com.tutorflow.academic.domain.RecipientDeliveryStatus;
import com.tutorflow.academic.domain.ReminderKind;
import com.tutorflow.academic.domain.ScheduledReminder;
import com.tutorflow.academic.domain.ScheduledReminderStatus;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.AnnouncementRecipientRepository;
import com.tutorflow.academic.repository.AnnouncementRepository;
import com.tutorflow.academic.repository.ScheduledReminderRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Owns batch-level and centre-wide announcements with inactive/opt-out recipient filtering,
 * duplicate announcement idempotency, and scheduled multi-category reminders.
 */
@Service
public class AnnouncementReminderService {

    private static final String ANNOUNCEMENT_TEMPLATE_CODE = "CENTRE_ANNOUNCEMENT_V1";
    private static final String REMINDER_TEMPLATE_CODE = "SCHEDULE_REMINDER_V1";

    private final AnnouncementRepository announcementRepository;
    private final AnnouncementRecipientRepository recipientRepository;
    private final ScheduledReminderRepository reminderRepository;
    private final AcademicTestRepository testRepository;
    private final ClassSessionRepository sessionRepository;
    private final FeeInvoiceRepository invoiceRepository;
    private final StudentService studentService;
    private final BatchService batchService;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public AnnouncementReminderService(
            AnnouncementRepository announcementRepository,
            AnnouncementRecipientRepository recipientRepository,
            ScheduledReminderRepository reminderRepository,
            AcademicTestRepository testRepository,
            ClassSessionRepository sessionRepository,
            FeeInvoiceRepository invoiceRepository,
            StudentService studentService,
            BatchService batchService,
            TenantService tenantService,
            NotificationService notificationService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.announcementRepository = announcementRepository;
        this.recipientRepository = recipientRepository;
        this.reminderRepository = reminderRepository;
        this.testRepository = testRepository;
        this.sessionRepository = sessionRepository;
        this.invoiceRepository = invoiceRepository;
        this.studentService = studentService;
        this.batchService = batchService;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AcademicDtos.AnnouncementDto> listAnnouncements() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        List<Announcement> all = announcementRepository.findByTenantIdOrderByScheduledForDescCreatedAtDesc(tenantId);

        if (!hasCentreWideAccess(ctx)) {
            Set<UUID> allowedBatches = new LinkedHashSet<>(batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId()));
            all = all.stream()
                    .filter(a -> a.getBatchId() != null && allowedBatches.contains(a.getBatchId()))
                    .toList();
        }
        if (all.isEmpty()) {
            return List.of();
        }
        return all.stream().map(a -> hydrateAnnouncement(tenantId, a)).toList();
    }

    @Transactional
    public AcademicDtos.AnnouncementDto createOrDispatchAnnouncement(CreateAnnouncementCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        if (!StringUtils.hasText(cmd.title()) || !StringUtils.hasText(cmd.messageBody())) {
            throw validationError("title", "Announcement title and message body are required.");
        }

        if (cmd.audienceScope() == AnnouncementScope.CENTRE_WIDE && !hasCentreWideAccess(ctx)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Only centre administrators can send centre-wide announcements."
            );
        }
        if (cmd.audienceScope() == AnnouncementScope.BATCH) {
            if (cmd.batchId() == null) {
                throw validationError("batchId", "Batch ID is required for BATCH announcements.");
            }
            batchService.requireAccessibleBatch(tenantId, cmd.batchId());
        }

        // Duplicate idempotency check prevents duplicate scheduled announcements on retry or double-click
        String cleanedIdempKey = StringUtils.hasText(cmd.idempotencyKey()) ? cmd.idempotencyKey().trim() : null;
        if (cleanedIdempKey != null) {
            Announcement existing = announcementRepository
                    .findByTenantIdAndIdempotencyKey(tenantId, cleanedIdempKey)
                    .orElse(null);
            if (existing != null) {
                if (!existing.getTitle().equals(cmd.title().trim())
                        || !existing.getMessageBody().equals(cmd.messageBody().trim())
                        || existing.getAudienceScope() != cmd.audienceScope()) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Idempotency key already used for a different scheduled announcement payload."
                    );
                }
                return hydrateAnnouncement(tenantId, existing);
            }
        }

        Instant scheduledAt = cmd.scheduledFor() != null ? cmd.scheduledFor() : clock.instant();
        Announcement a = new Announcement();
        a.setTenantId(tenantId);
        a.setTitle(cmd.title().trim());
        a.setMessageBody(cmd.messageBody().trim());
        a.setAudienceScope(cmd.audienceScope());
        a.setBatchId(cmd.batchId());
        a.setCategory(cmd.category() != null ? cmd.category() : AnnouncementCategory.GENERAL);
        a.setScheduledFor(scheduledAt);
        a.setIdempotencyKey(cleanedIdempKey);
        a.setStatus(cmd.dispatchNow() ? AnnouncementStatus.SCHEDULED : AnnouncementStatus.SCHEDULED);
        a.setCreatedByUserId(ctx.userId());
        Announcement saved = announcementRepository.saveAndFlush(a);

        Set<UUID> targetStudentIds = resolveAudienceStudentIds(tenantId, cmd.audienceScope(), cmd.batchId(), cmd.studentIds());
        TenantProfileDto centre = tenantService.getCurrentCentre();
        Map<UUID, StudentService.ReportStudentBrief> allStudents = studentService.findAllStudentsSummaryForTenant(tenantId).stream()
                .collect(Collectors.toMap(StudentService.ReportStudentBrief::studentId, s -> s));

        List<AnnouncementRecipient> recipients = new ArrayList<>();
        for (UUID sId : targetStudentIds) {
            StudentService.ReportStudentBrief sb = allStudents.get(sId);
            if (sb == null) {
                continue;
            }
            AnnouncementRecipient rec = new AnnouncementRecipient();
            rec.setTenantId(tenantId);
            rec.setAnnouncementId(saved.getId());
            rec.setStudentId(sId);

            if (sb.status() != StudentStatus.ACTIVE) {
                rec.setDeliveryStatus(RecipientDeliveryStatus.SKIPPED_INACTIVE);
                rec.setSkipReason("Student status is " + sb.status() + " (inactive/archived excluded).");
                recipients.add(rec);
                continue;
            }

            if (!cmd.dispatchNow()) {
                rec.setDeliveryStatus(RecipientDeliveryStatus.QUEUED);
                recipients.add(rec);
                continue;
            }

            NotificationService.FeeReminderDispatchOutcome outcome = notificationService.sendDirectStudentWhatsApp(
                    tenantId,
                    sId,
                    "ANNOUNCEMENT_" + saved.getCategory().name(),
                    ANNOUNCEMENT_TEMPLATE_CODE,
                    "Centre Announcement",
                    "Announcement from {{1}} ({{2}}): {{3}}",
                    List.of(centre.name(), saved.getTitle(), saved.getMessageBody())
            );
            rec.setGuardianId(outcome.guardianId());
            rec.setNotificationId(outcome.notificationId());

            if (outcome.sent()) {
                rec.setDeliveryStatus(RecipientDeliveryStatus.SENT);
            } else if ("NO_CONSENT".equals(outcome.failureCode())
                    || "NO_WHATSAPP_ACCOUNT".equals(outcome.failureCode())
                    || "NO_ELIGIBLE_GUARDIAN".equals(outcome.failureCode())
                    || "WHATSAPP_DISABLED".equals(outcome.failureCode())) {
                rec.setDeliveryStatus(RecipientDeliveryStatus.SKIPPED_OPT_OUT);
                rec.setSkipReason(outcome.failureReason());
            } else {
                rec.setDeliveryStatus(RecipientDeliveryStatus.FAILED);
                rec.setSkipReason(outcome.failureReason());
            }
            recipients.add(rec);
        }

        recipientRepository.saveAll(recipients);
        if (cmd.dispatchNow()) {
            saved.setStatus(AnnouncementStatus.DISPATCHED);
            saved.setDispatchedAt(clock.instant());
            saved = announcementRepository.save(saved);
        }

        auditRecorder.record(
                tenantId, ctx.userId(),
                cmd.dispatchNow() ? "ANNOUNCEMENT_DISPATCHED" : "ANNOUNCEMENT_SCHEDULED",
                "ANNOUNCEMENT", saved.getId().toString(), null,
                Map.of("scope", saved.getAudienceScope().name(), "targetedCount", recipients.size())
        );
        return hydrateAnnouncement(tenantId, saved);
    }

    // --- Scheduled Multi-Category Reminders (Tests, Pending Attendance, Upcoming Classes, Unresolved Fees) ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.ScheduledReminderDto> listScheduledReminders() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return reminderRepository.findByTenantIdOrderByTargetDateDescCreatedAtDesc(tenantId).stream()
                .map(AcademicDtos.ScheduledReminderDto::from)
                .toList();
    }

    @Transactional
    public AcademicDtos.ReminderEvaluationResult evaluateAndDispatchReminders(LocalDate targetDateOverride) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = targetDateOverride != null
                ? targetDateOverride
                : LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));

        int testsReminded = 0;
        int pendingAttReminded = 0;
        int classesReminded = 0;
        int feesReminded = 0;
        int duplicatesSkipped = 0;
        List<ScheduledReminder> newlyCreated = new ArrayList<>();

        // 1. Upcoming tests (today .. today + 2 days)
        List<AcademicTest> upcomingTests = testRepository.findByTenantIdAndTestDateBetweenAndStatus(
                tenantId, today, today.plusDays(2), TestStatus.PUBLISHED
        );
        for (AcademicTest test : upcomingTests) {
            String key = "TEST:" + test.getId() + ":" + test.getTestDate();
            if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                duplicatesSkipped++;
                continue;
            }
            ScheduledReminder sr = saveReminder(
                    tenantId, ReminderKind.TEST, test.getId(), test.getBatchId(), null, test.getTestDate(),
                    "Upcoming test '" + test.getTitle() + "' (" + test.getSubjectName() + ") on " + test.getTestDate(),
                    ScheduledReminderStatus.SENT, key
            );
            newlyCreated.add(sr);
            testsReminded++;
        }

        // 2. Pending attendance sessions (date <= today, SCHEDULED, unmarked/not finalized)
        List<ClassSession> windowSessions = sessionRepository.findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(
                tenantId, today.minusDays(7), today.plusDays(1)
        );
        for (ClassSession s : windowSessions) {
            if (!s.getSessionDate().isAfter(today)
                    && s.getStatus() == SessionStatus.SCHEDULED
                    && !s.isAttendanceFinalized()) {
                String key = "ATTENDANCE:" + s.getId() + ":" + today;
                if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                    duplicatesSkipped++;
                    continue;
                }
                ScheduledReminder sr = saveReminder(
                        tenantId, ReminderKind.PENDING_ATTENDANCE, s.getId(), s.getBatchId(), null, s.getSessionDate(),
                        "Attendance pending finalization for session on " + s.getSessionDate(),
                        ScheduledReminderStatus.SENT, key
                );
                newlyCreated.add(sr);
                pendingAttReminded++;
            } else if (s.getSessionDate().isAfter(today) && s.getStatus() == SessionStatus.SCHEDULED) {
                String key = "CLASS:" + s.getId() + ":" + s.getSessionDate();
                if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                    duplicatesSkipped++;
                    continue;
                }
                ScheduledReminder sr = saveReminder(
                        tenantId, ReminderKind.CLASS, s.getId(), s.getBatchId(), null, s.getSessionDate(),
                        "Upcoming class reminder scheduled for " + s.getSessionDate(),
                        ScheduledReminderStatus.SENT, key
                );
                newlyCreated.add(sr);
                classesReminded++;
            }
        }

        // 3. Unresolved open/overdue fee invoices
        List<FeeInvoice> openInvoices = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId).stream()
                .filter(inv -> inv.getStatus() != InvoiceStatus.VOID
                        && inv.getStatus() != InvoiceStatus.PAID
                        && inv.getStatus() != InvoiceStatus.WAIVED
                        && inv.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        for (FeeInvoice inv : openInvoices) {
            String key = "FEE:" + inv.getId() + ":" + today;
            if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                duplicatesSkipped++;
                continue;
            }
            NotificationService.FeeReminderDispatchOutcome outcome = notificationService.sendDirectStudentWhatsApp(
                    tenantId,
                    inv.getStudentId(),
                    "SCHEDULED_FEE_REMINDER",
                    REMINDER_TEMPLATE_CODE,
                    "Scheduled Centre Reminder",
                    "Reminder from {{1}}: {{2}}",
                    List.of(
                            centre.name(),
                            "Invoice " + inv.getInvoiceNumber() + " has unresolved balance "
                                    + centre.currencyCode() + " " + inv.getBalanceAmount()
                    )
            );
            ScheduledReminder sr = saveReminder(
                    tenantId, ReminderKind.UNRESOLVED_FEES, inv.getId(), null, inv.getStudentId(), today,
                    "Unresolved invoice " + inv.getInvoiceNumber() + " balance " + centre.currencyCode() + " " + inv.getBalanceAmount(),
                    outcome.sent() ? ScheduledReminderStatus.SENT : ScheduledReminderStatus.SKIPPED,
                    key
            );
            newlyCreated.add(sr);
            feesReminded++;
        }

        auditRecorder.record(
                tenantId, ctx.userId(), "SCHEDULED_REMINDERS_EVALUATED", "REMINDER",
                today.toString(), null,
                Map.of(
                        "tests", testsReminded,
                        "pendingAttendance", pendingAttReminded,
                        "classes", classesReminded,
                        "fees", feesReminded
                )
        );

        return new AcademicDtos.ReminderEvaluationResult(
                today,
                testsReminded,
                pendingAttReminded,
                classesReminded,
                feesReminded,
                duplicatesSkipped,
                newlyCreated.stream().map(AcademicDtos.ScheduledReminderDto::from).toList()
        );
    }

    // --- Helpers ---

    private ScheduledReminder saveReminder(
            UUID tenantId,
            ReminderKind kind,
            UUID refId,
            UUID batchId,
            UUID studentId,
            LocalDate targetDate,
            String summary,
            ScheduledReminderStatus status,
            String idempotencyKey
    ) {
        ScheduledReminder sr = new ScheduledReminder();
        sr.setTenantId(tenantId);
        sr.setReminderKind(kind);
        sr.setReferenceId(refId);
        sr.setBatchId(batchId);
        sr.setStudentId(studentId);
        sr.setTargetDate(targetDate);
        sr.setMessageSummary(summary);
        sr.setStatus(status);
        sr.setIdempotencyKey(idempotencyKey);
        return reminderRepository.save(sr);
    }

    private Set<UUID> resolveAudienceStudentIds(
            UUID tenantId,
            AnnouncementScope scope,
            UUID batchId,
            List<UUID> explicitStudentIds
    ) {
        if (scope == AnnouncementScope.CUSTOM_STUDENTS) {
            if (explicitStudentIds == null || explicitStudentIds.isEmpty()) {
                throw validationError("studentIds", "At least one studentId is required for CUSTOM_STUDENTS announcements.");
            }
            return new LinkedHashSet<>(explicitStudentIds);
        }
        if (scope == AnnouncementScope.BATCH) {
            Set<UUID> batchStudents = new LinkedHashSet<>(batchService.findActiveEnrolledStudentIdsForBatch(tenantId, batchId));
            if (explicitStudentIds != null && !explicitStudentIds.isEmpty()) {
                batchStudents.addAll(explicitStudentIds);
            }
            return batchStudents;
        }
        return studentService.findAllStudentsSummaryForTenant(tenantId).stream()
                .map(StudentService.ReportStudentBrief::studentId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private AcademicDtos.AnnouncementDto hydrateAnnouncement(UUID tenantId, Announcement a) {
        String batchName = a.getBatchId() != null
                ? batchService.findBatchNamesByIds(tenantId, List.of(a.getBatchId())).getOrDefault(a.getBatchId(), "Batch")
                : null;
        List<AnnouncementRecipient> recEntities =
                recipientRepository.findByTenantIdAndAnnouncementIdOrderByCreatedAtAsc(tenantId, a.getId());
        Set<UUID> sIds = recEntities.stream().map(AnnouncementRecipient::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = sIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, sIds);
        List<AcademicDtos.AnnouncementRecipientDto> recDtos = recEntities.stream()
                .map(r -> {
                    StudentDtos.StudentBrief sb = briefs.get(r.getStudentId());
                    return AcademicDtos.AnnouncementRecipientDto.from(r, sb != null ? sb.fullName() : "Student");
                })
                .toList();
        return AcademicDtos.AnnouncementDto.from(a, batchName, recDtos);
    }

    private static boolean hasCentreWideAccess(TenantContext ctx) {
        return ctx.hasPermission("CENTRE_MANAGE")
                || ctx.hasPermission("BATCH_VIEW_ALL")
                || ctx.hasPermission("REPORTS_VIEW_ALL");
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                message,
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    public record CreateAnnouncementCommand(
            String title,
            String messageBody,
            AnnouncementScope audienceScope,
            UUID batchId,
            AnnouncementCategory category,
            Instant scheduledFor,
            String idempotencyKey,
            List<UUID> studentIds,
            boolean dispatchNow
    ) {
    }
}
