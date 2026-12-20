package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.audit.service.IdempotencyService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.fee.domain.AdjustmentType;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.Payment;
import com.tutorflow.fee.domain.PaymentAdjustment;
import com.tutorflow.fee.domain.PaymentAllocation;
import com.tutorflow.fee.domain.PaymentMethod;
import com.tutorflow.fee.domain.VerificationStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.PaymentAdjustmentRepository;
import com.tutorflow.fee.repository.PaymentAllocationRepository;
import com.tutorflow.fee.repository.PaymentRepository;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Owns immutable offline payment recording, verification, multi-invoice allocation,
 * append-only adjustments (refunds, reversals, waivers, late fees), receipts, and financial reconciliation.
 */
@Service
public class PaymentLedgerService {

    private static final Logger log = LoggerFactory.getLogger(PaymentLedgerService.class);
    private static final String OP_RECORD_PAYMENT = "RECORD_FEE_PAYMENT";
    private static final String PAYMENT_RECEIPT_TEMPLATE_CODE = "PAYMENT_RECEIPT_V1";

    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final PaymentAdjustmentRepository adjustmentRepository;
    private final FeeInvoiceRepository invoiceRepository;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final IdempotencyService idempotencyService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final AuditRecorder auditRecorder;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public PaymentLedgerService(
            PaymentRepository paymentRepository,
            PaymentAllocationRepository allocationRepository,
            PaymentAdjustmentRepository adjustmentRepository,
            FeeInvoiceRepository invoiceRepository,
            StudentService studentService,
            TenantService tenantService,
            IdempotencyService idempotencyService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            AuditRecorder auditRecorder,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.invoiceRepository = invoiceRepository;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.idempotencyService = idempotencyService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.auditRecorder = auditRecorder;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public FeeDtos.PaymentDto recordPayment(RecordPaymentCommand cmd, String idempotencyKey) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        BigDecimal paymentAmount = FeeBillingService.scaleMoney(cmd.amount());
        if (paymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw validationError("amount", "Payment amount must be greater than zero.");
        }

        PaymentFingerprint fingerprint = new PaymentFingerprint(
                cmd.studentId(),
                paymentAmount,
                cmd.paymentMethod(),
                cmd.referenceNumber(),
                cmd.allocations()
        );

        RecordedPaymentWork work = txTemplate.execute(status -> {
            Optional<FeeDtos.PaymentDto> replay = idempotencyService.findReplayResponse(
                    tenantId, OP_RECORD_PAYMENT, idempotencyKey, fingerprint, FeeDtos.PaymentDto.class
            );
            if (replay.isPresent()) {
                return new RecordedPaymentWork(replay.get(), null);
            }

            TenantProfileDto centre = tenantService.getCurrentCentre();
            LocalDate today = todayInZone(centre.timezone());
            LocalDate paymentDate = cmd.paymentDate() != null ? cmd.paymentDate() : today;
            StudentDtos.StudentBrief student = studentService.findStudentBriefsForTenant(tenantId, List.of(cmd.studentId()))
                    .get(cmd.studentId());
            if (student == null) {
                throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found.");
            }

            List<PlannedAllocation> plan = buildAllocationPlan(tenantId, cmd.studentId(), paymentAmount, cmd.allocations());
            boolean pending = Boolean.TRUE.equals(cmd.pendingVerification());
            Instant now = clock.instant();

            long receiptSeq = paymentRepository.countByTenantId(tenantId) + 1;
            String receiptNumber = "RCPT-" + YearMonth.from(paymentDate).toString().replace("-", "")
                    + "-" + String.format("%04d", receiptSeq);

            Payment payment = new Payment();
            payment.setTenantId(tenantId);
            payment.setStudentId(student.id());
            payment.setReceiptNumber(receiptNumber);
            payment.setPaymentMethod(cmd.paymentMethod());
            payment.setReferenceNumber(StringUtils.hasText(cmd.referenceNumber()) ? cmd.referenceNumber().trim() : null);
            payment.setAmount(paymentAmount);
            payment.setCurrencyCode(centre.currencyCode());
            payment.setPaymentDate(paymentDate);
            payment.setReceivedByUserId(ctx.userId());
            payment.setReceivedByName(StringUtils.hasText(cmd.receivedByName())
                    ? cmd.receivedByName().trim()
                    : "Staff (" + ctx.userId().toString().substring(0, 8) + ")");
            payment.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);

            if (pending) {
                payment.setVerificationStatus(VerificationStatus.PENDING_VERIFICATION);
                payment.setAllocatedAmount(FeeBillingService.zero());
                payment.setUnallocatedAmount(paymentAmount);
            } else {
                payment.setVerificationStatus(VerificationStatus.VERIFIED);
                payment.setVerifiedByUserId(ctx.userId());
                payment.setVerifiedAt(now);
                payment.setAllocatedAmount(paymentAmount);
                payment.setUnallocatedAmount(FeeBillingService.zero());
            }

            Payment savedPayment = paymentRepository.saveAndFlush(payment);

            List<PaymentAllocation> savedAllocations = new ArrayList<>();
            for (PlannedAllocation pa : plan) {
                PaymentAllocation alloc = new PaymentAllocation();
                alloc.setTenantId(tenantId);
                alloc.setPaymentId(savedPayment.getId());
                alloc.setInvoiceId(pa.invoice().getId());
                alloc.setAllocatedAmount(pa.amount());
                alloc.setActive(!pending);
                savedAllocations.add(alloc);

                if (!pending) {
                    FeeInvoice inv = pa.invoice();
                    inv.setPaidAmount(inv.getPaidAmount().add(pa.amount()));
                    FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                    invoiceRepository.saveAndFlush(inv);
                }
            }
            allocationRepository.saveAll(savedAllocations);

            auditRecorder.record(
                    tenantId,
                    ctx.userId(),
                    "FEE_PAYMENT_RECORDED",
                    "PAYMENT",
                    savedPayment.getId().toString(),
                    null,
                    Map.of(
                            "receiptNumber", savedPayment.getReceiptNumber(),
                            "amount", paymentAmount.toPlainString(),
                            "method", savedPayment.getPaymentMethod().name(),
                            "verificationStatus", savedPayment.getVerificationStatus().name()
                    )
            );

            UUID outboxId = null;
            boolean notifyReceipt = !pending && !Boolean.FALSE.equals(cmd.sendWhatsAppReceipt());
            if (notifyReceipt) {
                outboxId = enqueuePaymentReceiptOutbox(tenantId, savedPayment, student.fullName(), centre.name());
            }

            FeeDtos.PaymentDto response = hydratePayments(tenantId, List.of(savedPayment)).getFirst();
            idempotencyService.recordResponse(
                    tenantId, OP_RECORD_PAYMENT, idempotencyKey, fingerprint, 201, response
            );
            return new RecordedPaymentWork(response, outboxId);
        });

        if (work != null && work.outboxId() != null) {
            dispatchPaymentReceiptSafely(work.outboxId());
        }
        return work != null ? work.payment() : null;
    }

    public FeeDtos.BulkMarkPaidSummary markInvoicesPaid(BulkMarkPaidCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.invoiceIds() == null || cmd.invoiceIds().isEmpty()) {
            throw validationError("invoiceIds", "Select at least one invoice to mark as paid.");
        }

        PaymentMethod method = cmd.paymentMethod() != null ? cmd.paymentMethod() : PaymentMethod.CASH;
        boolean sendReceipt = cmd.sendWhatsAppReceipt() == null || cmd.sendWhatsAppReceipt();
        List<UUID> uniqueInvoiceIds = cmd.invoiceIds().stream().filter(id -> id != null).distinct().toList();

        int markedCount = 0;
        int skippedCount = 0;
        BigDecimal totalCollected = FeeBillingService.zero();
        List<FeeDtos.PaymentDto> createdPayments = new ArrayList<>();

        for (UUID invoiceId : uniqueInvoiceIds) {
            FeeInvoice inv = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Invoice not found: " + invoiceId));

            if (inv.getStatus() == InvoiceStatus.PAID
                    || inv.getStatus() == InvoiceStatus.WAIVED
                    || inv.getStatus() == InvoiceStatus.VOID
                    || inv.getBalanceAmount().compareTo(BigDecimal.ZERO) <= 0) {
                skippedCount++;
                continue;
            }

            BigDecimal due = FeeBillingService.scaleMoney(inv.getBalanceAmount());
            String idempKey = "bulk-mark-paid-" + inv.getId() + "-" + due.toPlainString();
            FeeDtos.PaymentDto payment = recordPayment(
                    new RecordPaymentCommand(
                            inv.getStudentId(),
                            due,
                            method,
                            null,
                            cmd.paymentDate(),
                            null,
                            false,
                            StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : "Marked paid via fee checklist",
                            List.of(new AllocationInput(inv.getId(), due)),
                            sendReceipt
                    ),
                    idempKey
            );
            createdPayments.add(payment);
            totalCollected = totalCollected.add(due);
            markedCount++;
        }

        return new FeeDtos.BulkMarkPaidSummary(markedCount, skippedCount, totalCollected, createdPayments);
    }

    public FeeDtos.PaymentDto verifyPayment(UUID paymentId, boolean approve, String verificationNotes) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        RecordedPaymentWork work = txTemplate.execute(status -> {
            Payment payment = paymentRepository.findByIdAndTenantId(paymentId, tenantId)
                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Payment record not found."));

            if (payment.getVerificationStatus() != VerificationStatus.PENDING_VERIFICATION) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Only PENDING_VERIFICATION payments can be verified or rejected."
                );
            }

            TenantProfileDto centre = tenantService.getCurrentCentre();
            LocalDate today = todayInZone(centre.timezone());
            Instant now = clock.instant();
            payment.setVerifiedByUserId(ctx.userId());
            payment.setVerifiedAt(now);
            payment.setVerificationNotes(StringUtils.hasText(verificationNotes) ? verificationNotes.trim() : null);

            if (!approve) {
                payment.setVerificationStatus(VerificationStatus.REJECTED);
                payment.setAllocatedAmount(FeeBillingService.zero());
                payment.setUnallocatedAmount(FeeBillingService.zero());
                Payment saved = paymentRepository.save(payment);
                auditRecorder.record(
                        tenantId, ctx.userId(), "FEE_PAYMENT_REJECTED", "PAYMENT",
                        saved.getId().toString(), null,
                        Map.of("receiptNumber", saved.getReceiptNumber())
                );
                return new RecordedPaymentWork(hydratePayments(tenantId, List.of(saved)).getFirst(), null);
            }

            List<PaymentAllocation> planned = allocationRepository.findByTenantIdAndPaymentIdOrderByCreatedAtAsc(tenantId, paymentId);
            List<AllocationInput> plannedInputs = planned.stream()
                    .map(pa -> new AllocationInput(pa.getInvoiceId(), pa.getAllocatedAmount()))
                    .toList();

            List<PlannedAllocation> validatedPlan = buildAllocationPlan(
                    tenantId, payment.getStudentId(), payment.getAmount(), plannedInputs
            );

            // Replace inactive planned rows cleanly by marking them active against validated invoices
            Map<UUID, FeeInvoice> invMap = validatedPlan.stream()
                    .collect(Collectors.toMap(p -> p.invoice().getId(), PlannedAllocation::invoice));
            for (PaymentAllocation pa : planned) {
                FeeInvoice inv = invMap.get(pa.getInvoiceId());
                if (inv == null) {
                    throw new ApiException(ErrorCode.CONFLICT, "Invoice balance changed before payment verification.");
                }
                pa.setActive(true);
                inv.setPaidAmount(inv.getPaidAmount().add(pa.getAllocatedAmount()));
                FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                invoiceRepository.saveAndFlush(inv);
            }
            allocationRepository.saveAll(planned);

            payment.setVerificationStatus(VerificationStatus.VERIFIED);
            payment.setAllocatedAmount(payment.getAmount());
            payment.setUnallocatedAmount(FeeBillingService.zero());
            Payment saved = paymentRepository.save(payment);

            auditRecorder.record(
                    tenantId, ctx.userId(), "FEE_PAYMENT_VERIFIED", "PAYMENT",
                    saved.getId().toString(), null,
                    Map.of("receiptNumber", saved.getReceiptNumber(), "amount", saved.getAmount().toPlainString())
            );

            StudentDtos.StudentBrief student = studentService
                    .findStudentBriefsForTenant(tenantId, List.of(saved.getStudentId()))
                    .get(saved.getStudentId());
            String studentName = student != null ? student.fullName() : "Student";
            UUID outboxId = enqueuePaymentReceiptOutbox(tenantId, saved, studentName, centre.name());

            return new RecordedPaymentWork(hydratePayments(tenantId, List.of(saved)).getFirst(), outboxId);
        });

        if (work != null && work.outboxId() != null) {
            dispatchPaymentReceiptSafely(work.outboxId());
        }
        return work != null ? work.payment() : null;
    }

    private UUID enqueuePaymentReceiptOutbox(
            UUID tenantId,
            Payment savedPayment,
            String studentName,
            String centreName
    ) {
        BigDecimal remainingBalance = invoiceRepository
                .findByTenantIdAndStudentIdAndStatusInOrderByDueDateAscCreatedAtAsc(
                        tenantId,
                        savedPayment.getStudentId(),
                        List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE)
                )
                .stream()
                .map(FeeInvoice::getBalanceAmount)
                .reduce(FeeBillingService.zero(), BigDecimal::add);

        List<String> params = List.of(
                savedPayment.getCurrencyCode(),
                savedPayment.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString(),
                studentName,
                savedPayment.getReceiptNumber(),
                savedPayment.getCurrencyCode(),
                remainingBalance.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                centreName
        );
        return notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                tenantId,
                savedPayment.getStudentId(),
                NotificationService.EVENT_PAYMENT_CONFIRMATION,
                NotificationService.EVENT_PAYMENT_CONFIRMATION,
                PAYMENT_RECEIPT_TEMPLATE_CODE,
                "Payment Confirmation Receipt",
                "Hello, payment of {{1}} {{2}} for {{3}} received (Receipt {{4}}). Remaining balance: {{5}} {{6}} ({{7}}).",
                params,
                "PAYMENT",
                savedPayment.getId()
        ));
    }

    private void dispatchPaymentReceiptSafely(UUID outboxId) {
        try {
            workerService.processOutboxEventAndDeliverNow(outboxId);
        } catch (Exception ex) {
            // Non-blocking safeguard: outbox event remains durably queued for NotificationWorkerService
            log.warn("Immediate payment receipt dispatch failed for outboxId={}; background worker will retry.", outboxId, ex);
        }
    }

    @Transactional
    public FeeDtos.AdjustmentDto applyAdjustment(ApplyAdjustmentCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (!StringUtils.hasText(cmd.reason())) {
            throw validationError("reason", "An audit reason is required for all fee adjustments.");
        }
        BigDecimal adjAmount = FeeBillingService.scaleMoney(cmd.amount());
        if (adjAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw validationError("amount", "Adjustment amount must be greater than zero.");
        }

        FeeInvoice inv = invoiceRepository.findByIdAndTenantId(cmd.invoiceId(), tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Invoice not found."));
        if (inv.getStatus() == InvoiceStatus.VOID) {
            throw new ApiException(ErrorCode.CONFLICT, "Voided invoices cannot be adjusted.");
        }

        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());

        switch (cmd.adjustmentType()) {
            case WAIVER -> {
                if (adjAmount.compareTo(inv.getBalanceAmount()) > 0) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Waiver amount (" + adjAmount + ") exceeds invoice balance (" + inv.getBalanceAmount() + ")."
                    );
                }
                inv.setWaivedAmount(inv.getWaivedAmount().add(adjAmount));
                FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                invoiceRepository.saveAndFlush(inv);
            }
            case LATE_FEE -> {
                inv.setLateFeeAmount(inv.getLateFeeAmount().add(adjAmount));
                FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                invoiceRepository.saveAndFlush(inv);
            }
            case REFUND -> {
                if (cmd.paymentId() == null) {
                    throw validationError("paymentId", "Payment ID is required when recording a refund.");
                }
                Payment p = paymentRepository.findByIdAndTenantId(cmd.paymentId(), tenantId)
                        .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Payment not found."));
                if (p.getVerificationStatus() != VerificationStatus.VERIFIED) {
                    throw new ApiException(ErrorCode.CONFLICT, "Only verified payments can be refunded.");
                }
                if (!p.getStudentId().equals(inv.getStudentId())) {
                    throw new ApiException(ErrorCode.CONFLICT, "Payment and invoice belong to different students.");
                }
                BigDecimal netPaidOnInv = inv.getPaidAmount().subtract(inv.getRefundedAmount()).max(FeeBillingService.zero());
                if (adjAmount.compareTo(netPaidOnInv) > 0) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Refund exceeds net verified payments applied to this invoice (" + netPaidOnInv + ")."
                    );
                }
                inv.setRefundedAmount(inv.getRefundedAmount().add(adjAmount));
                FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                invoiceRepository.saveAndFlush(inv);
            }
            case REVERSAL -> {
                if (cmd.paymentId() == null) {
                    throw validationError("paymentId", "Payment ID is required for payment reversal.");
                }
                Payment p = paymentRepository.findByIdAndTenantId(cmd.paymentId(), tenantId)
                        .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Payment not found."));
                if (p.getVerificationStatus() != VerificationStatus.VERIFIED) {
                    throw new ApiException(ErrorCode.CONFLICT, "Only verified payments can be reversed.");
                }
                List<PaymentAllocation> activeAllocs = allocationRepository
                        .findByTenantIdAndPaymentIdAndActiveTrue(tenantId, p.getId());
                if (activeAllocs.isEmpty()) {
                    throw new ApiException(ErrorCode.CONFLICT, "Payment has no active allocations left to reverse.");
                }

                // Reverse entire payment across its linked invoices atomically
                for (PaymentAllocation pa : activeAllocs) {
                    FeeInvoice targetInv = pa.getInvoiceId().equals(inv.getId())
                            ? inv
                            : invoiceRepository.findByIdAndTenantId(pa.getInvoiceId(), tenantId)
                                    .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Linked invoice missing."));
                    BigDecimal allocAmt = pa.getAllocatedAmount();
                    pa.setActive(false);
                    targetInv.setPaidAmount(targetInv.getPaidAmount().subtract(allocAmt).max(FeeBillingService.zero()));
                    FeeBillingService.recomputeInvoiceTotalsAndStatus(targetInv, today);
                    invoiceRepository.saveAndFlush(targetInv);
                }
                allocationRepository.saveAll(activeAllocs);
                p.setVerificationStatus(VerificationStatus.REJECTED);
                p.setAllocatedAmount(FeeBillingService.zero());
                p.setUnallocatedAmount(FeeBillingService.zero());
                p.setVerificationNotes("REVERSED: " + cmd.reason().trim());
                paymentRepository.save(p);
            }
            case MANUAL_CREDIT -> {
                inv.setWaivedAmount(inv.getWaivedAmount().add(adjAmount).min(inv.getTotalAmount()));
                FeeBillingService.recomputeInvoiceTotalsAndStatus(inv, today);
                invoiceRepository.saveAndFlush(inv);
            }
        }

        PaymentAdjustment adj = new PaymentAdjustment();
        adj.setTenantId(tenantId);
        adj.setInvoiceId(inv.getId());
        adj.setPaymentId(cmd.paymentId());
        adj.setAdjustmentType(cmd.adjustmentType());
        adj.setAmount(adjAmount);
        adj.setReason(cmd.reason().trim());
        adj.setReferenceNumber(StringUtils.hasText(cmd.referenceNumber()) ? cmd.referenceNumber().trim() : null);
        adj.setCreatedByUserId(ctx.userId());
        PaymentAdjustment savedAdj = adjustmentRepository.save(adj);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "FEE_ADJUSTMENT_" + savedAdj.getAdjustmentType().name(),
                "FEE_INVOICE",
                inv.getId().toString(),
                null,
                Map.of(
                        "adjustmentId", savedAdj.getId().toString(),
                        "amount", adjAmount.toPlainString(),
                        "reason", savedAdj.getReason(),
                        "newBalance", inv.getBalanceAmount().toPlainString()
                )
        );
        return FeeDtos.AdjustmentDto.from(savedAdj);
    }

    @Transactional(readOnly = true)
    public PageResponse<FeeDtos.PaymentDto> listPayments(
            VerificationStatus statusFilter,
            UUID studentIdFilter,
            int page,
            int size
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "paymentDate", "createdAt")
        );
        Specification<Payment> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("verificationStatus"), statusFilter));
            }
            if (studentIdFilter != null) {
                predicates.add(cb.equal(root.get("studentId"), studentIdFilter));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<Payment> payPage = paymentRepository.findAll(spec, pageable);
        List<FeeDtos.PaymentDto> hydrated = hydratePayments(tenantId, payPage.getContent());
        return new PageResponse<>(
                hydrated,
                payPage.getNumber(),
                payPage.getSize(),
                payPage.getTotalElements(),
                payPage.getTotalPages(),
                payPage.hasNext(),
                payPage.hasPrevious()
        );
    }

    @Transactional(readOnly = true)
    public FeeDtos.LedgerReconciliationDto getLedgerReconciliation() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());

        List<FeeInvoice> allInvoices = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId);
        List<Payment> allPayments = paymentRepository.findByTenantIdOrderByPaymentDateDescCreatedAtDesc(tenantId);

        BigDecimal totalBilled = FeeBillingService.zero();
        BigDecimal totalDiscounts = FeeBillingService.zero();
        BigDecimal totalLateFees = FeeBillingService.zero();
        BigDecimal totalWaived = FeeBillingService.zero();
        BigDecimal totalVerifiedCollected = FeeBillingService.zero();
        BigDecimal totalRefunded = FeeBillingService.zero();
        BigDecimal totalOutstanding = FeeBillingService.zero();
        BigDecimal overdueAmount = FeeBillingService.zero();
        int openInvoices = 0;
        int overdueInvoices = 0;

        Set<UUID> nonVoidInvoiceIds = new HashSet<>();
        for (FeeInvoice inv : allInvoices) {
            if (inv.getStatus() == InvoiceStatus.VOID) {
                continue;
            }
            nonVoidInvoiceIds.add(inv.getId());
            totalBilled = totalBilled.add(inv.getTotalAmount());
            totalDiscounts = totalDiscounts.add(inv.getDiscountAmount());
            totalLateFees = totalLateFees.add(inv.getLateFeeAmount());
            totalWaived = totalWaived.add(inv.getWaivedAmount());
            totalVerifiedCollected = totalVerifiedCollected.add(inv.getPaidAmount());
            totalRefunded = totalRefunded.add(inv.getRefundedAmount());
            totalOutstanding = totalOutstanding.add(inv.getBalanceAmount());

            if (inv.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0) {
                openInvoices++;
                if (inv.getStatus() == InvoiceStatus.OVERDUE || today.isAfter(inv.getDueDate())) {
                    overdueInvoices++;
                    overdueAmount = overdueAmount.add(inv.getBalanceAmount());
                }
            }
        }

        BigDecimal pendingVerificationAmount = allPayments.stream()
                .filter(p -> p.getVerificationStatus() == VerificationStatus.PENDING_VERIFICATION)
                .map(Payment::getAmount)
                .reduce(FeeBillingService.zero(), BigDecimal::add);

        BigDecimal sumActiveAllocations = allPayments.stream()
                .filter(p -> p.getVerificationStatus() == VerificationStatus.VERIFIED)
                .map(Payment::getAllocatedAmount)
                .reduce(FeeBillingService.zero(), BigDecimal::add);

        BigDecimal netCollected = totalVerifiedCollected.subtract(totalRefunded);
        BigDecimal expectedOutstanding = totalBilled
                .subtract(totalWaived)
                .subtract(netCollected)
                .max(FeeBillingService.zero());

        boolean reconciled = expectedOutstanding.compareTo(totalOutstanding) == 0
                && sumActiveAllocations.compareTo(totalVerifiedCollected) == 0;

        return new FeeDtos.LedgerReconciliationDto(
                centre.currencyCode(),
                nonVoidInvoiceIds.size(),
                openInvoices,
                overdueInvoices,
                totalBilled,
                totalDiscounts,
                totalLateFees,
                totalWaived,
                totalVerifiedCollected,
                totalRefunded,
                netCollected,
                totalOutstanding,
                pendingVerificationAmount,
                overdueAmount,
                reconciled
        );
    }

    // --- Private Helpers ---

    private List<PlannedAllocation> buildAllocationPlan(
            UUID tenantId,
            UUID studentId,
            BigDecimal paymentAmount,
            List<AllocationInput> requested
    ) {
        List<InvoiceStatus> payableStatuses = List.of(
                InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE
        );
        List<FeeInvoice> openInvoices = invoiceRepository
                .findByTenantIdAndStudentIdAndStatusInOrderByDueDateAscCreatedAtAsc(tenantId, studentId, payableStatuses);

        if (openInvoices.isEmpty()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Student has no open invoices eligible for payment allocation."
            );
        }

        BigDecimal totalOpenBalance = openInvoices.stream()
                .map(FeeInvoice::getBalanceAmount)
                .reduce(FeeBillingService.zero(), BigDecimal::add);
        if (paymentAmount.compareTo(totalOpenBalance) > 0) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Payment amount (" + paymentAmount + ") exceeds total open invoice balance (" + totalOpenBalance + ")."
            );
        }

        Map<UUID, FeeInvoice> openById = openInvoices.stream()
                .collect(Collectors.toMap(FeeInvoice::getId, i -> i));

        List<PlannedAllocation> plan = new ArrayList<>();
        BigDecimal remaining = paymentAmount;
        Set<UUID> touchedIds = new HashSet<>();

        if (requested != null && !requested.isEmpty()) {
            for (AllocationInput input : requested) {
                FeeInvoice inv = invoiceRepository.findByIdAndTenantId(input.invoiceId(), tenantId)
                        .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Target invoice not found."));
                if (!inv.getStudentId().equals(studentId)) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Invoice " + inv.getInvoiceNumber() + " belongs to a different student."
                    );
                }
                if (!openById.containsKey(inv.getId()) || inv.getBalanceAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Invoice " + inv.getInvoiceNumber() + " is already settled or closed."
                    );
                }
                BigDecimal allocAmt = FeeBillingService.scaleMoney(input.amount());
                if (allocAmt.compareTo(BigDecimal.ZERO) <= 0) {
                    throw validationError("allocations", "Allocation amount must be positive.");
                }
                if (allocAmt.compareTo(inv.getBalanceAmount()) > 0) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Allocation exceeds balance for invoice " + inv.getInvoiceNumber() + "."
                    );
                }
                if (allocAmt.compareTo(remaining) > 0) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Total explicit allocations exceed payment amount."
                    );
                }
                plan.add(new PlannedAllocation(inv, allocAmt));
                touchedIds.add(inv.getId());
                remaining = remaining.subtract(allocAmt);
            }
        }

        // Auto-allocate any remaining payment across open invoices oldest-first (dueDate ASC)
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            for (FeeInvoice inv : openInvoices) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                BigDecimal alreadyAllocatedHere = touchedIds.contains(inv.getId())
                        ? plan.stream().filter(p -> p.invoice().getId().equals(inv.getId()))
                                .map(PlannedAllocation::amount).reduce(FeeBillingService.zero(), BigDecimal::add)
                        : FeeBillingService.zero();
                BigDecimal availableOnInv = inv.getBalanceAmount().subtract(alreadyAllocatedHere);
                if (availableOnInv.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal take = remaining.min(availableOnInv);
                plan.add(new PlannedAllocation(inv, take));
                remaining = remaining.subtract(take);
            }
        }

        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "Unable to allocate full payment across open invoices.");
        }
        return plan;
    }

    private List<FeeDtos.PaymentDto> hydratePayments(UUID tenantId, List<Payment> payments) {
        if (payments.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = payments.stream().map(Payment::getStudentId).collect(Collectors.toSet());
        Set<UUID> paymentIds = payments.stream().map(Payment::getId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        List<PaymentAllocation> allAllocs = allocationRepository
                .findByTenantIdAndPaymentIdInOrderByCreatedAtAsc(tenantId, paymentIds);

        Set<UUID> invoiceIds = allAllocs.stream().map(PaymentAllocation::getInvoiceId).collect(Collectors.toSet());
        Map<UUID, String> invoiceNums = invoiceIds.isEmpty()
                ? Map.of()
                : invoiceRepository.findAllById(invoiceIds).stream()
                        .filter(i -> tenantId.equals(i.getTenantId()))
                        .collect(Collectors.toMap(FeeInvoice::getId, FeeInvoice::getInvoiceNumber));

        Map<UUID, List<FeeDtos.PaymentAllocationDto>> allocMap = allAllocs.stream()
                .collect(Collectors.groupingBy(
                        PaymentAllocation::getPaymentId,
                        Collectors.mapping(
                                pa -> FeeDtos.PaymentAllocationDto.from(pa, invoiceNums.getOrDefault(pa.getInvoiceId(), "INV")),
                                Collectors.toList()
                        )
                ));

        return payments.stream()
                .map(p -> {
                    StudentDtos.StudentBrief sb = students.get(p.getStudentId());
                    return FeeDtos.PaymentDto.from(
                            p,
                            sb != null ? sb.fullName() : "Student",
                            allocMap.getOrDefault(p.getId(), List.of())
                    );
                })
                .toList();
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    private record RecordedPaymentWork(FeeDtos.PaymentDto payment, UUID outboxId) {
    }

    private record PlannedAllocation(FeeInvoice invoice, BigDecimal amount) {
    }

    private record PaymentFingerprint(
            UUID studentId,
            BigDecimal amount,
            PaymentMethod paymentMethod,
            String referenceNumber,
            List<AllocationInput> allocations
    ) {
    }

    public record AllocationInput(UUID invoiceId, BigDecimal amount) {
    }

    public record RecordPaymentCommand(
            UUID studentId,
            BigDecimal amount,
            PaymentMethod paymentMethod,
            String referenceNumber,
            LocalDate paymentDate,
            String receivedByName,
            Boolean pendingVerification,
            String notes,
            List<AllocationInput> allocations,
            Boolean sendWhatsAppReceipt
    ) {
        public RecordPaymentCommand(
                UUID studentId,
                BigDecimal amount,
                PaymentMethod paymentMethod,
                String referenceNumber,
                LocalDate paymentDate,
                String receivedByName,
                Boolean pendingVerification,
                String notes,
                List<AllocationInput> allocations
        ) {
            this(studentId, amount, paymentMethod, referenceNumber, paymentDate,
                    receivedByName, pendingVerification, notes, allocations, Boolean.TRUE);
        }
    }

    public record ApplyAdjustmentCommand(
            UUID invoiceId,
            UUID paymentId,
            AdjustmentType adjustmentType,
            BigDecimal amount,
            String reason,
            String referenceNumber
    ) {
    }

    public record BulkMarkPaidCommand(
            List<UUID> invoiceIds,
            PaymentMethod paymentMethod,
            LocalDate paymentDate,
            String notes,
            Boolean sendWhatsAppReceipt
    ) {
    }
}
