package com.tutorflow.fee.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PaymentRepository
        extends JpaRepository<Payment, UUID>, JpaSpecificationExecutor<Payment> {

    Optional<Payment> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Payment> findByTenantIdAndStudentIdOrderByPaymentDateDescCreatedAtDesc(UUID tenantId, UUID studentId);

    List<Payment> findByTenantIdOrderByPaymentDateDescCreatedAtDesc(UUID tenantId);

    long countByTenantId(UUID tenantId);
}
