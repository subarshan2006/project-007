package com.tutorflow.fee.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.common.web.PageResponse;
import com.tutorflow.fee.domain.AdjustmentType;
import com.tutorflow.fee.domain.BillingFrequency;
import com.tutorflow.fee.domain.DiscountType;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.PaymentMethod;
import com.tutorflow.fee.domain.ProrationPolicy;
import com.tutorflow.fee.domain.VerificationStatus;
import com.tutorflow.fee.service.FeeBillingService;
import com.tutorflow.fee.service.FeeDtos;
import com.tutorflow.fee.service.FeeReminderService;
import com.tutorflow.fee.service.PaymentLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RBAC-protected Sprint 7 endpoints for fee structures, student discounts, monthly billing,
 * offline payment receipts & verification, immutable ledger adjustments, reconciliation, and reminders.
 */
@RestController
@RequestMapping("/api/v1/fees")
@Tag(name = "Fees & Payments", description = "Fee structures, invoices, offline payment ledger, adjustments, and reminders")
public class FeeController {

    private final FeeBillingService billingService;
    private final PaymentLedgerService ledgerService;
    private final FeeReminderService reminderService;

    public FeeController(
            FeeBillingService billingService,
            PaymentLedgerService ledgerService,
            FeeReminderService reminderService
    ) {
        this.billingService = billingService;
        this.ledgerService = ledgerService;
        this.reminderService = reminderService;
    }

    // --- Fee Structures & Discounts ---

    @GetMapping("/structures")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "List centre fee structures")
    public ResponseEntity<List<FeeDtos.FeeStructureDto>> listStructures() {
        return ResponseEntity.ok(billingService.listFeeStructures());
    }

    @PostMapping("/structures")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Create a monthly or one-time fee structure")
    public ResponseEntity<FeeDtos.FeeStructureDto> createStructure(@Valid @RequestBody CreateStructureRequest req) {
        FeeDtos.FeeStructureDto created = billingService.createFeeStructure(new FeeBillingService.CreateFeeStructureCommand(
                req.batchId(), req.code(), req.name(), req.billingFrequency(), req.amount(),
                req.dueDayOfMonth(), req.effectiveFrom(), req.effectiveTo(), req.prorationPolicy(),
                req.lateFeeAmount(), req.lateFeeGraceDays(), req.active()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/structures/{structureId}")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Update a fee structure (rate, effective window, late fee, active status)")
    public ResponseEntity<FeeDtos.FeeStructureDto> updateStructure(
            @PathVariable UUID structureId,
            @Valid @RequestBody UpdateStructureRequest req
    ) {
        return ResponseEntity.ok(billingService.updateFeeStructure(
                structureId,
                new FeeBillingService.UpdateFeeStructureCommand(
                        req.name(), req.amount(), req.dueDayOfMonth(), req.effectiveFrom(), req.effectiveTo(),
                        req.prorationPolicy(), req.lateFeeAmount(), req.lateFeeGraceDays(), req.active()
                )
        ));
    }

    @GetMapping("/discounts")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "List student discounts and fee exemptions")
    public ResponseEntity<List<FeeDtos.StudentFeeDiscountDto>> listDiscounts(
            @RequestParam(required = false) UUID studentId
    ) {
        return ResponseEntity.ok(billingService.listDiscounts(studentId));
    }

    @PostMapping("/discounts")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Create a flat/percentage discount or exemption for a student")
    public ResponseEntity<FeeDtos.StudentFeeDiscountDto> createDiscount(@Valid @RequestBody CreateDiscountRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(billingService.createDiscount(
                new FeeBillingService.CreateDiscountCommand(
                        req.studentId(), req.batchId(), req.discountType(), req.discountValue(),
                        req.reason(), req.effectiveFrom(), req.effectiveTo()
                )
        ));
    }

    @PostMapping("/discounts/{discountId}/deactivate")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Deactivate a student discount rule")
    public ResponseEntity<FeeDtos.StudentFeeDiscountDto> deactivateDiscount(@PathVariable UUID discountId) {
        return ResponseEntity.ok(billingService.deactivateDiscount(discountId));
    }

    // --- Invoices & Monthly Billing ---

    @PostMapping("/invoices/generate-monthly")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Idempotently generate monthly fee invoices for active students")
    public ResponseEntity<FeeDtos.MonthlyBillingRunSummary> generateMonthlyInvoices(
            @Valid @RequestBody GenerateMonthlyRequest req
    ) {
        return ResponseEntity.ok(billingService.generateMonthlyInvoices(req.billingMonth(), req.issueDate()));
    }

    @PostMapping("/invoices/custom")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Create a custom ad-hoc invoice")
    public ResponseEntity<FeeDtos.InvoiceDto> createCustomInvoice(@Valid @RequestBody CreateCustomInvoiceRequest req) {
        List<FeeBillingService.CustomInvoiceItemInput> lines = req.items().stream()
                .map(i -> new FeeBillingService.CustomInvoiceItemInput(
                        i.batchId(), i.description(), i.quantity(), i.unitAmount()))
                .toList();
        return ResponseEntity.status(HttpStatus.CREATED).body(billingService.createCustomInvoice(
                new FeeBillingService.CreateCustomInvoiceCommand(
                        req.studentId(), req.issueDate(), req.dueDate(), req.discountAmount(), req.notes(), lines
                )
        ));
    }

    @GetMapping("/invoices")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('PAYMENT_RECORD')")
    @Operation(summary = "List filtered invoices with line items and adjustments")
    public ResponseEntity<PageResponse<FeeDtos.InvoiceDto>> listInvoices(
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) UUID studentId,
            @RequestParam(required = false) String billingMonth,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(billingService.listInvoices(status, studentId, billingMonth, query, page, size));
    }

    @GetMapping("/invoices/{invoiceId}")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('PAYMENT_RECORD')")
    @Operation(summary = "Get single invoice with line items and adjustments")
    public ResponseEntity<FeeDtos.InvoiceDto> getInvoice(@PathVariable UUID invoiceId) {
        return ResponseEntity.ok(billingService.getInvoice(invoiceId));
    }

    @PostMapping("/invoices/apply-late-fees")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Refresh overdue invoices and apply late fees once past grace period")
    public ResponseEntity<LateFeeRefreshResponse> applyLateFees(
            @RequestParam(required = false) LocalDate asOfDate
    ) {
        int updated = billingService.refreshOverdueAndApplyLateFees(asOfDate);
        return ResponseEntity.ok(new LateFeeRefreshResponse(updated));
    }

    // --- Payments, Verification, Adjustments & Reconciliation ---

    @GetMapping("/payments")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('PAYMENT_RECORD')")
    @Operation(summary = "List offline payment receipts and allocations")
    public ResponseEntity<PageResponse<FeeDtos.PaymentDto>> listPayments(
            @RequestParam(required = false) VerificationStatus verificationStatus,
            @RequestParam(required = false) UUID studentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ledgerService.listPayments(verificationStatus, studentId, page, size));
    }

    @PostMapping("/payments")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    @Operation(summary = "Record an offline fee payment (idempotent via Idempotency-Key)")
    public ResponseEntity<FeeDtos.PaymentDto> recordPayment(
            @Valid @RequestBody RecordPaymentRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        List<PaymentLedgerService.AllocationInput> allocs = req.allocations() == null
                ? List.of()
                : req.allocations().stream()
                        .map(a -> new PaymentLedgerService.AllocationInput(a.invoiceId(), a.amount()))
                        .toList();

        FeeDtos.PaymentDto created = ledgerService.recordPayment(
                new PaymentLedgerService.RecordPaymentCommand(
                        req.studentId(), req.amount(), req.paymentMethod(), req.referenceNumber(),
                        req.paymentDate(), req.receivedByName(), req.pendingVerification(), req.notes(),
                        allocs, req.sendWhatsAppReceipt()
                ),
                idempotencyKey
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/invoices/mark-paid")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    @Operation(summary = "Mark one or more unpaid invoices as paid via fee management checkboxes")
    public ResponseEntity<FeeDtos.BulkMarkPaidSummary> markInvoicesPaid(
            @Valid @RequestBody BulkMarkPaidRequest req
    ) {
        return ResponseEntity.ok(ledgerService.markInvoicesPaid(
                new PaymentLedgerService.BulkMarkPaidCommand(
                        req.invoiceIds(),
                        req.paymentMethod(),
                        req.paymentDate(),
                        req.notes(),
                        req.sendWhatsAppReceipt()
                )
        ));
    }

    @PostMapping("/payments/{paymentId}/verify")
    @PreAuthorize("hasAuthority('PAYMENT_ADJUST') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Verify or reject a payment pending verification")
    public ResponseEntity<FeeDtos.PaymentDto> verifyPayment(
            @PathVariable UUID paymentId,
            @Valid @RequestBody VerifyPaymentRequest req
    ) {
        return ResponseEntity.ok(ledgerService.verifyPayment(paymentId, req.approve(), req.notes()));
    }

    @PostMapping("/adjustments")
    @PreAuthorize("hasAuthority('PAYMENT_ADJUST')")
    @Operation(summary = "Record append-only refund, reversal, waiver, or late fee adjustment")
    public ResponseEntity<FeeDtos.AdjustmentDto> applyAdjustment(@Valid @RequestBody ApplyAdjustmentRequest req) {
        FeeDtos.AdjustmentDto created = ledgerService.applyAdjustment(
                new PaymentLedgerService.ApplyAdjustmentCommand(
                        req.invoiceId(), req.paymentId(), req.adjustmentType(), req.amount(),
                        req.reason(), req.referenceNumber()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/reconciliation")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Compute live financial reconciliation across billed, waived, collected, refunded, and outstanding balances")
    public ResponseEntity<FeeDtos.LedgerReconciliationDto> reconcile() {
        return ResponseEntity.ok(ledgerService.getLedgerReconciliation());
    }

    // --- Reminders ---

    @GetMapping("/reminders")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "List upcoming, due-date, and overdue fee reminder logs")
    public ResponseEntity<List<FeeDtos.FeeReminderDto>> listReminders() {
        return ResponseEntity.ok(reminderService.listReminders());
    }

    @PostMapping("/reminders/run")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Run fee due/overdue reminder evaluation respecting consent and settled invoices")
    public ResponseEntity<FeeDtos.ReminderRunSummary> runReminders(
            @RequestParam(required = false) LocalDate asOfDate,
            @RequestParam(defaultValue = "2") int upcomingWindowDays
    ) {
        return ResponseEntity.ok(reminderService.runDueReminders(asOfDate, upcomingWindowDays));
    }

    @GetMapping("/reminders/config")
    @PreAuthorize("hasAuthority('FEES_VIEW_ALL') or hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Get fee reminder schedule rules, quiet hours, and max reminders cap")
    public ResponseEntity<FeeDtos.FeeReminderConfigDto> getReminderConfig() {
        return ResponseEntity.ok(reminderService.getConfig());
    }

    @org.springframework.web.bind.annotation.PutMapping("/reminders/config")
    @PreAuthorize("hasAuthority('FEES_MANAGE') or hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Update fee reminder schedule rules and quiet hours")
    public ResponseEntity<FeeDtos.FeeReminderConfigDto> updateReminderConfig(
            @RequestBody FeeDtos.FeeReminderConfigDto req
    ) {
        return ResponseEntity.ok(reminderService.updateConfig(req));
    }

    @PostMapping("/invoices/{invoiceId}/pause-reminders")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Pause or resume reminders for a specific invoice")
    public ResponseEntity<FeeDtos.InvoiceDto> pauseInvoiceReminders(
            @PathVariable UUID invoiceId,
            @RequestBody PauseRemindersRequest req
    ) {
        return ResponseEntity.ok(reminderService.pauseInvoiceReminders(invoiceId, req.paused(), req.reason()));
    }

    @PostMapping("/invoices/{invoiceId}/extend-due-date")
    @PreAuthorize("hasAuthority('FEES_MANAGE')")
    @Operation(summary = "Extend due date for a student's invoice")
    public ResponseEntity<FeeDtos.InvoiceDto> extendInvoiceDueDate(
            @PathVariable UUID invoiceId,
            @Valid @RequestBody ExtendDueDateRequest req
    ) {
        return ResponseEntity.ok(reminderService.extendInvoiceDueDate(invoiceId, req.newDueDate(), req.reason()));
    }

    public record PauseRemindersRequest(boolean paused, @Size(max = 300) String reason) {
    }

    public record ExtendDueDateRequest(@NotNull LocalDate newDueDate, @Size(max = 300) String reason) {
    }

    // --- Request DTOs ---

    public record CreateStructureRequest(
            UUID batchId,
            @NotBlank @Size(min = 2, max = 64) String code,
            @NotBlank @Size(min = 2, max = 160) String name,
            BillingFrequency billingFrequency,
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            Integer dueDayOfMonth,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo,
            ProrationPolicy prorationPolicy,
            @DecimalMin("0.00") BigDecimal lateFeeAmount,
            Integer lateFeeGraceDays,
            Boolean active
    ) {
    }

    public record UpdateStructureRequest(
            @Size(min = 2, max = 160) String name,
            @DecimalMin("0.00") BigDecimal amount,
            Integer dueDayOfMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            ProrationPolicy prorationPolicy,
            @DecimalMin("0.00") BigDecimal lateFeeAmount,
            Integer lateFeeGraceDays,
            Boolean active
    ) {
    }

    public record CreateDiscountRequest(
            @NotNull UUID studentId,
            UUID batchId,
            @NotNull DiscountType discountType,
            @DecimalMin("0.00") BigDecimal discountValue,
            @NotBlank @Size(min = 3, max = 300) String reason,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {
    }

    public record GenerateMonthlyRequest(
            @NotBlank @Size(min = 7, max = 7) String billingMonth,
            LocalDate issueDate
    ) {
    }

    public record CustomItemRequest(
            UUID batchId,
            @NotBlank @Size(min = 2, max = 240) String description,
            BigDecimal quantity,
            @NotNull @DecimalMin("0.00") BigDecimal unitAmount
    ) {
    }

    public record CreateCustomInvoiceRequest(
            @NotNull UUID studentId,
            LocalDate issueDate,
            @NotNull LocalDate dueDate,
            @DecimalMin("0.00") BigDecimal discountAmount,
            @Size(max = 500) String notes,
            @NotNull @Valid List<CustomItemRequest> items
    ) {
    }

    public record AllocationRequest(
            @NotNull UUID invoiceId,
            @NotNull @DecimalMin("0.01") BigDecimal amount
    ) {
    }

    public record RecordPaymentRequest(
            @NotNull UUID studentId,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotNull PaymentMethod paymentMethod,
            @Size(max = 128) String referenceNumber,
            LocalDate paymentDate,
            @Size(max = 160) String receivedByName,
            Boolean pendingVerification,
            @Size(max = 500) String notes,
            @Valid List<AllocationRequest> allocations,
            Boolean sendWhatsAppReceipt
    ) {
    }

    public record VerifyPaymentRequest(
            boolean approve,
            @Size(max = 500) String notes
    ) {
    }

    public record ApplyAdjustmentRequest(
            @NotNull UUID invoiceId,
            UUID paymentId,
            @NotNull AdjustmentType adjustmentType,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank @Size(min = 3, max = 500) String reason,
            @Size(max = 128) String referenceNumber
    ) {
    }

    public record LateFeeRefreshResponse(int updatedInvoices) {
    }

    public record BulkMarkPaidRequest(
            @NotNull @Size(min = 1, max = 100) List<@NotNull UUID> invoiceIds,
            PaymentMethod paymentMethod,
            LocalDate paymentDate,
            @Size(max = 500) String notes,
            Boolean sendWhatsAppReceipt
    ) {
    }
}
