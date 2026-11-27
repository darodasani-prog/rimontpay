-- Zero Fake Seeding + Atomic External Bank Transfer Ledger RPCs + Exact P2P Balance Error Details
-- 1. Ensure new accounts initialize at 0.00 NGN while preserving all existing funded wallet balances.
-- 2. Update transfer_p2p_instant to report exact available/required NGN balances on INSUFFICIENT_FUNDS.
-- 3. Add service_role-only atomic RPCs for external bank transfers (debit_wallet_for_bank_transfer,
--    finalize_bank_transfer_success, refund_bank_transfer) so wallet debits, PENDING ledger entries,
--    and automatic reversals on Flutterwave failure execute atomically with row-level locks.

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

    -- Create missing wallet row at 0.00 NGN; never overwrite an existing funded balance
    INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
    VALUES (v_uid, 'NGN', 'ACTIVE', 0.00, 0.00)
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
    VALUES (NEW.id, 'NGN', 'ACTIVE', 0.00, 0.00)
    ON CONFLICT (user_id) DO NOTHING;

    RETURN NEW;
END;
$$;

-- Update P2P instant transfer RPC to surface exact NGN available vs required amounts on insufficient balance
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
    v_amount_ngn NUMERIC(18, 2);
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

    v_amount_ngn := ROUND(amount, 2);
    IF v_amount_ngn <= 0 THEN
        RAISE EXCEPTION 'INVALID_AMOUNT: Transfer amount must be greater than ₦0.00.';
    END IF;

    IF v_clean_idempotency IS NULL THEN
        RAISE EXCEPTION 'INVALID_IDEMPOTENCY_KEY';
    END IF;

    v_lookup := public.lookup_p2p_recipient(recipient_identifier);
    v_recipient_uid := (v_lookup ->> 'recipient_user_id')::UUID;
    v_recipient_name := v_lookup ->> 'full_name';
    v_recipient_acc := v_lookup ->> 'rimont_account_number';
    v_recipient_tag := v_lookup ->> 'username_tag';
    v_recipient_phone := NULLIF(v_lookup ->> 'phone_e164', '');

    IF v_recipient_uid = v_sender_uid THEN
        RAISE EXCEPTION 'SELF_TRANSFER_NOT_ALLOWED';
    END IF;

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
            'amount_transferred', v_amount_ngn,
            'fee_charged', 0.00,
            'new_available_balance', COALESCE(v_new_sender_bal, 0.00),
            'created_at', v_existing_journal.created_at
        );
    END IF;

    INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
    VALUES (v_sender_uid, 'NGN', 'ACTIVE', 0.00, 0.00), (v_recipient_uid, 'NGN', 'ACTIVE', 0.00, 0.00)
    ON CONFLICT (user_id) DO NOTHING;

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
        RAISE EXCEPTION 'WALLET_INACTIVE: Sender or recipient wallet is currently inactive.';
    END IF;

    IF v_sender_acct.available_balance < v_amount_ngn THEN
        RAISE EXCEPTION 'INSUFFICIENT_FUNDS: Insufficient wallet balance. Available: ₦%, Required: ₦%',
            TO_CHAR(v_sender_acct.available_balance, 'FM999,999,990.00'),
            TO_CHAR(v_amount_ngn, 'FM999,999,990.00');
    END IF;

    SELECT full_name, rimont_account_number INTO v_sender_name, v_sender_acc
    FROM public.profiles
    WHERE user_id = v_sender_uid;

    v_sender_name := COALESCE(NULLIF(TRIM(v_sender_name), ''), 'RimontPay User');
    v_reference := 'RP-P2P-' || UPPER(SUBSTRING(REPLACE(v_journal_id::TEXT, '-', ''), 1, 12));

    v_new_sender_bal := ROUND(v_sender_acct.available_balance - v_amount_ngn, 2);
    v_new_recipient_bal := ROUND(v_recipient_acct.available_balance + v_amount_ngn, 2);

    UPDATE public.wallet_accounts
    SET available_balance = v_new_sender_bal,
        settled_balance = ROUND(GREATEST(settled_balance - v_amount_ngn, 0.00), 2),
        updated_at = v_now
    WHERE id = v_sender_acct.id;

    UPDATE public.wallet_accounts
    SET available_balance = v_new_recipient_bal,
        settled_balance = ROUND(settled_balance + v_amount_ngn, 2),
        updated_at = v_now
    WHERE id = v_recipient_acct.id;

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

    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        v_journal_id,
        v_sender_acct.id,
        v_sender_uid,
        'DEBIT',
        v_amount_ngn,
        v_new_sender_bal,
        'NGN',
        COALESCE(v_clean_narration, 'Transfer to ' || v_recipient_name || ' (' || v_recipient_acc || ')'),
        v_reference,
        v_now
    );

    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        v_journal_id,
        v_recipient_acct.id,
        v_recipient_uid,
        'CREDIT',
        v_amount_ngn,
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
        'amount_transferred', v_amount_ngn,
        'fee_charged', 0.00,
        'new_available_balance', v_new_sender_bal,
        'created_at', v_now
    );
END;
$$;

-- Atomic Bank Transfer Debit RPC (called only by service_role inside transfer-to-bank Edge Function)
CREATE OR REPLACE FUNCTION public.debit_wallet_for_bank_transfer(
    p_user_id UUID,
    p_amount NUMERIC,
    p_fee NUMERIC,
    p_bank_code TEXT,
    p_bank_name TEXT,
    p_account_number TEXT,
    p_account_name TEXT,
    p_narration TEXT DEFAULT NULL,
    p_idempotency_key TEXT DEFAULT NULL,
    p_reference TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_amount_ngn NUMERIC(18, 2) := ROUND(COALESCE(p_amount, 0), 2);
    v_fee_ngn NUMERIC(18, 2) := ROUND(GREATEST(COALESCE(p_fee, 0), 0), 2);
    v_total_debit NUMERIC(18, 2) := ROUND(v_amount_ngn + v_fee_ngn, 2);
    v_clean_idempotency TEXT := NULLIF(TRIM(COALESCE(p_idempotency_key, '')), '');
    v_clean_narration TEXT := NULLIF(LEFT(TRIM(COALESCE(p_narration, '')), 120), '');
    v_existing_journal public.journal_entries%ROWTYPE;
    v_wallet public.wallet_accounts%ROWTYPE;
    v_new_available NUMERIC(18, 2);
    v_new_settled NUMERIC(18, 2);
    v_journal_id UUID := gen_random_uuid();
    v_reference TEXT;
    v_now TIMESTAMPTZ := NOW();
BEGIN
    IF p_user_id IS NULL THEN
        RAISE EXCEPTION 'AUTHENTICATION_REQUIRED';
    END IF;
    IF v_amount_ngn < 100.00 THEN
        RAISE EXCEPTION 'INVALID_AMOUNT: Minimum bank transfer amount is ₦100.00.';
    END IF;
    IF v_clean_idempotency IS NULL THEN
        RAISE EXCEPTION 'INVALID_IDEMPOTENCY_KEY';
    END IF;

    SELECT * INTO v_existing_journal
    FROM public.journal_entries je
    WHERE je.initiator_user_id = p_user_id
      AND je.idempotency_key = v_clean_idempotency
    LIMIT 1;

    IF FOUND THEN
        SELECT available_balance, settled_balance
        INTO v_new_available, v_new_settled
        FROM public.wallet_accounts
        WHERE user_id = p_user_id AND currency = 'NGN';

        RETURN jsonb_build_object(
            'already_processed', TRUE,
            'journal_id', v_existing_journal.id,
            'reference', v_existing_journal.reference,
            'transfer_status', COALESCE(v_existing_journal.metadata ->> 'status', 'PENDING'),
            'flw_transfer_id', v_existing_journal.metadata ->> 'flw_transfer_id',
            'amount_transferred', COALESCE((v_existing_journal.metadata ->> 'amount')::NUMERIC, v_amount_ngn),
            'fee_charged', COALESCE(v_existing_journal.fee_amount, v_fee_ngn),
            'total_debited', ROUND(
                COALESCE((v_existing_journal.metadata ->> 'amount')::NUMERIC, v_amount_ngn) +
                COALESCE(v_existing_journal.fee_amount, v_fee_ngn),
                2
            ),
            'new_available_balance', COALESCE(v_new_available, 0.00),
            'new_settled_balance', COALESCE(v_new_settled, 0.00)
        );
    END IF;

    INSERT INTO public.wallet_accounts (user_id, currency, status, available_balance, settled_balance)
    VALUES (p_user_id, 'NGN', 'ACTIVE', 0.00, 0.00)
    ON CONFLICT (user_id) DO NOTHING;

    SELECT * INTO v_wallet
    FROM public.wallet_accounts
    WHERE user_id = p_user_id AND currency = 'NGN'
    FOR UPDATE;

    IF v_wallet.status <> 'ACTIVE' THEN
        RAISE EXCEPTION 'WALLET_INACTIVE: Your NGN wallet is currently inactive.';
    END IF;

    IF v_wallet.available_balance < v_total_debit THEN
        RAISE EXCEPTION 'INSUFFICIENT_FUNDS: Insufficient wallet balance for this transfer. Available: ₦%, Required: ₦% (Amount: ₦% + Fee: ₦%)',
            TO_CHAR(v_wallet.available_balance, 'FM999,999,990.00'),
            TO_CHAR(v_total_debit, 'FM999,999,990.00'),
            TO_CHAR(v_amount_ngn, 'FM999,999,990.00'),
            TO_CHAR(v_fee_ngn, 'FM999,999,990.00');
    END IF;

    v_reference := COALESCE(
        NULLIF(TRIM(COALESCE(p_reference, '')), ''),
        'RP-BK-' || UPPER(SUBSTRING(REPLACE(v_journal_id::TEXT, '-', ''), 1, 12))
    );

    v_new_available := ROUND(v_wallet.available_balance - v_total_debit, 2);
    v_new_settled := ROUND(GREATEST(v_wallet.settled_balance - v_total_debit, 0.00), 2);

    UPDATE public.wallet_accounts
    SET available_balance = v_new_available,
        settled_balance = v_new_settled,
        updated_at = v_now
    WHERE id = v_wallet.id;

    INSERT INTO public.journal_entries (
        id, reference, operation, currency, narration, idempotency_key, initiator_user_id, fee_amount, metadata, created_at
    ) VALUES (
        v_journal_id,
        v_reference,
        'BANK_TRANSFER',
        'NGN',
        COALESCE(v_clean_narration, 'Bank Transfer to ' || p_account_name || ' (' || p_account_number || ' - ' || p_bank_name || ')'),
        v_clean_idempotency,
        p_user_id,
        v_fee_ngn,
        jsonb_build_object(
            'status', 'PENDING',
            'bank_code', p_bank_code,
            'bank_name', p_bank_name,
            'account_number', p_account_number,
            'account_name', p_account_name,
            'amount', v_amount_ngn,
            'fee', v_fee_ngn,
            'total_debit', v_total_debit
        ),
        v_now
    );

    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        v_journal_id,
        v_wallet.id,
        p_user_id,
        'DEBIT',
        v_total_debit,
        v_new_available,
        'NGN',
        'PENDING: ' || COALESCE(v_clean_narration, 'Transfer to ' || p_account_name || ' (' || p_bank_name || ' • ' || p_account_number || ')'),
        v_reference,
        v_now
    );

    RETURN jsonb_build_object(
        'already_processed', FALSE,
        'journal_id', v_journal_id,
        'reference', v_reference,
        'amount_transferred', v_amount_ngn,
        'fee_charged', v_fee_ngn,
        'total_debited', v_total_debit,
        'new_available_balance', v_new_available,
        'new_settled_balance', v_new_settled
    );
END;
$$;

-- Finalize Bank Transfer Metadata after Flutterwave accepts the payout
CREATE OR REPLACE FUNCTION public.finalize_bank_transfer_success(
    p_journal_id UUID,
    p_flw_transfer_id TEXT DEFAULT NULL,
    p_flw_status TEXT DEFAULT 'SUCCESS'
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_clean_status TEXT := COALESCE(NULLIF(TRIM(COALESCE(p_flw_status, '')), ''), 'SUCCESS');
BEGIN
    UPDATE public.journal_entries
    SET metadata = COALESCE(metadata, '{}'::JSONB) || jsonb_build_object(
            'status', v_clean_status,
            'flw_transfer_id', p_flw_transfer_id,
            'flw_status', v_clean_status,
            'settled_at', NOW()
        )
    WHERE id = p_journal_id;

    UPDATE public.ledger_entries
    SET narration = REGEXP_REPLACE(narration, '^PENDING:\s*', '')
    WHERE journal_id = p_journal_id
      AND direction = 'DEBIT';
END;
$$;

-- Atomic Bank Transfer Reversal / Refund RPC on Flutterwave Failure
CREATE OR REPLACE FUNCTION public.refund_bank_transfer(
    p_journal_id UUID,
    p_user_id UUID,
    p_refund_amount NUMERIC,
    p_reference TEXT,
    p_reason TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth, extensions
AS $$
DECLARE
    v_refund_ngn NUMERIC(18, 2) := ROUND(GREATEST(COALESCE(p_refund_amount, 0), 0), 2);
    v_rev_ref TEXT := COALESCE(NULLIF(TRIM(COALESCE(p_reference, '')), ''), p_journal_id::TEXT) || '-REV';
    v_wallet public.wallet_accounts%ROWTYPE;
    v_new_available NUMERIC(18, 2);
    v_new_settled NUMERIC(18, 2);
    v_clean_reason TEXT := COALESCE(NULLIF(LEFT(TRIM(COALESCE(p_reason, '')), 220), ''), 'Gateway rejected transfer');
    v_now TIMESTAMPTZ := NOW();
BEGIN
    IF p_user_id IS NULL OR p_journal_id IS NULL OR v_refund_ngn <= 0 THEN
        RAISE EXCEPTION 'INVALID_REFUND_PARAMETERS';
    END IF;

    SELECT * INTO v_wallet
    FROM public.wallet_accounts
    WHERE user_id = p_user_id AND currency = 'NGN'
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'WALLET_NOT_FOUND';
    END IF;

    -- Guard against duplicate refund on the same journal
    IF EXISTS (
        SELECT 1 FROM public.ledger_entries
        WHERE journal_id = p_journal_id
          AND reference = v_rev_ref
          AND direction = 'CREDIT'
    ) THEN
        RETURN jsonb_build_object(
            'refunded', TRUE,
            'already_refunded', TRUE,
            'new_available_balance', v_wallet.available_balance,
            'new_settled_balance', v_wallet.settled_balance
        );
    END IF;

    v_new_available := ROUND(v_wallet.available_balance + v_refund_ngn, 2);
    v_new_settled := ROUND(v_wallet.settled_balance + v_refund_ngn, 2);

    UPDATE public.wallet_accounts
    SET available_balance = v_new_available,
        settled_balance = v_new_settled,
        updated_at = v_now
    WHERE id = v_wallet.id;

    UPDATE public.journal_entries
    SET metadata = COALESCE(metadata, '{}'::JSONB) || jsonb_build_object(
            'status', 'FAILED_REFUNDED',
            'failure_reason', v_clean_reason,
            'refunded_at', v_now
        )
    WHERE id = p_journal_id;

    INSERT INTO public.ledger_entries (
        journal_id, account_id, user_id, direction, amount, balance_after, currency, narration, reference, created_at
    ) VALUES (
        p_journal_id,
        v_wallet.id,
        p_user_id,
        'CREDIT',
        v_refund_ngn,
        v_new_available,
        'NGN',
        'REFUND: Bank transfer failed - ' || v_clean_reason,
        v_rev_ref,
        v_now
    );

    RETURN jsonb_build_object(
        'refunded', TRUE,
        'already_refunded', FALSE,
        'new_available_balance', v_new_available,
        'new_settled_balance', v_new_settled
    );
END;
$$;

REVOKE ALL ON FUNCTION public.ensure_my_rimont_identity() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.ensure_my_rimont_identity() TO authenticated;

REVOKE ALL ON FUNCTION public.transfer_p2p_instant(TEXT, NUMERIC, TEXT, TEXT, BOOLEAN) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.transfer_p2p_instant(TEXT, NUMERIC, TEXT, TEXT, BOOLEAN) TO authenticated;

REVOKE ALL ON FUNCTION public.debit_wallet_for_bank_transfer(UUID, NUMERIC, NUMERIC, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.debit_wallet_for_bank_transfer(UUID, NUMERIC, NUMERIC, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.finalize_bank_transfer_success(UUID, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.finalize_bank_transfer_success(UUID, TEXT, TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.refund_bank_transfer(UUID, UUID, NUMERIC, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.refund_bank_transfer(UUID, UUID, NUMERIC, TEXT, TEXT) TO service_role;
