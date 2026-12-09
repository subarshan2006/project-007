package com.tutorflow.fee.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.domain.InvoiceItem;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, UUID> {
    List<InvoiceItem> findByTenantIdAndInvoiceIdOrderByCreatedAtAsc(UUID tenantId, UUID invoiceId);

    List<InvoiceItem> findByTenantIdAndInvoiceIdInOrderByCreatedAtAsc(UUID tenantId, Collection<UUID> invoiceIds);
}
