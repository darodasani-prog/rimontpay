-- =============================================================================
-- SEED SCRIPT: 20261118000005_v2_seed_system_accounts
-- DEPENDS ON: 20261118000002_v2_ledger_tables_and_invariants
-- STATUS: DESIGNED & GENERATED FOR REVIEW. NOT EXECUTED.
-- PURPOSE: Provisions core system clearing, revenue, escrow, and FX accounts
--          for NGN and USD along with initial 0.0000 balance projections.
-- =============================================================================

DO $$
DECLARE
    v_currency CHAR(3);
    v_acct_type ledger.account_type;
    v_acct_id UUID;
    v_currencies CHAR(3)[] := ARRAY['NGN', 'USD'];
    v_system_types ledger.account_type[] := ARRAY[
        'EXTERNAL_SETTLEMENT_CLEARING'::ledger.account_type,
        'INTERCHANGE_CLEARING'::ledger.account_type,
        'FEE_REVENUE'::ledger.account_type,
        'DISPUTE_ESCROW'::ledger.account_type,
        'FX_CLEARING'::ledger.account_type,
        'FX_VARIANCE'::ledger.account_type
    ];
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_class c
        JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'ledger' AND c.relname = 'accounts'
    ) THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: ledger.accounts does not exist. Apply Migration 2 Part 1 first.';
    END IF;

    FOREACH v_currency IN ARRAY v_currencies
    LOOP
        FOREACH v_acct_type IN ARRAY v_system_types
        LOOP
            INSERT INTO ledger.accounts (
                customer_id,
                account_type,
                currency,
                status,
                overdraft_limit,
                metadata
            )
            VALUES (
                NULL,
                v_acct_type,
                v_currency,
                'ACTIVE',
                0.0000,
                jsonb_build_object(
                    'system_account', TRUE,
                    'seeded_by', '20261118000005_v2_seed_system_accounts'
                )
            )
            ON CONFLICT (account_type, currency) WHERE customer_id IS NULL
            DO NOTHING;

            SELECT account_id INTO v_acct_id
            FROM ledger.accounts
            WHERE customer_id IS NULL
              AND account_type = v_acct_type
              AND currency = v_currency;

            IF v_acct_id IS NULL THEN
                RAISE EXCEPTION 'SEED_FAILED: Could not resolve system account % (%).', v_acct_type, v_currency;
            END IF;

            INSERT INTO ledger.account_balances (
                account_id,
                currency,
                settled_balance,
                pending_balance
            )
            VALUES (
                v_acct_id,
                v_currency,
                0.0000,
                0.0000
            )
            ON CONFLICT (account_id) DO NOTHING;
        END LOOP;
    END LOOP;
END $$;
