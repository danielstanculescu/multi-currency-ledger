ALTER TABLE accounts
    ADD COLUMN owner_subject VARCHAR(128) NOT NULL DEFAULT 'SYSTEM';

CREATE INDEX idx_accounts_owner_subject ON accounts(owner_subject);