-- =============================================================================
-- MIGRATION: 20261118000003_v2_posting_engine_and_holds
-- DEPENDS ON: 20261118000002_v2_ledger_tables_and_invariants
-- STATUS: DESIGNED & GENERATED FOR REVIEW. NOT EXECUTED.
-- =============================================================================

-- Step 1: Preconditions
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_class c
        JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'ledger' AND c.relname = 'journal_entries'
    ) THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: Apply Migration 2 Part 1 (20261118000002) first.';
    END IF;
END $$;

-- Step 2: Pre-Cast Monetary Precision Validator
-- Rejects inputs with >4 decimal places BEFORE narrowing to NUMERIC(18,4).
CREATE OR REPLACE FUNCTION ledger.validate_monetary_amount(
    p_raw_amount NUMERIC,
    p_allow_zero BOOLEAN DEFAULT FALSE
) RETURNS NUMERIC(18,4)
LANGUAGE plpgsql
IMMUTABLE
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF p_raw_amount IS NULL THEN
        RAISE EXCEPTION 'INVALID_AMOUNT: Amount cannot be NULL.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_raw_amount <> round(p_raw_amount, 4) THEN
        RAISE EXCEPTION 'PRECISION_VIOLATION: Amount % exceeds maximum supported scale of 4 decimal places.',
            p_raw_amount
            USING ERRCODE = 'numeric_value_out_of_range';
    END IF;

    IF p_allow_zero THEN
        IF p_raw_amount < 0 THEN
            RAISE EXCEPTION 'INVALID_AMOUNT: Amount % must be >= 0.', p_raw_amount
                USING ERRCODE = 'invalid_parameter_value';
        END IF;
    ELSE
        IF p_raw_amount <= 0 THEN
            RAISE EXCEPTION 'INVALID_AMOUNT: Amount % must be > 0.', p_raw_amount
                USING ERRCODE = 'invalid_parameter_value';
        END IF;
    END IF;

    IF abs(p_raw_amount) >= 100000000000000.0000 THEN
        RAISE EXCEPTION 'NUMERIC_OVERFLOW: Amount % exceeds NUMERIC(18,4) maximum.', p_raw_amount
            USING ERRCODE = 'numeric_value_out_of_range';
    END IF;

    RETURN p_raw_amount::NUMERIC(18,4);
END;
$$;

ALTER FUNCTION ledger.validate_monetary_amount(NUMERIC, BOOLEAN) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.validate_monetary_amount(NUMERIC, BOOLEAN) FROM PUBLIC, anon, authenticated, service_role;

-- Step 3: Private Internal Double-Entry Posting Engine
-- Never callable directly by application roles.
CREATE OR REPLACE FUNCTION ledger.execute_internal_posting(
    p_customer_id         UUID,
    p_operation           VARCHAR(64),
    p_idempotency_key     VARCHAR(128),
    p_request_fingerprint VARCHAR(64),
    p_currency            CHAR(3),
    p_narration           TEXT,
    p_lines               JSONB,
    p_is_reversal         BOOLEAN DEFAULT FALSE,
    p_reversed_entry_id   UUID DEFAULT NULL,
    p_external_reference  VARCHAR(128) DEFAULT NULL,
    p_metadata            JSONB DEFAULT '{}'::JSONB,
    p_allow_deficit       BOOLEAN DEFAULT FALSE
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_existing_idem       RECORD;
    v_journal_entry_id    UUID;
    v_line                JSONB;
    v_account_id          UUID;
    v_direction           ledger.entry_direction;
    v_amount              NUMERIC(18,4);
    v_debit_total         NUMERIC(18,4) := 0.0000;
    v_credit_total        NUMERIC(18,4) := 0.0000;
    v_account_rec         RECORD;
    v_balance_rec         RECORD;
    v_new_settled         NUMERIC(18,4);
    v_available           NUMERIC(18,4);
    v_lock_id             UUID;
BEGIN
    IF p_customer_id IS NULL THEN
        RAISE EXCEPTION 'INVALID_CUSTOMER: customer_id is required for idempotency scoping.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_operation IS NULL OR btrim(p_operation) = '' THEN
        RAISE EXCEPTION 'INVALID_OPERATION: operation is required.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_idempotency_key IS NULL OR btrim(p_idempotency_key) = '' THEN
        RAISE EXCEPTION 'INVALID_IDEMPOTENCY_KEY: idempotency_key is required.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_lines IS NULL OR jsonb_typeof(p_lines) <> 'array' OR jsonb_array_length(p_lines) < 2 THEN
        RAISE EXCEPTION 'INVALID_JOURNAL_LINES: At least 2 journal lines are required.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    -- 1. Idempotency check & reservation
    INSERT INTO ledger.idempotency_keys (
        customer_id, operation, idempotency_key, request_fingerprint, status
    )
    VALUES (
        p_customer_id, p_operation, p_idempotency_key, p_request_fingerprint, 'IN_PROGRESS'
    )
    ON CONFLICT (customer_id, operation, idempotency_key) DO NOTHING;

    SELECT *
    INTO v_existing_idem
    FROM ledger.idempotency_keys
    WHERE customer_id = p_customer_id
      AND operation = p_operation
      AND idempotency_key = p_idempotency_key
    FOR UPDATE;

    IF v_existing_idem.request_fingerprint <> p_request_fingerprint THEN
        RAISE EXCEPTION 'IDEMPOTENCY_CONFLICT: Key % reused with mismatched request parameters.',
            p_idempotency_key
            USING ERRCODE = 'unique_violation';
    END IF;

    IF v_existing_idem.status = 'COMPLETED' AND v_existing_idem.journal_entry_id IS NOT NULL THEN
        RETURN v_existing_idem.journal_entry_id;
    END IF;

    -- 2. Deterministic account locking (ordered by account_id ASC to prevent deadlocks)
    FOR v_lock_id IN
        SELECT DISTINCT (elem->>'account_id')::UUID AS acct_id
        FROM jsonb_array_elements(p_lines) AS elem
        ORDER BY acct_id ASC
    LOOP
        SELECT *
        INTO v_account_rec
        FROM ledger.accounts
        WHERE account_id = v_lock_id
        FOR UPDATE;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'ACCOUNT_NOT_FOUND: Account % does not exist.', v_lock_id
                USING ERRCODE = 'foreign_key_violation';
        END IF;

        IF v_account_rec.currency <> p_currency THEN
            RAISE EXCEPTION 'CURRENCY_MISMATCH: Account % currency (%) does not match journal currency (%).',
                v_lock_id, v_account_rec.currency, p_currency
                USING ERRCODE = 'check_violation';
        END IF;

        IF v_account_rec.status NOT IN ('ACTIVE', 'RECOVERY_RESTRICTED') THEN
            RAISE EXCEPTION 'ACCOUNT_INACTIVE: Account % has status %.',
                v_lock_id, v_account_rec.status
                USING ERRCODE = 'check_violation';
        END IF;

        -- Lock balance projection row; missing projection must fail explicitly
        SELECT *
        INTO v_balance_rec
        FROM ledger.account_balances
        WHERE account_id = v_lock_id
        FOR UPDATE;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'MISSING_BALANCE_PROJECTION: No balance projection exists for account %.',
                v_lock_id
                USING ERRCODE = 'data_exception';
        END IF;
    END LOOP;

    -- 3. Create journal entry header
    INSERT INTO ledger.journal_entries (
        customer_id, operation, idempotency_key, currency, narration,
        is_reversal, reversed_entry_id, external_reference, metadata
    )
    VALUES (
        p_customer_id, p_operation, p_idempotency_key, p_currency, p_narration,
        p_is_reversal, p_reversed_entry_id, p_external_reference, COALESCE(p_metadata, '{}'::JSONB)
    )
    RETURNING journal_entry_id INTO v_journal_entry_id;

    -- 4. Validate lines, insert journal lines, and update balance projections
    FOR v_line IN SELECT * FROM jsonb_array_elements(p_lines)
    LOOP
        v_account_id := (v_line->>'account_id')::UUID;
        v_direction  := (v_line->>'direction')::ledger.entry_direction;
        v_amount     := ledger.validate_monetary_amount((v_line->>'amount')::NUMERIC, FALSE);

        SELECT * INTO v_account_rec FROM ledger.accounts WHERE account_id = v_account_id;
        SELECT * INTO v_balance_rec FROM ledger.account_balances WHERE account_id = v_account_id;

        IF v_direction = 'DEBIT' THEN
            v_debit_total := v_debit_total + v_amount;

            -- For CUSTOMER_WALLET, DEBIT decreases customer liability (wallet balance)
            IF v_account_rec.account_type = 'CUSTOMER_WALLET' THEN
                v_available := v_balance_rec.settled_balance - v_balance_rec.pending_balance;
                IF NOT p_allow_deficit AND v_available < v_amount THEN
                    RAISE EXCEPTION 'INSUFFICIENT_FUNDS: Account % available balance (%) is less than debit (%).',
                        v_account_id, v_available, v_amount
                        USING ERRCODE = 'check_violation';
                END IF;
                v_new_settled := v_balance_rec.settled_balance - v_amount;
            ELSIF v_account_rec.account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE' THEN
                -- Asset account: DEBIT increases receivable owed by customer
                v_new_settled := v_balance_rec.settled_balance + v_amount;
            ELSE
                -- System clearing/revenue accounts: DEBIT decreases credit-normal balance or increases debit-normal
                v_new_settled := v_balance_rec.settled_balance - v_amount;
            END IF;
        ELSE
            v_credit_total := v_credit_total + v_amount;

            IF v_account_rec.account_type = 'CUSTOMER_WALLET' THEN
                -- CREDIT increases customer wallet balance
                v_new_settled := v_balance_rec.settled_balance + v_amount;
            ELSIF v_account_rec.account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE' THEN
                -- CREDIT reduces customer overdraft receivable
                IF v_balance_rec.settled_balance < v_amount THEN
                    RAISE EXCEPTION 'OVERPAYMENT_ON_RECEIVABLE: Credit (%) exceeds receivable balance (%).',
                        v_amount, v_balance_rec.settled_balance
                        USING ERRCODE = 'check_violation';
                END IF;
                v_new_settled := v_balance_rec.settled_balance - v_amount;
            ELSE
                v_new_settled := v_balance_rec.settled_balance + v_amount;
            END IF;
        END IF;

        INSERT INTO ledger.journal_lines (
            journal_entry_id, account_id, currency, direction, amount
        )
        VALUES (
            v_journal_entry_id, v_account_id, p_currency, v_direction, v_amount
        );

        UPDATE ledger.account_balances
        SET settled_balance       = v_new_settled,
            last_journal_entry_id = v_journal_entry_id,
            updated_at            = clock_timestamp()
        WHERE account_id = v_account_id;
    END LOOP;

    IF v_debit_total <> v_credit_total OR v_debit_total <= 0.0000 THEN
        RAISE EXCEPTION 'DOUBLE_ENTRY_VIOLATION: Entry % unbalanced (debits=%, credits=%).',
            v_journal_entry_id, v_debit_total, v_credit_total
            USING ERRCODE = 'check_violation';
    END IF;

    -- 5. Mark idempotency completed
    UPDATE ledger.idempotency_keys
    SET status           = 'COMPLETED',
        journal_entry_id = v_journal_entry_id,
        response_payload = jsonb_build_object(
            'journal_entry_id', v_journal_entry_id,
            'currency', p_currency,
            'amount', v_debit_total
        ),
        updated_at       = clock_timestamp()
    WHERE customer_id = p_customer_id
      AND operation = p_operation
      AND idempotency_key = p_idempotency_key;

    RETURN v_journal_entry_id;
END;
$$;

ALTER FUNCTION ledger.execute_internal_posting(
    UUID, VARCHAR, VARCHAR, VARCHAR, CHAR, TEXT, JSONB, BOOLEAN, UUID, VARCHAR, JSONB, BOOLEAN
) OWNER TO postgres;

REVOKE ALL ON FUNCTION ledger.execute_internal_posting(
    UUID, VARCHAR, VARCHAR, VARCHAR, CHAR, TEXT, JSONB, BOOLEAN, UUID, VARCHAR, JSONB, BOOLEAN
) FROM PUBLIC, anon, authenticated, service_role;

-- Step 4: Controlled Public Entrypoint — Internal Wallet Transfer (with optional fee)
CREATE OR REPLACE FUNCTION ledger.post_internal_transfer(
    p_sender_customer_id    UUID,
    p_recipient_customer_id UUID,
    p_currency              CHAR(3),
    p_amount                NUMERIC,
    p_fee_amount            NUMERIC,
    p_idempotency_key       VARCHAR(128),
    p_narration             TEXT
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_amount          NUMERIC(18,4);
    v_fee             NUMERIC(18,4);
    v_total_debit     NUMERIC(18,4);
    v_sender_acct     UUID;
    v_recipient_acct  UUID;
    v_fee_acct        UUID;
    v_lines           JSONB;
    v_fingerprint     VARCHAR(64);
BEGIN
    IF p_sender_customer_id = p_recipient_customer_id THEN
        RAISE EXCEPTION 'SELF_TRANSFER_PROHIBITED: Sender and recipient cannot be identical.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    v_amount      := ledger.validate_monetary_amount(p_amount, FALSE);
    v_fee         := ledger.validate_monetary_amount(COALESCE(p_fee_amount, 0), TRUE);
    v_total_debit := v_amount + v_fee;

    SELECT account_id INTO v_sender_acct
    FROM ledger.accounts
    WHERE customer_id = p_sender_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'SENDER_WALLET_NOT_FOUND: No % wallet for sender %.', p_currency, p_sender_customer_id;
    END IF;

    SELECT account_id INTO v_recipient_acct
    FROM ledger.accounts
    WHERE customer_id = p_recipient_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'RECIPIENT_WALLET_NOT_FOUND: No % wallet for recipient %.', p_currency, p_recipient_customer_id;
    END IF;

    v_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_sender_acct, 'direction', 'DEBIT', 'amount', v_total_debit),
        jsonb_build_object('account_id', v_recipient_acct, 'direction', 'CREDIT', 'amount', v_amount)
    );

    IF v_fee > 0.0000 THEN
        SELECT account_id INTO v_fee_acct
        FROM ledger.accounts
        WHERE customer_id IS NULL
          AND account_type = 'FEE_REVENUE'
          AND currency = p_currency;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'FEE_ACCOUNT_NOT_FOUND: System FEE_REVENUE account missing for %.', p_currency;
        END IF;

        v_lines := v_lines || jsonb_build_array(
            jsonb_build_object('account_id', v_fee_acct, 'direction', 'CREDIT', 'amount', v_fee)
        );
    END IF;

    v_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('INTERNAL_TRANSFER|%s|%s|%s|%s|%s',
                    p_sender_customer_id, p_recipient_customer_id, p_currency, v_amount, v_fee),
                'UTF8'
            )
        ),
        'hex'
    );

    RETURN ledger.execute_internal_posting(
        p_customer_id         => p_sender_customer_id,
        p_operation           => 'INTERNAL_TRANSFER',
        p_idempotency_key     => p_idempotency_key,
        p_request_fingerprint => v_fingerprint,
        p_currency            => p_currency,
        p_narration           => COALESCE(NULLIF(btrim(p_narration), ''), 'Internal wallet transfer'),
        p_lines               => v_lines
    );
END;
$$;

ALTER FUNCTION ledger.post_internal_transfer(UUID, UUID, CHAR, NUMERIC, NUMERIC, VARCHAR, TEXT) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.post_internal_transfer(UUID, UUID, CHAR, NUMERIC, NUMERIC, VARCHAR, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.post_internal_transfer(UUID, UUID, CHAR, NUMERIC, NUMERIC, VARCHAR, TEXT) TO service_role;

-- Step 5: Controlled Public Entrypoint — Verified External Settlement Credit
-- Only credits a customer wallet from EXTERNAL_SETTLEMENT_CLEARING with verified provider reference.
CREATE OR REPLACE FUNCTION ledger.credit_verified_settlement(
    p_customer_id        UUID,
    p_currency           CHAR(3),
    p_amount             NUMERIC,
    p_provider_name      VARCHAR(64),
    p_provider_event_id  VARCHAR(128),
    p_idempotency_key    VARCHAR(128),
    p_narration          TEXT
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_amount        NUMERIC(18,4);
    v_wallet_acct   UUID;
    v_clearing_acct UUID;
    v_lines         JSONB;
    v_fingerprint   VARCHAR(64);
BEGIN
    IF p_provider_name IS NULL OR btrim(p_provider_name) = '' THEN
        RAISE EXCEPTION 'PROVIDER_REQUIRED: Verified provider_name is mandatory.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_provider_event_id IS NULL OR btrim(p_provider_event_id) = '' THEN
        RAISE EXCEPTION 'PROVIDER_EVENT_REQUIRED: Verified provider_event_id is mandatory.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    v_amount := ledger.validate_monetary_amount(p_amount, FALSE);

    SELECT account_id INTO v_wallet_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CUSTOMER_WALLET_NOT_FOUND: No % wallet for customer %.', p_currency, p_customer_id;
    END IF;

    SELECT account_id INTO v_clearing_acct
    FROM ledger.accounts
    WHERE customer_id IS NULL
      AND account_type = 'EXTERNAL_SETTLEMENT_CLEARING'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CLEARING_ACCOUNT_NOT_FOUND: System EXTERNAL_SETTLEMENT_CLEARING missing for %.', p_currency;
    END IF;

    v_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_clearing_acct, 'direction', 'DEBIT', 'amount', v_amount),
        jsonb_build_object('account_id', v_wallet_acct, 'direction', 'CREDIT', 'amount', v_amount)
    );

    v_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('EXTERNAL_SETTLEMENT_CREDIT|%s|%s|%s|%s|%s',
                    p_customer_id, p_currency, v_amount, p_provider_name, p_provider_event_id),
                'UTF8'
            )
        ),
        'hex'
    );

    RETURN ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'EXTERNAL_SETTLEMENT_CREDIT',
        p_idempotency_key     => p_idempotency_key,
        p_request_fingerprint => v_fingerprint,
        p_currency            => p_currency,
        p_narration           => COALESCE(NULLIF(btrim(p_narration), ''), 'Verified external wallet funding'),
        p_lines               => v_lines,
        p_external_reference  => p_provider_name || ':' || p_provider_event_id,
        p_metadata            => jsonb_build_object(
            'provider_name', p_provider_name,
            'provider_event_id', p_provider_event_id
        )
    );
END;
$$;

ALTER FUNCTION ledger.credit_verified_settlement(UUID, CHAR, NUMERIC, VARCHAR, VARCHAR, VARCHAR, TEXT) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.credit_verified_settlement(UUID, CHAR, NUMERIC, VARCHAR, VARCHAR, VARCHAR, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.credit_verified_settlement(UUID, CHAR, NUMERIC, VARCHAR, VARCHAR, VARCHAR, TEXT) TO service_role;

-- Step 6: Hold Lifecycle Functions (Create, Settle Full/Partial, Idempotent Release, Expire)
CREATE OR REPLACE FUNCTION ledger.create_hold(
    p_customer_id       UUID,
    p_currency          CHAR(3),
    p_amount            NUMERIC,
    p_idempotency_key   VARCHAR(128),
    p_expires_in_secs   INTEGER DEFAULT 900
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_amount        NUMERIC(18,4);
    v_existing_hold RECORD;
    v_account_rec   RECORD;
    v_balance_rec   RECORD;
    v_available     NUMERIC(18,4);
    v_hold_id       UUID;
BEGIN
    IF p_expires_in_secs IS NULL OR p_expires_in_secs <= 0 THEN
        RAISE EXCEPTION 'INVALID_EXPIRY: expires_in_secs must be > 0.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    v_amount := ledger.validate_monetary_amount(p_amount, FALSE);

    SELECT * INTO v_existing_hold
    FROM ledger.holds
    WHERE customer_id = p_customer_id
      AND create_idempotency_key = p_idempotency_key;

    IF FOUND THEN
        IF v_existing_hold.original_amount <> v_amount OR v_existing_hold.currency <> p_currency THEN
            RAISE EXCEPTION 'HOLD_IDEMPOTENCY_CONFLICT: Hold key % reused with different amount or currency.',
                p_idempotency_key
                USING ERRCODE = 'unique_violation';
        END IF;
        RETURN v_existing_hold.hold_id;
    END IF;

    SELECT * INTO v_account_rec
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CUSTOMER_WALLET_NOT_FOUND: No % wallet for customer %.', p_currency, p_customer_id;
    END IF;

    IF v_account_rec.status <> 'ACTIVE' THEN
        RAISE EXCEPTION 'ACCOUNT_RESTRICTED: Wallet status is %; holds cannot be placed.', v_account_rec.status;
    END IF;

    SELECT * INTO v_balance_rec
    FROM ledger.account_balances
    WHERE account_id = v_account_rec.account_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'MISSING_BALANCE_PROJECTION: Balance row missing for account %.', v_account_rec.account_id;
    END IF;

    v_available := v_balance_rec.settled_balance - v_balance_rec.pending_balance;
    IF v_available < v_amount THEN
        RAISE EXCEPTION 'INSUFFICIENT_FUNDS: Available (%) < hold amount (%).', v_available, v_amount
            USING ERRCODE = 'check_violation';
    END IF;

    INSERT INTO ledger.holds (
        account_id, customer_id, currency, original_amount,
        create_idempotency_key, expires_at
    )
    VALUES (
        v_account_rec.account_id, p_customer_id, p_currency, v_amount,
        p_idempotency_key, clock_timestamp() + make_interval(secs => p_expires_in_secs)
    )
    RETURNING hold_id INTO v_hold_id;

    UPDATE ledger.account_balances
    SET pending_balance = pending_balance + v_amount,
        updated_at      = clock_timestamp()
    WHERE account_id = v_account_rec.account_id;

    RETURN v_hold_id;
END;
$$;

ALTER FUNCTION ledger.create_hold(UUID, CHAR, NUMERIC, VARCHAR, INTEGER) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.create_hold(UUID, CHAR, NUMERIC, VARCHAR, INTEGER) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.create_hold(UUID, CHAR, NUMERIC, VARCHAR, INTEGER) TO service_role;

-- Settle hold (single capture; any unused remainder is released back to available funds)
CREATE OR REPLACE FUNCTION ledger.settle_hold(
    p_hold_id                UUID,
    p_customer_id            UUID,
    p_settlement_amount      NUMERIC,
    p_destination_account_id UUID,
    p_idempotency_key        VARCHAR(128),
    p_narration              TEXT
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_hold           RECORD;
    v_dest_acct      RECORD;
    v_settle_amount  NUMERIC(18,4);
    v_journal_id     UUID;
    v_fingerprint    VARCHAR(64);
    v_lines          JSONB;
BEGIN
    v_settle_amount := ledger.validate_monetary_amount(p_settlement_amount, FALSE);

    SELECT * INTO v_hold
    FROM ledger.holds
    WHERE hold_id = p_hold_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'HOLD_NOT_FOUND: Hold % does not exist.', p_hold_id;
    END IF;

    IF v_hold.customer_id <> p_customer_id THEN
        RAISE EXCEPTION 'HOLD_OWNERSHIP_VIOLATION: Hold % does not belong to customer %.', p_hold_id, p_customer_id
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_hold.status = 'SETTLED' AND v_hold.settle_idempotency_key = p_idempotency_key THEN
        RETURN v_hold.settlement_journal_id;
    END IF;

    IF v_hold.status <> 'PENDING_RESERVATION' THEN
        RAISE EXCEPTION 'INVALID_HOLD_STATE: Hold % is in status % and cannot be settled.',
            p_hold_id, v_hold.status;
    END IF;

    IF v_settle_amount > v_hold.original_amount THEN
        RAISE EXCEPTION 'SETTLEMENT_EXCEEDS_HOLD: Settlement (%) exceeds reserved amount (%).',
            v_settle_amount, v_hold.original_amount;
    END IF;

    SELECT * INTO v_dest_acct
    FROM ledger.accounts
    WHERE account_id = p_destination_account_id;

    IF NOT FOUND OR v_dest_acct.currency <> v_hold.currency THEN
        RAISE EXCEPTION 'INVALID_DESTINATION_ACCOUNT: Destination % missing or currency mismatch.',
            p_destination_account_id;
    END IF;

    IF v_dest_acct.account_type NOT IN ('EXTERNAL_SETTLEMENT_CLEARING', 'INTERCHANGE_CLEARING', 'FEE_REVENUE') THEN
        RAISE EXCEPTION 'UNPERMITTED_HOLD_DESTINATION: Hold settlement destination type % is not allowed.',
            v_dest_acct.account_type;
    END IF;

    -- Release entire original hold from pending_balance before posting settled debit
    UPDATE ledger.account_balances
    SET pending_balance = pending_balance - v_hold.original_amount,
        updated_at      = clock_timestamp()
    WHERE account_id = v_hold.account_id;

    v_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_hold.account_id, 'direction', 'DEBIT', 'amount', v_settle_amount),
        jsonb_build_object('account_id', p_destination_account_id, 'direction', 'CREDIT', 'amount', v_settle_amount)
    );

    v_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('SETTLE_HOLD|%s|%s|%s|%s',
                    p_hold_id, p_customer_id, v_settle_amount, p_destination_account_id),
                'UTF8'
            )
        ),
        'hex'
    );

    v_journal_id := ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'SETTLE_HOLD',
        p_idempotency_key     => p_idempotency_key,
        p_request_fingerprint => v_fingerprint,
        p_currency            => v_hold.currency,
        p_narration           => COALESCE(NULLIF(btrim(p_narration), ''), 'Hold settlement'),
        p_lines               => v_lines,
        p_metadata            => jsonb_build_object(
            'hold_id', p_hold_id,
            'original_hold_amount', v_hold.original_amount,
            'settled_amount', v_settle_amount,
            'released_remainder', v_hold.original_amount - v_settle_amount
        )
    );

    UPDATE ledger.holds
    SET status                 = 'SETTLED',
        settled_amount         = v_settle_amount,
        settle_idempotency_key = p_idempotency_key,
        settlement_journal_id  = v_journal_id,
        release_reason         = CASE
            WHEN v_settle_amount < v_hold.original_amount THEN 'PARTIAL_SETTLEMENT_REMAINDER_RELEASED'
            ELSE NULL
        END,
        updated_at             = clock_timestamp()
    WHERE hold_id = p_hold_id;

    RETURN v_journal_id;
END;
$$;

ALTER FUNCTION ledger.settle_hold(UUID, UUID, NUMERIC, UUID, VARCHAR, TEXT) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.settle_hold(UUID, UUID, NUMERIC, UUID, VARCHAR, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.settle_hold(UUID, UUID, NUMERIC, UUID, VARCHAR, TEXT) TO service_role;

-- Idempotent Release Hold with mandatory audit reason
CREATE OR REPLACE FUNCTION ledger.release_hold(
    p_hold_id          UUID,
    p_customer_id      UUID,
    p_idempotency_key  VARCHAR(128),
    p_release_reason   TEXT
) RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_hold RECORD;
BEGIN
    IF p_idempotency_key IS NULL OR btrim(p_idempotency_key) = '' THEN
        RAISE EXCEPTION 'INVALID_IDEMPOTENCY_KEY: release idempotency_key is required.';
    END IF;

    IF p_release_reason IS NULL OR btrim(p_release_reason) = '' THEN
        RAISE EXCEPTION 'RELEASE_REASON_REQUIRED: Explicit release_reason is required for auditability.';
    END IF;

    SELECT * INTO v_hold
    FROM ledger.holds
    WHERE hold_id = p_hold_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'HOLD_NOT_FOUND: Hold % does not exist.', p_hold_id;
    END IF;

    IF v_hold.customer_id <> p_customer_id THEN
        RAISE EXCEPTION 'HOLD_OWNERSHIP_VIOLATION: Hold % does not belong to customer %.', p_hold_id, p_customer_id
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_hold.status = 'RELEASED' AND v_hold.release_idempotency_key = p_idempotency_key THEN
        RETURN TRUE;
    END IF;

    IF v_hold.status <> 'PENDING_RESERVATION' THEN
        RAISE EXCEPTION 'INVALID_HOLD_STATE: Hold % is in status % and cannot be released.',
            p_hold_id, v_hold.status;
    END IF;

    UPDATE ledger.account_balances
    SET pending_balance = pending_balance - v_hold.original_amount,
        updated_at      = clock_timestamp()
    WHERE account_id = v_hold.account_id;

    UPDATE ledger.holds
    SET status                  = 'RELEASED',
        release_idempotency_key = p_idempotency_key,
        release_reason          = p_release_reason,
        updated_at              = clock_timestamp()
    WHERE hold_id = p_hold_id;

    RETURN TRUE;
END;
$$;

ALTER FUNCTION ledger.release_hold(UUID, UUID, VARCHAR, TEXT) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.release_hold(UUID, UUID, VARCHAR, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.release_hold(UUID, UUID, VARCHAR, TEXT) TO service_role;

-- Scheduled Expiry Processor for Expired Holds
CREATE OR REPLACE FUNCTION ledger.expire_holds(
    p_batch_limit INTEGER DEFAULT 100
) RETURNS INTEGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_hold  RECORD;
    v_count INTEGER := 0;
BEGIN
    FOR v_hold IN
        SELECT *
        FROM ledger.holds
        WHERE status = 'PENDING_RESERVATION'
          AND expires_at <= clock_timestamp()
        ORDER BY expires_at ASC
        LIMIT COALESCE(p_batch_limit, 100)
        FOR UPDATE SKIP LOCKED
    LOOP
        UPDATE ledger.account_balances
        SET pending_balance = pending_balance - v_hold.original_amount,
            updated_at      = clock_timestamp()
        WHERE account_id = v_hold.account_id;

        UPDATE ledger.holds
        SET status         = 'EXPIRED',
            release_reason = 'TTL_EXPIRED',
            updated_at     = clock_timestamp()
        WHERE hold_id = v_hold.hold_id;

        v_count := v_count + 1;
    END LOOP;

    RETURN v_count;
END;
$$;

ALTER FUNCTION ledger.expire_holds(INTEGER) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.expire_holds(INTEGER) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.expire_holds(INTEGER) TO service_role;
