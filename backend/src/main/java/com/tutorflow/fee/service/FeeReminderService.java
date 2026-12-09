package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final StudentService studentService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public FeeReminderService(
            FeeInvoiceRepository invoiceRepository,
            FeeReminderRepository reminderRepository,
            NotificationService notificationService,
            StudentService studentService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.invoiceRepository = invoiceRepository;
        this.reminderRepository = reminderRepository;
        this.notificationService = notificationService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional
    public FeeDtos.ReminderRunSummary runDueReminders(LocalDate overrideDate, int upcomingWindowDays) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate asOfDate = overrideDate != null ? overrideDate : todayInZone(centre.timezone());
        int windowDays = Math.max(upcomingWindowDays, 0);

        List<FeeInvoice> openInvoices = invoiceRepository.findByTenantIdAndStatusInOrderByDueDateAsc(
                tenantId,
                List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE)
        );

        Set<UUID> studentIds = openInvoices.stream().map(FeeInvoice::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);

        int sentCount = 0;
        int skippedCount = 0;
        List<FeeDtos.FeeReminderDto> results = new ArrayList<>();

        for (FeeInvoice staleCandidate : openInvoices) {
            // Re-read authoritative row to prevent sending reminder right after concurrent payment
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

            NotificationService.FeeReminderDispatchOutcome dispatch =
                    notificationService.sendFeeReminderNotification(
                            tenantId,
                            inv.getStudentId(),
                            stage.name(),
                            inv.getInvoiceNumber(),
                            inv.getBalanceAmount(),
                            inv.getCurrencyCode(),
                            inv.getDueDate()
                    );

            FeeReminder reminder = new FeeReminder();
            reminder.setTenantId(tenantId);
            reminder.setInvoiceId(inv.getId());
            reminder.setStudentId(inv.getStudentId());
            reminder.setGuardianId(dispatch.guardianId());
            reminder.setNotificationId(dispatch.notificationId());
            reminder.setReminderType(stage);
            reminder.setScheduledDate(asOfDate);

            if (dispatch.sent()) {
                reminder.setStatus(ReminderStatus.SENT);
                reminder.setSentAt(clock.instant());
                inv.setReminderStage(stage);
                inv.setLastRemindedAt(clock.instant());
                invoiceRepository.save(inv);
                sentCount++;
            } else {
                reminder.setStatus(ReminderStatus.SKIPPED);
                reminder.setSkipReason(dispatch.failureCode() != null
                        ? dispatch.failureCode() + ": " + dispatch.failureReason()
                        : dispatch.failureReason());
                skippedCount++;
            }

            FeeReminder savedRem = reminderRepository.save(reminder);
            StudentDtos.StudentBrief sb = students.get(inv.getStudentId());
            results.add(FeeDtos.FeeReminderDto.from(
                    savedRem,
                    inv.getInvoiceNumber(),
                    sb != null ? sb.fullName() : "Student"
            ));
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "FEE_REMINDERS_PROCESSED",
                "FEE_REMINDER",
                asOfDate.toString(),
                null,
                Map.of("sentCount", sentCount, "skippedCount", skippedCount)
        );

        return new FeeDtos.ReminderRunSummary(asOfDate, results.size(), sentCount, skippedCount, results);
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
        LocalDate upcomingStart = dueDate.minusDays(upcomingWindowDays);
        if (!asOfDate.isBefore(upcomingStart)) {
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
