-- =============================================================================
-- MIGRATION: 20261118000004_v2_reversals_recovery_fx_reconciliation
-- DEPENDS ON: 20261118000003_v2_posting_engine_and_holds
-- STATUS: DESIGNED & GENERATED FOR REVIEW. NOT EXECUTED.
-- =============================================================================

-- Step 1: Preconditions
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_proc p
        JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'ledger' AND p.proname = 'execute_internal_posting'
    ) THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: Apply Migration 2 Part 2A (20261118000003) first.';
    END IF;
END $$;

-- Step 2: Controlled Reversal Engine with Aggregate Overdraft & Verified Admin Approval
CREATE OR REPLACE FUNCTION ledger.post_reversal_entry(
    p_original_entry_id   UUID,
    p_customer_id         UUID,
    p_idempotency_key     VARCHAR(128),
    p_reason              TEXT,
    p_admin_approval_id   UUID DEFAULT NULL
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_orig_entry          RECORD;
    v_existing_reversal   UUID;
    v_wallet_acct         RECORD;
    v_wallet_bal          RECORD;
    v_recv_acct           RECORD;
    v_recv_bal            RECORD;
    v_approval            RECORD;
    v_line                RECORD;
    v_net_wallet_debit    NUMERIC(18,4) := 0.0000;
    v_available           NUMERIC(18,4);
    v_deficit             NUMERIC(18,4) := 0.0000;
    v_aggregate_exposure  NUMERIC(18,4) := 0.0000;
    v_reversal_lines      JSONB := '[]'::JSONB;
    v_rev_direction       ledger.entry_direction;
    v_fingerprint         VARCHAR(64);
    v_reversal_entry_id   UUID;
BEGIN
    IF p_reason IS NULL OR btrim(p_reason) = '' THEN
        RAISE EXCEPTION 'REVERSAL_REASON_REQUIRED: Explicit reversal reason is mandatory.'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    -- Lock original journal entry to prevent concurrent duplicate reversals
    SELECT * INTO v_orig_entry
    FROM ledger.journal_entries
    WHERE journal_entry_id = p_original_entry_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'ENTRY_NOT_FOUND: Original journal entry % does not exist.', p_original_entry_id;
    END IF;

    IF v_orig_entry.customer_id IS DISTINCT FROM p_customer_id THEN
        RAISE EXCEPTION 'REVERSAL_OWNERSHIP_VIOLATION: Entry % does not belong to customer %.',
            p_original_entry_id, p_customer_id
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_orig_entry.is_reversal THEN
        RAISE EXCEPTION 'REVERSAL_OF_REVERSAL_PROHIBITED: Cannot reverse a reversal entry (%).',
            p_original_entry_id
            USING ERRCODE = 'check_violation';
    END IF;

    IF v_orig_entry.operation IN ('FX_SOURCE_LEG', 'FX_DEST_LEG', 'SETTLE_HOLD') THEN
        RAISE EXCEPTION 'UNSUPPORTED_REVERSAL_OPERATION: Operation % cannot be reversed via standard reversal.',
            v_orig_entry.operation
            USING ERRCODE = 'check_violation';
    END IF;

    -- Return existing reversal if already reversed under same idempotency key
    SELECT journal_entry_id INTO v_existing_reversal
    FROM ledger.journal_entries
    WHERE reversed_entry_id = p_original_entry_id;

    IF FOUND THEN
        IF v_orig_entry.idempotency_key = p_idempotency_key OR EXISTS (
            SELECT 1 FROM ledger.idempotency_keys
            WHERE customer_id = p_customer_id
              AND operation = 'REVERSAL'
              AND idempotency_key = p_idempotency_key
              AND journal_entry_id = v_existing_reversal
        ) THEN
            RETURN v_existing_reversal;
        END IF;

        RAISE EXCEPTION 'ALREADY_REVERSED: Entry % has already been reversed by %.',
            p_original_entry_id, v_existing_reversal
            USING ERRCODE = 'unique_violation';
    END IF;

    -- Identify and lock customer wallet & overdraft receivable accounts in deterministic order
    SELECT * INTO v_wallet_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = v_orig_entry.currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CUSTOMER_WALLET_NOT_FOUND: Wallet missing for customer % (%).',
            p_customer_id, v_orig_entry.currency;
    END IF;

    SELECT * INTO v_recv_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE'
      AND currency = v_orig_entry.currency;

    -- Lock in account_id ASC order
    IF v_recv_acct.account_id IS NOT NULL AND v_recv_acct.account_id < v_wallet_acct.account_id THEN
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_recv_acct.account_id FOR UPDATE;
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_wallet_acct.account_id FOR UPDATE;
    ELSE
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_wallet_acct.account_id FOR UPDATE;
        IF v_recv_acct.account_id IS NOT NULL THEN
            PERFORM 1 FROM ledger.accounts WHERE account_id = v_recv_acct.account_id FOR UPDATE;
        END IF;
    END IF;

    SELECT * INTO v_wallet_bal
    FROM ledger.account_balances
    WHERE account_id = v_wallet_acct.account_id
    FOR UPDATE;

    IF v_recv_acct.account_id IS NOT NULL THEN
        SELECT * INTO v_recv_bal
        FROM ledger.account_balances
        WHERE account_id = v_recv_acct.account_id
        FOR UPDATE;
    END IF;

    -- Calculate net impact on customer wallet if reversed
    FOR v_line IN
        SELECT * FROM ledger.journal_lines
        WHERE journal_entry_id = p_original_entry_id
        ORDER BY journal_line_id ASC
    LOOP
        IF v_line.account_id = v_wallet_acct.account_id THEN
            IF v_line.direction = 'CREDIT' THEN
                -- Original entry credited wallet; reversal must debit wallet
                v_net_wallet_debit := v_net_wallet_debit + v_line.amount;
            ELSE
                -- Original entry debited wallet; reversal credits wallet
                v_net_wallet_debit := v_net_wallet_debit - v_line.amount;
            END IF;
        END IF;
    END LOOP;

    v_available := v_wallet_bal.settled_balance - v_wallet_bal.pending_balance;

    IF v_net_wallet_debit > v_available THEN
        v_deficit := v_net_wallet_debit - GREATEST(v_available, 0.0000);
    END IF;

    -- Build flipped journal lines; route any deficit through CUSTOMER_OVERDRAFT_RECEIVABLE
    FOR v_line IN
        SELECT * FROM ledger.journal_lines
        WHERE journal_entry_id = p_original_entry_id
        ORDER BY journal_line_id ASC
    LOOP
        v_rev_direction := CASE WHEN v_line.direction = 'DEBIT' THEN 'CREDIT'::ledger.entry_direction
                                ELSE 'DEBIT'::ledger.entry_direction END;

        IF v_line.account_id = v_wallet_acct.account_id AND v_rev_direction = 'DEBIT' AND v_deficit > 0.0000 THEN
            IF v_recv_acct.account_id IS NULL THEN
                RAISE EXCEPTION 'MISSING_RECEIVABLE_ACCOUNT: Overdraft receivable account required for deficit %.',
                    v_deficit;
            END IF;

            -- Evaluate aggregate overdraft exposure against limit & verified admin approval
            v_aggregate_exposure := COALESCE(v_recv_bal.settled_balance, 0.0000) + v_deficit;

            IF v_aggregate_exposure > v_wallet_acct.overdraft_limit THEN
                IF p_admin_approval_id IS NULL THEN
                    RAISE EXCEPTION 'OVERDRAFT_LIMIT_EXCEEDED: Aggregate exposure (%) exceeds limit (%) without verified admin approval.',
                        v_aggregate_exposure, v_wallet_acct.overdraft_limit
                        USING ERRCODE = 'insufficient_privilege';
                END IF;

                SELECT * INTO v_approval
                FROM ledger.admin_approvals
                WHERE approval_id = p_admin_approval_id
                FOR UPDATE;

                IF NOT FOUND THEN
                    RAISE EXCEPTION 'INVALID_ADMIN_APPROVAL: Approval % does not exist.', p_admin_approval_id
                        USING ERRCODE = 'insufficient_privilege';
                END IF;

                IF v_approval.consumed_at IS NOT NULL OR v_approval.expires_at <= clock_timestamp() THEN
                    RAISE EXCEPTION 'EXPIRED_OR_USED_ADMIN_APPROVAL: Approval % is expired or already consumed.',
                        p_admin_approval_id
                        USING ERRCODE = 'insufficient_privilege';
                END IF;

                IF v_approval.operation_type <> 'OVERDRAFT_REVERSAL_OVERRIDE'
                   OR v_approval.target_reference <> p_original_entry_id::TEXT
                   OR (v_approval.approved_amount IS NOT NULL AND v_deficit > v_approval.approved_amount) THEN
                    RAISE EXCEPTION 'ADMIN_APPROVAL_SCOPE_MISMATCH: Approval % does not authorize this reversal deficit.',
                        p_admin_approval_id
                        USING ERRCODE = 'insufficient_privilege';
                END IF;
            END IF;

            -- Split debit: available portion from wallet, deficit portion to overdraft receivable
            IF v_available > 0.0000 THEN
                v_reversal_lines := v_reversal_lines || jsonb_build_array(
                    jsonb_build_object('account_id', v_wallet_acct.account_id, 'direction', 'DEBIT', 'amount', v_available)
                );
            END IF;

            v_reversal_lines := v_reversal_lines || jsonb_build_array(
                jsonb_build_object('account_id', v_recv_acct.account_id, 'direction', 'DEBIT', 'amount', v_deficit)
            );
        ELSE
            v_reversal_lines := v_reversal_lines || jsonb_build_array(
                jsonb_build_object('account_id', v_line.account_id, 'direction', v_rev_direction, 'amount', v_line.amount)
            );
        END IF;
    END LOOP;

    v_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('REVERSAL|%s|%s|%s', p_original_entry_id, p_customer_id, COALESCE(p_admin_approval_id::TEXT, 'NONE')),
                'UTF8'
            )
        ),
        'hex'
    );

    v_reversal_entry_id := ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'REVERSAL',
        p_idempotency_key     => p_idempotency_key,
        p_request_fingerprint => v_fingerprint,
        p_currency            => v_orig_entry.currency,
        p_narration           => 'Reversal of ' || p_original_entry_id::TEXT || ': ' || p_reason,
        p_lines               => v_reversal_lines,
        p_is_reversal         => TRUE,
        p_reversed_entry_id   => p_original_entry_id,
        p_metadata            => jsonb_build_object(
            'reversed_entry_id', p_original_entry_id,
            'deficit_created', v_deficit,
            'admin_approval_id', p_admin_approval_id
        )
    );

    -- Consume admin approval if used
    IF p_admin_approval_id IS NOT NULL AND v_deficit > 0.0000 THEN
        UPDATE ledger.admin_approvals
        SET consumed_at       = clock_timestamp(),
            consumed_by_entry = v_reversal_entry_id
        WHERE approval_id = p_admin_approval_id;
    END IF;

    -- Place recovery restriction on customer wallet if overdraft receivable was created
    IF v_deficit > 0.0000 THEN
        UPDATE ledger.accounts
        SET status     = 'RECOVERY_RESTRICTED',
            updated_at = clock_timestamp()
        WHERE account_id = v_wallet_acct.account_id;
    END IF;

    RETURN v_reversal_entry_id;
END;
$$;

ALTER FUNCTION ledger.post_reversal_entry(UUID, UUID, VARCHAR, TEXT, UUID) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.post_reversal_entry(UUID, UUID, VARCHAR, TEXT, UUID) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.post_reversal_entry(UUID, UUID, VARCHAR, TEXT, UUID) TO service_role;

-- Step 3: Overdraft Repayment & Recovery Restriction Clearing
CREATE OR REPLACE FUNCTION ledger.repay_overdraft(
    p_customer_id     UUID,
    p_currency        CHAR(3),
    p_amount          NUMERIC,
    p_idempotency_key VARCHAR(128)
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_amount      NUMERIC(18,4);
    v_wallet_acct UUID;
    v_recv_acct   UUID;
    v_lines       JSONB;
    v_fingerprint VARCHAR(64);
BEGIN
    v_amount := ledger.validate_monetary_amount(p_amount, FALSE);

    SELECT account_id INTO v_wallet_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CUSTOMER_WALLET_NOT_FOUND: Wallet missing for customer % (%).', p_customer_id, p_currency;
    END IF;

    SELECT account_id INTO v_recv_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'RECEIVABLE_ACCOUNT_NOT_FOUND: Overdraft receivable missing for customer % (%).',
            p_customer_id, p_currency;
    END IF;

    v_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_wallet_acct, 'direction', 'DEBIT', 'amount', v_amount),
        jsonb_build_object('account_id', v_recv_acct, 'direction', 'CREDIT', 'amount', v_amount)
    );

    v_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(format('OVERDRAFT_REPAYMENT|%s|%s|%s', p_customer_id, p_currency, v_amount), 'UTF8')
        ),
        'hex'
    );

    RETURN ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'OVERDRAFT_REPAYMENT',
        p_idempotency_key     => p_idempotency_key,
        p_request_fingerprint => v_fingerprint,
        p_currency            => p_currency,
        p_narration           => 'Customer overdraft receivable repayment',
        p_lines               => v_lines
    );
END;
$$;

ALTER FUNCTION ledger.repay_overdraft(UUID, CHAR, NUMERIC, VARCHAR) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.repay_overdraft(UUID, CHAR, NUMERIC, VARCHAR) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.repay_overdraft(UUID, CHAR, NUMERIC, VARCHAR) TO service_role;

CREATE OR REPLACE FUNCTION ledger.clear_recovery_restriction(
    p_customer_id UUID,
    p_currency    CHAR(3)
) RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_wallet_acct UUID;
    v_recv_acct   UUID;
    v_debt        NUMERIC(18,4);
BEGIN
    SELECT account_id INTO v_wallet_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_WALLET'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'CUSTOMER_WALLET_NOT_FOUND: Wallet missing for customer % (%).', p_customer_id, p_currency;
    END IF;

    SELECT account_id INTO v_recv_acct
    FROM ledger.accounts
    WHERE customer_id = p_customer_id
      AND account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE'
      AND currency = p_currency;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'MISSING_RECEIVABLE_ACCOUNT: Cannot verify debt clearance without receivable account.';
    END IF;

    -- Lock in deterministic order to prevent race conditions with concurrent reversals
    IF v_recv_acct < v_wallet_acct THEN
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_recv_acct FOR UPDATE;
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_wallet_acct FOR UPDATE;
    ELSE
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_wallet_acct FOR UPDATE;
        PERFORM 1 FROM ledger.accounts WHERE account_id = v_recv_acct FOR UPDATE;
    END IF;

    SELECT settled_balance INTO v_debt
    FROM ledger.account_balances
    WHERE account_id = v_recv_acct
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'MISSING_BALANCE_PROJECTION: Receivable balance row missing for %.', v_recv_acct;
    END IF;

    IF v_debt > 0.0000 THEN
        RAISE EXCEPTION 'OUTSTANDING_DEBT_REMAINS: Cannot clear recovery restriction while debt (%) > 0.',
            v_debt
            USING ERRCODE = 'check_violation';
    END IF;

    UPDATE ledger.accounts
    SET status     = 'ACTIVE',
        updated_at = clock_timestamp()
    WHERE account_id = v_wallet_acct
      AND status = 'RECOVERY_RESTRICTED';

    RETURN TRUE;
END;
$$;

ALTER FUNCTION ledger.clear_recovery_restriction(UUID, CHAR) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.clear_recovery_restriction(UUID, CHAR) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.clear_recovery_restriction(UUID, CHAR) TO service_role;

-- Step 4: FX Quote Issuance & Atomic Dual-Leg FX Contract Execution
CREATE OR REPLACE FUNCTION ledger.issue_fx_quote(
    p_customer_id     UUID,
    p_source_currency CHAR(3),
    p_dest_currency   CHAR(3),
    p_source_amount   NUMERIC,
    p_exchange_rate   NUMERIC,
    p_fee_amount      NUMERIC,
    p_rate_source     VARCHAR(64),
    p_ttl_seconds     INTEGER DEFAULT 60
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_source_amount NUMERIC(18,4);
    v_fee_amount    NUMERIC(18,4);
    v_net_source    NUMERIC(18,4);
    v_dest_amount   NUMERIC(18,4);
    v_quote_id      UUID;
BEGIN
    IF p_rate_source IS NULL OR btrim(p_rate_source) = '' THEN
        RAISE EXCEPTION 'INVALID_RATE_SOURCE: Authorized liquidity rate_source is required.';
    END IF;

    IF p_ttl_seconds IS NULL OR p_ttl_seconds <= 0 OR p_ttl_seconds > 300 THEN
        RAISE EXCEPTION 'INVALID_QUOTE_TTL: Quote TTL must be between 1 and 300 seconds.';
    END IF;

    IF p_exchange_rate IS NULL OR p_exchange_rate <= 0 OR p_exchange_rate <> round(p_exchange_rate, 8) THEN
        RAISE EXCEPTION 'INVALID_EXCHANGE_RATE: Rate % must be positive with <= 8 decimal places.', p_exchange_rate;
    END IF;

    v_source_amount := ledger.validate_monetary_amount(p_source_amount, FALSE);
    v_fee_amount    := ledger.validate_monetary_amount(COALESCE(p_fee_amount, 0), TRUE);

    IF v_fee_amount >= v_source_amount THEN
        RAISE EXCEPTION 'FEE_EXCEEDS_SOURCE: Fee (%) must be less than source amount (%).',
            v_fee_amount, v_source_amount;
    END IF;

    v_net_source  := v_source_amount - v_fee_amount;
    v_dest_amount := round(v_net_source * p_exchange_rate, 4);

    IF v_dest_amount <= 0.0000 THEN
        RAISE EXCEPTION 'INVALID_DEST_AMOUNT: Calculated destination amount must be > 0.';
    END IF;

    INSERT INTO ledger.fx_quotes (
        customer_id, source_currency, dest_currency,
        source_amount, exchange_rate, fee_amount, fee_currency,
        dest_amount, rate_source, expires_at
    )
    VALUES (
        p_customer_id, p_source_currency, p_dest_currency,
        v_source_amount, p_exchange_rate::NUMERIC(18,8), v_fee_amount, p_source_currency,
        v_dest_amount, p_rate_source, clock_timestamp() + make_interval(secs => p_ttl_seconds)
    )
    RETURNING quote_id INTO v_quote_id;

    RETURN v_quote_id;
END;
$$;

ALTER FUNCTION ledger.issue_fx_quote(UUID, CHAR, CHAR, NUMERIC, NUMERIC, NUMERIC, VARCHAR, INTEGER) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.issue_fx_quote(UUID, CHAR, CHAR, NUMERIC, NUMERIC, NUMERIC, VARCHAR, INTEGER) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.issue_fx_quote(UUID, CHAR, CHAR, NUMERIC, NUMERIC, NUMERIC, VARCHAR, INTEGER) TO service_role;

CREATE OR REPLACE FUNCTION ledger.post_fx_journal_entry(
    p_quote_id        UUID,
    p_customer_id     UUID,
    p_idempotency_key VARCHAR(128)
) RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_quote             RECORD;
    v_existing_contract UUID;
    v_src_wallet        UUID;
    v_src_clearing      UUID;
    v_src_fee           UUID;
    v_dst_wallet        UUID;
    v_dst_clearing      UUID;
    v_net_src_amount    NUMERIC(18,4);
    v_src_lines         JSONB;
    v_dst_lines         JSONB;
    v_src_fingerprint   VARCHAR(64);
    v_dst_fingerprint   VARCHAR(64);
    v_src_journal_id    UUID;
    v_dst_journal_id    UUID;
    v_contract_id       UUID;
BEGIN
    SELECT * INTO v_quote
    FROM ledger.fx_quotes
    WHERE quote_id = p_quote_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'FX_QUOTE_NOT_FOUND: Quote % does not exist.', p_quote_id;
    END IF;

    IF v_quote.customer_id <> p_customer_id THEN
        RAISE EXCEPTION 'FX_QUOTE_OWNERSHIP_VIOLATION: Quote % does not belong to customer %.',
            p_quote_id, p_customer_id
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT contract_id INTO v_existing_contract
    FROM ledger.fx_contracts
    WHERE quote_id = p_quote_id
      AND customer_id = p_customer_id
      AND idempotency_key = p_idempotency_key;

    IF FOUND THEN
        RETURN v_existing_contract;
    END IF;

    IF v_quote.is_consumed THEN
        RAISE EXCEPTION 'FX_QUOTE_ALREADY_CONSUMED: Quote % has already been executed.', p_quote_id
            USING ERRCODE = 'unique_violation';
    END IF;

    IF v_quote.expires_at <= clock_timestamp() THEN
        RAISE EXCEPTION 'FX_QUOTE_EXPIRED: Quote % expired at %.', p_quote_id, v_quote.expires_at
            USING ERRCODE = 'check_violation';
    END IF;

    -- Resolve source accounts
    SELECT account_id INTO v_src_wallet
    FROM ledger.accounts
    WHERE customer_id = p_customer_id AND account_type = 'CUSTOMER_WALLET' AND currency = v_quote.source_currency;
    IF NOT FOUND THEN RAISE EXCEPTION 'SOURCE_WALLET_NOT_FOUND'; END IF;

    SELECT account_id INTO v_src_clearing
    FROM ledger.accounts
    WHERE customer_id IS NULL AND account_type = 'FX_CLEARING' AND currency = v_quote.source_currency;
    IF NOT FOUND THEN RAISE EXCEPTION 'SOURCE_FX_CLEARING_NOT_FOUND'; END IF;

    -- Resolve destination accounts
    SELECT account_id INTO v_dst_wallet
    FROM ledger.accounts
    WHERE customer_id = p_customer_id AND account_type = 'CUSTOMER_WALLET' AND currency = v_quote.dest_currency;
    IF NOT FOUND THEN RAISE EXCEPTION 'DEST_WALLET_NOT_FOUND'; END IF;

    SELECT account_id INTO v_dst_clearing
    FROM ledger.accounts
    WHERE customer_id IS NULL AND account_type = 'FX_CLEARING' AND currency = v_quote.dest_currency;
    IF NOT FOUND THEN RAISE EXCEPTION 'DEST_FX_CLEARING_NOT_FOUND'; END IF;

    v_net_src_amount := v_quote.source_amount - v_quote.fee_amount;

    v_src_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_src_wallet, 'direction', 'DEBIT', 'amount', v_quote.source_amount),
        jsonb_build_object('account_id', v_src_clearing, 'direction', 'CREDIT', 'amount', v_net_src_amount)
    );

    IF v_quote.fee_amount > 0.0000 THEN
        SELECT account_id INTO v_src_fee
        FROM ledger.accounts
        WHERE customer_id IS NULL AND account_type = 'FEE_REVENUE' AND currency = v_quote.source_currency;
        IF NOT FOUND THEN RAISE EXCEPTION 'SOURCE_FEE_ACCOUNT_NOT_FOUND'; END IF;

        v_src_lines := v_src_lines || jsonb_build_array(
            jsonb_build_object('account_id', v_src_fee, 'direction', 'CREDIT', 'amount', v_quote.fee_amount)
        );
    END IF;

    v_dst_lines := jsonb_build_array(
        jsonb_build_object('account_id', v_dst_clearing, 'direction', 'DEBIT', 'amount', v_quote.dest_amount),
        jsonb_build_object('account_id', v_dst_wallet, 'direction', 'CREDIT', 'amount', v_quote.dest_amount)
    );

    v_src_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('FX_SOURCE|%s|%s|%s|%s|%s|%s',
                    p_quote_id, p_customer_id, v_quote.source_currency, v_quote.source_amount, v_quote.fee_amount, v_quote.exchange_rate),
                'UTF8'
            )
        ),
        'hex'
    );

    v_dst_fingerprint := encode(
        pg_catalog.sha256(
            convert_to(
                format('FX_DEST|%s|%s|%s|%s|%s',
                    p_quote_id, p_customer_id, v_quote.dest_currency, v_quote.dest_amount, v_quote.exchange_rate),
                'UTF8'
            )
        ),
        'hex'
    );

    -- Execute Source Leg
    v_src_journal_id := ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'FX_SOURCE_LEG',
        p_idempotency_key     => p_idempotency_key || ':SRC',
        p_request_fingerprint => v_src_fingerprint,
        p_currency            => v_quote.source_currency,
        p_narration           => format('FX conversion debit %s -> %s (Quote %s)', v_quote.source_currency, v_quote.dest_currency, p_quote_id),
        p_lines               => v_src_lines
    );

    -- Execute Destination Leg (atomic rollback if this leg fails)
    v_dst_journal_id := ledger.execute_internal_posting(
        p_customer_id         => p_customer_id,
        p_operation           => 'FX_DEST_LEG',
        p_idempotency_key     => p_idempotency_key || ':DST',
        p_request_fingerprint => v_dst_fingerprint,
        p_currency            => v_quote.dest_currency,
        p_narration           => format('FX conversion credit %s -> %s (Quote %s)', v_quote.source_currency, v_quote.dest_currency, p_quote_id),
        p_lines               => v_dst_lines
    );

    UPDATE ledger.fx_quotes
    SET is_consumed = TRUE
    WHERE quote_id = p_quote_id;

    INSERT INTO ledger.fx_contracts (
        quote_id, customer_id, source_journal_id, dest_journal_id, idempotency_key
    )
    VALUES (
        p_quote_id, p_customer_id, v_src_journal_id, v_dst_journal_id, p_idempotency_key
    )
    RETURNING contract_id INTO v_contract_id;

    RETURN v_contract_id;
END;
$$;

ALTER FUNCTION ledger.post_fx_journal_entry(UUID, UUID, VARCHAR) OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.post_fx_journal_entry(UUID, UUID, VARCHAR) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.post_fx_journal_entry(UUID, UUID, VARCHAR) TO service_role;

-- Step 5: Read-Only Financial Reconciliation Audit Function
-- Compares journal-derived settled balances and active holds against stored projections without mutating data.
CREATE OR REPLACE FUNCTION ledger.reconcile_ledger_balances()
RETURNS TABLE (
    account_id                UUID,
    account_type              ledger.account_type,
    currency                  CHAR(3),
    expected_settled_balance  NUMERIC(18,4),
    stored_settled_balance    NUMERIC(18,4),
    settled_drift             NUMERIC(18,4),
    expected_pending_balance  NUMERIC(18,4),
    stored_pending_balance    NUMERIC(18,4),
    pending_drift             NUMERIC(18,4),
    status                    TEXT
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    RETURN QUERY
    WITH journal_net AS (
        SELECT
            a.account_id,
            COALESCE(SUM(
                CASE
                    WHEN a.account_type = 'CUSTOMER_OVERDRAFT_RECEIVABLE' THEN
                        CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE -jl.amount END
                    ELSE
                        CASE WHEN jl.direction = 'CREDIT' THEN jl.amount ELSE -jl.amount END
                END
            ), 0.0000)::NUMERIC(18,4) AS calc_settled
        FROM ledger.accounts a
        LEFT JOIN ledger.journal_lines jl ON jl.account_id = a.account_id
        GROUP BY a.account_id
    ),
    active_holds AS (
        SELECT
            h.account_id,
            COALESCE(SUM(h.original_amount), 0.0000)::NUMERIC(18,4) AS calc_pending
        FROM ledger.holds h
        WHERE h.status = 'PENDING_RESERVATION'
        GROUP BY h.account_id
    )
    SELECT
        a.account_id,
        a.account_type,
        a.currency,
        jn.calc_settled AS expected_settled_balance,
        ab.settled_balance AS stored_settled_balance,
        (COALESCE(ab.settled_balance, 0.0000) - jn.calc_settled)::NUMERIC(18,4) AS settled_drift,
        COALESCE(ah.calc_pending, 0.0000) AS expected_pending_balance,
        ab.pending_balance AS stored_pending_balance,
        (COALESCE(ab.pending_balance, 0.0000) - COALESCE(ah.calc_pending, 0.0000))::NUMERIC(18,4) AS pending_drift,
        CASE
            WHEN ab.account_id IS NULL THEN 'MISSING_PROJECTION'
            WHEN ab.settled_balance <> jn.calc_settled OR ab.pending_balance <> COALESCE(ah.calc_pending, 0.0000) THEN 'DRIFT_DETECTED'
            ELSE 'OK'
        END AS status
    FROM ledger.accounts a
    JOIN journal_net jn ON jn.account_id = a.account_id
    LEFT JOIN ledger.account_balances ab ON ab.account_id = a.account_id
    LEFT JOIN active_holds ah ON ah.account_id = a.account_id
    WHERE ab.account_id IS NULL
       OR ab.settled_balance <> jn.calc_settled
       OR ab.pending_balance <> COALESCE(ah.calc_pending, 0.0000);
END;
$$;

ALTER FUNCTION ledger.reconcile_ledger_balances() OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.reconcile_ledger_balances() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION ledger.reconcile_ledger_balances() TO service_role;
