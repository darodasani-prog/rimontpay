-- =============================================================================
-- TEST SUITE: 20261118000006_v2_ledger_test_suite
-- DEPENDS ON: Migrations 1, 2 Part 1, Part 2A, Part 2B, and Seed Script (000005)
-- STATUS: DESIGNED & GENERATED FOR EXECUTION ON DISPOSABLE POSTGRESQL ONLY.
-- NOTE: Wrapped in BEGIN ... ROLLBACK so running it leaves zero test rows.
-- =============================================================================

BEGIN;

DO $$
DECLARE
    v_cust_a        UUID := gen_random_uuid();
    v_cust_b        UUID := gen_random_uuid();
    v_admin_id      UUID := gen_random_uuid();
    v_wallet_a_ngn  UUID;
    v_wallet_a_usd  UUID;
    v_recv_a_ngn    UUID;
    v_wallet_b_ngn  UUID;
    v_ext_clear_ngn UUID;
    v_j1            UUID;
    v_j2            UUID;
    v_hold1         UUID;
    v_hold2         UUID;
    v_approval_id   UUID;
    v_quote_id      UUID;
    v_contract_id   UUID;
    v_bal           NUMERIC(18,4);
    v_pend          NUMERIC(18,4);
    v_drift_count   INTEGER;
    v_err_caught    BOOLEAN;
BEGIN
    RAISE NOTICE '=== RIMONTPAY MIGRATION 2 VERIFICATION SUITE STARTING ===';

    -- Setup test customer accounts & initial 0.0000 projections
    INSERT INTO ledger.accounts (customer_id, account_type, currency, overdraft_limit)
    VALUES (v_cust_a, 'CUSTOMER_WALLET', 'NGN', 500.0000)
    RETURNING account_id INTO v_wallet_a_ngn;

    INSERT INTO ledger.accounts (customer_id, account_type, currency)
    VALUES (v_cust_a, 'CUSTOMER_OVERDRAFT_RECEIVABLE', 'NGN')
    RETURNING account_id INTO v_recv_a_ngn;

    INSERT INTO ledger.accounts (customer_id, account_type, currency)
    VALUES (v_cust_a, 'CUSTOMER_WALLET', 'USD')
    RETURNING account_id INTO v_wallet_a_usd;

    INSERT INTO ledger.accounts (customer_id, account_type, currency)
    VALUES (v_cust_b, 'CUSTOMER_WALLET', 'NGN')
    RETURNING account_id INTO v_wallet_b_ngn;

    INSERT INTO ledger.account_balances (account_id, currency) VALUES
        (v_wallet_a_ngn, 'NGN'),
        (v_recv_a_ngn, 'NGN'),
        (v_wallet_a_usd, 'USD'),
        (v_wallet_b_ngn, 'NGN');

    SELECT account_id INTO v_ext_clear_ngn
    FROM ledger.accounts
    WHERE customer_id IS NULL AND account_type = 'EXTERNAL_SETTLEMENT_CLEARING' AND currency = 'NGN';

    -- -------------------------------------------------------------------------
    -- TEST 1: Amount Precision Rejection (>4 decimal places)
    -- -------------------------------------------------------------------------
    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.credit_verified_settlement(
            v_cust_a, 'NGN', 100.12345, 'FLUTTERWAVE', 'evt_prec_1', 'idem_prec_1', 'Precision test'
        );
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 1 FAILED: Input with 5 decimal places should have been rejected.';
    RAISE NOTICE 'PASS: Test 1 — >4 decimal precision rejected before narrowing.';

    -- -------------------------------------------------------------------------
    -- TEST 2: Verified Settlement Credit & Idempotent Replay vs Conflict
    -- -------------------------------------------------------------------------
    v_j1 := ledger.credit_verified_settlement(
        v_cust_a, 'NGN', 10000.0000, 'FLUTTERWAVE', 'evt_fund_001', 'idem_fund_001', 'Initial NGN funding'
    );

    -- Identical retry returns same journal_entry_id without double-crediting
    v_j2 := ledger.credit_verified_settlement(
        v_cust_a, 'NGN', 10000.0000, 'FLUTTERWAVE', 'evt_fund_001', 'idem_fund_001', 'Initial NGN funding'
    );
    ASSERT v_j1 = v_j2, 'TEST 2A FAILED: Identical idempotency retry did not return original journal ID.';

    -- Reusing same idempotency key with different amount must fail
    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.credit_verified_settlement(
            v_cust_a, 'NGN', 20000.0000, 'FLUTTERWAVE', 'evt_fund_001', 'idem_fund_001', 'Tampered retry'
        );
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 2B FAILED: Idempotency key reuse with altered amount must fail.';

    SELECT settled_balance INTO v_bal FROM ledger.account_balances WHERE account_id = v_wallet_a_ngn;
    ASSERT v_bal = 10000.0000, format('TEST 2C FAILED: Expected balance 10000.0000, got %s', v_bal);
    RAISE NOTICE 'PASS: Test 2 — Verified settlement & strict idempotency verified.';

    -- -------------------------------------------------------------------------
    -- TEST 3: Internal Transfer with Fee & Insufficient Funds Guard
    -- -------------------------------------------------------------------------
    PERFORM ledger.post_internal_transfer(
        v_cust_a, v_cust_b, 'NGN', 2500.0000, 50.0000, 'idem_xfer_001', 'Peer transfer'
    );

    SELECT settled_balance INTO v_bal FROM ledger.account_balances WHERE account_id = v_wallet_a_ngn;
    ASSERT v_bal = 7450.0000, format('TEST 3A FAILED: Expected sender balance 7450.0000, got %s', v_bal);

    SELECT settled_balance INTO v_bal FROM ledger.account_balances WHERE account_id = v_wallet_b_ngn;
    ASSERT v_bal = 2500.0000, format('TEST 3B FAILED: Expected recipient balance 2500.0000, got %s', v_bal);

    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.post_internal_transfer(
            v_cust_a, v_cust_b, 'NGN', 8000.0000, 0.0000, 'idem_xfer_over', 'Overdraft transfer'
        );
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 3C FAILED: Insufficient funds transfer should fail.';
    RAISE NOTICE 'PASS: Test 3 — Internal transfer, fee split, and insufficient funds verified.';

    -- -------------------------------------------------------------------------
    -- TEST 4: Holds — Create, Partial Settlement, Duplicate Release, Expiry
    -- -------------------------------------------------------------------------
    v_hold1 := ledger.create_hold(v_cust_a, 'NGN', 2000.0000, 'idem_hold_001', 600);
    SELECT settled_balance, pending_balance INTO v_bal, v_pend
    FROM ledger.account_balances WHERE account_id = v_wallet_a_ngn;
    ASSERT v_bal = 7450.0000 AND v_pend = 2000.0000, 'TEST 4A FAILED: Hold did not increase pending_balance properly.';

    -- Partial settlement of 1500.0000 releases remaining 500.0000 back to available
    PERFORM ledger.settle_hold(
        v_hold1, v_cust_a, 1500.0000, v_ext_clear_ngn, 'idem_settle_001', 'Partial card capture'
    );

    SELECT settled_balance, pending_balance INTO v_bal, v_pend
    FROM ledger.account_balances WHERE account_id = v_wallet_a_ngn;
    ASSERT v_bal = 5950.0000 AND v_pend = 0.0000,
        format('TEST 4B FAILED: Expected settled=5950.0000, pending=0.0000; got settled=%s, pending=%s', v_bal, v_pend);

    -- Create and release hold idempotently
    v_hold2 := ledger.create_hold(v_cust_a, 'NGN', 1000.0000, 'idem_hold_002', 600);
    ASSERT ledger.release_hold(v_hold2, v_cust_a, 'idem_rel_002', 'Merchant cancelled authorization');
    -- Duplicate release with same idempotency key succeeds without balance drift
    ASSERT ledger.release_hold(v_hold2, v_cust_a, 'idem_rel_002', 'Merchant cancelled authorization');

    SELECT pending_balance INTO v_pend FROM ledger.account_balances WHERE account_id = v_wallet_a_ngn;
    ASSERT v_pend = 0.0000, format('TEST 4C FAILED: Duplicate release caused pending drift (%s)', v_pend);
    RAISE NOTICE 'PASS: Test 4 — Hold creation, partial capture, and idempotent release verified.';

    -- -------------------------------------------------------------------------
    -- TEST 5: Reversal Creating Overdraft Deficit, Admin Approval & Recovery
    -- -------------------------------------------------------------------------
    -- Customer A currently has 5950.0000; reversing the 10000.0000 funding creates a 4050.0000 deficit
    -- (which exceeds overdraft_limit of 500.0000, so it must fail without verified admin approval).
    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.post_reversal_entry(
            v_j1, v_cust_a, 'idem_rev_unapproved', 'Chargeback on initial deposit', NULL
        );
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 5A FAILED: Unapproved deficit reversal exceeding limit should fail.';

    -- Issue verifiable admin approval record
    INSERT INTO ledger.admin_approvals (
        approved_by_admin, operation_type, target_reference,
        approved_amount, reason_code, reason_detail, expires_at
    )
    VALUES (
        v_admin_id, 'OVERDRAFT_REVERSAL_OVERRIDE', v_j1::TEXT,
        5000.0000, 'CHARGEBACK_MANDATE', 'Confirmed bank chargeback', clock_timestamp() + interval '1 hour'
    )
    RETURNING approval_id INTO v_approval_id;

    PERFORM ledger.post_reversal_entry(
        v_j1, v_cust_a, 'idem_rev_approved', 'Chargeback on initial deposit', v_approval_id
    );

    SELECT settled_balance INTO v_bal FROM ledger.account_balances WHERE account_id = v_recv_a_ngn;
    ASSERT v_bal = 4050.0000, format('TEST 5B FAILED: Expected receivable 4050.0000, got %s', v_bal);

    -- Clearing recovery while debt remains must fail
    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.clear_recovery_restriction(v_cust_a, 'NGN');
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 5C FAILED: Recovery restriction cleared while debt remained.';

    -- Fund Customer A and repay overdraft in full
    PERFORM ledger.credit_verified_settlement(
        v_cust_a, 'NGN', 5000.0000, 'FLUTTERWAVE', 'evt_repay_fund', 'idem_repay_fund', 'Top-up for repayment'
    );
    PERFORM ledger.repay_overdraft(v_cust_a, 'NGN', 4050.0000, 'idem_repay_001');
    ASSERT ledger.clear_recovery_restriction(v_cust_a, 'NGN');
    RAISE NOTICE 'PASS: Test 5 — Reversal, aggregate overdraft approval, repayment & recovery clearing verified.';

    -- -------------------------------------------------------------------------
    -- TEST 6: FX Quote Issuance & Atomic Dual-Leg Execution
    -- -------------------------------------------------------------------------
    -- Customer A now has 950.0000 NGN remaining
    v_quote_id := ledger.issue_fx_quote(
        v_cust_a, 'NGN', 'USD', 500.0000, 0.00062500, 20.0000, 'TRUSTED_LP_FEED', 60
    );

    v_contract_id := ledger.post_fx_journal_entry(v_quote_id, v_cust_a, 'idem_fx_001');
    ASSERT v_contract_id IS NOT NULL, 'TEST 6A FAILED: FX contract was not created.';

    -- Net NGN converted = 500 - 20 fee = 480 NGN * 0.000625 = 0.3000 USD
    SELECT settled_balance INTO v_bal FROM ledger.account_balances WHERE account_id = v_wallet_a_usd;
    ASSERT v_bal = 0.3000, format('TEST 6B FAILED: Expected USD balance 0.3000, got %s', v_bal);

    -- Reusing consumed quote with a new idempotency key must fail
    v_err_caught := FALSE;
    BEGIN
        PERFORM ledger.post_fx_journal_entry(v_quote_id, v_cust_a, 'idem_fx_replay_new_key');
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 6C FAILED: Consumed FX quote should not execute twice.';
    RAISE NOTICE 'PASS: Test 6 — FX quote issuance and atomic dual-leg conversion verified.';

    -- -------------------------------------------------------------------------
    -- TEST 7: Immutability (UPDATE, DELETE, TRUNCATE blocked on journal_entries)
    -- -------------------------------------------------------------------------
    v_err_caught := FALSE;
    BEGIN
        DELETE FROM ledger.journal_entries WHERE journal_entry_id = v_j1;
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 7A FAILED: DELETE on journal_entries should be blocked.';

    v_err_caught := FALSE;
    BEGIN
        TRUNCATE TABLE ledger.journal_entries;
    EXCEPTION WHEN OTHERS THEN
        v_err_caught := TRUE;
    END;
    ASSERT v_err_caught, 'TEST 7B FAILED: TRUNCATE on journal_entries should be blocked.';
    RAISE NOTICE 'PASS: Test 7 — Ledger DELETE and TRUNCATE immutability verified.';

    -- -------------------------------------------------------------------------
    -- TEST 8: Financial Reconciliation Check (Zero Drift Expected)
    -- -------------------------------------------------------------------------
    SELECT count(*) INTO v_drift_count FROM ledger.reconcile_ledger_balances();
    ASSERT v_drift_count = 0, format('TEST 8 FAILED: Reconciliation reported %s drifted accounts.', v_drift_count);
    RAISE NOTICE 'PASS: Test 8 — Reconciliation confirmed zero balance or pending drift.';

    RAISE NOTICE '=== ALL 8 RIMONTPAY MIGRATION 2 VERIFICATION SUITES PASSED ===';
END $$;

ROLLBACK;
