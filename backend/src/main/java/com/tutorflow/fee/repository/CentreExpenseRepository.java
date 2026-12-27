package com.tutorflow.fee.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.fee.domain.CentreExpense;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CentreExpenseRepository extends JpaRepository<CentreExpense, UUID> {
    List<CentreExpense> findByTenantIdAndExpenseDateBetweenOrderByExpenseDateDescCreatedAtDesc(
            UUID tenantId, LocalDate from, LocalDate to);

    List<CentreExpense> findTop100ByTenantIdOrderByExpenseDateDescCreatedAtDesc(UUID tenantId);

    Optional<CentreExpense> findByIdAndTenantId(UUID id, UUID tenantId);
}
