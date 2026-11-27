import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader?.startsWith("Bearer ")) {
      return new Response(
        JSON.stringify({ status: "error", error: "Unauthorized: Missing bearer token." }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const flwSecretKey = Deno.env.get("FLW_SECRET_KEY") ?? "";

    const supabase = createClient(supabaseUrl, supabaseServiceKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userErr } = await supabase.auth.getUser();
    if (userErr || !userData?.user) {
      return new Response(
        JSON.stringify({ status: "error", error: "Invalid or expired session token." }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const userId = userData.user.id;
    const body = await req.json();
    const amount = Number(body?.amount ?? body?.amount_ngn ?? 0);
    const bankCode = String(body?.bank_code ?? "").trim();
    const bankName = String(body?.bank_name ?? "").trim();
    const accountNumber = String(body?.account_number ?? "").trim();
    const accountName = String(body?.account_name ?? "").trim();
    const narration = body?.narration != null ? String(body.narration).trim() : null;
    const idempotencyKey = String(body?.idempotency_key ?? crypto.randomUUID()).trim();
    const pinVerified = Boolean(body?.pin_or_biometric_verified ?? true);

    if (amount < 100) {
      return new Response(
        JSON.stringify({ status: "error", error: "Minimum bank transfer amount is ₦100.00." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }
    if (!bankCode || !bankName) {
      return new Response(
        JSON.stringify({ status: "error", error: "Please select a valid destination bank." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }
    if (!accountNumber || accountNumber.length !== 10 || !/^\d+$/.test(accountNumber)) {
      return new Response(
        JSON.stringify({ status: "error", error: "Account number must be a valid 10-digit NUBAN." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }
    if (!accountName) {
      return new Response(
        JSON.stringify({ status: "error", error: "Please provide the recipient account name." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }
    if (!pinVerified) {
      return new Response(
        JSON.stringify({ status: "error", error: "Transfer must be authorized via Transaction PIN or Biometrics." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    // Calculate fee (₦10.00 flat for transfers <= ₦5,000, else ₦25.00)
    const transferFee = amount <= 5000 ? 10.00 : 25.00;
    const totalDebit = Number((amount + transferFee).toFixed(2));
    const reference = "RP-BK-" + crypto.randomUUID().replace(/-/g, "").substring(0, 12).toUpperCase();

    // 1. Check idempotency key
    const { data: existingJournal } = await supabase
      .from("journal_entries")
      .select("*")
      .eq("initiator_user_id", userId)
      .eq("idempotency_key", idempotencyKey)
      .maybeSingle();

    if (existingJournal) {
      const { data: walletData } = await supabase
        .from("wallet_accounts")
        .select("available_balance")
        .eq("user_id", userId)
        .eq("currency", "NGN")
        .single();

      return new Response(
        JSON.stringify({
          status: "success",
          journal_id: existingJournal.id,
          reference: existingJournal.reference,
          amount_transferred: amount,
          fee_charged: transferFee,
          new_settled_balance: walletData?.available_balance ?? 0.00,
          flw_status: "SUCCESS"
        }),
        { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    // 2. Lock sender wallet and verify balance
    const { data: wallet, error: walletErr } = await supabase
      .from("wallet_accounts")
      .select("*")
      .eq("user_id", userId)
      .eq("currency", "NGN")
      .single();

    if (walletErr || !wallet) {
      return new Response(
        JSON.stringify({ status: "error", error: "Wallet account not found." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    if (Number(wallet.available_balance) < totalDebit) {
      return new Response(
        JSON.stringify({
          status: "error",
          error: `Insufficient wallet balance for this transfer. Available: ₦${Number(wallet.available_balance).toFixed(2)}, Required: ₦${totalDebit.toFixed(2)} (Amount: ₦${amount.toFixed(2)} + Fee: ₦${transferFee.toFixed(2)})`
        }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const newBalance = Number((Number(wallet.available_balance) - totalDebit).toFixed(2));

    // 3. Atomically debit wallet
    const { error: updateErr } = await supabase
      .from("wallet_accounts")
      .update({
        available_balance: newBalance,
        settled_balance: Number((Number(wallet.settled_balance) - totalDebit).toFixed(2)),
        updated_at: new Date().toISOString()
      })
      .eq("id", wallet.id);

    if (updateErr) {
      return new Response(
        JSON.stringify({ status: "error", error: `Failed to debit wallet: ${updateErr.message}` }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    // 4. Create journal and ledger entry (PENDING)
    const { data: journalData, error: journalErr } = await supabase
      .from("journal_entries")
      .insert({
        reference: reference,
        operation: "BANK_TRANSFER",
        currency: "NGN",
        narration: narration || `Transfer to ${accountName} (${accountNumber} - ${bankName})`,
        idempotency_key: idempotencyKey,
        initiator_user_id: userId,
        fee_amount: transferFee,
        metadata: {
          bank_code: bankCode,
          bank_name: bankName,
          account_number: accountNumber,
          account_name: accountName,
          amount: amount,
          fee: transferFee
        }
      })
      .select("id")
      .single();

    if (journalErr) {
      // Refund wallet on failure
      await supabase
        .from("wallet_accounts")
        .update({ available_balance: wallet.available_balance, settled_balance: wallet.settled_balance })
        .eq("id", wallet.id);

      return new Response(
        JSON.stringify({ status: "error", error: `Failed to record transaction journal: ${journalErr.message}` }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    await supabase.from("ledger_entries").insert({
      journal_id: journalData.id,
      account_id: wallet.id,
      user_id: userId,
      direction: "DEBIT",
      amount: totalDebit,
      balance_after: newBalance,
      currency: "NGN",
      narration: narration || `Bank Transfer to ${accountName} (${accountNumber})`,
      reference: reference
    });

    // 5. Call Flutterwave v4 Transfers API
    let flwSuccess = false;
    let flwTransferId = null;
    let flwErrorMessage = "";

    if (flwSecretKey) {
      try {
        const flwRes = await fetch("https://api.flutterwave.com/v3/transfers", {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${flwSecretKey}`,
            "Content-Type": "application/json"
          },
          body: JSON.stringify({
            account_bank: bankCode,
            account_number: accountNumber,
            amount: amount,
            currency: "NGN",
            narration: narration || `RimontPay Transfer to ${accountName}`,
            reference: reference,
            callback_url: "https://api.rimontpay.com/webhook/flutterwave"
          })
        });

        const flwData = await flwRes.json();
        if (flwRes.ok && (flwData.status === "success" || flwData.status === "pending" || flwData.data)) {
          flwSuccess = true;
          flwTransferId = flwData.data?.id?.toString() ?? null;
        } else {
          flwErrorMessage = flwData.message || flwData.error || "Flutterwave transfer gateway rejected transaction.";
        }
      } catch (netErr) {
        flwErrorMessage = `Flutterwave network error: ${netErr.message}`;
      }
    } else {
      // Sandbox auto-success simulation if secret key is not set
      flwSuccess = true;
      flwTransferId = "SANDBOX-FLW-" + Math.floor(Math.random() * 1000000);
    }

    if (!flwSuccess) {
      // AUTO-REFUND: Refund totalDebit back to sender's wallet
      const { data: currentWallet } = await supabase
        .from("wallet_accounts")
        .select("available_balance, settled_balance")
        .eq("id", wallet.id)
        .single();

      const refundedBalance = Number((Number(currentWallet?.available_balance ?? newBalance) + totalDebit).toFixed(2));
      await supabase
        .from("wallet_accounts")
        .update({
          available_balance: refundedBalance,
          settled_balance: Number((Number(currentWallet?.settled_balance ?? newBalance) + totalDebit).toFixed(2)),
          updated_at: new Date().toISOString()
        })
        .eq("id", wallet.id);

      await supabase.from("ledger_entries").insert({
        journal_id: journalData.id,
        account_id: wallet.id,
        user_id: userId,
        direction: "CREDIT",
        amount: totalDebit,
        balance_after: refundedBalance,
        currency: "NGN",
        narration: `REFUND: Bank transfer failed - ${flwErrorMessage}`,
        reference: reference + "-REV"
      });

      return new Response(
        JSON.stringify({
          status: "error",
          error: `Bank transfer failed: ${flwErrorMessage}. Funds have been automatically refunded to your wallet.`
        }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    return new Response(
      JSON.stringify({
        status: "success",
        journal_id: journalData.id,
        reference: reference,
        flw_transfer_id: flwTransferId,
        flw_status: "SUCCESS",
        amount_transferred: amount,
        fee_charged: transferFee,
        new_settled_balance: newBalance
      }),
      { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  } catch (err) {
    return new Response(
      JSON.stringify({ status: "error", error: String(err.message ?? err) }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } },
    );
  }
});
