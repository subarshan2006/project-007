-- Student-level monthly fee configuration for convenient per-student billing

ALTER TABLE students
    ADD COLUMN IF NOT EXISTS monthly_fee_amount NUMERIC(12, 2) CHECK (monthly_fee_amount >= 0),
    ADD COLUMN IF NOT EXISTS fee_due_day        INTEGER CHECK (fee_due_day BETWEEN 1 AND 28),
    ADD COLUMN IF NOT EXISTS auto_generate_fee  BOOLEAN NOT NULL DEFAULT TRUE;
