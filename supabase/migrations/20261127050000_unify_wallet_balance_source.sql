-- Unify UI & RPC Wallet Balance Source + Auto-Provision/Sync Wallet Rows + Ensure Test User (8099990001) = ₦200.00
-- Safe & idempotent: handles projects with public.wallet_accounts, optional public.wallets, and optional public.profiles.balance.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. Ensure public.wallet_accounts table & RLS exist
CREATE TABLE IF NOT EXISTS public.wallet_accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES auth.users(id) ON DELETE CASCADE,
    currency TEXT NOT NULL DEFAULT 'NGN',
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    available_balance NUMERIC(18, 2) NOT NULL DEFAULT 0.00 CHECK (available_balance >= 0),
    settled_balance NUMERIC(18, 2) NOT NULL DEFAULT 0.00 CHECK (settled_balance >= 0),
    pending_balance NUMERIC(18, 2) NOT NULL DEFAULT 0.00 CHECK (pending_balance >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE public.wallet_accounts ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS wallet_accounts_select_own ON public.wallet_accounts;
CREATE POLICY wallet_accounts_select_own ON public.wallet_accounts
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

REVOKE INSERT, UPDATE, DELETE ON public.wallet_accounts FROM anon, authenticated;

-- 2. Auto-provision NGN rows in wallet_accounts for all existing users & sync any existing non-zero wallets/profiles.balance
DO $$
DECLARE
    v_wallets_relkind "char";
    v_has_wallets_avail BOOLEAN := FALSE;
    v_has_wallets_bal BOOLEAN := FALSE;
    v_has_profiles_bal BOOLEAN := FALSE;
BEGIN
    -- Create missing NGN wallet_accounts rows at 0.00 first
    INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
    SELECT u.id, 'NGN', 'ACTIVE', 0.00, 0.00
    FROM auth.users u
    ON CONFLICT (user_id) DO NOTHING;

    SELECT c.relkind INTO v_wallets_relkind
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND c.relname = 'wallets'
    LIMIT 1;

    -- If a separate public.wallets base table exists, sync any non-zero NGN balance into wallet_accounts
    IF v_wallets_relkind IN ('r', 'p') THEN
        DECLARE
            v_has_wallets_curr BOOLEAN := FALSE;
            v_curr_filter TEXT := '';
        BEGIN
            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'available_balance'
            ) INTO v_has_wallets_avail;

            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'balance'
            ) INTO v_has_wallets_bal;

            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'currency'
            ) INTO v_has_wallets_curr;

            v_curr_filter := CASE WHEN v_has_wallets_curr THEN ' AND COALESCE(w.currency, ''NGN'') = ''NGN''' ELSE '' END;

            IF v_has_wallets_avail THEN
                EXECUTE
                    'UPDATE public.wallet_accounts wa ' ||
                    'SET available_balance = ROUND(GREATEST(wa.available_balance, COALESCE(w.available_balance, 0.00)), 2), ' ||
                    'settled_balance = ROUND(GREATEST(wa.settled_balance, COALESCE(w.available_balance, 0.00)), 2), ' ||
                    'updated_at = NOW() ' ||
                    'FROM public.wallets w ' ||
                    'WHERE w.user_id = wa.user_id' || v_curr_filter ||
                    ' AND COALESCE(w.available_balance, 0.00) > wa.available_balance';
            ELSIF v_has_wallets_bal THEN
                EXECUTE
                    'UPDATE public.wallet_accounts wa ' ||
                    'SET available_balance = ROUND(GREATEST(wa.available_balance, COALESCE(w.balance, 0.00)), 2), ' ||
                    'settled_balance = ROUND(GREATEST(wa.settled_balance, COALESCE(w.balance, 0.00)), 2), ' ||
                    'updated_at = NOW() ' ||
                    'FROM public.wallets w ' ||
                    'WHERE w.user_id = wa.user_id' || v_curr_filter ||
                    ' AND COALESCE(w.balance, 0.00) > wa.available_balance';
            END IF;
        END;
    END IF;

    -- If public.profiles.balance column exists, sync any non-zero balance into wallet_accounts
    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'balance'
    ) INTO v_has_profiles_bal;

    IF v_has_profiles_bal THEN
        EXECUTE $sql$
            UPDATE public.wallet_accounts wa
            SET available_balance = ROUND(GREATEST(wa.available_balance, COALESCE(p.balance, 0.00)), 2),
                settled_balance = ROUND(GREATEST(wa.settled_balance, COALESCE(p.balance, 0.00)), 2),
                updated_at = NOW()
            FROM public.profiles p
            WHERE p.user_id = wa.user_id
              AND COALESCE(p.balance, 0.00) > wa.available_balance
        $sql$;
    END IF;
END $$;

-- 3. Keep public.wallets unified with public.wallet_accounts (create view if absent, or mirror trigger if base table exists)
CREATE OR REPLACE FUNCTION public._trg_sync_wallet_accounts_mirrors()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_wallets_relkind "char";
    v_has_wallets_avail BOOLEAN := FALSE;
    v_has_wallets_bal BOOLEAN := FALSE;
    v_has_wallets_upd BOOLEAN := FALSE;
    v_has_profiles_bal BOOLEAN := FALSE;
    v_has_profiles_upd BOOLEAN := FALSE;
BEGIN
    SELECT c.relkind INTO v_wallets_relkind
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND c.relname = 'wallets'
    LIMIT 1;

    IF v_wallets_relkind IN ('r', 'p') THEN
        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'available_balance'
        ) INTO v_has_wallets_avail;

        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'balance'
        ) INTO v_has_wallets_bal;

        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'updated_at'
        ) INTO v_has_wallets_upd;

        IF v_has_wallets_avail AND v_has_wallets_bal THEN
            EXECUTE CASE WHEN v_has_wallets_upd
                THEN 'UPDATE public.wallets SET available_balance = $1, balance = $1, updated_at = NOW() WHERE user_id = $2'
                ELSE 'UPDATE public.wallets SET available_balance = $1, balance = $1 WHERE user_id = $2'
            END USING NEW.available_balance, NEW.user_id;
        ELSIF v_has_wallets_avail THEN
            EXECUTE CASE WHEN v_has_wallets_upd
                THEN 'UPDATE public.wallets SET available_balance = $1, updated_at = NOW() WHERE user_id = $2'
                ELSE 'UPDATE public.wallets SET available_balance = $1 WHERE user_id = $2'
            END USING NEW.available_balance, NEW.user_id;
        ELSIF v_has_wallets_bal THEN
            EXECUTE CASE WHEN v_has_wallets_upd
                THEN 'UPDATE public.wallets SET balance = $1, updated_at = NOW() WHERE user_id = $2'
                ELSE 'UPDATE public.wallets SET balance = $1 WHERE user_id = $2'
            END USING NEW.available_balance, NEW.user_id;
        END IF;
    END IF;

    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'balance'
    ) INTO v_has_profiles_bal;

    IF v_has_profiles_bal THEN
        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'updated_at'
        ) INTO v_has_profiles_upd;

        EXECUTE CASE WHEN v_has_profiles_upd
            THEN 'UPDATE public.profiles SET balance = $1, updated_at = NOW() WHERE user_id = $2'
            ELSE 'UPDATE public.profiles SET balance = $1 WHERE user_id = $2'
        END USING NEW.available_balance, NEW.user_id;
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_sync_wallet_accounts_mirrors ON public.wallet_accounts;
CREATE TRIGGER trg_sync_wallet_accounts_mirrors
    AFTER INSERT OR UPDATE OF available_balance, settled_balance, status ON public.wallet_accounts
    FOR EACH ROW
    EXECUTE FUNCTION public._trg_sync_wallet_accounts_mirrors();

DO $$
DECLARE
    v_wallets_relkind "char";
BEGIN
    SELECT c.relkind INTO v_wallets_relkind
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND c.relname = 'wallets'
    LIMIT 1;

    IF v_wallets_relkind IS NULL OR v_wallets_relkind = 'v' THEN
        EXECUTE $sql$
            CREATE OR REPLACE VIEW public.wallets
            WITH (security_invoker = true) AS
            SELECT
                id,
                user_id,
                currency,
                status,
                available_balance AS balance,
                available_balance,
                settled_balance,
                pending_balance,
                created_at,
                updated_at
            FROM public.wallet_accounts
        $sql$;
        EXECUTE 'GRANT SELECT ON public.wallets TO authenticated';
    END IF;
END $$;

-- 4. Unify get_my_wallet_summary() so it strictly returns public.wallet_accounts (and provisions missing NGN row)
CREATE OR REPLACE FUNCTION public.get_my_wallet_summary()
RETURNS TABLE (
    account_id UUID,
    currency TEXT,
    status TEXT,
    settled_balance NUMERIC,
    pending_balance NUMERIC,
    available_balance NUMERIC,
    updated_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_seed_bal NUMERIC(18, 2) := 0.00;
    v_has_profiles_bal BOOLEAN := FALSE;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.wallet_accounts wa WHERE wa.user_id = v_uid AND wa.currency = 'NGN') THEN
        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'balance'
        ) INTO v_has_profiles_bal;

        IF v_has_profiles_bal THEN
            EXECUTE 'SELECT COALESCE(balance, 0.00) FROM public.profiles WHERE user_id = $1'
                INTO v_seed_bal USING v_uid;
        END IF;

        v_seed_bal := ROUND(GREATEST(COALESCE(v_seed_bal, 0.00), 0.00), 2);
        INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
        VALUES (v_uid, 'NGN', 'ACTIVE', v_seed_bal, v_seed_bal)
        ON CONFLICT (user_id) DO NOTHING;
    END IF;

    RETURN QUERY
    SELECT
        wa.id AS account_id,
        wa.currency,
        wa.status,
        wa.settled_balance,
        wa.pending_balance,
        wa.available_balance,
        wa.updated_at
    FROM public.wallet_accounts wa
    WHERE wa.user_id = v_uid
      AND wa.currency = 'NGN';
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_wallet_summary() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_my_wallet_summary() TO authenticated;

-- 5. Update ensure_my_rimont_identity() & signup trigger to auto-provision & sync wallet row
CREATE OR REPLACE FUNCTION public.ensure_my_rimont_identity()
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_profile public.profiles%ROWTYPE;
    v_auth_email TEXT;
    v_auth_phone TEXT;
    v_auth_name TEXT;
    v_meta_acc TEXT;
    v_seed_bal NUMERIC(18, 2) := 0.00;
    v_has_profiles_bal BOOLEAN := FALSE;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    SELECT u.email,
           NULLIF(TRIM(COALESCE(
               NULLIF(TRIM(COALESCE(u.phone, '')), ''),
               NULLIF(TRIM(COALESCE(u.raw_user_meta_data ->> 'phone_number', '')), ''),
               NULLIF(TRIM(COALESCE(u.raw_user_meta_data ->> 'phone', '')), ''),
               ''
           )), ''),
           NULLIF(TRIM(COALESCE(u.raw_user_meta_data ->> 'full_name', u.raw_user_meta_data ->> 'name', '')), ''),
           NULLIF(TRIM(COALESCE(u.raw_user_meta_data ->> 'rimont_account_number', '')), '')
    INTO v_auth_email, v_auth_phone, v_auth_name, v_meta_acc
    FROM auth.users u
    WHERE u.id = v_uid;

    INSERT INTO public.profiles (user_id, full_name, phone_number, email)
    VALUES (
        v_uid,
        COALESCE(v_auth_name, NULLIF(SPLIT_PART(COALESCE(v_auth_email, ''), '@', 1), ''), 'RimontPay User'),
        v_auth_phone,
        NULLIF(LOWER(TRIM(COALESCE(v_auth_email, ''))), '')
    )
    ON CONFLICT (user_id) DO NOTHING;

    UPDATE public.profiles
    SET full_name = COALESCE(NULLIF(full_name, ''), v_auth_name),
        email = COALESCE(NULLIF(email, ''), NULLIF(LOWER(TRIM(COALESCE(v_auth_email, ''))), '')),
        phone_number = COALESCE(NULLIF(phone_number, ''), v_auth_phone),
        rimont_account_number = COALESCE(
            rimont_account_number,
            CASE
                WHEN v_meta_acc IS NOT NULL
                 AND v_meta_acc ~ '^[0-9]{10}$'
                 AND NOT EXISTS (SELECT 1 FROM public.profiles p2 WHERE p2.rimont_account_number = v_meta_acc AND p2.user_id <> v_uid)
                THEN v_meta_acc
                ELSE public._generate_unique_rimont_account_number(COALESCE(NULLIF(phone_number, ''), v_auth_phone))
            END
        ),
        updated_at = NOW()
    WHERE user_id = v_uid
      AND (rimont_account_number IS NULL OR email IS NULL OR NULLIF(phone_number, '') IS NULL OR NULLIF(full_name, '') IS NULL);

    -- Sync any existing non-zero profiles.balance when creating missing NGN wallet row
    IF NOT EXISTS (SELECT 1 FROM public.wallet_accounts wa WHERE wa.user_id = v_uid AND wa.currency = 'NGN') THEN
        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'balance'
        ) INTO v_has_profiles_bal;

        IF v_has_profiles_bal THEN
            EXECUTE 'SELECT COALESCE(balance, 0.00) FROM public.profiles WHERE user_id = $1'
                INTO v_seed_bal USING v_uid;
        END IF;

        v_seed_bal := ROUND(GREATEST(COALESCE(v_seed_bal, 0.00), 0.00), 2);
        INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
        VALUES (v_uid, 'NGN', 'ACTIVE', v_seed_bal, v_seed_bal)
        ON CONFLICT (user_id) DO NOTHING;
    END IF;

    SELECT * INTO v_profile FROM public.profiles WHERE user_id = v_uid;

    RETURN jsonb_build_object(
        'user_id', v_profile.user_id,
        'full_name', COALESCE(v_profile.full_name, 'RimontPay User'),
        'phone_number', COALESCE(v_profile.phone_number, ''),
        'email', COALESCE(v_profile.email, ''),
        'rimont_account_number', COALESCE(v_profile.rimont_account_number, ''),
        'username_tag', v_profile.username_tag
    );
END;
$$;

-- 6. Sync test user (8099990001) wallet_accounts, wallets, profiles.balance & double-entry ledger to ₦200.00 NGN
DO $$
DECLARE
    v_test_uid UUID;
    v_wallet_id UUID;
    v_current_bal NUMERIC(18, 2);
    v_delta NUMERIC(18, 2);
    v_journal_id UUID := gen_random_uuid();
    v_reference TEXT := 'RP-SEED-8099990001-200';
    v_wallets_relkind "char";
    v_has_wallets_avail BOOLEAN := FALSE;
    v_has_wallets_bal BOOLEAN := FALSE;
    v_has_profiles_bal BOOLEAN := FALSE;
BEGIN
    SELECT p.user_id INTO v_test_uid
    FROM public.profiles p
    LEFT JOIN auth.users u ON u.id = p.user_id
    WHERE p.rimont_account_number = '8099990001'
       OR p.phone_number IN ('8099990001', '08099990001', '+2348099990001')
       OR u.phone IN ('8099990001', '08099990001', '+2348099990001')
       OR u.raw_user_meta_data ->> 'rimont_account_number' = '8099990001'
    LIMIT 1;

    IF v_test_uid IS NOT NULL THEN
        INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
        VALUES (v_test_uid, 'NGN', 'ACTIVE', 0.00, 0.00)
        ON CONFLICT (user_id) DO NOTHING;

        SELECT id, available_balance INTO v_wallet_id, v_current_bal
        FROM public.wallet_accounts
        WHERE user_id = v_test_uid AND currency = 'NGN'
        FOR UPDATE;

        IF COALESCE(v_current_bal, 0.00) < 200.00 THEN
            v_delta := ROUND(200.00 - COALESCE(v_current_bal, 0.00), 2);

            UPDATE public.wallet_accounts
            SET available_balance = 200.00,
                settled_balance = 200.00,
                status = 'ACTIVE',
                updated_at = NOW()
            WHERE id = v_wallet_id;

            IF NOT EXISTS (
                SELECT 1 FROM public.journal_entries
                WHERE initiator_user_id = v_test_uid AND reference = v_reference
            ) THEN
                INSERT INTO public.journal_entries (
                    id, reference, operation, currency, narration, idempotency_key, initiator_user_id, fee_amount, metadata
                ) VALUES (
                    v_journal_id,
                    v_reference,
                    'EXTERNAL_SETTLEMENT_CREDIT',
                    'NGN',
                    'Wallet Balance Synchronization Credit',
                    v_reference,
                    v_test_uid,
                    0.00,
                    jsonb_build_object('rimont_account_number', '8099990001', 'source', 'wallet_sync_migration')
                );

                INSERT INTO public.ledger_entries (
                    journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference
                ) VALUES (
                    v_journal_id,
                    v_wallet_id,
                    v_test_uid,
                    'CREDIT',
                    v_delta,
                    200.00,
                    'NGN',
                    'Wallet Balance Synchronization Credit',
                    v_reference
                );
            END IF;
        END IF;

        -- Mirror 200.00 to public.wallets base table & public.profiles.balance if those exist
        SELECT c.relkind INTO v_wallets_relkind
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relname = 'wallets'
        LIMIT 1;

        IF v_wallets_relkind IN ('r', 'p') THEN
            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'available_balance'
            ) INTO v_has_wallets_avail;
            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'wallets' AND column_name = 'balance'
            ) INTO v_has_wallets_bal;

            IF v_has_wallets_avail AND v_has_wallets_bal THEN
                EXECUTE 'UPDATE public.wallets SET available_balance = 200.00, balance = 200.00 WHERE user_id = $1' USING v_test_uid;
            ELSIF v_has_wallets_avail THEN
                EXECUTE 'UPDATE public.wallets SET available_balance = 200.00 WHERE user_id = $1' USING v_test_uid;
            ELSIF v_has_wallets_bal THEN
                EXECUTE 'UPDATE public.wallets SET balance = 200.00 WHERE user_id = $1' USING v_test_uid;
            END IF;
        END IF;

        SELECT EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'profiles' AND column_name = 'balance'
        ) INTO v_has_profiles_bal;
        IF v_has_profiles_bal THEN
            EXECUTE 'UPDATE public.profiles SET balance = 200.00 WHERE user_id = $1' USING v_test_uid;
        END IF;
    END IF;
END $$;
