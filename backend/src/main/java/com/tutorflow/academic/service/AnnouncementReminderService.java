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
import com.tutorflow.fee.repository.FeeReminderRepository;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Owns batch-level and centre-wide announcements with inactive/opt-out recipient filtering,
 * duplicate announcement idempotency, and scheduled multi-category reminders.
 */
@Service
public class AnnouncementReminderService {

    private static final String ANNOUNCEMENT_TEMPLATE_CODE = "CENTRE_ANNOUNCEMENT_V1";
    private static final String REMINDER_TEMPLATE_CODE = "SCHEDULE_REMINDER_V1";
    private static final int DUE_ANNOUNCEMENTS_BATCH_SIZE = 25;

    private final AnnouncementRepository announcementRepository;
    private final AnnouncementRecipientRepository recipientRepository;
    private final ScheduledReminderRepository reminderRepository;
    private final AcademicTestRepository testRepository;
    private final ClassSessionRepository sessionRepository;
    private final FeeInvoiceRepository invoiceRepository;
    private final FeeReminderRepository feeReminderRepository;
    private final StudentService studentService;
    private final BatchService batchService;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public AnnouncementReminderService(
            AnnouncementRepository announcementRepository,
            AnnouncementRecipientRepository recipientRepository,
            ScheduledReminderRepository reminderRepository,
            AcademicTestRepository testRepository,
            ClassSessionRepository sessionRepository,
            FeeInvoiceRepository invoiceRepository,
            FeeReminderRepository feeReminderRepository,
            StudentService studentService,
            BatchService batchService,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            AuditRecorder auditRecorder,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.announcementRepository = announcementRepository;
        this.recipientRepository = recipientRepository;
        this.reminderRepository = reminderRepository;
        this.testRepository = testRepository;
        this.sessionRepository = sessionRepository;
        this.invoiceRepository = invoiceRepository;
        this.feeReminderRepository = feeReminderRepository;
        this.studentService = studentService;
        this.batchService = batchService;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = new TransactionTemplate(transactionManager);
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

        PreparedAnnouncement prepared = txTemplate.execute(status -> {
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
                    return new PreparedAnnouncement(existing.getId(), List.of(), hydrateAnnouncement(tenantId, existing), true);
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
            a.setStatus(AnnouncementStatus.SCHEDULED);
            a.setCreatedByUserId(ctx.userId());
            Announcement saved = announcementRepository.saveAndFlush(a);

            Set<UUID> targetStudentIds = resolveAudienceStudentIds(tenantId, cmd.audienceScope(), cmd.batchId(), cmd.studentIds());
            TenantProfileDto centre = tenantService.getCurrentCentre();
            Map<UUID, StudentService.ReportStudentBrief> allStudents = studentService.findAllStudentsSummaryForTenant(tenantId).stream()
                    .collect(Collectors.toMap(StudentService.ReportStudentBrief::studentId, s -> s));

            List<AnnouncementRecipient> recipients = new ArrayList<>();
            List<QueuedRecipientWork> queuedOutbox = new ArrayList<>();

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
                    recipients.add(recipientRepository.save(rec));
                    continue;
                }

                rec.setDeliveryStatus(RecipientDeliveryStatus.QUEUED);
                AnnouncementRecipient savedRec = recipientRepository.saveAndFlush(rec);
                recipients.add(savedRec);

                if (cmd.dispatchNow()) {
                    UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                            tenantId,
                            sId,
                            NotificationService.EVENT_ANNOUNCEMENT + "_" + saved.getCategory().name(),
                            NotificationService.EVENT_ANNOUNCEMENT,
                            ANNOUNCEMENT_TEMPLATE_CODE,
                            "Centre Announcement",
                            "Announcement from {{1}} ({{2}}): {{3}}",
                            List.of(centre.name(), saved.getTitle(), saved.getMessageBody()),
                            "ANNOUNCEMENT",
                            saved.getId()
                    ));
                    queuedOutbox.add(new QueuedRecipientWork(savedRec.getId(), outboxId));
                }
            }

            if (!cmd.dispatchNow()) {
                auditRecorder.record(
                        tenantId, ctx.userId(),
                        "ANNOUNCEMENT_SCHEDULED",
                        "ANNOUNCEMENT", saved.getId().toString(), null,
                        Map.of("scope", saved.getAudienceScope().name(), "targetedCount", recipients.size())
                );
                return new PreparedAnnouncement(saved.getId(), List.of(), hydrateAnnouncement(tenantId, saved), true);
            }

            return new PreparedAnnouncement(saved.getId(), queuedOutbox, null, false);
        });

        if (prepared.alreadyCompleted()) {
            return prepared.hydrated();
        }

        List<DispatchedRecipientWork> dispatched = new ArrayList<>(prepared.queued().size());
        for (QueuedRecipientWork q : prepared.queued()) {
            NotificationWorkerService.ImmediateDispatchResult outcome =
                    workerService.processOutboxEventAndDeliverNow(q.outboxId());
            dispatched.add(new DispatchedRecipientWork(q.recipientId(), outcome));
        }

        return txTemplate.execute(status -> {
            Announcement saved = announcementRepository.findByIdAndTenantId(prepared.announcementId(), tenantId)
                    .orElseThrow();
            for (DispatchedRecipientWork dw : dispatched) {
                AnnouncementRecipient rec = recipientRepository.findById(dw.recipientId()).orElse(null);
                if (rec == null) {
                    continue;
                }
                NotificationWorkerService.ImmediateDispatchResult outcome = dw.outcome();
                rec.setGuardianId(outcome.guardianId());
                rec.setNotificationId(outcome.notificationId());

                if (outcome.sent()) {
                    rec.setDeliveryStatus(RecipientDeliveryStatus.SENT);
                } else if (outcome.queuedForRetry()) {
                    rec.setDeliveryStatus(RecipientDeliveryStatus.QUEUED);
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
                recipientRepository.save(rec);
            }
            saved.setStatus(AnnouncementStatus.DISPATCHED);
            saved.setDispatchedAt(clock.instant());
            saved = announcementRepository.save(saved);

            long targetedCount = recipientRepository
                    .findByTenantIdAndAnnouncementIdOrderByCreatedAtAsc(tenantId, saved.getId()).size();
            auditRecorder.record(
                    tenantId, ctx.userId(),
                    "ANNOUNCEMENT_DISPATCHED",
                    "ANNOUNCEMENT", saved.getId().toString(), null,
                    Map.of("scope", saved.getAudienceScope().name(), "targetedCount", targetedCount)
            );
            return hydrateAnnouncement(tenantId, saved);
        });
    }

    // --- Scheduled Announcement Dispatcher (Sprint 13) ---

    public AcademicDtos.AnnouncementDispatchSummary dispatchDueScheduledAnnouncementsForCurrentTenant() {
        TenantContext ctx = requireContext();
        return dispatchDueScheduledAnnouncements(ctx.tenantId(), ctx.userId());
    }

    public AcademicDtos.AnnouncementDispatchSummary dispatchDueScheduledAnnouncements(
            UUID tenantIdFilter,
            UUID actorUserId
    ) {
        Instant now = clock.instant();
        List<ClaimedAnnouncementWork> claimed = txTemplate.execute(status -> {
            List<Announcement> dueList = tenantIdFilter != null
                    ? announcementRepository.findDueScheduledForTenantForUpdate(tenantIdFilter, now, DUE_ANNOUNCEMENTS_BATCH_SIZE)
                    : announcementRepository.findDueScheduledForUpdate(now, DUE_ANNOUNCEMENTS_BATCH_SIZE);
            if (dueList.isEmpty()) {
                return List.of();
            }

            List<ClaimedAnnouncementWork> work = new ArrayList<>(dueList.size());
            for (Announcement a : dueList) {
                UUID tId = a.getTenantId();
                TenantProfileDto centre = tenantService.findSummary(tId).orElse(null);
                String centreName = centre != null ? centre.name() : "TutorFlow Centre";

                List<AnnouncementRecipient> recList =
                        recipientRepository.findByTenantIdAndAnnouncementIdOrderByCreatedAtAsc(tId, a.getId());
                Set<UUID> studentIds = recList.stream().map(AnnouncementRecipient::getStudentId).collect(Collectors.toSet());
                Map<UUID, StudentDtos.StudentBrief> briefs = studentIds.isEmpty()
                        ? Map.of()
                        : studentService.findStudentBriefsForTenant(tId, studentIds);

                List<QueuedRecipientWork> queuedOutbox = new ArrayList<>();
                for (AnnouncementRecipient rec : recList) {
                    if (rec.getDeliveryStatus() != RecipientDeliveryStatus.QUEUED) {
                        continue;
                    }
                    StudentDtos.StudentBrief sb = briefs.get(rec.getStudentId());
                    if (sb == null || sb.status() != StudentStatus.ACTIVE) {
                        rec.setDeliveryStatus(RecipientDeliveryStatus.SKIPPED_INACTIVE);
                        rec.setSkipReason(sb == null
                                ? "Student record no longer exists."
                                : "Student status is " + sb.status() + " (inactive/archived excluded).");
                        recipientRepository.save(rec);
                        continue;
                    }
                    UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                            tId,
                            rec.getStudentId(),
                            NotificationService.EVENT_ANNOUNCEMENT + "_" + a.getCategory().name(),
                            NotificationService.EVENT_ANNOUNCEMENT,
                            ANNOUNCEMENT_TEMPLATE_CODE,
                            "Centre Announcement",
                            "Announcement from {{1}} ({{2}}): {{3}}",
                            List.of(centreName, a.getTitle(), a.getMessageBody()),
                            "ANNOUNCEMENT",
                            a.getId()
                    ));
                    queuedOutbox.add(new QueuedRecipientWork(rec.getId(), outboxId));
                }

                a.setStatus(AnnouncementStatus.DISPATCHED);
                a.setDispatchedAt(now);
                announcementRepository.save(a);
                work.add(new ClaimedAnnouncementWork(tId, a.getId(), a.getAudienceScope().name(), recList.size(), queuedOutbox));
            }
            return work;
        });

        if (claimed == null || claimed.isEmpty()) {
            return new AcademicDtos.AnnouncementDispatchSummary(0, 0, 0, 0, 0);
        }

        int totalSent = 0;
        int totalQueued = 0;
        int totalSkipped = 0;
        int totalFailed = 0;

        for (ClaimedAnnouncementWork cw : claimed) {
            List<DispatchedRecipientWork> dispatched = new ArrayList<>(cw.queued().size());
            for (QueuedRecipientWork q : cw.queued()) {
                NotificationWorkerService.ImmediateDispatchResult outcome =
                        workerService.processOutboxEventAndDeliverNow(q.outboxId());
                dispatched.add(new DispatchedRecipientWork(q.recipientId(), outcome));
            }

            RecipientCounts counts = txTemplate.execute(status -> {
                int sent = 0;
                int queued = 0;
                int skipped = 0;
                int failed = 0;
                for (DispatchedRecipientWork dw : dispatched) {
                    AnnouncementRecipient rec = recipientRepository.findById(dw.recipientId()).orElse(null);
                    if (rec == null) {
                        continue;
                    }
                    NotificationWorkerService.ImmediateDispatchResult outcome = dw.outcome();
                    rec.setGuardianId(outcome.guardianId());
                    rec.setNotificationId(outcome.notificationId());

                    if (outcome.sent()) {
                        rec.setDeliveryStatus(RecipientDeliveryStatus.SENT);
                        sent++;
                    } else if (outcome.queuedForRetry()) {
                        rec.setDeliveryStatus(RecipientDeliveryStatus.QUEUED);
                        queued++;
                    } else if ("NO_CONSENT".equals(outcome.failureCode())
                            || "NO_WHATSAPP_ACCOUNT".equals(outcome.failureCode())
                            || "NO_ELIGIBLE_GUARDIAN".equals(outcome.failureCode())
                            || "WHATSAPP_DISABLED".equals(outcome.failureCode())) {
                        rec.setDeliveryStatus(RecipientDeliveryStatus.SKIPPED_OPT_OUT);
                        rec.setSkipReason(outcome.failureReason());
                        skipped++;
                    } else {
                        rec.setDeliveryStatus(RecipientDeliveryStatus.FAILED);
                        rec.setSkipReason(outcome.failureReason());
                        failed++;
                    }
                    recipientRepository.save(rec);
                }
                auditRecorder.record(
                        cw.tenantId(), actorUserId,
                        "ANNOUNCEMENT_SCHEDULED_DISPATCHED",
                        "ANNOUNCEMENT", cw.announcementId().toString(), null,
                        Map.of("scope", cw.scope(), "targetedCount", cw.targetedCount(), "sentCount", sent)
                );
                return new RecipientCounts(sent, queued, skipped, failed);
            });

            if (counts != null) {
                totalSent += counts.sent();
                totalQueued += counts.queued();
                totalSkipped += counts.skipped();
                totalFailed += counts.failed();
            }
        }

        return new AcademicDtos.AnnouncementDispatchSummary(
                claimed.size(), totalSent, totalQueued, totalSkipped, totalFailed
        );
    }

    // --- Scheduled Multi-Category Reminders (Tests, Pending Attendance, Upcoming Classes, Unresolved Fees) ---

    @Transactional(readOnly = true)
    public List<AcademicDtos.ScheduledReminderDto> listScheduledReminders() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return reminderRepository.findByTenantIdOrderByTargetDateDescCreatedAtDesc(tenantId).stream()
                .map(AcademicDtos.ScheduledReminderDto::from)
                .toList();
    }

    public AcademicDtos.ReminderEvaluationResult evaluateAndDispatchReminders(LocalDate targetDateOverride) {
        TenantContext ctx = requireContext();
        return evaluateAndDispatchRemindersForTenant(ctx.tenantId(), ctx.userId(), targetDateOverride);
    }

    public AcademicDtos.ReminderEvaluationResult evaluateAndDispatchRemindersForTenant(
            UUID tenantId,
            UUID actorUserId,
            LocalDate targetDateOverride
    ) {
        PreparedReminderEvaluation prepared = txTemplate.execute(status -> {
            TenantProfileDto centre = tenantService.findSummary(tenantId)
                    .orElseThrow(() -> new IllegalStateException("Tenant not found: " + tenantId));
            LocalDate today = targetDateOverride != null
                    ? targetDateOverride
                    : LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));

            int testsReminded = 0;
            int pendingAttReminded = 0;
            int classesReminded = 0;
            int feesReminded = 0;
            int duplicatesSkipped = 0;
            List<UUID> createdIds = new ArrayList<>();
            List<QueuedReminderOutboxWork> queuedOutboxWork = new ArrayList<>();

            // 1. Upcoming tests (today .. today + 2 days) -> WhatsApp reminder to active enrolled batch students
            List<AcademicTest> upcomingTests = testRepository.findByTenantIdAndTestDateBetweenAndStatus(
                    tenantId, today, today.plusDays(2), TestStatus.PUBLISHED
            );
            for (AcademicTest test : upcomingTests) {
                String key = "TEST:" + test.getId() + ":" + test.getTestDate();
                if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                    duplicatesSkipped++;
                    continue;
                }
                String summary = "Upcoming test '" + test.getTitle() + "' (" + test.getSubjectName() + ") on " + test.getTestDate();
                Set<UUID> batchStudents = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, test.getBatchId());
                ScheduledReminder sr = saveReminder(
                        tenantId, ReminderKind.TEST, test.getId(), test.getBatchId(), null, test.getTestDate(),
                        summary,
                        batchStudents.isEmpty() ? ScheduledReminderStatus.SKIPPED : ScheduledReminderStatus.SCHEDULED,
                        "WHATSAPP",
                        0,
                        key
                );
                enqueueBatchReminderOutbox(
                        tenantId, sr.getId(), centre.name(), summary,
                        "SCHEDULE_REMINDER_TEST", batchStudents, queuedOutboxWork
                );
                createdIds.add(sr.getId());
                testsReminded++;
            }

            // 2. Pending attendance sessions -> honest internal staff alert (PENDING_ACTION), never fake WhatsApp SENT
            //    Upcoming scheduled classes -> WhatsApp reminder to active enrolled batch students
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
                            ScheduledReminderStatus.PENDING_ACTION,
                            "INTERNAL_STAFF",
                            0,
                            key
                    );
                    createdIds.add(sr.getId());
                    pendingAttReminded++;
                } else if (s.getSessionDate().isAfter(today) && s.getStatus() == SessionStatus.SCHEDULED) {
                    String key = "CLASS:" + s.getId() + ":" + s.getSessionDate();
                    if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()) {
                        duplicatesSkipped++;
                        continue;
                    }
                    String summary = "Upcoming class reminder scheduled for " + s.getSessionDate();
                    Set<UUID> batchStudents = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, s.getBatchId());
                    ScheduledReminder sr = saveReminder(
                            tenantId, ReminderKind.CLASS, s.getId(), s.getBatchId(), null, s.getSessionDate(),
                            summary,
                            batchStudents.isEmpty() ? ScheduledReminderStatus.SKIPPED : ScheduledReminderStatus.SCHEDULED,
                            "WHATSAPP",
                            0,
                            key
                    );
                    enqueueBatchReminderOutbox(
                            tenantId, sr.getId(), centre.name(), summary,
                            "SCHEDULE_REMINDER_CLASS", batchStudents, queuedOutboxWork
                    );
                    createdIds.add(sr.getId());
                    classesReminded++;
                }
            }

            // 3. Unresolved open/overdue fee invoices (routed via durable outbox, avoiding same-day duplicates with FeeReminderService)
            List<FeeInvoice> openInvoices = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId).stream()
                    .filter(inv -> inv.getStatus() != InvoiceStatus.VOID
                            && inv.getStatus() != InvoiceStatus.PAID
                            && inv.getStatus() != InvoiceStatus.WAIVED
                            && inv.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0)
                    .toList();
            for (FeeInvoice inv : openInvoices) {
                String key = "FEE:" + inv.getId() + ":" + today;
                if (reminderRepository.findByTenantIdAndIdempotencyKey(tenantId, key).isPresent()
                        || feeReminderRepository.existsByTenantIdAndInvoiceIdAndScheduledDate(tenantId, inv.getId(), today)) {
                    duplicatesSkipped++;
                    continue;
                }
                UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                        tenantId,
                        inv.getStudentId(),
                        "SCHEDULED_FEE_REMINDER",
                        "SCHEDULE_REMINDER",
                        REMINDER_TEMPLATE_CODE,
                        "Scheduled Centre Reminder",
                        "Reminder from {{1}}: {{2}}",
                        List.of(
                                centre.name(),
                                "Invoice " + inv.getInvoiceNumber() + " has unresolved balance "
                                        + centre.currencyCode() + " " + inv.getBalanceAmount()
                        ),
                        "FEE_INVOICE",
                        inv.getId()
                ));
                ScheduledReminder sr = saveReminder(
                        tenantId, ReminderKind.UNRESOLVED_FEES, inv.getId(), null, inv.getStudentId(), today,
                        "Unresolved invoice " + inv.getInvoiceNumber() + " balance " + centre.currencyCode() + " " + inv.getBalanceAmount(),
                        ScheduledReminderStatus.SCHEDULED,
                        "WHATSAPP",
                        0,
                        key
                );
                queuedOutboxWork.add(new QueuedReminderOutboxWork(sr.getId(), outboxId));
                createdIds.add(sr.getId());
                feesReminded++;
            }

            auditRecorder.record(
                    tenantId, actorUserId, "SCHEDULED_REMINDERS_EVALUATED", "REMINDER",
                    today.toString(), null,
                    Map.of(
                            "tests", testsReminded,
                            "pendingAttendance", pendingAttReminded,
                            "classes", classesReminded,
                            "fees", feesReminded
                    )
            );

            return new PreparedReminderEvaluation(
                    today, testsReminded, pendingAttReminded, classesReminded,
                    feesReminded, duplicatesSkipped, createdIds, queuedOutboxWork
            );
        });

        if (prepared == null) {
            throw new IllegalStateException("Failed to prepare reminder evaluation.");
        }

        if (!prepared.queuedOutboxWork().isEmpty()) {
            Map<UUID, List<NotificationWorkerService.ImmediateDispatchResult>> outcomesByReminder = new LinkedHashMap<>();
            for (QueuedReminderOutboxWork work : prepared.queuedOutboxWork()) {
                NotificationWorkerService.ImmediateDispatchResult outcome =
                        workerService.processOutboxEventAndDeliverNow(work.outboxId());
                outcomesByReminder
                        .computeIfAbsent(work.scheduledReminderId(), k -> new ArrayList<>())
                        .add(outcome);
            }
            txTemplate.executeWithoutResult(status -> {
                for (Map.Entry<UUID, List<NotificationWorkerService.ImmediateDispatchResult>> entry : outcomesByReminder.entrySet()) {
                    reminderRepository.findById(entry.getKey()).ifPresent(sr -> {
                        int sent = 0;
                        int queued = 0;
                        for (NotificationWorkerService.ImmediateDispatchResult res : entry.getValue()) {
                            if (res.sent()) {
                                sent++;
                            } else if (res.queuedForRetry()) {
                                queued++;
                            }
                        }
                        sr.setDispatchedCount(sent);
                        if (sent > 0) {
                            sr.setStatus(ScheduledReminderStatus.SENT);
                        } else if (queued > 0) {
                            sr.setStatus(ScheduledReminderStatus.SCHEDULED);
                        } else {
                            sr.setStatus(ScheduledReminderStatus.SKIPPED);
                        }
                        reminderRepository.save(sr);
                    });
                }
            });
        }

        List<AcademicDtos.ScheduledReminderDto> createdDtos = prepared.createdIds().isEmpty()
                ? List.of()
                : reminderRepository.findAllById(prepared.createdIds()).stream()
                        .map(AcademicDtos.ScheduledReminderDto::from)
                        .toList();

        return new AcademicDtos.ReminderEvaluationResult(
                prepared.today(),
                prepared.testsReminded(),
                prepared.pendingAttReminded(),
                prepared.classesReminded(),
                prepared.feesReminded(),
                prepared.duplicatesSkipped(),
                createdDtos
        );
    }

    private void enqueueBatchReminderOutbox(
            UUID tenantId,
            UUID scheduledReminderId,
            String centreName,
            String summary,
            String eventType,
            Collection<UUID> studentIds,
            List<QueuedReminderOutboxWork> sink
    ) {
        if (studentIds == null || studentIds.isEmpty()) {
            return;
        }
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        for (UUID studentId : studentIds) {
            StudentDtos.StudentBrief sb = briefs.get(studentId);
            if (sb == null || sb.status() != StudentStatus.ACTIVE) {
                continue;
            }
            UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                    tenantId,
                    studentId,
                    eventType,
                    "SCHEDULE_REMINDER",
                    REMINDER_TEMPLATE_CODE,
                    "Scheduled Centre Reminder",
                    "Reminder from {{1}}: {{2}}",
                    List.of(centreName, summary),
                    "SCHEDULED_REMINDER",
                    scheduledReminderId
            ));
            sink.add(new QueuedReminderOutboxWork(scheduledReminderId, outboxId));
        }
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
            String channel,
            int dispatchedCount,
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
        sr.setChannel(channel);
        sr.setDispatchedCount(dispatchedCount);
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

    private record PreparedAnnouncement(
            UUID announcementId,
            List<QueuedRecipientWork> queued,
            AcademicDtos.AnnouncementDto hydrated,
            boolean alreadyCompleted
    ) {
    }

    private record QueuedRecipientWork(UUID recipientId, UUID outboxId) {
    }

    private record DispatchedRecipientWork(
            UUID recipientId,
            NotificationWorkerService.ImmediateDispatchResult outcome
    ) {
    }

    private record ClaimedAnnouncementWork(
            UUID tenantId,
            UUID announcementId,
            String scope,
            int targetedCount,
            List<QueuedRecipientWork> queued
    ) {
    }

    private record RecipientCounts(int sent, int queued, int skipped, int failed) {
    }

    private record PreparedReminderEvaluation(
            LocalDate today,
            int testsReminded,
            int pendingAttReminded,
            int classesReminded,
            int feesReminded,
            int duplicatesSkipped,
            List<UUID> createdIds,
            List<QueuedReminderOutboxWork> queuedOutboxWork
    ) {
    }

    private record QueuedReminderOutboxWork(UUID scheduledReminderId, UUID outboxId) {
    }
}
