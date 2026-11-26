-- =============================================================================
-- MIGRATION PATCH: 20261118000002b_v2_balance_invariant_fix
-- DEPENDS ON: 20261118000002_v2_ledger_tables_and_invariants
-- PURPOSE: Replaces overly broad table check with account-type-aware balance
--          invariant trigger (enforcing settled >= pending on customer/liability
--          accounts while permitting debit clearing balances on asset/clearing accounts).
-- =============================================================================

ALTER TABLE ledger.account_balances
    DROP CONSTRAINT IF EXISTS chk_balances_settled_covers_pending;

CREATE OR REPLACE FUNCTION ledger.trg_enforce_account_balance_rules()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_acct_type ledger.account_type;
BEGIN
    SELECT account_type INTO v_acct_type
    FROM ledger.accounts
    WHERE account_id = NEW.account_id;

    IF v_acct_type IN ('CUSTOMER_WALLET', 'FEE_REVENUE', 'DISPUTE_ESCROW') THEN
        IF NEW.settled_balance < NEW.pending_balance THEN
            RAISE EXCEPTION 'BALANCE_INVARIANT_VIOLATION: Account % (%) settled_balance (%) cannot be less than pending_balance (%).',
                NEW.account_id, v_acct_type, NEW.settled_balance, NEW.pending_balance
                USING ERRCODE = 'check_violation';
        END IF;
    ELSE
        IF NEW.pending_balance <> 0.0000 THEN
            RAISE EXCEPTION 'CLEARING_PENDING_VIOLATION: Account % (%) cannot have pending_balance (%).',
                NEW.account_id, v_acct_type, NEW.pending_balance
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

ALTER FUNCTION ledger.trg_enforce_account_balance_rules() OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.trg_enforce_account_balance_rules() FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_account_balances_invariant ON ledger.account_balances;
CREATE TRIGGER trg_account_balances_invariant
    BEFORE INSERT OR UPDATE ON ledger.account_balances
    FOR EACH ROW EXECUTE FUNCTION ledger.trg_enforce_account_balance_rules();
