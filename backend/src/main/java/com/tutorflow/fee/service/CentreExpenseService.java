package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.domain.CentreExpense;
import com.tutorflow.fee.repository.CentreExpenseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class CentreExpenseService {

    private final CentreExpenseRepository expenseRepository;
    private final AuditRecorder auditRecorder;

    public CentreExpenseService(CentreExpenseRepository expenseRepository, AuditRecorder auditRecorder) {
        this.expenseRepository = expenseRepository;
        this.auditRecorder = auditRecorder;
    }

    public record ExpenseDto(
            UUID id,
            String category,
            String title,
            BigDecimal amount,
            LocalDate expenseDate,
            UUID staffUserId,
            String notes
    ) {
        public static ExpenseDto from(CentreExpense e) {
            return new ExpenseDto(
                    e.getId(), e.getCategory(), e.getTitle(), e.getAmount(),
                    e.getExpenseDate(), e.getStaffUserId(), e.getNotes()
            );
        }
    }

    public record CreateExpenseCommand(
            String category,
            String title,
            BigDecimal amount,
            LocalDate expenseDate,
            UUID staffUserId,
            String notes
    ) {
    }

    @Transactional(readOnly = true)
    public List<ExpenseDto> listExpenses(LocalDate fromDate, LocalDate toDate) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<CentreExpense> rows = (fromDate != null && toDate != null)
                ? expenseRepository.findByTenantIdAndExpenseDateBetweenOrderByExpenseDateDescCreatedAtDesc(tenantId, fromDate, toDate)
                : expenseRepository.findTop100ByTenantIdOrderByExpenseDateDescCreatedAtDesc(tenantId);
        return rows.stream().map(ExpenseDto::from).toList();
    }

    @Transactional
    public ExpenseDto createExpense(CreateExpenseCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (!StringUtils.hasText(cmd.title()) || cmd.amount() == null || cmd.amount().compareTo(BigDecimal.ZERO) < 0 || cmd.expenseDate() == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Title, non-negative amount, and expense date are required.");
        }
        CentreExpense e = new CentreExpense();
        e.setTenantId(tenantId);
        e.setCategory(StringUtils.hasText(cmd.category()) ? cmd.category().trim().toUpperCase() : "OTHER");
        e.setTitle(cmd.title().trim());
        e.setAmount(cmd.amount());
        e.setExpenseDate(cmd.expenseDate());
        e.setStaffUserId(cmd.staffUserId());
        e.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);
        e.setCreatedByUserId(ctx.userId());
        CentreExpense saved = expenseRepository.save(e);

        auditRecorder.record(tenantId, ctx.userId(), "CENTRE_EXPENSE_LOGGED", "CENTRE_EXPENSE",
                saved.getId().toString(), null, Map.of("category", saved.getCategory(), "amount", saved.getAmount().toString()));
        return ExpenseDto.from(saved);
    }

    @Transactional
    public void deleteExpense(UUID expenseId) {
        TenantContext ctx = requireContext();
        CentreExpense existing = expenseRepository.findByIdAndTenantId(expenseId, ctx.tenantId())
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Expense entry not found."));
        expenseRepository.delete(existing);
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
