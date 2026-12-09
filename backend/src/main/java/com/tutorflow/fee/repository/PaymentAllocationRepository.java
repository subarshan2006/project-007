package com.tutorflow.fee.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.domain.PaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, UUID> {
    List<PaymentAllocation> findByTenantIdAndPaymentIdOrderByCreatedAtAsc(UUID tenantId, UUID paymentId);

    List<PaymentAllocation> findByTenantIdAndPaymentIdInOrderByCreatedAtAsc(
            UUID tenantId,
            Collection<UUID> paymentIds
    );

    List<PaymentAllocation> findByTenantIdAndInvoiceIdAndActiveTrueOrderByCreatedAtAsc(UUID tenantId, UUID invoiceId);

    List<PaymentAllocation> findByTenantIdAndPaymentIdAndActiveTrue(UUID tenantId, UUID paymentId);
}
