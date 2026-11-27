-- Sprint 3: Instant RimontPay-to-RimontPay P2P Transfers with Atomic Double-Entry Ledger
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. User Identifiers on public.profiles: 10-digit RimontPay Account Number, optional @username, and email
ALTER TABLE public.profiles
    ADD COLUMN IF NOT EXISTS rimont_account_number TEXT,
    ADD COLUMN IF NOT EXISTS username_tag TEXT,
    ADD COLUMN IF NOT EXISTS email TEXT;

-- Enforce 10-digit format when present on profiles
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'profiles_rimont_account_number_format_chk'
    ) THEN
        ALTER TABLE public.profiles
            ADD CONSTRAINT profiles_rimont_account_number_format_chk
            CHECK (rimont_account_number IS NULL OR rimont_account_number ~ '^[0-9]{10}$');
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS profiles_rimont_account_number_uidx
    ON public.profiles (rimont_account_number)
    WHERE rimont_account_number IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS profiles_username_tag_lower_uidx
    ON public.profiles (LOWER(username_tag))
    WHERE username_tag IS NOT NULL AND LENGTH(TRIM(username_tag)) > 0;

CREATE INDEX IF NOT EXISTS profiles_email_lower_idx
    ON public.profiles (LOWER(email))
    WHERE email IS NOT NULL AND LENGTH(TRIM(email)) > 0;

-- Prevent clients from spoofing or overwriting server-assigned account numbers directly
REVOKE UPDATE (rimont_account_number) ON public.profiles FROM anon, authenticated;

-- 2. Unique 10-digit RimontPay Account Number Generator
CREATE OR REPLACE FUNCTION public._generate_unique_rimont_account_number(p_phone TEXT DEFAULT NULL)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_digits TEXT;
    v_candidate TEXT;
    v_attempt INTEGER := 0;
BEGIN
    v_digits := REGEXP_REPLACE(COALESCE(p_phone, ''), '[^0-9]', '', 'g');

    -- Prefer Nigerian phone without leading 0 / +234 prefix when available
    IF v_digits ~ '^234[0-9]{10}$' THEN
        v_candidate := SUBSTRING(v_digits FROM 4 FOR 10);
    ELSIF v_digits ~ '^0[0-9]{10}$' THEN
        v_candidate := SUBSTRING(v_digits FROM 2 FOR 10);
    ELSIF v_digits ~ '^[0-9]{10}$' THEN
        v_candidate := v_digits;
    ELSE
        v_candidate := NULL;
    END IF;

    IF v_candidate IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM public.profiles WHERE rimont_account_number = v_candidate
    ) THEN
        RETURN v_candidate;
    END IF;

    -- Collision-checked 10-digit numeric ID starting with 30
    LOOP
        v_attempt := v_attempt + 1;
        v_candidate := '30' || LPAD((FLOOR(RANDOM() * 100000000)::BIGINT)::TEXT, 8, '0');
        EXIT WHEN NOT EXISTS (
            SELECT 1 FROM public.profiles WHERE rimont_account_number = v_candidate
        );
        IF v_attempt > 50 THEN
            RAISE EXCEPTION 'ACCOUNT_NUMBER_GENERATION_FAILED';
        END IF;
    END LOOP;

    RETURN v_candidate;
END;
$$;

-- Trigger on public.profiles INSERT to auto-assign rimont_account_number & sync email
CREATE OR REPLACE FUNCTION public._trg_profiles_assign_rimont_account()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_auth_email TEXT;
    v_auth_phone TEXT;
BEGIN
    IF NEW.email IS NULL OR LENGTH(TRIM(NEW.email)) = 0 OR NEW.phone_number IS NULL OR LENGTH(TRIM(NEW.phone_number)) = 0 THEN
        SELECT u.email, u.phone INTO v_auth_email, v_auth_phone
        FROM auth.users u
        WHERE u.id = NEW.user_id;

        IF (NEW.email IS NULL OR LENGTH(TRIM(NEW.email)) = 0) AND v_auth_email IS NOT NULL THEN
            NEW.email := LOWER(TRIM(v_auth_email));
        END IF;
        IF (NEW.phone_number IS NULL OR LENGTH(TRIM(NEW.phone_number)) = 0) AND v_auth_phone IS NOT NULL THEN
            NEW.phone_number := v_auth_phone;
        END IF;
    END IF;

    IF NEW.username_tag IS NOT NULL THEN
        NEW.username_tag := NULLIF(LOWER(REGEXP_REPLACE(TRIM(NEW.username_tag), '^@+', '')), '');
    END IF;

    IF NEW.rimont_account_number IS NULL OR NEW.rimont_account_number !~ '^[0-9]{10}$' THEN
        NEW.rimont_account_number := public._generate_unique_rimont_account_number(NEW.phone_number);
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_profiles_assign_rimont_account ON public.profiles;
CREATE TRIGGER trg_profiles_assign_rimont_account
    BEFORE INSERT ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public._trg_profiles_assign_rimont_account();

-- Auto-create profile row on auth.users signup with auto-generated RimontPay Account Number
CREATE OR REPLACE FUNCTION public._trg_auth_users_ensure_profile()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_full_name TEXT;
    v_phone TEXT;
BEGIN
    v_full_name := NULLIF(TRIM(COALESCE(NEW.raw_user_meta_data ->> 'full_name', NEW.raw_user_meta_data ->> 'name', '')), '');
    v_phone := NULLIF(TRIM(COALESCE(NEW.phone, NEW.raw_user_meta_data ->> 'phone_number', '')), '');

    INSERT INTO public.profiles (user_id, full_name, phone_number, email)
    VALUES (
        NEW.id,
        COALESCE(v_full_name, NULLIF(SPLIT_PART(COALESCE(NEW.email, ''), '@', 1), ''), 'RimontPay User'),
        v_phone,
        NULLIF(LOWER(TRIM(COALESCE(NEW.email, ''))), '')
    )
    ON CONFLICT (user_id) DO UPDATE
    SET email = COALESCE(public.profiles.email, EXCLUDED.email),
        phone_number = COALESCE(NULLIF(public.profiles.phone_number, ''), EXCLUDED.phone_number),
        rimont_account_number = COALESCE(
            public.profiles.rimont_account_number,
            public._generate_unique_rimont_account_number(COALESCE(NULLIF(public.profiles.phone_number, ''), EXCLUDED.phone_number))
        ),
        updated_at = NOW();

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_auth_users_create_rimont_profile ON auth.users;
CREATE TRIGGER trg_auth_users_create_rimont_profile
    AFTER INSERT ON auth.users
    FOR EACH ROW
    EXECUTE FUNCTION public._trg_auth_users_ensure_profile();

-- Backfill existing profiles with email and unique 10-digit rimont_account_number
DO $$
DECLARE
    rec RECORD;
BEGIN
    FOR rec IN
        SELECT p.user_id, p.phone_number, u.email AS auth_email, u.phone AS auth_phone
        FROM public.profiles p
        LEFT JOIN auth.users u ON u.id = p.user_id
        WHERE p.rimont_account_number IS NULL
           OR (p.email IS NULL AND u.email IS NOT NULL)
    LOOP
        UPDATE public.profiles
        SET email = COALESCE(email, LOWER(TRIM(rec.auth_email))),
            phone_number = COALESCE(NULLIF(phone_number, ''), rec.auth_phone),
            rimont_account_number = COALESCE(
                rimont_account_number,
                public._generate_unique_rimont_account_number(COALESCE(NULLIF(rec.phone_number, ''), rec.auth_phone))
            ),
            updated_at = NOW()
        WHERE user_id = rec.user_id;
    END LOOP;
END $$;

-- 3. Authoritative Double-Entry Ledger Tables (created if absent; protected with strict RLS)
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

CREATE TABLE IF NOT EXISTS public.journal_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reference TEXT NOT NULL UNIQUE,
    operation TEXT NOT NULL,
    currency TEXT NOT NULL DEFAULT 'NGN',
    narration TEXT,
    idempotency_key TEXT,
    initiator_user_id UUID NOT NULL REFERENCES auth.users(id),
    fee_amount NUMERIC(18, 2) NOT NULL DEFAULT 0.00,
    metadata JSONB NOT NULL DEFAULT '{}'::JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS journal_entries_initiator_idempotency_uidx
    ON public.journal_entries (initiator_user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.ledger_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    journal_id UUID NOT NULL REFERENCES public.journal_entries(id) ON DELETE CASCADE,
    account_id UUID NOT NULL REFERENCES public.wallet_accounts(id),
    user_id UUID NOT NULL REFERENCES auth.users(id),
    direction TEXT NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount NUMERIC(18, 2) NOT NULL CHECK (amount > 0),
    balance_after NUMERIC(18, 2) NOT NULL,
    currency TEXT NOT NULL DEFAULT 'NGN',
    narration TEXT,
    reference TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS ledger_entries_user_created_idx
    ON public.ledger_entries (user_id, created_at DESC);

ALTER TABLE public.wallet_accounts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.journal_entries ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ledger_entries ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS wallet_accounts_select_own ON public.wallet_accounts;
CREATE POLICY wallet_accounts_select_own ON public.wallet_accounts
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS ledger_entries_select_own ON public.ledger_entries;
CREATE POLICY ledger_entries_select_own ON public.ledger_entries
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

REVOKE INSERT, UPDATE, DELETE ON public.wallet_accounts FROM anon, authenticated;
REVOKE INSERT, UPDATE, DELETE ON public.journal_entries FROM anon, authenticated;
REVOKE INSERT, UPDATE, DELETE ON public.ledger_entries FROM anon, authenticated;

-- 4. Phone / Identifier Normalization Helper
CREATE OR REPLACE FUNCTION public._normalize_p2p_phone_candidates(p_raw TEXT)
RETURNS TEXT[]
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    v_clean TEXT := REGEXP_REPLACE(COALESCE(p_raw, ''), '[\s\-()]', '', 'g');
    v_digits TEXT := REGEXP_REPLACE(COALESCE(p_raw, ''), '[^0-9]', '', 'g');
BEGIN
    IF v_clean ~ '^\+234[0-9]{10}$' THEN
        RETURN ARRAY[v_clean, SUBSTRING(v_clean FROM 2), '0' || SUBSTRING(v_clean FROM 5)];
    ELSIF v_digits ~ '^234[0-9]{10}$' THEN
        RETURN ARRAY['+' || v_digits, v_digits, '0' || SUBSTRING(v_digits FROM 4)];
    ELSIF v_digits ~ '^0[0-9]{10}$' THEN
        RETURN ARRAY['+234' || SUBSTRING(v_digits FROM 2), v_digits, SUBSTRING(v_digits FROM 2)];
    ELSIF v_digits ~ '^[789][01][0-9]{8}$' THEN
        RETURN ARRAY['+234' || v_digits, '0' || v_digits, v_digits];
    ELSIF v_clean <> '' THEN
        RETURN ARRAY[v_clean];
    END IF;
    RETURN ARRAY[]::TEXT[];
END;
$$;

-- 5. Ensure & Return Current User Identity (Account Number & @username tag)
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
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    SELECT u.email, u.phone,
           NULLIF(TRIM(COALESCE(u.raw_user_meta_data ->> 'full_name', u.raw_user_meta_data ->> 'name', '')), '')
    INTO v_auth_email, v_auth_phone, v_auth_name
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
    SET email = COALESCE(email, NULLIF(LOWER(TRIM(COALESCE(v_auth_email, ''))), '')),
        phone_number = COALESCE(NULLIF(phone_number, ''), v_auth_phone),
        rimont_account_number = COALESCE(
            rimont_account_number,
            public._generate_unique_rimont_account_number(COALESCE(NULLIF(phone_number, ''), v_auth_phone))
        ),
        updated_at = NOW()
    WHERE user_id = v_uid
      AND (rimont_account_number IS NULL OR email IS NULL);

    INSERT INTO public.wallet_accounts (user_id, currency, status)
    VALUES (v_uid, 'NGN', 'ACTIVE')
    ON CONFLICT (user_id) DO NOTHING;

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

-- 6. Claim / Update Optional @username Tag
CREATE OR REPLACE FUNCTION public.set_username_tag(p_tag TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_clean TEXT := LOWER(REGEXP_REPLACE(TRIM(COALESCE(p_tag, '')), '^@+', ''));
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF v_clean !~ '^[a-z0-9_]{3,24}$' THEN
        RAISE EXCEPTION 'INVALID_USERNAME_TAG: Username must be 3-24 characters using letters, numbers, or underscores.';
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.profiles
        WHERE LOWER(username_tag) = v_clean AND user_id <> v_uid
    ) THEN
        RAISE EXCEPTION 'USERNAME_TAKEN: That @username tag is already claimed by another user.';
    END IF;

    PERFORM public.ensure_my_rimont_identity();

    UPDATE public.profiles
    SET username_tag = v_clean,
        updated_at = NOW()
    WHERE user_id = v_uid;

    RETURN jsonb_build_object(
        'status', 'success',
        'username_tag', v_clean
    );
END;
$$;

-- 7. Resolve Recipient by 10-digit RimontPay Account Number, Phone, Email, or @username
CREATE OR REPLACE FUNCTION public.lookup_p2p_recipient(p_identifier TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_raw TEXT := TRIM(COALESCE(p_identifier, ''));
    v_tag TEXT := LOWER(REGEXP_REPLACE(v_raw, '^@+', ''));
    v_phone_candidates TEXT[];
    v_target_uid UUID;
    v_full_name TEXT;
    v_acc_no TEXT;
    v_username TEXT;
    v_phone TEXT;
    v_email TEXT;
    v_initials TEXT;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF v_raw = '' THEN
        RAISE EXCEPTION 'INVALID_IDENTIFIER: Enter an account number, phone number, email, or @username.';
    END IF;

    v_phone_candidates := public._normalize_p2p_phone_candidates(v_raw);

    -- Resolution precedence:
    -- (1) Explicit @username tag
    IF LEFT(v_raw, 1) = '@' THEN
        SELECT p.user_id, p.full_name, p.rimont_account_number, p.username_tag, p.phone_number, COALESCE(p.email, u.email)
        INTO v_target_uid, v_full_name, v_acc_no, v_username, v_phone, v_email
        FROM public.profiles p
        LEFT JOIN auth.users u ON u.id = p.user_id
        WHERE LOWER(p.username_tag) = v_tag
        LIMIT 1;
    -- (2) Email address
    ELSIF POSITION('@' IN v_raw) > 1 THEN
        SELECT p.user_id, p.full_name, p.rimont_account_number, p.username_tag, p.phone_number, COALESCE(p.email, u.email)
        INTO v_target_uid, v_full_name, v_acc_no, v_username, v_phone, v_email
        FROM public.profiles p
        LEFT JOIN auth.users u ON u.id = p.user_id
        WHERE LOWER(COALESCE(p.email, u.email)) = LOWER(v_raw)
        LIMIT 1;

        IF v_target_uid IS NULL THEN
            SELECT u.id, COALESCE(u.raw_user_meta_data ->> 'full_name', SPLIT_PART(u.email, '@', 1)), u.phone, u.email
            INTO v_target_uid, v_full_name, v_phone, v_email
            FROM auth.users u
            WHERE LOWER(u.email) = LOWER(v_raw)
            LIMIT 1;
        END IF;
    -- (3) Exact 10-digit RimontPay account number (with phone fallback)
    ELSIF v_raw ~ '^[0-9]{10}$' THEN
        SELECT p.user_id, p.full_name, p.rimont_account_number, p.username_tag, p.phone_number, COALESCE(p.email, u.email)
        INTO v_target_uid, v_full_name, v_acc_no, v_username, v_phone, v_email
        FROM public.profiles p
        LEFT JOIN auth.users u ON u.id = p.user_id
        WHERE p.rimont_account_number = v_raw
           OR p.phone_number = ANY(v_phone_candidates)
        ORDER BY CASE WHEN p.rimont_account_number = v_raw THEN 0 ELSE 1 END
        LIMIT 1;
    -- (4) Phone number or bare username
    ELSE
        SELECT p.user_id, p.full_name, p.rimont_account_number, p.username_tag, p.phone_number, COALESCE(p.email, u.email)
        INTO v_target_uid, v_full_name, v_acc_no, v_username, v_phone, v_email
        FROM public.profiles p
        LEFT JOIN auth.users u ON u.id = p.user_id
        WHERE (ARRAY_LENGTH(v_phone_candidates, 1) > 0 AND p.phone_number = ANY(v_phone_candidates))
           OR LOWER(p.username_tag) = v_tag
        ORDER BY CASE WHEN p.phone_number = ANY(v_phone_candidates) THEN 0 ELSE 1 END
        LIMIT 1;
    END IF;

    IF v_target_uid IS NULL THEN
        RAISE EXCEPTION 'RECIPIENT_NOT_FOUND';
    END IF;

    IF v_target_uid = v_uid THEN
        RAISE EXCEPTION 'SELF_TRANSFER_NOT_ALLOWED';
    END IF;

    IF v_acc_no IS NULL OR v_acc_no !~ '^[0-9]{10}$' THEN
        v_acc_no := public._generate_unique_rimont_account_number(v_phone);
        INSERT INTO public.profiles (user_id, full_name, phone_number, email, rimont_account_number)
        VALUES (v_target_uid, COALESCE(v_full_name, 'RimontPay User'), v_phone, LOWER(v_email), v_acc_no)
        ON CONFLICT (user_id) DO UPDATE
        SET rimont_account_number = COALESCE(public.profiles.rimont_account_number, EXCLUDED.rimont_account_number);
    END IF;

    v_full_name := COALESCE(NULLIF(TRIM(v_full_name), ''), NULLIF(SPLIT_PART(COALESCE(v_email, ''), '@', 1), ''), 'RimontPay User');
    v_initials := UPPER(LEFT(v_full_name, 1)) ||
        COALESCE(NULLIF(UPPER(LEFT(NULLIF(SPLIT_PART(v_full_name, ' ', 2), ''), 1)), ''), '');

    RETURN jsonb_build_object(
        'recipient_user_id', v_target_uid,
        'full_name', v_full_name,
        'rimont_account_number', v_acc_no,
        'username_tag', v_username,
        'phone_e164', COALESCE(v_phone, ''),
        'email_masked', CASE
            WHEN v_email IS NOT NULL AND POSITION('@' IN v_email) > 2
            THEN LEFT(v_email, 2) || '***@' || SPLIT_PART(v_email, '@', 2)
            ELSE NULL
        END,
        'avatar_initials', v_initials
    );
END;
$$;

-- 8. Atomic Double-Entry Instant P2P Transfer RPC
CREATE OR REPLACE FUNCTION public.transfer_p2p_instant(
    recipient_identifier TEXT,
    amount NUMERIC,
    narration TEXT DEFAULT NULL,
    idempotency_key TEXT DEFAULT NULL,
    pin_or_biometric_verified BOOLEAN DEFAULT FALSE
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_sender_uid UUID := auth.uid();
    v_clean_idempotency TEXT := NULLIF(TRIM(COALESCE(idempotency_key, '')), '');
    v_clean_narration TEXT := NULLIF(LEFT(TRIM(COALESCE(narration, '')), 120), '');
    v_lookup JSONB;
    v_recipient_uid UUID;
    v_recipient_name TEXT;
    v_recipient_acc TEXT;
    v_recipient_tag TEXT;
    v_recipient_phone TEXT;
    v_sender_name TEXT;
    v_sender_acc TEXT;
    v_existing_journal public.journal_entries%ROWTYPE;
    v_first_uid UUID;
    v_second_uid UUID;
    v_sender_acct public.wallet_accounts%ROWTYPE;
    v_recipient_acct public.wallet_accounts%ROWTYPE;
    v_new_sender_bal NUMERIC(18, 2);
    v_new_recipient_bal NUMERIC(18, 2);
    v_journal_id UUID := gen_random_uuid();
    v_reference TEXT;
    v_now TIMESTAMPTZ := NOW();
BEGIN
    IF v_sender_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF COALESCE(pin_or_biometric_verified, FALSE) IS NOT TRUE THEN
        RAISE EXCEPTION 'AUTHORIZATION_REQUIRED: Transfer must be authorized with PIN or fingerprint.';
    END IF;

    IF amount IS NULL OR amount <= 0 THEN
        RAISE EXCEPTION 'INVALID_AMOUNT: Transfer amount must be greater than ₦0.00.';
    END IF;

    IF v_clean_idempotency IS NULL THEN
        RAISE EXCEPTION 'INVALID_IDEMPOTENCY_KEY';
    END IF;

    -- a) Resolve recipient across account number, phone, email, or @username (blocks self-transfer)
    v_lookup := public.lookup_p2p_recipient(recipient_identifier);
    v_recipient_uid := (v_lookup ->> 'recipient_user_id')::UUID;
    v_recipient_name := v_lookup ->> 'full_name';
    v_recipient_acc := v_lookup ->> 'rimont_account_number';
    v_recipient_tag := v_lookup ->> 'username_tag';
    v_recipient_phone := NULLIF(v_lookup ->> 'phone_e164', '');

    IF v_recipient_uid = v_sender_uid THEN
        RAISE EXCEPTION 'SELF_TRANSFER_NOT_ALLOWED';
    END IF;

    -- Check idempotency key first so network retries never double-debit
    SELECT * INTO v_existing_journal
    FROM public.journal_entries je
    WHERE je.initiator_user_id = v_sender_uid
      AND je.idempotency_key = v_clean_idempotency
    LIMIT 1;

    IF FOUND THEN
        SELECT available_balance INTO v_new_sender_bal
        FROM public.wallet_accounts
        WHERE user_id = v_sender_uid AND currency = 'NGN';

        RETURN jsonb_build_object(
            'status', 'success',
            'journal_id', v_existing_journal.id,
            'reference', v_existing_journal.reference,
            'recipient_user_id', v_recipient_uid,
            'recipient_name', COALESCE(v_existing_journal.metadata ->> 'recipient_name', v_recipient_name),
            'recipient_account_number', COALESCE(v_existing_journal.metadata ->> 'recipient_account_number', v_recipient_acc),
            'recipient_username_tag', COALESCE(v_existing_journal.metadata ->> 'recipient_username_tag', v_recipient_tag),
            'recipient_phone', COALESCE(v_recipient_phone, ''),
            'amount_transferred', ROUND(amount, 2),
            'fee_charged', 0.00,
            'new_available_balance', COALESCE(v_new_sender_bal, 0.00),
            'created_at', v_existing_journal.created_at
        );
    END IF;

    -- Ensure both sender and recipient wallet accounts exist
    INSERT INTO public.wallet_accounts (user_id, currency, status)
    VALUES (v_sender_uid, 'NGN', 'ACTIVE'), (v_recipient_uid, 'NGN', 'ACTIVE')
    ON CONFLICT (user_id) DO NOTHING;

    -- b) Lock both sender and recipient wallet rows FOR UPDATE in deterministic UUID order (prevents deadlocks)
    v_first_uid := LEAST(v_sender_uid, v_recipient_uid);
    v_second_uid := GREATEST(v_sender_uid, v_recipient_uid);

    PERFORM 1 FROM public.wallet_accounts
    WHERE user_id = v_first_uid AND currency = 'NGN'
    FOR UPDATE;

    PERFORM 1 FROM public.wallet_accounts
    WHERE user_id = v_second_uid AND currency = 'NGN'
    FOR UPDATE;

    SELECT * INTO v_sender_acct
    FROM public.wallet_accounts
    WHERE user_id = v_sender_uid AND currency = 'NGN';

    SELECT * INTO v_recipient_acct
    FROM public.wallet_accounts
    WHERE user_id = v_recipient_uid AND currency = 'NGN';

    IF v_sender_acct.status <> 'ACTIVE' OR v_recipient_acct.status <> 'ACTIVE' THEN
        RAISE EXCEPTION 'WALLET_INACTIVE';
    END IF;

    -- c) Verify sufficient available NGN balance
    IF v_sender_acct.available_balance < ROUND(amount, 2) THEN
        RAISE EXCEPTION 'INSUFFICIENT_FUNDS';
    END IF;

    SELECT full_name, rimont_account_number INTO v_sender_name, v_sender_acc
    FROM public.profiles
    WHERE user_id = v_sender_uid;

    v_sender_name := COALESCE(NULLIF(TRIM(v_sender_name), ''), 'RimontPay User');
    v_reference := 'RP-P2P-' || UPPER(SUBSTRING(REPLACE(v_journal_id::TEXT, '-', ''), 1, 12));

    -- d) Debit sender and credit recipient (₦0.00 internal transfer fee)
    v_new_sender_bal := ROUND(v_sender_acct.available_balance - ROUND(amount, 2), 2);
    v_new_recipient_bal := ROUND(v_recipient_acct.available_balance + ROUND(amount, 2), 2);

    UPDATE public.wallet_accounts
    SET available_balance = v_new_sender_bal,
        settled_balance = ROUND(settled_balance - ROUND(amount, 2), 2),
        updated_at = v_now
    WHERE id = v_sender_acct.id;

    UPDATE public.wallet_accounts
    SET available_balance = v_new_recipient_bal,
        settled_balance = ROUND(settled_balance + ROUND(amount, 2), 2),
        updated_at = v_now
    WHERE id = v_recipient_acct.id;

    -- Write balanced double-entry journal header & DEBIT / CREDIT lines
    INSERT INTO public.journal_entries (
        id, reference, operation, currency, narration, idempotency_key, initiator_user_id, fee_amount, metadata, created_at
    ) VALUES (
        v_journal_id,
        v_reference,
        'INTERNAL_TRANSFER',
        'NGN',
        COALESCE(v_clean_narration, 'Instant Transfer to ' || v_recipient_name),
        v_clean_idempotency,
        v_sender_uid,
        0.00,
        jsonb_build_object(
            'sender_user_id', v_sender_uid,
            'sender_name', v_sender_name,
            'sender_account_number', COALESCE(v_sender_acc, ''),
            'recipient_user_id', v_recipient_uid,
            'recipient_name', v_recipient_name,
            'recipient_account_number', v_recipient_acc,
            'recipient_username_tag', v_recipient_tag
        ),
        v_now
    );

    -- Balanced DEBIT line (sender)
    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        v_journal_id,
        v_sender_acct.id,
        v_sender_uid,
        'DEBIT',
        ROUND(amount, 2),
        v_new_sender_bal,
        'NGN',
        COALESCE(v_clean_narration, 'Transfer to ' || v_recipient_name || ' (' || v_recipient_acc || ')'),
        v_reference,
        v_now
    );

    -- Balanced CREDIT line (recipient)
    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        v_journal_id,
        v_recipient_acct.id,
        v_recipient_uid,
        'CREDIT',
        ROUND(amount, 2),
        v_new_recipient_bal,
        'NGN',
        COALESCE(v_clean_narration, 'Transfer from ' || v_sender_name || COALESCE(' (' || v_sender_acc || ')', '')),
        v_reference,
        v_now
    );

    RETURN jsonb_build_object(
        'status', 'success',
        'journal_id', v_journal_id,
        'reference', v_reference,
        'recipient_user_id', v_recipient_uid,
        'recipient_name', v_recipient_name,
        'recipient_account_number', v_recipient_acc,
        'recipient_username_tag', v_recipient_tag,
        'recipient_phone', COALESCE(v_recipient_phone, ''),
        'amount_transferred', ROUND(amount, 2),
        'fee_charged', 0.00,
        'new_available_balance', v_new_sender_bal,
        'created_at', v_now
    );
END;
$$;

REVOKE ALL ON FUNCTION public.ensure_my_rimont_identity() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.ensure_my_rimont_identity() TO authenticated;

REVOKE ALL ON FUNCTION public.set_username_tag(TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.set_username_tag(TEXT) TO authenticated;

REVOKE ALL ON FUNCTION public.lookup_p2p_recipient(TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.lookup_p2p_recipient(TEXT) TO authenticated;

REVOKE ALL ON FUNCTION public.transfer_p2p_instant(TEXT, NUMERIC, TEXT, TEXT, BOOLEAN) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.transfer_p2p_instant(TEXT, NUMERIC, TEXT, TEXT, BOOLEAN) TO authenticated;
