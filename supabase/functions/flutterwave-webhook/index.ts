import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, verif-hash, flutterwave-signature",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function jsonResponse(
  status: number,
  body: Record<string, unknown>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json",
    },
  });
}

function timingSafeEqual(a: string, b: string): boolean {
  const encoder = new TextEncoder();
  const aBytes = encoder.encode(a);
  const bBytes = encoder.encode(b);
  if (aBytes.length !== bBytes.length) {
    return false;
  }
  let diff = 0;
  for (let i = 0; i < aBytes.length; i++) {
    diff |= aBytes[i] ^ bBytes[i];
  }
  return diff === 0;
}

async function verifyFlutterwaveWebhookSignature(
  req: Request,
  rawBody: string,
  secretHash: string,
): Promise<boolean> {
  // 1. Standard Flutterwave verif-hash header (exact secret comparison)
  const verifHash = (req.headers.get("verif-hash") ?? "").trim();
  if (verifHash) {
    return timingSafeEqual(verifHash, secretHash);
  }

  // 2. Flutterwave v4 HMAC-SHA256 signature header (flutterwave-signature)
  const flwSignature = (req.headers.get("flutterwave-signature") ?? "").trim();
  if (!flwSignature) {
    return false;
  }

  const encoder = new TextEncoder();
  const cryptoKey = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secretHash),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const digestBuffer = await crypto.subtle.sign(
    "HMAC",
    cryptoKey,
    encoder.encode(rawBody),
  );
  const digestBytes = new Uint8Array(digestBuffer);

  const expectedBase64 = btoa(String.fromCharCode(...digestBytes));
  const expectedHex = Array.from(digestBytes)
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");

  return (
    timingSafeEqual(flwSignature, expectedBase64) ||
    timingSafeEqual(flwSignature.toLowerCase(), expectedHex)
  );
}

function isSuccessTransferStatus(status: string, eventType: string): boolean {
  if (
    status === "SUCCESSFUL" ||
    status === "SUCCESS" ||
    status === "SUCCEEDED" ||
    status === "COMPLETED"
  ) {
    return true;
  }
  return eventType === "transfer.success";
}

function isFailedTransferStatus(status: string, eventType: string): boolean {
  if (
    status === "FAILED" ||
    status === "FAIL" ||
    status === "REJECTED" ||
    status === "REVERSED" ||
    status === "CANCELLED" ||
    status === "ERROR"
  ) {
    return true;
  }
  return eventType === "transfer.failed";
}

function extractFailureReason(
  dataObj: Record<string, unknown> | null,
  payload: Record<string, unknown>,
): string {
  const nestedError = dataObj?.error && typeof dataObj.error === "object"
    ? (dataObj.error as Record<string, unknown>)
    : null;

  const candidates = [
    dataObj?.complete_message,
    dataObj?.failure_reason,
    dataObj?.reason,
    dataObj?.processor_response,
    nestedError?.message,
    dataObj?.message,
    payload.message,
  ];

  for (const candidate of candidates) {
    if (typeof candidate === "string" && candidate.trim().length > 0) {
      return candidate.trim().slice(0, 220);
    }
  }
  return "Flutterwave rejected bank transfer asynchronously";
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { status: 200, headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse(405, {
      status: "error",
      error: "Method not allowed. Use POST.",
    });
  }

  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    const flwSecretHash = (Deno.env.get("FLW_SECRET_HASH") ?? "").trim();

    if (!supabaseUrl || !supabaseServiceKey) {
      return jsonResponse(500, {
        status: "error",
        error: "Supabase server environment variables are not configured.",
      });
    }
    if (!flwSecretHash) {
      return jsonResponse(500, {
        status: "error",
        error: "Webhook secret FLW_SECRET_HASH is not configured.",
      });
    }

    const rawBody = await req.text();

    // 1. Verify webhook signature (verif-hash / flutterwave-signature vs FLW_SECRET_HASH)
    const signatureValid = await verifyFlutterwaveWebhookSignature(
      req,
      rawBody,
      flwSecretHash,
    );
    if (!signatureValid) {
      return jsonResponse(401, {
        status: "error",
        error: "Unauthorized: Invalid Flutterwave webhook signature.",
      });
    }

    let payload: Record<string, unknown>;
    try {
      payload = (rawBody ? JSON.parse(rawBody) : {}) as Record<string, unknown>;
    } catch {
      return jsonResponse(400, {
        status: "error",
        error: "Invalid JSON webhook payload.",
      });
    }

    // 2. Parse transfer event details
    const eventType = String(payload?.event ?? payload?.type ?? "")
      .trim()
      .toLowerCase();
    const dataObj = payload?.data && typeof payload.data === "object"
      ? (payload.data as Record<string, unknown>)
      : null;

    const reference = String(dataObj?.reference ?? payload?.reference ?? "").trim();
    const isTransferEvent =
      eventType === "transfer.completed" ||
      eventType === "transfer.disburse" ||
      eventType.startsWith("transfer.") ||
      reference.startsWith("RP-BK-");

    if (!isTransferEvent) {
      return jsonResponse(200, {
        status: "ignored",
        event: eventType || null,
        message: "Non-transfer webhook event acknowledged.",
      });
    }

    if (!reference) {
      return jsonResponse(400, {
        status: "error",
        error: "Missing transfer reference in Flutterwave webhook payload.",
      });
    }

    const flwTransferId = dataObj?.id != null ? String(dataObj.id).trim() : null;
    const rawStatus = String(dataObj?.status ?? payload?.status ?? "")
      .trim()
      .toUpperCase();

    const succeeded = isSuccessTransferStatus(rawStatus, eventType);
    const failed = !succeeded && isFailedTransferStatus(rawStatus, eventType);

    if (!succeeded && !failed) {
      return jsonResponse(200, {
        status: "pending",
        reference,
        flw_transfer_id: flwTransferId,
        flw_status: rawStatus || "PENDING",
        message: "Transfer event is still pending; no ledger change required.",
      });
    }

    // 3. Look up matching journal_entries row using SUPABASE_SERVICE_ROLE_KEY
    const supabaseAdmin = createClient(supabaseUrl, supabaseServiceKey);

    const { data: journalRow, error: journalErr } = await supabaseAdmin
      .from("journal_entries")
      .select("id, reference, operation, initiator_user_id, fee_amount, metadata")
      .eq("reference", reference)
      .maybeSingle();

    if (journalErr) {
      return jsonResponse(500, {
        status: "error",
        error: `Failed to query journal_entries: ${journalErr.message}`,
      });
    }

    if (!journalRow) {
      return jsonResponse(404, {
        status: "error",
        error: `No journal entry found for transfer reference ${reference}.`,
      });
    }

    const metadata =
      journalRow.metadata && typeof journalRow.metadata === "object"
        ? (journalRow.metadata as Record<string, unknown>)
        : {};
    const currentStatus = String(metadata.status ?? "").trim().toUpperCase();

    // 4a. Handle SUCCESSFUL / SUCCEEDED transfer completion
    if (succeeded) {
      if (currentStatus === "FAILED_REFUNDED") {
        return jsonResponse(200, {
          status: "ignored",
          journal_id: journalRow.id,
          reference,
          message: "Journal entry was already refunded; ignoring late success webhook.",
        });
      }

      if (
        currentStatus === "SUCCESSFUL" ||
        currentStatus === "SUCCESS" ||
        currentStatus === "SUCCEEDED" ||
        currentStatus === "COMPLETED"
      ) {
        return jsonResponse(200, {
          status: "success",
          already_finalized: true,
          journal_id: journalRow.id,
          reference,
          flw_transfer_id: flwTransferId ?? metadata.flw_transfer_id ?? null,
          flw_status: currentStatus,
        });
      }

      const finalStatus = rawStatus || "SUCCESSFUL";
      const { error: finalizeErr } = await supabaseAdmin.rpc(
        "finalize_bank_transfer_success",
        {
          p_journal_id: journalRow.id,
          p_flw_transfer_id: flwTransferId,
          p_flw_status: finalStatus,
        },
      );

      if (finalizeErr) {
        const msg = finalizeErr.message || "Failed to finalize bank transfer.";
        const isMissingRpc =
          msg.includes("PGRST202") || msg.includes("Could not find the function");

        if (!isMissingRpc) {
          return jsonResponse(500, {
            status: "error",
            error: msg,
          });
        }

        await supabaseAdmin
          .from("journal_entries")
          .update({
            metadata: {
              ...metadata,
              status: finalStatus,
              flw_transfer_id: flwTransferId ?? metadata.flw_transfer_id ?? null,
              flw_status: finalStatus,
              settled_at: new Date().toISOString(),
            },
          })
          .eq("id", journalRow.id);
      }

      return jsonResponse(200, {
        status: "success",
        already_finalized: false,
        journal_id: journalRow.id,
        reference,
        flw_transfer_id: flwTransferId,
        flw_status: finalStatus,
      });
    }

    // 4b. Handle FAILED transfer -> idempotent refund to user's NGN wallet
    if (currentStatus === "FAILED_REFUNDED") {
      return jsonResponse(200, {
        status: "refunded",
        already_refunded: true,
        journal_id: journalRow.id,
        reference,
      });
    }

    const metaTotalDebit = Number(metadata.total_debit ?? NaN);
    const metaAmount = Number(metadata.amount ?? 0);
    const metaFee = Number(metadata.fee ?? journalRow.fee_amount ?? 0);
    let refundAmount = Number.isFinite(metaTotalDebit) && metaTotalDebit > 0
      ? Number(metaTotalDebit.toFixed(2))
      : Number((metaAmount + metaFee).toFixed(2));

    if (!Number.isFinite(refundAmount) || refundAmount <= 0) {
      const { data: debitEntry } = await supabaseAdmin
        .from("ledger_entries")
        .select("amount")
        .eq("journal_id", journalRow.id)
        .eq("direction", "DEBIT")
        .maybeSingle();
      refundAmount = Number(Number(debitEntry?.amount ?? 0).toFixed(2));
    }

    if (!Number.isFinite(refundAmount) || refundAmount <= 0) {
      return jsonResponse(400, {
        status: "error",
        error: `Unable to determine refundable total_debit for reference ${reference}.`,
      });
    }

    const userId = String(journalRow.initiator_user_id ?? "").trim();
    if (!userId) {
      return jsonResponse(400, {
        status: "error",
        error: `Missing initiator_user_id on journal entry ${journalRow.id}.`,
      });
    }

    const failureReason = extractFailureReason(dataObj, payload);

    const { data: refundRpcData, error: refundRpcErr } = await supabaseAdmin.rpc(
      "refund_bank_transfer",
      {
        p_journal_id: journalRow.id,
        p_user_id: userId,
        p_refund_amount: refundAmount,
        p_reference: journalRow.reference,
        p_reason: failureReason,
      },
    );

    if (refundRpcErr) {
      const msg = refundRpcErr.message || "Failed to execute refund_bank_transfer.";
      const isMissingRpc =
        msg.includes("PGRST202") || msg.includes("Could not find the function");

      if (!isMissingRpc) {
        return jsonResponse(500, {
          status: "error",
          error: msg,
        });
      }

      // Idempotent fallback if refund_bank_transfer RPC is not present yet
      const reversalRef = `${journalRow.reference}-REV`;
      const { data: existingReversal } = await supabaseAdmin
        .from("ledger_entries")
        .select("id, balance_after")
        .eq("journal_id", journalRow.id)
        .eq("reference", reversalRef)
        .eq("direction", "CREDIT")
        .maybeSingle();

      if (existingReversal) {
        return jsonResponse(200, {
          status: "refunded",
          already_refunded: true,
          journal_id: journalRow.id,
          reference,
          refunded_amount: refundAmount,
          new_available_balance: Number(existingReversal.balance_after ?? 0),
        });
      }

      const { data: walletRow, error: walletErr } = await supabaseAdmin
        .from("wallet_accounts")
        .select("id, available_balance, settled_balance")
        .eq("user_id", userId)
        .eq("currency", "NGN")
        .maybeSingle();

      if (walletErr || !walletRow) {
        return jsonResponse(500, {
          status: "error",
          error: walletErr?.message ?? `NGN wallet not found for user ${userId}.`,
        });
      }

      const newAvailable = Number(
        (Number(walletRow.available_balance ?? 0) + refundAmount).toFixed(2),
      );
      const newSettled = Number(
        (Number(walletRow.settled_balance ?? 0) + refundAmount).toFixed(2),
      );
      const nowIso = new Date().toISOString();

      const { error: walletUpdateErr } = await supabaseAdmin
        .from("wallet_accounts")
        .update({
          available_balance: newAvailable,
          settled_balance: newSettled,
          updated_at: nowIso,
        })
        .eq("id", walletRow.id);

      if (walletUpdateErr) {
        return jsonResponse(500, {
          status: "error",
          error: `Failed to credit wallet refund: ${walletUpdateErr.message}`,
        });
      }

      await supabaseAdmin
        .from("journal_entries")
        .update({
          metadata: {
            ...metadata,
            status: "FAILED_REFUNDED",
            flw_transfer_id: flwTransferId ?? metadata.flw_transfer_id ?? null,
            flw_status: rawStatus || "FAILED",
            failure_reason: failureReason,
            refunded_at: nowIso,
          },
        })
        .eq("id", journalRow.id);

      await supabaseAdmin.from("ledger_entries").insert({
        journal_id: journalRow.id,
        account_id: walletRow.id,
        user_id: userId,
        direction: "CREDIT",
        amount: refundAmount,
        balance_after: newAvailable,
        currency: "NGN",
        narration: `REFUND: Bank transfer failed - ${failureReason}`,
        reference: reversalRef,
        created_at: nowIso,
      });

      return jsonResponse(200, {
        status: "refunded",
        already_refunded: false,
        journal_id: journalRow.id,
        reference,
        flw_transfer_id: flwTransferId,
        refunded_amount: refundAmount,
        new_available_balance: newAvailable,
        new_settled_balance: newSettled,
        reason: failureReason,
      });
    }

    const rpcObj =
      refundRpcData && typeof refundRpcData === "object"
        ? (refundRpcData as Record<string, unknown>)
        : {};

    return jsonResponse(200, {
      status: "refunded",
      already_refunded: Boolean(rpcObj.already_refunded),
      journal_id: journalRow.id,
      reference,
      flw_transfer_id: flwTransferId,
      refunded_amount: refundAmount,
      new_available_balance: Number(rpcObj.new_available_balance ?? 0),
      new_settled_balance: Number(rpcObj.new_settled_balance ?? 0),
      reason: failureReason,
    });
  } catch (err) {
    return jsonResponse(500, {
      status: "error",
      error: err instanceof Error ? err.message : String(err),
    });
  }
});
