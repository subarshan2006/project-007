-- Sprint 7: Fee Structures, Student Discounts, Monthly/Custom Invoices, Payments, Allocations, Adjustments & Reminders

CREATE TABLE fee_structures (
    id                  UUID           PRIMARY KEY,
    tenant_id           UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id            UUID,
    code                VARCHAR(64)    NOT NULL,
    name                VARCHAR(160)   NOT NULL,
    billing_frequency   VARCHAR(24)    NOT NULL CHECK (billing_frequency IN ('MONTHLY', 'ONE_TIME')),
    amount              NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    due_day_of_month    INTEGER        NOT NULL DEFAULT 10 CHECK (due_day_of_month BETWEEN 1 AND 28),
    effective_from      DATE           NOT NULL,
    effective_to        DATE,
    proration_policy    VARCHAR(24)    NOT NULL DEFAULT 'PRO_RATA_DAILY' CHECK (proration_policy IN ('FULL_MONTH', 'PRO_RATA_DAILY')),
    late_fee_amount     NUMERIC(12, 2) NOT NULL DEFAULT 0.00 CHECK (late_fee_amount >= 0),
    late_fee_grace_days INTEGER        NOT NULL DEFAULT 5 CHECK (late_fee_grace_days >= 0),
    active              BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_fee_structures_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_fee_structures_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id)
);

CREATE INDEX idx_fee_structures_tenant_active
    ON fee_structures (tenant_id, active, effective_from, effective_to);

CREATE INDEX idx_fee_structures_tenant_batch
    ON fee_structures (tenant_id, batch_id);

CREATE TABLE student_fee_discounts (
    id             UUID           PRIMARY KEY,
    tenant_id      UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id     UUID           NOT NULL,
    batch_id       UUID,
    discount_type  VARCHAR(24)    NOT NULL CHECK (discount_type IN ('FLAT', 'PERCENTAGE', 'EXEMPTION')),
    discount_value NUMERIC(12, 2) NOT NULL DEFAULT 0.00 CHECK (discount_value >= 0),
    reason         VARCHAR(300)   NOT NULL,
    effective_from DATE           NOT NULL,
    effective_to   DATE,
    active         BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_student_fee_discounts_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_sfd_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_sfd_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id)
);

CREATE INDEX idx_student_fee_discounts_lookup
    ON student_fee_discounts (tenant_id, student_id, active, effective_from);

CREATE TABLE fee_invoices (
    id                   UUID           PRIMARY KEY,
    tenant_id            UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id           UUID           NOT NULL,
    invoice_number       VARCHAR(64)    NOT NULL,
    billing_month        VARCHAR(7)     NOT NULL,
    is_custom            BOOLEAN        NOT NULL DEFAULT FALSE,
    issue_date           DATE           NOT NULL,
    due_date             DATE           NOT NULL,
    original_due_date    DATE           NOT NULL,
    adjusted_for_holiday BOOLEAN        NOT NULL DEFAULT FALSE,
    currency_code        VARCHAR(10)    NOT NULL DEFAULT 'INR',
    subtotal_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    discount_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    late_fee_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    waived_amount        NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    total_amount         NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    paid_amount          NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    refunded_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    balance_amount       NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    status               VARCHAR(24)    NOT NULL CHECK (status IN ('DRAFT', 'ISSUED', 'PARTIALLY_PAID', 'PAID', 'OVERDUE', 'WAIVED', 'VOID')),
    reminder_stage       VARCHAR(24)    NOT NULL DEFAULT 'NONE' CHECK (reminder_stage IN ('NONE', 'UPCOMING', 'DUE_DATE', 'OVERDUE')),
    last_reminded_at     TIMESTAMPTZ,
    notes                VARCHAR(500),
    version              BIGINT         NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_fee_invoices_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_fee_invoices_tenant_number UNIQUE (tenant_id, invoice_number),
    CONSTRAINT fk_fee_invoices_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX uq_fee_invoices_monthly_student
    ON fee_invoices (tenant_id, student_id, billing_month)
    WHERE is_custom = FALSE;

CREATE INDEX idx_fee_invoices_tenant_status_due
    ON fee_invoices (tenant_id, status, due_date);

CREATE INDEX idx_fee_invoices_tenant_student_created
    ON fee_invoices (tenant_id, student_id, created_at DESC);

CREATE TABLE invoice_items (
    id               UUID           PRIMARY KEY,
    tenant_id        UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    invoice_id       UUID           NOT NULL,
    fee_structure_id UUID,
    batch_id         UUID,
    description      VARCHAR(240)   NOT NULL,
    quantity         NUMERIC(10, 4) NOT NULL DEFAULT 1.0000,
    unit_amount      NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    discount_amount  NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    line_total       NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    period_start     DATE,
    period_end       DATE,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_invoice_items_invoice FOREIGN KEY (tenant_id, invoice_id)
        REFERENCES fee_invoices(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_invoice_items_structure FOREIGN KEY (tenant_id, fee_structure_id)
        REFERENCES fee_structures(tenant_id, id),
    CONSTRAINT fk_invoice_items_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id)
);

CREATE INDEX idx_invoice_items_invoice
    ON invoice_items (tenant_id, invoice_id);

CREATE TABLE payments (
    id                  UUID           PRIMARY KEY,
    tenant_id           UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id          UUID           NOT NULL,
    receipt_number      VARCHAR(64)    NOT NULL,
    payment_method      VARCHAR(24)    NOT NULL CHECK (payment_method IN ('CASH', 'UPI', 'BANK_TRANSFER', 'CHEQUE', 'CARD')),
    reference_number    VARCHAR(128),
    amount              NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    allocated_amount    NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    unallocated_amount  NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    currency_code       VARCHAR(10)    NOT NULL DEFAULT 'INR',
    payment_date        DATE           NOT NULL,
    received_by_user_id UUID           REFERENCES users(id),
    received_by_name    VARCHAR(160)   NOT NULL,
    verification_status VARCHAR(32)    NOT NULL CHECK (verification_status IN ('PENDING_VERIFICATION', 'VERIFIED', 'REJECTED')),
    verified_by_user_id UUID           REFERENCES users(id),
    verified_at         TIMESTAMPTZ,
    verification_notes  VARCHAR(500),
    notes               VARCHAR(500),
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_payments_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payments_tenant_receipt UNIQUE (tenant_id, receipt_number),
    CONSTRAINT fk_payments_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_payments_tenant_student_created
    ON payments (tenant_id, student_id, created_at DESC);

CREATE INDEX idx_payments_tenant_verification
    ON payments (tenant_id, verification_status, created_at DESC);

CREATE TABLE payment_allocations (
    id               UUID           PRIMARY KEY,
    tenant_id        UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    payment_id       UUID           NOT NULL,
    invoice_id       UUID           NOT NULL,
    allocated_amount NUMERIC(12, 2) NOT NULL CHECK (allocated_amount > 0),
    active           BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_pa_payment FOREIGN KEY (tenant_id, payment_id)
        REFERENCES payments(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_pa_invoice FOREIGN KEY (tenant_id, invoice_id)
        REFERENCES fee_invoices(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_payment_allocations_payment
    ON payment_allocations (tenant_id, payment_id);

CREATE INDEX idx_payment_allocations_invoice
    ON payment_allocations (tenant_id, invoice_id);

CREATE TABLE payment_adjustments (
    id                 UUID           PRIMARY KEY,
    tenant_id          UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    invoice_id         UUID           NOT NULL,
    payment_id         UUID,
    adjustment_type    VARCHAR(24)    NOT NULL CHECK (adjustment_type IN ('REFUND', 'REVERSAL', 'WAIVER', 'LATE_FEE', 'MANUAL_CREDIT')),
    amount             NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    reason             VARCHAR(500)   NOT NULL,
    reference_number   VARCHAR(128),
    created_by_user_id UUID           REFERENCES users(id),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_padj_invoice FOREIGN KEY (tenant_id, invoice_id)
        REFERENCES fee_invoices(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_padj_payment FOREIGN KEY (tenant_id, payment_id)
        REFERENCES payments(tenant_id, id)
);

CREATE INDEX idx_payment_adjustments_invoice
    ON payment_adjustments (tenant_id, invoice_id, created_at DESC);

CREATE TABLE fee_reminders (
    id              UUID         PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    invoice_id      UUID         NOT NULL,
    student_id      UUID         NOT NULL,
    guardian_id     UUID,
    notification_id UUID,
    reminder_type   VARCHAR(24)  NOT NULL CHECK (reminder_type IN ('UPCOMING', 'DUE_DATE', 'OVERDUE')),
    scheduled_date  DATE         NOT NULL,
    status          VARCHAR(24)  NOT NULL CHECK (status IN ('QUEUED', 'SENT', 'SKIPPED', 'CANCELLED')),
    skip_reason     VARCHAR(300),
    sent_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_fee_reminders_invoice_type_date UNIQUE (tenant_id, invoice_id, reminder_type, scheduled_date),
    CONSTRAINT fk_fee_rem_invoice FOREIGN KEY (tenant_id, invoice_id)
        REFERENCES fee_invoices(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_fee_rem_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_fee_rem_guardian FOREIGN KEY (tenant_id, guardian_id)
        REFERENCES guardians(tenant_id, id)
);

CREATE INDEX idx_fee_reminders_tenant_date
    ON fee_reminders (tenant_id, scheduled_date DESC);
