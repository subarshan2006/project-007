package com.tutorflow.fee.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.domain.PaymentAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentAdjustmentRepository extends JpaRepository<PaymentAdjustment, UUID> {
    List<PaymentAdjustment> findByTenantIdAndInvoiceIdOrderByCreatedAtDesc(UUID tenantId, UUID invoiceId);

    List<PaymentAdjustment> findByTenantIdAndInvoiceIdInOrderByCreatedAtDesc(
            UUID tenantId,
            Collection<UUID> invoiceIds
    );

    List<PaymentAdjustment> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
