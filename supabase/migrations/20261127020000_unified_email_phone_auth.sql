-- Unified Email + Phone Sign-Up / Sign-In Support (No SMS Gateway Dependency)
-- 1. Provides SECURITY DEFINER RPC `get_email_by_phone(phone_input TEXT)` so users can sign in
--    with any Nigerian phone format (+234..., 234..., 0..., or 10-digit) via standard Email+Password auth.
-- 2. Updates `public._normalize_p2p_phone_candidates` and `public._trg_auth_users_ensure_profile`
--    so sign-up metadata (`full_name`, `phone`, `phone_number`, `rimont_account_number`) is persisted
--    into `public.profiles` and provisioned with an NGN `wallet_accounts` row immediately.

CREATE INDEX IF NOT EXISTS profiles_phone_number_idx
    ON public.profiles (phone_number)
    WHERE phone_number IS NOT NULL AND LENGTH(TRIM(phone_number)) > 0;

-- Symmetrical Nigerian phone format candidates: +234XXXXXXXXXX, 234XXXXXXXXXX, 0XXXXXXXXXX, XXXXXXXXXX
CREATE OR REPLACE FUNCTION public._normalize_p2p_phone_candidates(p_raw TEXT)
RETURNS TEXT[]
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    v_clean TEXT := REGEXP_REPLACE(COALESCE(p_raw, ''), '[\s\-().]', '', 'g');
    v_digits TEXT := REGEXP_REPLACE(COALESCE(p_raw, ''), '[^0-9]', '', 'g');
    v_local10 TEXT;
BEGIN
    IF v_clean ~ '^\+234[0-9]{10}$' THEN
        v_local10 := SUBSTRING(v_clean FROM 5 FOR 10);
        RETURN ARRAY['+234' || v_local10, '234' || v_local10, '0' || v_local10, v_local10];
    ELSIF v_digits ~ '^234[0-9]{10}$' THEN
        v_local10 := SUBSTRING(v_digits FROM 4 FOR 10);
        RETURN ARRAY['+234' || v_local10, '234' || v_local10, '0' || v_local10, v_local10];
    ELSIF v_digits ~ '^0[0-9]{10}$' THEN
        v_local10 := SUBSTRING(v_digits FROM 2 FOR 10);
        RETURN ARRAY['+234' || v_local10, '234' || v_local10, '0' || v_local10, v_local10];
    ELSIF v_digits ~ '^[789][01][0-9]{8}$' THEN
        RETURN ARRAY['+234' || v_digits, '234' || v_digits, '0' || v_digits, v_digits];
    ELSIF v_clean ~ '^\+[1-9][0-9]{7,14}$' THEN
        RETURN ARRAY[v_clean, SUBSTRING(v_clean FROM 2)];
    ELSIF v_clean <> '' THEN
        RETURN ARRAY[v_clean];
    END IF;
    RETURN ARRAY[]::TEXT[];
END;
$$;

-- Resolve linked email address from a phone number for unified Sign-In
CREATE OR REPLACE FUNCTION public.get_email_by_phone(phone_input TEXT)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_clean TEXT := REGEXP_REPLACE(TRIM(COALESCE(phone_input, '')), '[\s\-().]', '', 'g');
    v_candidates TEXT[];
    v_email TEXT;
BEGIN
    IF v_clean = '' OR v_clean !~ '^\+?[0-9]{8,15}$' THEN
        RETURN NULL;
    END IF;

    v_candidates := public._normalize_p2p_phone_candidates(v_clean);
    IF ARRAY_LENGTH(v_candidates, 1) IS NULL OR ARRAY_LENGTH(v_candidates, 1) = 0 THEN
        RETURN NULL;
    END IF;

    -- Check authoritative profiles first (matches normalized phone_number or Nigerian 10-digit account number)
    SELECT LOWER(TRIM(COALESCE(NULLIF(p.email, ''), u.email)))
    INTO v_email
    FROM public.profiles p
    LEFT JOIN auth.users u ON u.id = p.user_id
    WHERE COALESCE(NULLIF(p.email, ''), u.email) IS NOT NULL
      AND (
          p.phone_number = ANY(v_candidates)
          OR p.rimont_account_number = ANY(v_candidates)
      )
    ORDER BY
        CASE WHEN p.phone_number = ANY(v_candidates) THEN 0 ELSE 1 END,
        p.updated_at DESC NULLS LAST
    LIMIT 1;

    -- Fallback directly to auth.users metadata when profile row hasn't synced yet
    IF v_email IS NULL THEN
        SELECT LOWER(TRIM(u.email))
        INTO v_email
        FROM auth.users u
        WHERE u.email IS NOT NULL
          AND (
              u.phone = ANY(v_candidates)
              OR NULLIF(TRIM(u.raw_user_meta_data ->> 'phone_number'), '') = ANY(v_candidates)
              OR NULLIF(TRIM(u.raw_user_meta_data ->> 'phone'), '') = ANY(v_candidates)
              OR NULLIF(TRIM(u.raw_user_meta_data ->> 'rimont_account_number'), '') = ANY(v_candidates)
          )
        ORDER BY u.created_at DESC NULLS LAST
        LIMIT 1;
    END IF;

    RETURN NULLIF(TRIM(COALESCE(v_email, '')), '');
END;
$$;

REVOKE ALL ON FUNCTION public.get_email_by_phone(TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_email_by_phone(TEXT) TO anon, authenticated;

-- Ensure signup trigger extracts full_name, phone / phone_number, and 10-digit rimont_account_number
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

    INSERT INTO public.wallet_accounts (user_id, currency, status)
    VALUES (NEW.id, 'NGN', 'ACTIVE')
    ON CONFLICT (user_id) DO NOTHING;

    RETURN NEW;
END;
$$;

-- Keep ensure_my_rimont_identity aligned with auth.users raw_user_meta_data phone/name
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
