package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.FeeReminder;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.ReminderStage;
import com.tutorflow.fee.domain.ReminderStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.FeeReminderRepository;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluates UPCOMING, DUE_DATE, and OVERDUE fee reminders idempotently,
 * strictly excluding settled invoices and delegating to NotificationService
 * so guardian consent and WhatsApp preferences are respected.
 */
@Service
public class FeeReminderService {

    private final FeeInvoiceRepository invoiceRepository;
    private final FeeReminderRepository reminderRepository;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public FeeReminderService(
            FeeInvoiceRepository invoiceRepository,
            FeeReminderRepository reminderRepository,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            StudentService studentService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.invoiceRepository = invoiceRepository;
        this.reminderRepository = reminderRepository;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public FeeDtos.ReminderRunSummary runDueReminders(LocalDate overrideDate, int upcomingWindowDays) {
        TenantContext ctx = requireContext();
        return runDueRemindersForTenant(ctx.tenantId(), ctx.userId(), overrideDate, upcomingWindowDays);
    }

    public FeeDtos.ReminderRunSummary runDueRemindersForTenant(
            UUID tenantId,
            UUID actorUserId,
            LocalDate overrideDate,
            int upcomingWindowDays
    ) {
        int windowDays = Math.max(upcomingWindowDays, 0);

        PreparedRemindersBatch prepared = txTemplate.execute(status -> {
            TenantProfileDto centre = tenantService.findSummary(tenantId)
                    .orElseThrow(() -> new IllegalStateException("Tenant not found: " + tenantId));
            LocalDate asOfDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());

            List<FeeInvoice> openInvoices = invoiceRepository.findByTenantIdAndStatusInOrderByDueDateAsc(
                    tenantId,
                    List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE)
            );

            Set<UUID> studentIds = openInvoices.stream().map(FeeInvoice::getStudentId).collect(Collectors.toSet());
            Map<UUID, StudentDtos.StudentBrief> students = studentIds.isEmpty()
                    ? Map.of()
                    : studentService.findStudentBriefsForTenant(tenantId, studentIds);

            List<QueuedReminderWork> queued = new ArrayList<>();
            for (FeeInvoice staleCandidate : openInvoices) {
                FeeInvoice inv = invoiceRepository.findByIdAndTenantId(staleCandidate.getId(), tenantId).orElse(null);
                if (inv == null || inv.getBalanceAmount().compareTo(BigDecimal.ZERO) <= 0
                        || inv.getStatus() == InvoiceStatus.PAID
                        || inv.getStatus() == InvoiceStatus.WAIVED
                        || inv.getStatus() == InvoiceStatus.VOID) {
                    continue;
                }

                ReminderStage stage = resolveReminderStage(asOfDate, inv.getDueDate(), windowDays);
                if (stage == null) {
                    continue;
                }
                if (reminderRepository.existsByTenantIdAndInvoiceIdAndReminderTypeAndScheduledDate(
                        tenantId, inv.getId(), stage, asOfDate)) {
                    continue;
                }
                if (stage == ReminderStage.UPCOMING || stage == ReminderStage.DUE_DATE) {
                    if (reminderRepository.existsByTenantIdAndInvoiceIdAndReminderTypeAndStatusIn(
                            tenantId, inv.getId(), stage, List.of(ReminderStatus.SENT, ReminderStatus.QUEUED))) {
                        continue;
                    }
                } else if (stage == ReminderStage.OVERDUE) {
                    Optional<FeeReminder> lastOverdue = reminderRepository
                            .findFirstByTenantIdAndInvoiceIdAndReminderTypeAndStatusInOrderByScheduledDateDescCreatedAtDesc(
                                    tenantId, inv.getId(), ReminderStage.OVERDUE,
                                    List.of(ReminderStatus.SENT, ReminderStatus.QUEUED)
                            );
                    if (lastOverdue.isPresent()
                            && ChronoUnit.DAYS.between(lastOverdue.get().getScheduledDate(), asOfDate) < 3) {
                        continue;
                    }
                }

                UUID outboxId = notificationService.enqueueFeeReminderOutbox(
                        tenantId,
                        inv.getStudentId(),
                        inv.getId(),
                        stage.name(),
                        inv.getInvoiceNumber(),
                        inv.getBalanceAmount(),
                        inv.getCurrencyCode(),
                        inv.getDueDate(),
                        centre.name()
                );

                FeeReminder reminder = new FeeReminder();
                reminder.setTenantId(tenantId);
                reminder.setInvoiceId(inv.getId());
                reminder.setStudentId(inv.getStudentId());
                reminder.setReminderType(stage);
                reminder.setScheduledDate(asOfDate);
                reminder.setStatus(ReminderStatus.QUEUED);
                FeeReminder savedRem = reminderRepository.saveAndFlush(reminder);

                StudentDtos.StudentBrief sb = students.get(inv.getStudentId());
                queued.add(new QueuedReminderWork(
                        savedRem.getId(),
                        inv.getId(),
                        inv.getInvoiceNumber(),
                        sb != null ? sb.fullName() : "Student",
                        stage,
                        outboxId
                ));
            }
            return new PreparedRemindersBatch(asOfDate, queued);
        });

        if (prepared == null || prepared.items().isEmpty()) {
            LocalDate asOf = prepared != null
                    ? prepared.asOfDate()
                    : todayInZone(tenantService.findSummary(tenantId).orElseThrow().timezone());
            txTemplate.executeWithoutResult(status -> auditRecorder.record(
                    tenantId, actorUserId, "FEE_REMINDERS_PROCESSED", "FEE_REMINDER",
                    asOf.toString(), null, Map.of("sentCount", 0, "skippedCount", 0, "queuedCount", 0)
            ));
            return new FeeDtos.ReminderRunSummary(asOf, 0, 0, 0, List.of());
        }

        List<DispatchedReminderWork> dispatched = new ArrayList<>(prepared.items().size());
        for (QueuedReminderWork item : prepared.items()) {
            NotificationWorkerService.ImmediateDispatchResult dispatch =
                    workerService.processOutboxEventAndDeliverNow(item.outboxEventId());
            dispatched.add(new DispatchedReminderWork(item, dispatch));
        }

        return txTemplate.execute(status -> {
            int sentCount = 0;
            int skippedCount = 0;
            int queuedCount = 0;
            List<FeeDtos.FeeReminderDto> results = new ArrayList<>(dispatched.size());
            Instant now = clock.instant();

            for (DispatchedReminderWork work : dispatched) {
                QueuedReminderWork item = work.item();
                NotificationWorkerService.ImmediateDispatchResult dispatch = work.dispatch();
                FeeReminder reminder = reminderRepository.findById(item.reminderId()).orElseThrow();
                reminder.setGuardianId(dispatch.guardianId());
                reminder.setNotificationId(dispatch.notificationId());

                if (dispatch.sent()) {
                    reminder.setStatus(ReminderStatus.SENT);
                    reminder.setSentAt(now);
                    FeeInvoice inv = invoiceRepository.findByIdAndTenantId(item.invoiceId(), tenantId).orElse(null);
                    if (inv != null) {
                        inv.setReminderStage(item.stage());
                        inv.setLastRemindedAt(now);
                        invoiceRepository.save(inv);
                    }
                    sentCount++;
                } else if (dispatch.queuedForRetry()) {
                    reminder.setStatus(ReminderStatus.QUEUED);
                    queuedCount++;
                } else {
                    reminder.setStatus(ReminderStatus.SKIPPED);
                    reminder.setSkipReason(dispatch.failureCode() != null
                            ? dispatch.failureCode() + ": " + dispatch.failureReason()
                            : dispatch.failureReason());
                    skippedCount++;
                }

                FeeReminder savedRem = reminderRepository.save(reminder);
                results.add(FeeDtos.FeeReminderDto.from(savedRem, item.invoiceNumber(), item.studentName()));
            }

            auditRecorder.record(
                    tenantId,
                    actorUserId,
                    "FEE_REMINDERS_PROCESSED",
                    "FEE_REMINDER",
                    prepared.asOfDate().toString(),
                    null,
                    Map.of("sentCount", sentCount, "skippedCount", skippedCount, "queuedCount", queuedCount)
            );

            return new FeeDtos.ReminderRunSummary(prepared.asOfDate(), results.size(), sentCount, skippedCount, results);
        });
    }

    private record PreparedRemindersBatch(LocalDate asOfDate, List<QueuedReminderWork> items) {
    }

    private record QueuedReminderWork(
            UUID reminderId,
            UUID invoiceId,
            String invoiceNumber,
            String studentName,
            ReminderStage stage,
            UUID outboxEventId
    ) {
    }

    private record DispatchedReminderWork(
            QueuedReminderWork item,
            NotificationWorkerService.ImmediateDispatchResult dispatch
    ) {
    }

    @Transactional(readOnly = true)
    public List<FeeDtos.FeeReminderDto> listReminders() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<FeeReminder> rows = reminderRepository.findByTenantIdOrderByScheduledDateDescCreatedAtDesc(tenantId);
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = rows.stream().map(FeeReminder::getStudentId).collect(Collectors.toSet());
        Set<UUID> invoiceIds = rows.stream().map(FeeReminder::getInvoiceId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        Map<UUID, String> invoiceNumbers = invoiceRepository.findAllById(invoiceIds).stream()
                .filter(i -> tenantId.equals(i.getTenantId()))
                .collect(Collectors.toMap(FeeInvoice::getId, FeeInvoice::getInvoiceNumber));

        return rows.stream()
                .map(r -> {
                    StudentDtos.StudentBrief sb = students.get(r.getStudentId());
                    return FeeDtos.FeeReminderDto.from(
                            r,
                            invoiceNumbers.getOrDefault(r.getInvoiceId(), "INV"),
                            sb != null ? sb.fullName() : "Student"
                    );
                })
                .toList();
    }

    private static ReminderStage resolveReminderStage(LocalDate asOfDate, LocalDate dueDate, int upcomingWindowDays) {
        if (asOfDate.isAfter(dueDate)) {
            return ReminderStage.OVERDUE;
        }
        if (asOfDate.equals(dueDate)) {
            return ReminderStage.DUE_DATE;
        }
        if (upcomingWindowDays > 0 && asOfDate.equals(dueDate.minusDays(upcomingWindowDays))) {
            return ReminderStage.UPCOMING;
        }
        return null;
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
