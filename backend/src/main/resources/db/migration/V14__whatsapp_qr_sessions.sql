-- WhatsApp QR Web Bridge per-tenant linked device sessions

CREATE TABLE whatsapp_sessions (
    id               UUID         PRIMARY KEY,
    tenant_id        UUID         NOT NULL UNIQUE REFERENCES tenants(id) ON DELETE CASCADE,
    status           VARCHAR(32)  NOT NULL CHECK (status IN ('DISCONNECTED', 'CONNECTING', 'QR_READY', 'CONNECTED', 'ERROR')),
    phone_number     VARCHAR(32),
    display_name     VARCHAR(160),
    qr_code_data_url TEXT,
    last_error       VARCHAR(500),
    connected_at     TIMESTAMPTZ,
    disconnected_at  TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
