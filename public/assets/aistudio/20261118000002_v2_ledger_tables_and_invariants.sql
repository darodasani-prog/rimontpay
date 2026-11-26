-- =============================================================================
-- MIGRATION: 20261118000002_v2_ledger_tables_and_invariants
-- DEPENDS ON: 20261110000001_v1_schemas_and_vault
-- STATUS: DESIGNED & GENERATED FOR REVIEW. NOT EXECUTED.
-- =============================================================================

-- Step 1: Preconditions (verify Migration 1 was applied)
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_namespace WHERE nspname = 'ledger'
    ) THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: Schema ledger does not exist. Apply Migration 1 first.';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM ledger.schema_migrations WHERE version = '20261110000001'
    ) THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: Migration 20261110000001 must be registered before applying Migration 2.';
    END IF;
END $$;

-- Step 2: Enums
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                   WHERE t.typname = 'account_type' AND n.nspname = 'ledger') THEN
        CREATE TYPE ledger.account_type AS ENUM (
            'CUSTOMER_WALLET',
            'CUSTOMER_OVERDRAFT_RECEIVABLE',
            'EXTERNAL_SETTLEMENT_CLEARING',
            'INTERCHANGE_CLEARING',
            'FEE_REVENUE',
            'DISPUTE_ESCROW',
            'FX_CLEARING',
            'FX_VARIANCE'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                   WHERE t.typname = 'account_status' AND n.nspname = 'ledger') THEN
        CREATE TYPE ledger.account_status AS ENUM (
            'ACTIVE',
            'FROZEN',
            'RECOVERY_RESTRICTED',
            'CLOSED'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                   WHERE t.typname = 'entry_direction' AND n.nspname = 'ledger') THEN
        CREATE TYPE ledger.entry_direction AS ENUM (
            'DEBIT',
            'CREDIT'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                   WHERE t.typname = 'hold_status' AND n.nspname = 'ledger') THEN
        CREATE TYPE ledger.hold_status AS ENUM (
            'PENDING_RESERVATION',
            'SETTLED',
            'RELEASED',
            'EXPIRED'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                   WHERE t.typname = 'idempotency_status' AND n.nspname = 'ledger') THEN
        CREATE TYPE ledger.idempotency_status AS ENUM (
            'IN_PROGRESS',
            'COMPLETED',
            'FAILED'
        );
    END IF;
END $$;

-- Step 3: Shared Immutability Trigger Function (blocks UPDATE, DELETE, TRUNCATE)
CREATE OR REPLACE FUNCTION ledger.trg_prevent_ledger_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    RAISE EXCEPTION 'LEDGER_IMMUTABILITY_VIOLATION: Table %.% is append-only (% is prohibited).',
        TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

ALTER FUNCTION ledger.trg_prevent_ledger_mutation() OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.trg_prevent_ledger_mutation() FROM PUBLIC, anon, authenticated, service_role;

-- Step 4: Accounts Table
CREATE TABLE IF NOT EXISTS ledger.accounts (
    account_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id     UUID,
    account_type    ledger.account_type NOT NULL,
    currency        CHAR(3) NOT NULL,
    status          ledger.account_status NOT NULL DEFAULT 'ACTIVE',
    overdraft_limit NUMERIC(18,4) NOT NULL DEFAULT 0.0000,
    metadata        JSONB NOT NULL DEFAULT '{}'::JSONB,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_accounts_id_currency UNIQUE (account_id, currency),
    CONSTRAINT chk_accounts_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_accounts_overdraft_non_neg CHECK (overdraft_limit >= 0.0000),
    CONSTRAINT chk_accounts_ownership_boundary CHECK (
        (
            account_type IN ('CUSTOMER_WALLET', 'CUSTOMER_OVERDRAFT_RECEIVABLE')
            AND customer_id IS NOT NULL
        )
        OR
        (
            account_type NOT IN ('CUSTOMER_WALLET', 'CUSTOMER_OVERDRAFT_RECEIVABLE')
            AND customer_id IS NULL
            AND overdraft_limit = 0.0000
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_account_type_currency
    ON ledger.accounts (customer_id, account_type, currency)
    WHERE customer_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_system_account_type_currency
    ON ledger.accounts (account_type, currency)
    WHERE customer_id IS NULL;

ALTER TABLE ledger.accounts OWNER TO postgres;
ALTER TABLE ledger.accounts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.accounts FROM PUBLIC, anon, authenticated, service_role;

-- Step 5: Journal Entries (Immutable Headers)
CREATE TABLE IF NOT EXISTS ledger.journal_entries (
    journal_entry_id     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id          UUID,
    operation            VARCHAR(64) NOT NULL,
    idempotency_key      VARCHAR(128) NOT NULL,
    currency             CHAR(3) NOT NULL,
    narration            TEXT NOT NULL,
    reversed_entry_id    UUID UNIQUE REFERENCES ledger.journal_entries(journal_entry_id),
    is_reversal          BOOLEAN NOT NULL DEFAULT FALSE,
    external_reference   VARCHAR(128),
    metadata             JSONB NOT NULL DEFAULT '{}'::JSONB,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_journal_entries_id_currency UNIQUE (journal_entry_id, currency),
    CONSTRAINT chk_journal_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_journal_reversal_consistency CHECK (
        (is_reversal = TRUE AND reversed_entry_id IS NOT NULL)
        OR
        (is_reversal = FALSE AND reversed_entry_id IS NULL)
    )
);

ALTER TABLE ledger.journal_entries OWNER TO postgres;
ALTER TABLE ledger.journal_entries ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.journal_entries FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_journal_entries_no_mutation ON ledger.journal_entries;
CREATE TRIGGER trg_journal_entries_no_mutation
    BEFORE UPDATE OR DELETE ON ledger.journal_entries
    FOR EACH ROW EXECUTE FUNCTION ledger.trg_prevent_ledger_mutation();

DROP TRIGGER IF EXISTS trg_journal_entries_no_truncate ON ledger.journal_entries;
CREATE TRIGGER trg_journal_entries_no_truncate
    BEFORE TRUNCATE ON ledger.journal_entries
    FOR EACH STATEMENT EXECUTE FUNCTION ledger.trg_prevent_ledger_mutation();

-- Step 6: Journal Lines (Immutable Double-Entry Lines)
CREATE TABLE IF NOT EXISTS ledger.journal_lines (
    journal_line_id  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    journal_entry_id UUID NOT NULL,
    account_id       UUID NOT NULL,
    currency         CHAR(3) NOT NULL,
    direction        ledger.entry_direction NOT NULL,
    amount           NUMERIC(18,4) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT chk_journal_line_positive_amount CHECK (amount > 0.0000),
    CONSTRAINT fk_journal_lines_entry_currency
        FOREIGN KEY (journal_entry_id, currency)
        REFERENCES ledger.journal_entries (journal_entry_id, currency),
    CONSTRAINT fk_journal_lines_account_currency
        FOREIGN KEY (account_id, currency)
        REFERENCES ledger.accounts (account_id, currency)
);

CREATE INDEX IF NOT EXISTS idx_journal_lines_entry_id ON ledger.journal_lines (journal_entry_id);
CREATE INDEX IF NOT EXISTS idx_journal_lines_account_id ON ledger.journal_lines (account_id);

ALTER TABLE ledger.journal_lines OWNER TO postgres;
ALTER TABLE ledger.journal_lines ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.journal_lines FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_journal_lines_no_mutation ON ledger.journal_lines;
CREATE TRIGGER trg_journal_lines_no_mutation
    BEFORE UPDATE OR DELETE ON ledger.journal_lines
    FOR EACH ROW EXECUTE FUNCTION ledger.trg_prevent_ledger_mutation();

DROP TRIGGER IF EXISTS trg_journal_lines_no_truncate ON ledger.journal_lines;
CREATE TRIGGER trg_journal_lines_no_truncate
    BEFORE TRUNCATE ON ledger.journal_lines
    FOR EACH STATEMENT EXECUTE FUNCTION ledger.trg_prevent_ledger_mutation();

-- Step 7: Deferred Double-Entry Balance Verification Trigger
CREATE OR REPLACE FUNCTION ledger.trg_verify_journal_balance()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_entry_id    UUID;
    v_debit_sum   NUMERIC(18,4);
    v_credit_sum  NUMERIC(18,4);
    v_line_count  INTEGER;
BEGIN
    v_entry_id := COALESCE(NEW.journal_entry_id, OLD.journal_entry_id);

    SELECT
        COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE 0.0000 END), 0.0000),
        COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE 0.0000 END), 0.0000),
        COUNT(*)
    INTO v_debit_sum, v_credit_sum, v_line_count
    FROM ledger.journal_lines
    WHERE journal_entry_id = v_entry_id;

    IF v_line_count < 2 THEN
        RAISE EXCEPTION 'DOUBLE_ENTRY_VIOLATION: Journal entry % must have at least 2 lines (found %).',
            v_entry_id, v_line_count
            USING ERRCODE = 'check_violation';
    END IF;

    IF v_debit_sum <> v_credit_sum OR v_debit_sum <= 0.0000 THEN
        RAISE EXCEPTION 'DOUBLE_ENTRY_VIOLATION: Unbalanced journal entry % (debits=%, credits=%).',
            v_entry_id, v_debit_sum, v_credit_sum
            USING ERRCODE = 'check_violation';
    END IF;

    RETURN NULL;
END;
$$;

ALTER FUNCTION ledger.trg_verify_journal_balance() OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.trg_verify_journal_balance() FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_enforce_journal_balance ON ledger.journal_lines;
CREATE CONSTRAINT TRIGGER trg_enforce_journal_balance
    AFTER INSERT ON ledger.journal_lines
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION ledger.trg_verify_journal_balance();

-- Step 8: Account Balances (Atomic Projection)
CREATE TABLE IF NOT EXISTS ledger.account_balances (
    account_id            UUID PRIMARY KEY,
    currency              CHAR(3) NOT NULL,
    settled_balance       NUMERIC(18,4) NOT NULL DEFAULT 0.0000,
    pending_balance       NUMERIC(18,4) NOT NULL DEFAULT 0.0000,
    last_journal_entry_id UUID REFERENCES ledger.journal_entries(journal_entry_id),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT fk_account_balances_account_currency
        FOREIGN KEY (account_id, currency)
        REFERENCES ledger.accounts (account_id, currency),
    CONSTRAINT chk_balances_pending_non_neg CHECK (pending_balance >= 0.0000),
    CONSTRAINT chk_balances_settled_covers_pending CHECK (settled_balance >= pending_balance)
);

ALTER TABLE ledger.account_balances OWNER TO postgres;
ALTER TABLE ledger.account_balances ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.account_balances FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_account_balances_no_truncate ON ledger.account_balances;
CREATE TRIGGER trg_account_balances_no_truncate
    BEFORE TRUNCATE ON ledger.account_balances
    FOR EACH STATEMENT EXECUTE FUNCTION ledger.trg_prevent_ledger_mutation();

-- Step 9: Idempotency Keys
CREATE TABLE IF NOT EXISTS ledger.idempotency_keys (
    customer_id         UUID NOT NULL,
    operation           VARCHAR(64) NOT NULL,
    idempotency_key     VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    status              ledger.idempotency_status NOT NULL DEFAULT 'IN_PROGRESS',
    response_payload    JSONB,
    journal_entry_id    UUID REFERENCES ledger.journal_entries(journal_entry_id),
    error_code          VARCHAR(64),
    error_message       TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    PRIMARY KEY (customer_id, operation, idempotency_key),
    CONSTRAINT chk_idempotency_fingerprint_sha256 CHECK (request_fingerprint ~ '^[0-9a-f]{64}$')
);

ALTER TABLE ledger.idempotency_keys OWNER TO postgres;
ALTER TABLE ledger.idempotency_keys ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.idempotency_keys FROM PUBLIC, anon, authenticated, service_role;

-- Step 10: Holds (Reserved Funds Lifecycle)
CREATE TABLE IF NOT EXISTS ledger.holds (
    hold_id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id              UUID NOT NULL,
    customer_id             UUID NOT NULL,
    currency                CHAR(3) NOT NULL,
    original_amount         NUMERIC(18,4) NOT NULL,
    settled_amount          NUMERIC(18,4) NOT NULL DEFAULT 0.0000,
    status                  ledger.hold_status NOT NULL DEFAULT 'PENDING_RESERVATION',
    create_idempotency_key  VARCHAR(128) NOT NULL,
    settle_idempotency_key  VARCHAR(128),
    release_idempotency_key VARCHAR(128),
    settlement_journal_id   UUID REFERENCES ledger.journal_entries(journal_entry_id),
    release_reason          TEXT,
    expires_at              TIMESTAMPTZ NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT fk_holds_account_currency
        FOREIGN KEY (account_id, currency)
        REFERENCES ledger.accounts (account_id, currency),
    CONSTRAINT chk_holds_positive_amount CHECK (original_amount > 0.0000),
    CONSTRAINT chk_holds_settled_bounds CHECK (settled_amount >= 0.0000 AND settled_amount <= original_amount),
    CONSTRAINT uq_holds_create_idem UNIQUE (customer_id, create_idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_holds_account_status ON ledger.holds (account_id, status);
CREATE INDEX IF NOT EXISTS idx_holds_expires_at ON ledger.holds (expires_at) WHERE status = 'PENDING_RESERVATION';

ALTER TABLE ledger.holds OWNER TO postgres;
ALTER TABLE ledger.holds ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.holds FROM PUBLIC, anon, authenticated, service_role;

-- Step 11: Verifiable Administrative Approvals
CREATE TABLE IF NOT EXISTS ledger.admin_approvals (
    approval_id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    approved_by_admin  UUID NOT NULL,
    operation_type     VARCHAR(64) NOT NULL,
    target_reference   VARCHAR(128) NOT NULL,
    approved_amount    NUMERIC(18,4),
    reason_code        VARCHAR(64) NOT NULL,
    reason_detail      TEXT NOT NULL,
    expires_at         TIMESTAMPTZ NOT NULL,
    consumed_at        TIMESTAMPTZ,
    consumed_by_entry  UUID REFERENCES ledger.journal_entries(journal_entry_id),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT chk_admin_approval_expiry CHECK (expires_at > created_at)
);

ALTER TABLE ledger.admin_approvals OWNER TO postgres;
ALTER TABLE ledger.admin_approvals ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.admin_approvals FROM PUBLIC, anon, authenticated, service_role;

-- Step 12: FX Quotes and FX Contracts
CREATE TABLE IF NOT EXISTS ledger.fx_quotes (
    quote_id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id         UUID NOT NULL,
    source_currency     CHAR(3) NOT NULL,
    dest_currency       CHAR(3) NOT NULL,
    source_amount       NUMERIC(18,4) NOT NULL,
    exchange_rate       NUMERIC(18,8) NOT NULL,
    fee_amount          NUMERIC(18,4) NOT NULL DEFAULT 0.0000,
    fee_currency        CHAR(3) NOT NULL,
    dest_amount         NUMERIC(18,4) NOT NULL,
    rate_source         VARCHAR(64) NOT NULL,
    is_consumed         BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at          TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT chk_fx_quote_currencies CHECK (
        source_currency ~ '^[A-Z]{3}$'
        AND dest_currency ~ '^[A-Z]{3}$'
        AND source_currency <> dest_currency
        AND fee_currency IN (source_currency, dest_currency)
    ),
    CONSTRAINT chk_fx_quote_positive_values CHECK (
        source_amount > 0.0000
        AND exchange_rate > 0.00000000
        AND fee_amount >= 0.0000
        AND dest_amount > 0.0000
    )
);

ALTER TABLE ledger.fx_quotes OWNER TO postgres;
ALTER TABLE ledger.fx_quotes ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.fx_quotes FROM PUBLIC, anon, authenticated, service_role;

CREATE TABLE IF NOT EXISTS ledger.fx_contracts (
    contract_id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    quote_id             UUID NOT NULL UNIQUE REFERENCES ledger.fx_quotes(quote_id),
    customer_id          UUID NOT NULL,
    source_journal_id    UUID NOT NULL UNIQUE REFERENCES ledger.journal_entries(journal_entry_id),
    dest_journal_id      UUID NOT NULL UNIQUE REFERENCES ledger.journal_entries(journal_entry_id),
    idempotency_key      VARCHAR(128) NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_fx_contracts_customer_idem UNIQUE (customer_id, idempotency_key)
);

ALTER TABLE ledger.fx_contracts OWNER TO postgres;
ALTER TABLE ledger.fx_contracts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON ledger.fx_contracts FROM PUBLIC, anon, authenticated, service_role;
