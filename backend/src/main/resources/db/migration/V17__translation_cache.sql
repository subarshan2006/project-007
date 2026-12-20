-- Persistent English-to-Tamil translation cache so repeated class topics and phrases translate instantaneously offline

CREATE TABLE translation_cache (
    id               UUID         PRIMARY KEY,
    source_hash      VARCHAR(64)  NOT NULL,
    target_lang      VARCHAR(16)  NOT NULL DEFAULT 'ta',
    source_text      TEXT         NOT NULL,
    translated_text  TEXT         NOT NULL,
    provider         VARCHAR(32)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_translation_cache_hash_lang UNIQUE (source_hash, target_lang)
);

CREATE INDEX idx_translation_cache_lookup
    ON translation_cache (source_hash, target_lang);
