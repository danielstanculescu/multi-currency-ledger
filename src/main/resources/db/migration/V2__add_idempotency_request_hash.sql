ALTER TABLE journal_entries
    ADD COLUMN request_hash VARCHAR(64) NOT NULL DEFAULT 'LEGACY';

ALTER TABLE journal_entries
    ALTER COLUMN request_hash DROP DEFAULT;