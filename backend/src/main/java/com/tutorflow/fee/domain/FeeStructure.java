package com.tutorflow.fee.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Configures monthly or one-time fee rules (per-batch or centre-wide), effective dates,
 * proration rules for mid-period joins/exits, due dates, and late fee policies.
 */
@Entity
@Table(name = "fee_structures")
public class FeeStructure extends BaseTenantEntity {

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "code", nullable = false, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_frequency", nullable = false, length = 24)
    private BillingFrequency billingFrequency = BillingFrequency.MONTHLY;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(name = "due_day_of_month", nullable = false)
    private int dueDayOfMonth = 10;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "proration_policy", nullable = false, length = 24)
    private ProrationPolicy prorationPolicy = ProrationPolicy.PRO_RATA_DAILY;

    @Column(name = "late_fee_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal lateFeeAmount = BigDecimal.ZERO;

    @Column(name = "late_fee_grace_days", nullable = false)
    private int lateFeeGraceDays = 5;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BillingFrequency getBillingFrequency() {
        return billingFrequency;
    }

    public void setBillingFrequency(BillingFrequency billingFrequency) {
        this.billingFrequency = billingFrequency;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public int getDueDayOfMonth() {
        return dueDayOfMonth;
    }

    public void setDueDayOfMonth(int dueDayOfMonth) {
        this.dueDayOfMonth = dueDayOfMonth;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public void setEffectiveFrom(LocalDate effectiveFrom) {
        this.effectiveFrom = effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public void setEffectiveTo(LocalDate effectiveTo) {
        this.effectiveTo = effectiveTo;
    }

    public ProrationPolicy getProrationPolicy() {
        return prorationPolicy;
    }

    public void setProrationPolicy(ProrationPolicy prorationPolicy) {
        this.prorationPolicy = prorationPolicy;
    }

    public BigDecimal getLateFeeAmount() {
        return lateFeeAmount;
    }

    public void setLateFeeAmount(BigDecimal lateFeeAmount) {
        this.lateFeeAmount = lateFeeAmount;
    }

    public int getLateFeeGraceDays() {
        return lateFeeGraceDays;
    }

    public void setLateFeeGraceDays(int lateFeeGraceDays) {
        this.lateFeeGraceDays = lateFeeGraceDays;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
