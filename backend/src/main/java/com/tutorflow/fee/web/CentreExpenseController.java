package com.tutorflow.fee.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.fee.service.CentreExpenseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/expenses")
@Tag(name = "Centre Expenses & Salaries", description = "Admin-only staff salaries and operational expense ledger")
public class CentreExpenseController {

    private final CentreExpenseService expenseService;

    public CentreExpenseController(CentreExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('FEES_MANAGE') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "List staff salaries and centre operational expenses")
    public ResponseEntity<List<CentreExpenseService.ExpenseDto>> listExpenses(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return ResponseEntity.ok(expenseService.listExpenses(fromDate, toDate));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('FEES_MANAGE') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Log a staff salary or operational expense")
    public ResponseEntity<CentreExpenseService.ExpenseDto> createExpense(@Valid @RequestBody CreateExpenseRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(expenseService.createExpense(
                new CentreExpenseService.CreateExpenseCommand(
                        req.category(), req.title(), req.amount(), req.expenseDate(), req.staffUserId(), req.notes()
                )
        ));
    }

    @DeleteMapping("/{expenseId}")
    @PreAuthorize("hasAuthority('FEES_MANAGE') or hasAuthority('CENTRE_MANAGE')")
    @Operation(summary = "Delete an expense entry")
    public ResponseEntity<Void> deleteExpense(@PathVariable UUID expenseId) {
        expenseService.deleteExpense(expenseId);
        return ResponseEntity.noContent().build();
    }

    public record CreateExpenseRequest(
            @NotBlank String category,
            @NotBlank String title,
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            @NotNull LocalDate expenseDate,
            UUID staffUserId,
            String notes
    ) {
    }
}
