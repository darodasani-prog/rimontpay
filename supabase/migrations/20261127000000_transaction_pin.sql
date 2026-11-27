-- Sprint 2: Server-backed 4-digit Transaction PIN storage & verification
CREATE EXTENSION IF NOT EXISTS pgcrypto;

ALTER TABLE public.profiles
    ADD COLUMN IF NOT EXISTS has_transaction_pin BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS transaction_pin_hash TEXT,
    ADD COLUMN IF NOT EXISTS pin_failed_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS pin_locked_until TIMESTAMPTZ;

-- Prevent clients from directly reading or overwriting PIN hashes or bypassing has_transaction_pin
REVOKE SELECT (transaction_pin_hash, pin_failed_attempts, pin_locked_until)
    ON public.profiles FROM anon, authenticated;
REVOKE UPDATE (has_transaction_pin, transaction_pin_hash, pin_failed_attempts, pin_locked_until)
    ON public.profiles FROM anon, authenticated;

CREATE OR REPLACE FUNCTION public._is_weak_transaction_pin(p_pin TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
AS $$
BEGIN
    IF p_pin IS NULL OR p_pin !~ '^[0-9]{4}$' THEN
        RETURN TRUE;
    END IF;
    RETURN p_pin IN (
        '0000','1111','2222','3333','4444','5555','6666','7777','8888','9999',
        '0123','1234','2345','3456','4567','5678','6789',
        '9876','8765','7654','6543','5432','4321','3210',
        '1212','2121','1010','2020','2580','0852','1122','2211'
    );
END;
$$;

CREATE OR REPLACE FUNCTION public.set_transaction_pin(p_pin TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_already_set BOOLEAN;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF p_pin IS NULL OR p_pin !~ '^[0-9]{4}$' THEN
        RAISE EXCEPTION 'INVALID_PIN_FORMAT: Transaction PIN must be exactly 4 digits.';
    END IF;

    IF public._is_weak_transaction_pin(p_pin) THEN
        RAISE EXCEPTION 'WEAK_PIN: Avoid repeated or sequential digits like 0000 or 1234.';
    END IF;

    SELECT has_transaction_pin INTO v_already_set
    FROM public.profiles
    WHERE user_id = v_uid
    FOR UPDATE;

    IF NOT FOUND THEN
        INSERT INTO public.profiles (user_id, has_transaction_pin, transaction_pin_hash)
        VALUES (v_uid, TRUE, crypt(p_pin, gen_salt('bf', 10)));
    ELSIF v_already_set THEN
        RAISE EXCEPTION 'PIN_ALREADY_EXISTS: Use update_transaction_pin to change an existing PIN.';
    ELSE
        UPDATE public.profiles
        SET has_transaction_pin = TRUE,
            transaction_pin_hash = crypt(p_pin, gen_salt('bf', 10)),
            pin_failed_attempts = 0,
            pin_locked_until = NULL,
            updated_at = NOW()
        WHERE user_id = v_uid;
    END IF;

    RETURN jsonb_build_object('status', 'success', 'has_transaction_pin', TRUE);
END;
$$;

CREATE OR REPLACE FUNCTION public.verify_transaction_pin(p_pin TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_hash TEXT;
    v_has_pin BOOLEAN;
    v_attempts INTEGER;
    v_locked_until TIMESTAMPTZ;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    IF p_pin IS NULL OR p_pin !~ '^[0-9]{4}$' THEN
        RETURN jsonb_build_object('status', 'error', 'valid', FALSE, 'message', 'PIN must be 4 digits.');
    END IF;

    SELECT has_transaction_pin, transaction_pin_hash, pin_failed_attempts, pin_locked_until
    INTO v_has_pin, v_hash, v_attempts, v_locked_until
    FROM public.profiles
    WHERE user_id = v_uid
    FOR UPDATE;

    IF NOT FOUND OR NOT COALESCE(v_has_pin, FALSE) OR v_hash IS NULL THEN
        RAISE EXCEPTION 'PIN_NOT_SET: Please create a 4-digit transaction PIN first.';
    END IF;

    IF v_locked_until IS NOT NULL AND v_locked_until > NOW() THEN
        RAISE EXCEPTION 'PIN_LOCKED: Too many failed attempts. Try again later.';
    END IF;

    IF crypt(p_pin, v_hash) = v_hash THEN
        UPDATE public.profiles
        SET pin_failed_attempts = 0,
            pin_locked_until = NULL
        WHERE user_id = v_uid;

        RETURN jsonb_build_object('status', 'success', 'valid', TRUE);
    ELSE
        v_attempts := COALESCE(v_attempts, 0) + 1;
        UPDATE public.profiles
        SET pin_failed_attempts = v_attempts,
            pin_locked_until = CASE WHEN v_attempts >= 5 THEN NOW() + INTERVAL '15 minutes' ELSE NULL END
        WHERE user_id = v_uid;

        RETURN jsonb_build_object('status', 'error', 'valid', FALSE, 'message', 'Incorrect 4-digit PIN.');
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION public.update_transaction_pin(p_current_pin TEXT, p_new_pin TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_verify JSONB;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;

    v_verify := public.verify_transaction_pin(p_current_pin);
    IF COALESCE((v_verify ->> 'valid')::BOOLEAN, FALSE) IS NOT TRUE THEN
        RAISE EXCEPTION 'INCORRECT_CURRENT_PIN: Current 4-digit PIN is incorrect.';
    END IF;

    IF p_new_pin IS NULL OR p_new_pin !~ '^[0-9]{4}$' THEN
        RAISE EXCEPTION 'INVALID_PIN_FORMAT: New PIN must be exactly 4 digits.';
    END IF;

    IF p_new_pin = p_current_pin THEN
        RAISE EXCEPTION 'SAME_PIN: New PIN must differ from your current PIN.';
    END IF;

    IF public._is_weak_transaction_pin(p_new_pin) THEN
        RAISE EXCEPTION 'WEAK_PIN: Avoid repeated or sequential digits like 0000 or 1234.';
    END IF;

    UPDATE public.profiles
    SET has_transaction_pin = TRUE,
        transaction_pin_hash = crypt(p_new_pin, gen_salt('bf', 10)),
        pin_failed_attempts = 0,
        pin_locked_until = NULL,
        updated_at = NOW()
    WHERE user_id = v_uid;

    RETURN jsonb_build_object('status', 'success', 'has_transaction_pin', TRUE);
END;
$$;

REVOKE ALL ON FUNCTION public.set_transaction_pin(TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.set_transaction_pin(TEXT) TO authenticated;
REVOKE ALL ON FUNCTION public.verify_transaction_pin(TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.verify_transaction_pin(TEXT) TO authenticated;
REVOKE ALL ON FUNCTION public.update_transaction_pin(TEXT, TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.update_transaction_pin(TEXT, TEXT) TO authenticated;
