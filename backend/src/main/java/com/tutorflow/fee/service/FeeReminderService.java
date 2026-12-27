package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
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
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.FeeReminder;
import com.tutorflow.fee.domain.FeeReminderConfig;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.ReminderStage;
import com.tutorflow.fee.domain.ReminderStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.FeeReminderConfigRepository;
import com.tutorflow.fee.repository.FeeReminderRepository;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Evaluates UPCOMING (-2d), DUE_DATE (0d), and OVERDUE (+2d and every 2d thereafter) fee reminders
 * idempotently, strictly excluding settled/paused/maxed invoices, respecting quiet hours, and
 * reminding only about unpaid balances.
 */
@Service
public class FeeReminderService {

    private final FeeInvoiceRepository invoiceRepository;
    private final FeeReminderRepository reminderRepository;
    private final FeeReminderConfigRepository configRepository;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    @Autowired
    public FeeReminderService(
            FeeInvoiceRepository invoiceRepository,
            FeeReminderRepository reminderRepository,
            FeeReminderConfigRepository configRepository,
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
        this.configRepository = configRepository;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public FeeDtos.FeeReminderConfigDto getConfig() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return loadConfigForTenant(tenantId);
    }

    @Transactional
    public FeeDtos.FeeReminderConfigDto updateConfig(FeeDtos.FeeReminderConfigDto req) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        FeeReminderConfig entity = configRepository.findByTenantId(tenantId).orElseGet(() -> {
            FeeReminderConfig fresh = new FeeReminderConfig();
            fresh.setTenantId(tenantId);
            return fresh;
        });
        entity.setRemindersEnabled(req.remindersEnabled());
        entity.setUpcomingDaysBefore(Math.max(1, Math.min(14, req.upcomingDaysBefore())));
        entity.setOverdueRepeatDays(Math.max(1, Math.min(14, req.overdueRepeatDays())));
        entity.setMaxRemindersPerInvoice(Math.max(1, Math.min(30, req.maxRemindersPerInvoice())));
        entity.setQuietHoursStart(normalizeHHmm(req.quietHoursStart(), "21:00"));
        entity.setQuietHoursEnd(normalizeHHmm(req.quietHoursEnd(), "08:00"));
        FeeReminderConfig saved = configRepository.save(entity);
        auditRecorder.record(tenantId, ctx.userId(), "FEE_REMINDER_CONFIG_UPDATED", "FEE_REMINDER_CONFIG",
                saved.getId().toString(), null, Map.of("maxReminders", saved.getMaxRemindersPerInvoice(), "repeatDays", saved.getOverdueRepeatDays()));
        return toConfigDto(saved);
    }

    @Transactional
    public FeeDtos.InvoiceDto pauseInvoiceReminders(UUID invoiceId, boolean paused, String reason) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        FeeInvoice inv = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Invoice not found."));
        inv.setRemindersPaused(paused);
        inv.setReminderPauseReason(paused && StringUtils.hasText(reason) ? reason.trim() : null);
        FeeInvoice saved = invoiceRepository.save(inv);
        auditRecorder.record(tenantId, ctx.userId(), paused ? "INVOICE_REMINDERS_PAUSED" : "INVOICE_REMINDERS_RESUMED",
                "FEE_INVOICE", saved.getId().toString(), null, Map.of("paused", paused));
        StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(saved.getStudentId()))
                .get(saved.getStudentId());
        return FeeDtos.InvoiceDto.from(saved, sb != null ? sb.fullName() : "Student",
                sb != null ? sb.admissionNumber() : "", List.of(), List.of());
    }

    @Transactional
    public FeeDtos.InvoiceDto extendInvoiceDueDate(UUID invoiceId, LocalDate newDueDate, String reason) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (newDueDate == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "New due date is required.");
        }
        FeeInvoice inv = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Invoice not found."));
        LocalDate oldDue = inv.getDueDate();
        inv.setDueDate(newDueDate);
        if (inv.getStatus() == InvoiceStatus.OVERDUE && !newDueDate.isBefore(todayInZone("Asia/Kolkata"))) {
            inv.setStatus(inv.getPaidAmount().compareTo(BigDecimal.ZERO) > 0
                    ? InvoiceStatus.PARTIALLY_PAID : InvoiceStatus.ISSUED);
        }
        if (StringUtils.hasText(reason)) {
            inv.setNotes((StringUtils.hasText(inv.getNotes()) ? inv.getNotes() + " | " : "") + "Due extended: " + reason.trim());
        }
        FeeInvoice saved = invoiceRepository.save(inv);
        auditRecorder.record(tenantId, ctx.userId(), "INVOICE_DUE_EXTENDED", "FEE_INVOICE", saved.getId().toString(),
                Map.of("dueDate", oldDue.toString()), Map.of("dueDate", newDueDate.toString()));
        StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(saved.getStudentId()))
                .get(saved.getStudentId());
        return FeeDtos.InvoiceDto.from(saved, sb != null ? sb.fullName() : "Student",
                sb != null ? sb.admissionNumber() : "", List.of(), List.of());
    }

    public FeeDtos.ReminderRunSummary runDueReminders(LocalDate overrideDate, int upcomingWindowDays) {
        TenantContext ctx = requireContext();
        return runDueRemindersForTenant(ctx.tenantId(), ctx.userId(), overrideDate, upcomingWindowDays, overrideDate != null);
    }

    public FeeDtos.ReminderRunSummary runDueRemindersForTenant(
            UUID tenantId,
            UUID actorUserId,
            LocalDate overrideDate,
            int upcomingWindowDays
    ) {
        return runDueRemindersForTenant(tenantId, actorUserId, overrideDate, upcomingWindowDays, false);
    }

    public FeeDtos.ReminderRunSummary runDueRemindersForTenant(
            UUID tenantId,
            UUID actorUserId,
            LocalDate overrideDate,
            int upcomingWindowDays,
            boolean bypassQuietHours
    ) {
        FeeDtos.FeeReminderConfigDto cfg = loadConfigForTenant(tenantId);
        int windowDays = upcomingWindowDays > 0 ? upcomingWindowDays : cfg.upcomingDaysBefore();

        PreparedRemindersBatch prepared = txTemplate.execute(status -> {
            TenantProfileDto centre = tenantService.findSummary(tenantId)
                    .orElseThrow(() -> new IllegalStateException("Tenant not found: " + tenantId));
            ZoneId zone = ZoneId.of(centre.timezone());
            LocalDate asOfDate = overrideDate != null ? overrideDate : LocalDate.now(clock.withZone(zone));
            LocalTime nowLocalTime = LocalTime.now(clock.withZone(zone));

            if (!cfg.remindersEnabled()) {
                return new PreparedRemindersBatch(asOfDate, List.of());
            }
            if (!bypassQuietHours && isWithinQuietHours(nowLocalTime, cfg.quietHoursStart(), cfg.quietHoursEnd())) {
                return new PreparedRemindersBatch(asOfDate, List.of());
            }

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
                        || inv.getStatus() == InvoiceStatus.VOID
                        || inv.isRemindersPaused()
                        || inv.getReminderCount() >= cfg.maxRemindersPerInvoice()) {
                    continue;
                }

                ReminderStage stage = resolveReminderStage(asOfDate, inv.getDueDate(), windowDays, cfg.overdueRepeatDays());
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
                            && ChronoUnit.DAYS.between(lastOverdue.get().getScheduledDate(), asOfDate) < cfg.overdueRepeatDays()) {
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
                        inv.setReminderCount(inv.getReminderCount() + 1);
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

    private FeeDtos.FeeReminderConfigDto loadConfigForTenant(UUID tenantId) {
        if (configRepository == null) {
            return FeeDtos.FeeReminderConfigDto.defaults();
        }
        return configRepository.findByTenantId(tenantId)
                .map(FeeReminderService::toConfigDto)
                .orElseGet(FeeDtos.FeeReminderConfigDto::defaults);
    }

    private static FeeDtos.FeeReminderConfigDto toConfigDto(FeeReminderConfig c) {
        return new FeeDtos.FeeReminderConfigDto(
                c.isRemindersEnabled(),
                c.getUpcomingDaysBefore(),
                c.getOverdueRepeatDays(),
                c.getMaxRemindersPerInvoice(),
                c.getQuietHoursStart(),
                c.getQuietHoursEnd()
        );
    }

    static boolean isWithinQuietHours(LocalTime now, String startStr, String endStr) {
        try {
            LocalTime start = LocalTime.parse(startStr);
            LocalTime end = LocalTime.parse(endStr);
            if (start.equals(end)) return false;
            if (start.isBefore(end)) {
                return !now.isBefore(start) && now.isBefore(end);
            }
            // Overnight window, e.g. 21:00 -> 08:00
            return !now.isBefore(start) || now.isBefore(end);
        } catch (Exception ex) {
            return false;
        }
    }

    private static String normalizeHHmm(String val, String fallback) {
        if (!StringUtils.hasText(val)) return fallback;
        try {
            return LocalTime.parse(val.trim()).toString().substring(0, 5);
        } catch (Exception ex) {
            return fallback;
        }
    }

    static ReminderStage resolveReminderStage(LocalDate asOfDate, LocalDate dueDate, int upcomingWindowDays, int overdueDelayDays) {
        if (!asOfDate.isBefore(dueDate.plusDays(Math.max(1, overdueDelayDays)))) {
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
