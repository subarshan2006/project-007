package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.domain.AdjustmentType;
import com.tutorflow.fee.domain.BillingFrequency;
import com.tutorflow.fee.domain.DiscountType;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.FeeReminder;
import com.tutorflow.fee.domain.FeeStructure;
import com.tutorflow.fee.domain.InvoiceItem;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.Payment;
import com.tutorflow.fee.domain.PaymentAdjustment;
import com.tutorflow.fee.domain.PaymentAllocation;
import com.tutorflow.fee.domain.PaymentMethod;
import com.tutorflow.fee.domain.ProrationPolicy;
import com.tutorflow.fee.domain.ReminderStage;
import com.tutorflow.fee.domain.ReminderStatus;
import com.tutorflow.fee.domain.StudentFeeDiscount;
import com.tutorflow.fee.domain.VerificationStatus;

/**
 * Canonical Sprint 7 DTOs for fee structures, discounts, monthly/custom invoices,
 * immutable payment receipts & allocations, adjustments, reconciliation, and fee reminders.
 */
public final class FeeDtos {

    private FeeDtos() {
    }

    public record FeeStructureDto(
            UUID id,
            UUID batchId,
            String batchName,
            String code,
            String name,
            BillingFrequency billingFrequency,
            BigDecimal amount,
            int dueDayOfMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            ProrationPolicy prorationPolicy,
            BigDecimal lateFeeAmount,
            int lateFeeGraceDays,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static FeeStructureDto from(FeeStructure fs, String batchName) {
            return new FeeStructureDto(
                    fs.getId(),
                    fs.getBatchId(),
                    batchName,
                    fs.getCode(),
                    fs.getName(),
                    fs.getBillingFrequency(),
                    fs.getAmount(),
                    fs.getDueDayOfMonth(),
                    fs.getEffectiveFrom(),
                    fs.getEffectiveTo(),
                    fs.getProrationPolicy(),
                    fs.getLateFeeAmount(),
                    fs.getLateFeeGraceDays(),
                    fs.isActive(),
                    fs.getCreatedAt(),
                    fs.getUpdatedAt()
            );
        }
    }

    public record StudentFeeDiscountDto(
            UUID id,
            UUID studentId,
            String studentName,
            UUID batchId,
            String batchName,
            DiscountType discountType,
            BigDecimal discountValue,
            String reason,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active,
            Instant createdAt
    ) {
        public static StudentFeeDiscountDto from(StudentFeeDiscount d, String studentName, String batchName) {
            return new StudentFeeDiscountDto(
                    d.getId(),
                    d.getStudentId(),
                    studentName,
                    d.getBatchId(),
                    batchName,
                    d.getDiscountType(),
                    d.getDiscountValue(),
                    d.getReason(),
                    d.getEffectiveFrom(),
                    d.getEffectiveTo(),
                    d.isActive(),
                    d.getCreatedAt()
            );
        }
    }

    public record InvoiceItemDto(
            UUID id,
            UUID feeStructureId,
            UUID batchId,
            String description,
            BigDecimal quantity,
            BigDecimal unitAmount,
            BigDecimal discountAmount,
            BigDecimal lineTotal,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
        public static InvoiceItemDto from(InvoiceItem i) {
            return new InvoiceItemDto(
                    i.getId(),
                    i.getFeeStructureId(),
                    i.getBatchId(),
                    i.getDescription(),
                    i.getQuantity(),
                    i.getUnitAmount(),
                    i.getDiscountAmount(),
                    i.getLineTotal(),
                    i.getPeriodStart(),
                    i.getPeriodEnd()
            );
        }
    }

    public record AdjustmentDto(
            UUID id,
            UUID invoiceId,
            UUID paymentId,
            AdjustmentType adjustmentType,
            BigDecimal amount,
            String reason,
            String referenceNumber,
            UUID createdByUserId,
            Instant createdAt
    ) {
        public static AdjustmentDto from(PaymentAdjustment a) {
            return new AdjustmentDto(
                    a.getId(),
                    a.getInvoiceId(),
                    a.getPaymentId(),
                    a.getAdjustmentType(),
                    a.getAmount(),
                    a.getReason(),
                    a.getReferenceNumber(),
                    a.getCreatedByUserId(),
                    a.getCreatedAt()
            );
        }
    }

    public record InvoiceDto(
            UUID id,
            UUID studentId,
            String studentName,
            String admissionNumber,
            String invoiceNumber,
            String billingMonth,
            boolean custom,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate originalDueDate,
            boolean adjustedForHoliday,
            String currencyCode,
            BigDecimal subtotalAmount,
            BigDecimal discountAmount,
            BigDecimal lateFeeAmount,
            BigDecimal waivedAmount,
            BigDecimal totalAmount,
            BigDecimal paidAmount,
            BigDecimal refundedAmount,
            BigDecimal balanceAmount,
            InvoiceStatus status,
            ReminderStage reminderStage,
            Instant lastRemindedAt,
            String notes,
            long version,
            List<InvoiceItemDto> items,
            List<AdjustmentDto> adjustments,
            boolean remindersPaused,
            int reminderCount,
            String reminderPauseReason
    ) {
        public InvoiceDto(
                UUID id, UUID studentId, String studentName, String admissionNumber, String invoiceNumber,
                String billingMonth, boolean custom, LocalDate issueDate, LocalDate dueDate,
                LocalDate originalDueDate, boolean adjustedForHoliday, String currencyCode,
                BigDecimal subtotalAmount, BigDecimal discountAmount, BigDecimal lateFeeAmount,
                BigDecimal waivedAmount, BigDecimal totalAmount, BigDecimal paidAmount,
                BigDecimal refundedAmount, BigDecimal balanceAmount, InvoiceStatus status,
                ReminderStage reminderStage, Instant lastRemindedAt, String notes, long version,
                List<InvoiceItemDto> items, List<AdjustmentDto> adjustments
        ) {
            this(id, studentId, studentName, admissionNumber, invoiceNumber, billingMonth, custom,
                    issueDate, dueDate, originalDueDate, adjustedForHoliday, currencyCode,
                    subtotalAmount, discountAmount, lateFeeAmount, waivedAmount, totalAmount,
                    paidAmount, refundedAmount, balanceAmount, status, reminderStage,
                    lastRemindedAt, notes, version, items, adjustments, false, 0, null);
        }

        public static InvoiceDto from(
                FeeInvoice inv,
                String studentName,
                String admissionNumber,
                List<InvoiceItemDto> items,
                List<AdjustmentDto> adjustments
        ) {
            return new InvoiceDto(
                    inv.getId(),
                    inv.getStudentId(),
                    studentName,
                    admissionNumber,
                    inv.getInvoiceNumber(),
                    inv.getBillingMonth(),
                    inv.isCustom(),
                    inv.getIssueDate(),
                    inv.getDueDate(),
                    inv.getOriginalDueDate(),
                    inv.isAdjustedForHoliday(),
                    inv.getCurrencyCode(),
                    inv.getSubtotalAmount(),
                    inv.getDiscountAmount(),
                    inv.getLateFeeAmount(),
                    inv.getWaivedAmount(),
                    inv.getTotalAmount(),
                    inv.getPaidAmount(),
                    inv.getRefundedAmount(),
                    inv.getBalanceAmount(),
                    inv.getStatus(),
                    inv.getReminderStage(),
                    inv.getLastRemindedAt(),
                    inv.getNotes(),
                    inv.getVersion(),
                    items != null ? items : List.of(),
                    adjustments != null ? adjustments : List.of(),
                    inv.isRemindersPaused(),
                    inv.getReminderCount(),
                    inv.getReminderPauseReason()
            );
        }
    }

    public record FeeReminderConfigDto(
            boolean remindersEnabled,
            int upcomingDaysBefore,
            int overdueRepeatDays,
            int maxRemindersPerInvoice,
            String quietHoursStart,
            String quietHoursEnd
    ) {
        public static FeeReminderConfigDto defaults() {
            return new FeeReminderConfigDto(true, 2, 2, 6, "21:00", "08:00");
        }
    }

    public record MonthlyBillingRunSummary(
            String billingMonth,
            int eligibleStudentsEvaluated,
            int invoicesCreated,
            int skippedAlreadyBilled,
            int skippedNoApplicableFee,
            BigDecimal totalAmountBilled,
            List<InvoiceDto> createdInvoices
    ) {
    }

    public record PaymentAllocationDto(
            UUID id,
            UUID invoiceId,
            String invoiceNumber,
            BigDecimal allocatedAmount,
            boolean active
    ) {
        public static PaymentAllocationDto from(PaymentAllocation pa, String invoiceNumber) {
            return new PaymentAllocationDto(
                    pa.getId(),
                    pa.getInvoiceId(),
                    invoiceNumber,
                    pa.getAllocatedAmount(),
                    pa.isActive()
            );
        }
    }

    public record PaymentDto(
            UUID id,
            UUID studentId,
            String studentName,
            String receiptNumber,
            PaymentMethod paymentMethod,
            String referenceNumber,
            BigDecimal amount,
            BigDecimal allocatedAmount,
            BigDecimal unallocatedAmount,
            String currencyCode,
            LocalDate paymentDate,
            UUID receivedByUserId,
            String receivedByName,
            VerificationStatus verificationStatus,
            UUID verifiedByUserId,
            Instant verifiedAt,
            String verificationNotes,
            String notes,
            Instant createdAt,
            List<PaymentAllocationDto> allocations
    ) {
        public static PaymentDto from(
                Payment p,
                String studentName,
                List<PaymentAllocationDto> allocations
        ) {
            return new PaymentDto(
                    p.getId(),
                    p.getStudentId(),
                    studentName,
                    p.getReceiptNumber(),
                    p.getPaymentMethod(),
                    p.getReferenceNumber(),
                    p.getAmount(),
                    p.getAllocatedAmount(),
                    p.getUnallocatedAmount(),
                    p.getCurrencyCode(),
                    p.getPaymentDate(),
                    p.getReceivedByUserId(),
                    p.getReceivedByName(),
                    p.getVerificationStatus(),
                    p.getVerifiedByUserId(),
                    p.getVerifiedAt(),
                    p.getVerificationNotes(),
                    p.getNotes(),
                    p.getCreatedAt(),
                    allocations != null ? allocations : List.of()
            );
        }
    }

    public record LedgerReconciliationDto(
            String currencyCode,
            int totalInvoices,
            int openInvoicesCount,
            int overdueInvoicesCount,
            BigDecimal totalBilled,
            BigDecimal totalDiscounts,
            BigDecimal totalLateFees,
            BigDecimal totalWaived,
            BigDecimal totalVerifiedCollected,
            BigDecimal totalRefunded,
            BigDecimal netCollected,
            BigDecimal totalOutstanding,
            BigDecimal pendingVerificationAmount,
            BigDecimal overdueAmount,
            boolean reconciled
    ) {
    }

    public record FeeReminderDto(
            UUID id,
            UUID invoiceId,
            String invoiceNumber,
            UUID studentId,
            String studentName,
            UUID guardianId,
            UUID notificationId,
            ReminderStage reminderType,
            LocalDate scheduledDate,
            ReminderStatus status,
            String skipReason,
            Instant sentAt
    ) {
        public static FeeReminderDto from(FeeReminder r, String invoiceNumber, String studentName) {
            return new FeeReminderDto(
                    r.getId(),
                    r.getInvoiceId(),
                    invoiceNumber,
                    r.getStudentId(),
                    studentName,
                    r.getGuardianId(),
                    r.getNotificationId(),
                    r.getReminderType(),
                    r.getScheduledDate(),
                    r.getStatus(),
                    r.getSkipReason(),
                    r.getSentAt()
            );
        }
    }

    public record ReminderRunSummary(
            LocalDate evaluatedDate,
            int invoicesEvaluated,
            int sentCount,
            int skippedCount,
            List<FeeReminderDto> reminders
    ) {
    }

    public record FeeDashboardSummary(
            int pendingInvoicesCount,
            String overdueAmount
    ) {
    }

    public record BulkMarkPaidSummary(
            int markedCount,
            int skippedCount,
            BigDecimal totalCollected,
            List<PaymentDto> createdPayments
    ) {
    }
}
