package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.Payment;
import com.tutorflow.fee.domain.VerificationStatus;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.PaymentRepository;
import com.tutorflow.notification.service.NotificationPreDispatchGuard;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prevents queued or retried fee reminder WhatsApp messages from firing after an invoice
 * has been settled, waived, or voided, and guards payment receipts against unverified payments.
 */
@Component
public class FeePreDispatchGuard implements NotificationPreDispatchGuard {

    private final FeeInvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;

    public FeePreDispatchGuard(FeeInvoiceRepository invoiceRepository, PaymentRepository paymentRepository) {
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> checkCancellationReason(
            UUID tenantId,
            String eventType,
            String referenceType,
            UUID referenceId
    ) {
        if (referenceId == null) {
            return Optional.empty();
        }
        if ("PAYMENT".equals(referenceType)) {
            Optional<Payment> payOpt = paymentRepository.findByIdAndTenantId(referenceId, tenantId);
            if (payOpt.isEmpty() || payOpt.get().getVerificationStatus() != VerificationStatus.VERIFIED) {
                return Optional.of("PAYMENT_NOT_VERIFIED: Payment is no longer verified for receipt dispatch.");
            }
            return Optional.empty();
        }
        if (!"FEE_INVOICE".equals(referenceType)) {
            return Optional.empty();
        }
        Optional<FeeInvoice> invOpt = invoiceRepository.findByIdAndTenantId(referenceId, tenantId);
        if (invOpt.isEmpty()) {
            return Optional.of("INVOICE_NOT_FOUND: Invoice no longer exists.");
        }
        FeeInvoice inv = invOpt.get();
        if (inv.getStatus() == InvoiceStatus.PAID
                || inv.getStatus() == InvoiceStatus.WAIVED
                || inv.getStatus() == InvoiceStatus.VOID
                || inv.getBalanceAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.of("INVOICE_SETTLED: Invoice " + inv.getInvoiceNumber()
                    + " was settled before WhatsApp dispatch.");
        }
        return Optional.empty();
    }
}
