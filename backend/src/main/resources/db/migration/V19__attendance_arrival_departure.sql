-- Sprint F2: Manual arrival/departure time tracking and early departure / late arrival flags on attendance records

ALTER TABLE attendance_records
    ADD COLUMN IF NOT EXISTS arrival_time    VARCHAR(8),
    ADD COLUMN IF NOT EXISTS departure_time  VARCHAR(8),
    ADD COLUMN IF NOT EXISTS early_departure BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS late_arrival    BOOLEAN NOT NULL DEFAULT FALSE;
