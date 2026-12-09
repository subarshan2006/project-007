package com.tutorflow.fee.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.StudentFeeDiscount;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StudentFeeDiscountRepository extends JpaRepository<StudentFeeDiscount, UUID> {
    Optional<StudentFeeDiscount> findByIdAndTenantId(UUID id, UUID tenantId);

    List<StudentFeeDiscount> findByTenantIdOrderByActiveDescCreatedAtDesc(UUID tenantId);

    List<StudentFeeDiscount> findByTenantIdAndStudentIdOrderByCreatedAtDesc(UUID tenantId, UUID studentId);

    List<StudentFeeDiscount> findByTenantIdAndActiveTrue(UUID tenantId);
}
