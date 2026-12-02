CREATE TABLE accounts (
                          id UUID PRIMARY KEY,
                          owner_name VARCHAR(120) NOT NULL,
                          currency VARCHAR(3) NOT NULL,
                          balance NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
                          version BIGINT NOT NULL DEFAULT 0,
                          created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                          CONSTRAINT chk_accounts_balance_non_negative CHECK (balance >= 0)
);

CREATE TABLE journal_entries (
                                 id UUID PRIMARY KEY,
                                 idempotency_key VARCHAR(128) NOT NULL UNIQUE,
                                 description VARCHAR(255) NOT NULL,
                                 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE ledger_postings (
                                 id UUID PRIMARY KEY,
                                 journal_entry_id UUID NOT NULL REFERENCES journal_entries(id),
                                 account_id UUID NOT NULL REFERENCES accounts(id),
                                 direction VARCHAR(6) NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
                                 amount NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
                                 currency VARCHAR(3) NOT NULL,
                                 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ledger_postings_account_id ON ledger_postings(account_id);
CREATE INDEX idx_ledger_postings_journal_id ON ledger_postings(journal_entry_id);

CREATE TABLE outbox_events (
                               id UUID PRIMARY KEY,
                               aggregate_type VARCHAR(64) NOT NULL,
                               aggregate_id VARCHAR(64) NOT NULL,
                               event_type VARCHAR(64) NOT NULL,
                               payload JSONB NOT NULL,
                               published BOOLEAN NOT NULL DEFAULT FALSE,
                               created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_outbox_unpublished ON outbox_events(created_at) WHERE published = FALSE;