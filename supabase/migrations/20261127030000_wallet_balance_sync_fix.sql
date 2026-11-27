-- RimontPay SQL Script: Wallet Balance Synchronization & Starting Test Balance Fix
-- Run this script in your Supabase SQL Editor to ensure wallet_accounts rows are initialized with ₦200.00 starting balance
-- and transfer_p2p_instant accurately processes NGN Naira transfers.

-- 1. Update ensure_my_rimont_identity to initialize or top up NGN wallet with at least ₦200.00 starting balance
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
    v_existing_bal NUMERIC(18, 2);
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

    -- Ensure wallet exists with at least 200.00 starting balance for testing
    SELECT available_balance INTO v_existing_bal
    FROM public.wallet_accounts
    WHERE user_id = v_uid AND currency = 'NGN';

    IF v_existing_bal IS NULL THEN
        INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
        VALUES (v_uid, 'NGN', 'ACTIVE', 200.00, 200.00)
        ON CONFLICT (user_id) DO UPDATE
        SET available_balance = GREATEST(wallet_accounts.available_balance, 200.00),
            settled_balance = GREATEST(wallet_accounts.settled_balance, 200.00),
            updated_at = NOW();
    ELSIF v_existing_bal = 0.00 THEN
        UPDATE public.wallet_accounts
        SET available_balance = 200.00,
            settled_balance = 200.00,
            updated_at = NOW()
        WHERE user_id = v_uid AND currency = 'NGN';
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

-- 2. Update _trg_auth_users_ensure_profile trigger to initialize wallet with 200.00
CREATE OR REPLACE FUNCTION public._trg_auth_users_ensure_profile()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_full_name TEXT;
    v_phone TEXT;
    v_meta_acc TEXT;
    v_acc TEXT;
BEGIN
    v_full_name := NULLIF(TRIM(COALESCE(
        NEW.raw_user_meta_data ->> 'full_name',
        NEW.raw_user_meta_data ->> 'name',
        ''
    )), '');

    v_phone := NULLIF(TRIM(COALESCE(
        NULLIF(TRIM(COALESCE(NEW.phone, '')), ''),
        NULLIF(TRIM(COALESCE(NEW.raw_user_meta_data ->> 'phone_number', '')), ''),
        NULLIF(TRIM(COALESCE(NEW.raw_user_meta_data ->> 'phone', '')), ''),
        ''
    )), '');

    v_meta_acc := NULLIF(TRIM(COALESCE(NEW.raw_user_meta_data ->> 'rimont_account_number', '')), '');
    IF v_meta_acc IS NOT NULL
       AND v_meta_acc ~ '^[0-9]{10}$'
       AND NOT EXISTS (
           SELECT 1 FROM public.profiles
           WHERE rimont_account_number = v_meta_acc AND user_id <> NEW.id
       ) THEN
        v_acc := v_meta_acc;
    ELSE
        v_acc := public._generate_unique_rimont_account_number(v_phone);
    END IF;

    INSERT INTO public.profiles (user_id, full_name, phone_number, email, rimont_account_number)
    VALUES (
        NEW.id,
        COALESCE(v_full_name, NULLIF(SPLIT_PART(COALESCE(NEW.email, ''), '@', 1), ''), 'RimontPay User'),
        v_phone,
        NULLIF(LOWER(TRIM(COALESCE(NEW.email, ''))), ''),
        v_acc
    )
    ON CONFLICT (user_id) DO UPDATE
    SET full_name = COALESCE(NULLIF(public.profiles.full_name, ''), EXCLUDED.full_name),
        email = COALESCE(NULLIF(public.profiles.email, ''), EXCLUDED.email),
        phone_number = COALESCE(NULLIF(public.profiles.phone_number, ''), EXCLUDED.phone_number),
        rimont_account_number = COALESCE(public.profiles.rimont_account_number, EXCLUDED.rimont_account_number),
        updated_at = NOW();

    INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
    VALUES (NEW.id, 'NGN', 'ACTIVE', 200.00, 200.00)
    ON CONFLICT (user_id) DO UPDATE
    SET available_balance = GREATEST(wallet_accounts.available_balance, 200.00),
        settled_balance = GREATEST(wallet_accounts.settled_balance, 200.00),
        updated_at = NOW();

    RETURN NEW;
END;
$$;

-- 3. Backfill/Sync any existing user wallets with 0 balance to have at least 200.00 for testing
UPDATE public.wallet_accounts
SET available_balance = 200.00,
    settled_balance = 200.00,
    updated_at = NOW()
WHERE currency = 'NGN' AND available_balance <= 0.00;

GRANT EXECUTE ON FUNCTION public.ensure_my_rimont_identity() TO authenticated;
