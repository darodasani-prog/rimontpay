import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

function buildCorsHeaders(req: Request): Record<string, string> {
  const origin = req.headers.get("Origin");
  const allowedOrigins = (Deno.env.get("ALLOWED_ORIGINS") ?? "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);

  const headers: Record<string, string> = {
    "Access-Control-Allow-Headers":
      "authorization, content-type, x-client-info, apikey, x-trace-id, x-idempotency-key",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
  };

  if (origin && allowedOrigins.includes(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
    headers["Vary"] = "Origin";
  }

  return headers;
}

function jsonResponse(
  req: Request,
  status: number,
  body: Record<string, unknown>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...buildCorsHeaders(req),
      "Content-Type": "application/json",
    },
  });
}

const FLW_TOKEN_URL =
  "https://idp.flutterwave.com/realms/flutterwave/protocol/openid-connect/token";
const FLW_SANDBOX_BASE_URL = "https://developersandbox-api.flutterwave.com";
const FLW_LIVE_BASE_URL = "https://f4bexperience.flutterwave.com";

function resolveFlwConfig(): { baseUrl: string; isSandbox: boolean } {
  const flwEnv = (Deno.env.get("FLW_ENV") ?? "sandbox").trim().toLowerCase();
  const isLive = flwEnv === "live" || flwEnv === "production" || flwEnv === "prod";
  return {
    baseUrl: isLive ? FLW_LIVE_BASE_URL : FLW_SANDBOX_BASE_URL,
    isSandbox: !isLive,
  };
}

function splitRecipientName(fullName: string): { first: string; last: string } {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return { first: "RimontPay", last: "Recipient" };
  }
  if (parts.length === 1) {
    return { first: parts[0], last: parts[0] };
  }
  return {
    first: parts[0],
    last: parts.slice(1).join(" "),
  };
}

function extractFlutterwaveError(flwData: Record<string, unknown> | null, rawText: string, httpStatus: number): string {
  if (flwData) {
    const nestedError = flwData.error && typeof flwData.error === "object"
      ? (flwData.error as Record<string, unknown>)
      : null;
    const nestedData = flwData.data && typeof flwData.data === "object"
      ? (flwData.data as Record<string, unknown>)
      : null;

    if (
      Array.isArray(nestedError?.validation_errors) &&
      nestedError.validation_errors.length > 0
    ) {
      const firstValidation = nestedError.validation_errors[0] as Record<string, unknown>;
      if (typeof firstValidation?.message === "string" && firstValidation.message.trim()) {
        return firstValidation.message.trim();
      }
    }

    const candidates = [
      nestedError?.message,
      flwData.error_description,
      flwData.message,
      typeof flwData.error === "string" ? flwData.error : null,
      nestedData?.complete_message,
      nestedData?.message,
    ];

    for (const candidate of candidates) {
      if (typeof candidate === "string" && candidate.trim().length > 0) {
        return candidate.trim();
      }
    }
  }

  const cleanedRaw = rawText.trim();
  if (cleanedRaw.length > 0 && cleanedRaw.length <= 280) {
    return cleanedRaw;
  }
  return `Flutterwave transfer gateway rejected transaction (HTTP ${httpStatus}).`;
}

type FlwProxyClient = Deno.HttpClient;

function createFlwProxyClient(): FlwProxyClient | undefined {
  const proxyUrl = (Deno.env.get("FLW_PROXY_URL") ?? Deno.env.get("FIXIE_URL") ?? "").trim();
  if (!proxyUrl) return undefined;
  return Deno.createHttpClient({ proxy: { url: proxyUrl } });
}

function flwFetch(
  url: string,
  init: RequestInit,
  proxyClient?: FlwProxyClient,
): Promise<Response> {
  const requestInit = proxyClient
    ? ({ ...init, client: proxyClient } as RequestInit)
    : init;
  return fetch(url, requestInit);
}

async function fetchFlutterwaveV4Token(
  clientId: string,
  clientSecret: string,
  proxyClient?: FlwProxyClient,
): Promise<string> {
  const formBody = new URLSearchParams({
    client_id: clientId,
    client_secret: clientSecret,
    grant_type: "client_credentials",
  });

  const tokenRes = await flwFetch(
    FLW_TOKEN_URL,
    {
      method: "POST",
      headers: {
        "Content-Type": "application/x-www-form-urlencoded",
        "Accept": "application/json",
      },
      body: formBody.toString(),
    },
    proxyClient,
  );

  const rawTokenText = await tokenRes.text();
  let tokenJson: Record<string, unknown> | null = null;
  try {
    tokenJson = rawTokenText ? (JSON.parse(rawTokenText) as Record<string, unknown>) : null;
  } catch {
    tokenJson = null;
  }

  if (!tokenRes.ok) {
    throw new Error(
      `Flutterwave OAuth2 failed: ${extractFlutterwaveError(tokenJson, rawTokenText, tokenRes.status)}`,
    );
  }

  const accessToken = typeof tokenJson?.access_token === "string"
    ? tokenJson.access_token.trim()
    : "";
  if (!accessToken) {
    throw new Error("Flutterwave OAuth2 response did not include an access_token.");
  }
  return accessToken;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: buildCorsHeaders(req) });
  }

  if (req.method !== "POST") {
    return jsonResponse(req, 405, { status: "error", error: "Method not allowed." });
  }

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader?.startsWith("Bearer ")) {
      return jsonResponse(req, 401, {
        status: "error",
        error: "Unauthorized: Missing bearer token.",
      });
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    const flwClientId = (Deno.env.get("FLW_CLIENT_ID") ?? "").trim();
    const flwClientSecret = (Deno.env.get("FLW_CLIENT_SECRET") ?? "").trim();
    const flwSecretKey = (Deno.env.get("FLW_SECRET_KEY") ?? "").trim();
    const useV4 = Boolean(flwClientId && flwClientSecret);
    const flwConfig = resolveFlwConfig();
    const flwV4BaseUrl = flwConfig.baseUrl;
    const flwV3BaseUrl = "https://api.flutterwave.com/v3";
    const flwCallbackUrl = (Deno.env.get("FLW_TRANSFER_CALLBACK_URL") ?? `${supabaseUrl.replace(/\/+$/, "")}/functions/v1/flutterwave-webhook`).trim();

    if (!supabaseUrl || !supabaseServiceKey) {
      return jsonResponse(req, 500, {
        status: "error",
        error: "Supabase server environment is not configured.",
      });
    }

    // 1. Authenticate caller strictly via user JWT
    const supabaseAuth = createClient(supabaseUrl, supabaseAnonKey || supabaseServiceKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userErr } = await supabaseAuth.auth.getUser();
    if (userErr || !userData?.user) {
      return jsonResponse(req, 401, {
        status: "error",
        error: "Invalid or expired session token. Please sign in again.",
      });
    }

    // Dedicated admin client with service_role (never overridden with user Authorization header)
    const supabaseAdmin = createClient(supabaseUrl, supabaseServiceKey);

    const userId = userData.user.id;
    const body = await req.json();
    const amount = Number((Number(body?.amount ?? body?.amount_ngn ?? 0)).toFixed(2));
    const bankCode = String(body?.bank_code ?? "").trim();
    const bankName = String(body?.bank_name ?? "").trim();
    const accountNumber = String(body?.account_number ?? "").trim();
    const accountName = String(body?.account_name ?? "").trim();
    const narration = body?.narration != null ? String(body.narration).trim() : null;
    const idempotencyKey = String(body?.idempotency_key ?? crypto.randomUUID()).trim();
    const pinVerified = Boolean(body?.pin_or_biometric_verified);

    if (!Number.isFinite(amount) || amount < 100) {
      return jsonResponse(req, 400, {
        status: "error",
        error: "Minimum bank transfer amount is ₦100.00.",
      });
    }
    if (!bankCode || !bankName) {
      return jsonResponse(req, 400, {
        status: "error",
        error: "Please select a valid destination bank.",
      });
    }
    if (!accountNumber || accountNumber.length !== 10 || !/^\d{10}$/.test(accountNumber)) {
      return jsonResponse(req, 400, {
        status: "error",
        error: "Account number must be a valid 10-digit NUBAN.",
      });
    }
    if (!accountName) {
      return jsonResponse(req, 400, {
        status: "error",
        error: "Please provide the verified recipient account name.",
      });
    }
    if (!pinVerified) {
      return jsonResponse(req, 403, {
        status: "error",
        error: "Transfer must be authorized via Transaction PIN or Biometrics.",
      });
    }

    // Verify user has a Transaction PIN configured when security profile exists
    const { data: profileRow } = await supabaseAdmin
      .from("profiles")
      .select("has_transaction_pin")
      .eq("user_id", userId)
      .maybeSingle();

    if (profileRow && profileRow.has_transaction_pin === false) {
      return jsonResponse(req, 403, {
        status: "error",
        error: "Please create your 4-digit Transaction PIN before making bank transfers.",
      });
    }

    if (!useV4 && !flwSecretKey) {
      return jsonResponse(req, 503, {
        status: "error",
        error: "Bank transfer gateway is not configured: FLW_CLIENT_ID / FLW_CLIENT_SECRET (or FLW_SECRET_KEY) is missing.",
      });
    }

    // Fee schedule: ₦10.00 for transfers <= ₦5,000, else ₦25.00
    const transferFee = amount <= 5000 ? 10.00 : 25.00;
    const totalDebit = Number((amount + transferFee).toFixed(2));
    const generatedRef = "RP-BK-" + crypto.randomUUID().replace(/-/g, "").substring(0, 12).toUpperCase();

    // 2. Atomically lock wallet, debit (amount + fee), and record PENDING ledger entry
    let journalId = "";
    let reference = generatedRef;
    let newBalance = 0;

    const { data: debitRpcData, error: debitRpcErr } = await supabaseAdmin.rpc(
      "debit_wallet_for_bank_transfer",
      {
        p_user_id: userId,
        p_amount: amount,
        p_fee: transferFee,
        p_bank_code: bankCode,
        p_bank_name: bankName,
        p_account_number: accountNumber,
        p_account_name: accountName,
        p_narration: narration,
        p_idempotency_key: idempotencyKey,
        p_reference: generatedRef,
      },
    );

    if (debitRpcErr) {
      const msg = debitRpcErr.message || "Unable to debit wallet for bank transfer.";
      const isMissingRpc = msg.includes("PGRST202") || msg.includes("Could not find the function");

      if (!isMissingRpc) {
        return jsonResponse(req, 400, {
          status: "error",
          error: msg.replace(/^INSUFFICIENT_FUNDS:\s*/i, ""),
        });
      }

      // Fallback path when migration 20261127040000 hasn't been applied yet (still uses service_role)
      const { data: existingJournal } = await supabaseAdmin
        .from("journal_entries")
        .select("*")
        .eq("initiator_user_id", userId)
        .eq("idempotency_key", idempotencyKey)
        .maybeSingle();

      if (existingJournal) {
        const { data: walletData } = await supabaseAdmin
          .from("wallet_accounts")
          .select("available_balance, settled_balance")
          .eq("user_id", userId)
          .eq("currency", "NGN")
          .maybeSingle();

        const existingStatus = String((existingJournal.metadata as Record<string, unknown> | null)?.status ?? "PENDING");
        if (existingStatus === "FAILED_REFUNDED") {
          return jsonResponse(req, 400, {
            status: "error",
            error: String((existingJournal.metadata as Record<string, unknown> | null)?.failure_reason ?? "Previous attempt failed and was refunded."),
          });
        }

        return jsonResponse(req, 200, {
          status: "success",
          journal_id: existingJournal.id,
          reference: existingJournal.reference,
          flw_transfer_id: (existingJournal.metadata as Record<string, unknown> | null)?.flw_transfer_id ?? null,
          flw_status: existingStatus,
          amount_transferred: amount,
          fee_charged: transferFee,
          total_debited: totalDebit,
          new_settled_balance: Number(walletData?.available_balance ?? 0.00),
          new_available_balance: Number(walletData?.available_balance ?? 0.00),
        });
      }

      const { data: wallet, error: walletErr } = await supabaseAdmin
        .from("wallet_accounts")
        .select("*")
        .eq("user_id", userId)
        .eq("currency", "NGN")
        .maybeSingle();

      if (walletErr || !wallet) {
        return jsonResponse(req, 400, {
          status: "error",
          error: walletErr?.message ?? "NGN wallet account not found.",
        });
      }

      const availableBal = Number(wallet.available_balance ?? 0);
      if (availableBal < totalDebit) {
        return jsonResponse(req, 400, {
          status: "error",
          error: `Insufficient wallet balance for this transfer. Available: ₦${availableBal.toFixed(2)}, Required: ₦${totalDebit.toFixed(2)} (Amount: ₦${amount.toFixed(2)} + Fee: ₦${transferFee.toFixed(2)})`,
        });
      }

      newBalance = Number((availableBal - totalDebit).toFixed(2));
      const newSettled = Number(Math.max(Number(wallet.settled_balance ?? availableBal) - totalDebit, 0).toFixed(2));

      const { error: updateErr } = await supabaseAdmin
        .from("wallet_accounts")
        .update({
          available_balance: newBalance,
          settled_balance: newSettled,
          updated_at: new Date().toISOString(),
        })
        .eq("id", wallet.id)
        .gte("available_balance", totalDebit);

      if (updateErr) {
        return jsonResponse(req, 400, {
          status: "error",
          error: `Failed to debit wallet: ${updateErr.message}`,
        });
      }

      const { data: journalData, error: journalErr } = await supabaseAdmin
        .from("journal_entries")
        .insert({
          reference: generatedRef,
          operation: "BANK_TRANSFER",
          currency: "NGN",
          narration: narration || `Transfer to ${accountName} (${accountNumber} - ${bankName})`,
          idempotency_key: idempotencyKey,
          initiator_user_id: userId,
          fee_amount: transferFee,
          metadata: {
            status: "PENDING",
            bank_code: bankCode,
            bank_name: bankName,
            account_number: accountNumber,
            account_name: accountName,
            amount,
            fee: transferFee,
            total_debit: totalDebit,
          },
        })
        .select("id")
        .single();

      if (journalErr || !journalData) {
        await supabaseAdmin
          .from("wallet_accounts")
          .update({
            available_balance: wallet.available_balance,
            settled_balance: wallet.settled_balance,
            updated_at: new Date().toISOString(),
          })
          .eq("id", wallet.id);

        return jsonResponse(req, 400, {
          status: "error",
          error: `Failed to record transaction journal: ${journalErr?.message ?? "Unknown database error"}`,
        });
      }

      journalId = journalData.id;
      reference = generatedRef;

      await supabaseAdmin.from("ledger_entries").insert({
        journal_id: journalId,
        account_id: wallet.id,
        user_id: userId,
        direction: "DEBIT",
        amount: totalDebit,
        balance_after: newBalance,
        currency: "NGN",
        narration: `PENDING: Bank Transfer to ${accountName} (${bankName} • ${accountNumber})`,
        reference,
      });
    } else {
      const debitObj = debitRpcData as Record<string, unknown>;
      if (debitObj.already_processed === true) {
        const existingStatus = String(debitObj.transfer_status ?? "PENDING");
        if (existingStatus === "FAILED_REFUNDED") {
          return jsonResponse(req, 400, {
            status: "error",
            error: "This transfer attempt failed earlier and funds were already refunded. Please initiate a new transfer.",
          });
        }
        return jsonResponse(req, 200, {
          status: "success",
          journal_id: debitObj.journal_id,
          reference: debitObj.reference,
          flw_transfer_id: debitObj.flw_transfer_id ?? null,
          flw_status: existingStatus,
          amount_transferred: Number(debitObj.amount_transferred ?? amount),
          fee_charged: Number(debitObj.fee_charged ?? transferFee),
          total_debited: Number(debitObj.total_debited ?? totalDebit),
          new_settled_balance: Number(debitObj.new_available_balance ?? 0),
          new_available_balance: Number(debitObj.new_available_balance ?? 0),
        });
      }

      journalId = String(debitObj.journal_id ?? "");
      reference = String(debitObj.reference ?? generatedRef);
      newBalance = Number(debitObj.new_available_balance ?? 0);
    }

    // 3. Call Flutterwave Transfers API (v4 Direct Transfers preferred; v3 fallback only if v4 OAuth secrets absent)
    let flwSuccess = false;
    let flwTransferId: string | null = null;
    let flwStatus = "PENDING";
    let flwErrorMessage = "";

    const proxyClient = createFlwProxyClient();
    try {
      let flwRes: Response;
      if (useV4) {
        const flwAccessToken = await fetchFlutterwaveV4Token(
          flwClientId,
          flwClientSecret,
          proxyClient,
        );
        const traceId = crypto.randomUUID();
        const safeNarration = (narration || `RimontPay Transfer to ${accountName}`)
          .trim()
          .slice(0, 180);
        const recipientName = splitRecipientName(accountName);

        const v4Payload: Record<string, unknown> = {
          action: "instant",
          type: "bank",
          reference,
          narration: safeNarration,
          payment_instruction: {
            source_currency: "NGN",
            destination_currency: "NGN",
            amount: {
              value: amount,
              applies_to: "source_currency",
            },
            recipient: {
              name: recipientName,
              bank: {
                account_number: accountNumber,
                code: bankCode,
              },
            },
          },
        };
        if (flwCallbackUrl.startsWith("https://")) {
          v4Payload.callback_url = flwCallbackUrl;
        }

        flwRes = await flwFetch(
          `${flwV4BaseUrl}/direct-transfers`,
          {
            method: "POST",
            headers: {
              "Authorization": `Bearer ${flwAccessToken}`,
              "Content-Type": "application/json",
              "Accept": "application/json",
              "X-Trace-Id": traceId,
              "X-Idempotency-Key": idempotencyKey,
            },
            body: JSON.stringify(v4Payload),
          },
          proxyClient,
        );
      } else {
        const flwPayload: Record<string, unknown> = {
          account_bank: bankCode,
          account_number: accountNumber,
          amount: amount,
          currency: "NGN",
          narration: narration || `RimontPay Transfer to ${accountName}`,
          reference: reference,
        };
        if (flwCallbackUrl.startsWith("https://")) {
          flwPayload.callback_url = flwCallbackUrl;
        }

        flwRes = await flwFetch(
          `${flwV3BaseUrl}/transfers`,
          {
            method: "POST",
            headers: {
              "Authorization": `Bearer ${flwSecretKey}`,
              "Content-Type": "application/json",
            },
            body: JSON.stringify(flwPayload),
          },
          proxyClient,
        );
      }

      const rawFlwText = await flwRes.text();
      let flwData: Record<string, unknown> | null = null;
      try {
        flwData = rawFlwText ? (JSON.parse(rawFlwText) as Record<string, unknown>) : null;
      } catch {
        flwData = null;
      }

      const normalizedStatus = typeof flwData?.status === "string"
        ? flwData.status.trim().toLowerCase()
        : "";
      const dataObj = flwData?.data && typeof flwData.data === "object"
        ? (flwData.data as Record<string, unknown>)
        : null;

      if (
        flwRes.ok &&
        (normalizedStatus === "success" ||
          normalizedStatus === "succeeded" ||
          normalizedStatus === "pending")
      ) {
        flwSuccess = true;
        flwTransferId = dataObj?.id != null ? String(dataObj.id) : null;
        flwStatus = typeof dataObj?.status === "string" && dataObj.status.trim().length > 0
          ? dataObj.status.trim().toUpperCase()
          : normalizedStatus.toUpperCase();
      } else {
        flwErrorMessage = extractFlutterwaveError(flwData, rawFlwText, flwRes.status);
      }
    } catch (netErr) {
      flwErrorMessage = `Flutterwave gateway error: ${netErr instanceof Error ? netErr.message : String(netErr)}`;
    } finally {
      proxyClient?.close();
    }

    // 4. On Flutterwave failure -> immediately reverse/refund (amount + transfer_fee) and return exact error
    if (!flwSuccess) {
      let refundedBalance = newBalance + totalDebit;

      const { data: refundData, error: refundRpcErr } = await supabaseAdmin.rpc(
        "refund_bank_transfer",
        {
          p_journal_id: journalId,
          p_user_id: userId,
          p_refund_amount: totalDebit,
          p_reference: reference,
          p_reason: flwErrorMessage,
        },
      );

      if (refundRpcErr) {
        // Fallback refund if RPC is unavailable
        const { data: currentWallet } = await supabaseAdmin
          .from("wallet_accounts")
          .select("id, available_balance, settled_balance")
          .eq("user_id", userId)
          .eq("currency", "NGN")
          .maybeSingle();

        if (currentWallet) {
          refundedBalance = Number((Number(currentWallet.available_balance) + totalDebit).toFixed(2));
          const refundedSettled = Number((Number(currentWallet.settled_balance) + totalDebit).toFixed(2));

          await supabaseAdmin
            .from("wallet_accounts")
            .update({
              available_balance: refundedBalance,
              settled_balance: refundedSettled,
              updated_at: new Date().toISOString(),
            })
            .eq("id", currentWallet.id);

          await supabaseAdmin.from("ledger_entries").insert({
            journal_id: journalId,
            account_id: currentWallet.id,
            user_id: userId,
            direction: "CREDIT",
            amount: totalDebit,
            balance_after: refundedBalance,
            currency: "NGN",
            narration: `REFUND: Bank transfer failed - ${flwErrorMessage}`,
            reference: `${reference}-REV`,
          });
        }
      } else if (refundData && typeof refundData === "object") {
        refundedBalance = Number((refundData as Record<string, unknown>).new_available_balance ?? refundedBalance);
      }

      return jsonResponse(req, 400, {
        status: "error",
        error: `${flwErrorMessage} (₦${totalDebit.toFixed(2)} refunded to your wallet)`,
        flw_error: flwErrorMessage,
        refunded: true,
        new_settled_balance: refundedBalance,
        new_available_balance: refundedBalance,
      });
    }

    // 5. Finalize successful payout metadata
    const { error: finalizeErr } = await supabaseAdmin.rpc("finalize_bank_transfer_success", {
      p_journal_id: journalId,
      p_flw_transfer_id: flwTransferId,
      p_flw_status: flwStatus,
    });
    if (finalizeErr) {
      await supabaseAdmin
        .from("journal_entries")
        .update({
          metadata: {
            status: flwStatus,
            flw_transfer_id: flwTransferId,
            flw_status: flwStatus,
            bank_code: bankCode,
            bank_name: bankName,
            account_number: accountNumber,
            account_name: accountName,
            amount,
            fee: transferFee,
            total_debit: totalDebit,
          },
        })
        .eq("id", journalId);
    }

    return jsonResponse(req, 200, {
      status: "success",
      journal_id: journalId,
      reference,
      flw_transfer_id: flwTransferId,
      flw_status: flwStatus,
      amount_transferred: amount,
      fee_charged: transferFee,
      total_debited: totalDebit,
      new_settled_balance: newBalance,
      new_available_balance: newBalance,
    });
  } catch (err) {
    return jsonResponse(req, 500, {
      status: "error",
      error: err instanceof Error ? err.message : String(err),
    });
  }
});
