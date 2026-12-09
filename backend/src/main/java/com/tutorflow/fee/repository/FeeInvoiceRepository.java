package com.tutorflow.fee.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FeeInvoiceRepository
        extends JpaRepository<FeeInvoice, UUID>, JpaSpecificationExecutor<FeeInvoice> {

    Optional<FeeInvoice> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<FeeInvoice> findByTenantIdAndStudentIdAndBillingMonthAndCustomFalse(
            UUID tenantId,
            UUID studentId,
            String billingMonth
    );

    List<FeeInvoice> findByTenantIdAndStudentIdOrderByIssueDateDescCreatedAtDesc(UUID tenantId, UUID studentId);

    List<FeeInvoice> findByTenantIdAndStudentIdAndStatusInOrderByDueDateAscCreatedAtAsc(
            UUID tenantId,
            UUID studentId,
            Collection<InvoiceStatus> statuses
    );

    List<FeeInvoice> findByTenantIdAndStatusInOrderByDueDateAsc(
            UUID tenantId,
            Collection<InvoiceStatus> statuses
    );

    List<FeeInvoice> findByTenantIdOrderByIssueDateDescCreatedAtDesc(UUID tenantId);

    long countByTenantId(UUID tenantId);

    long countByTenantIdAndStatusIn(UUID tenantId, Collection<InvoiceStatus> statuses);
}
