import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-idempotency-key",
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

type BillCategory = "AIRTIME" | "DATA" | "ELECTRICITY" | "CABLE";

const CONVENIENCE_FEE_NGN = 100.00;

function inferBillCategory(rawCategory: string, serviceId: string): BillCategory {
  const cat = rawCategory.trim().toUpperCase();
  const sid = serviceId.trim().toLowerCase();

  if (cat === "ELECTRICITY" || cat === "POWER" || sid.endsWith("-electric")) {
    return "ELECTRICITY";
  }
  if (
    cat === "CABLE" ||
    cat === "CABLE_TV" ||
    cat === "TV" ||
    sid === "dstv" ||
    sid === "gotv" ||
    sid === "startimes" ||
    sid === "showmax"
  ) {
    return "CABLE";
  }
  if (cat === "DATA" || sid.endsWith("-data")) {
    return "DATA";
  }
  return "AIRTIME";
}

function resolveServiceId(rawServiceId: string, category: BillCategory): string {
  const s = rawServiceId.trim().toLowerCase();
  if (!s) return "";

  if (category === "AIRTIME") {
    if (s.includes("mtn")) return "mtn";
    if (s.includes("airtel")) return "airtel";
    if (s.includes("glo")) return "glo";
    if (s.includes("9mobile") || s.includes("etisalat")) return "etisalat";
    return s;
  }

  if (category === "DATA") {
    if (s.endsWith("-data")) return s;
    if (s.includes("mtn")) return "mtn-data";
    if (s.includes("airtel")) return "airtel-data";
    if (s.includes("glo")) return "glo-data";
    if (s.includes("9mobile") || s.includes("etisalat")) return "etisalat-data";
    return s;
  }

  if (category === "CABLE") {
    if (s.includes("dstv")) return "dstv";
    if (s.includes("gotv")) return "gotv";
    if (s.includes("startimes")) return "startimes";
    if (s.includes("showmax")) return "showmax";
    return s;
  }

  // ELECTRICITY
  if (s.endsWith("-electric")) return s;
  if (s.includes("ikeja") || s.includes("ikedc")) return "ikeja-electric";
  if (s.includes("eko") || s.includes("ekedc")) return "eko-electric";
  if (s.includes("abuja") || s.includes("aedc")) return "abuja-electric";
  if (s.includes("kano") || s.includes("kedco")) return "kano-electric";
  if (s.includes("ibadan") || s.includes("ibedc")) return "ibadan-electric";
  if (s.includes("port harcourt") || s.includes("portharcourt") || s.includes("phed")) return "portharcourt-electric";
  if (s.includes("jos") || s.includes("jed")) return "jos-electric";
  if (s.includes("kaduna") || s.includes("kaedco")) return "kaduna-electric";
  if (s.includes("enugu") || s.includes("eedc")) return "enugu-electric";
  if (s.includes("benin") || s.includes("bedc")) return "benin-electric";
  if (s.includes("yola") || s.includes("yedc")) return "yola-electric";
  if (s.includes("aba") || s.includes("abapower")) return "aba-electric";
  return s;
}

/**
 * Generates a VTpass-compliant request_id:
 * First 12 characters MUST be current Africa/Lagos timestamp YYYYMMDDHHII,
 * followed by a random alphanumeric suffix.
 */
function generateVtpassRequestId(): string {
  const formatter = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Africa/Lagos",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  });

  const parts = formatter.formatToParts(new Date());
  const map: Record<string, string> = {};
  for (const p of parts) {
    if (p.type !== "literal") {
      map[p.type] = p.value;
    }
  }

  const year = map.year ?? "2026";
  const month = map.month ?? "01";
  const day = map.day ?? "01";
  const hour = (map.hour === "24" ? "00" : map.hour) ?? "00";
  const minute = map.minute ?? "00";

  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
  const randomBytes = new Uint8Array(10);
  crypto.getRandomValues(randomBytes);
  let suffix = "";
  for (let i = 0; i < randomBytes.length; i++) {
    suffix += alphabet[randomBytes[i] % alphabet.length];
  }

  return `${year}${month}${day}${hour}${minute}RP${suffix}`;
}

function extractVtpassError(
  vtpassJson: Record<string, unknown> | null,
  rawText: string,
  httpStatus: number,
): string {
  if (vtpassJson) {
    const contentObj = vtpassJson.content && typeof vtpassJson.content === "object"
      ? (vtpassJson.content as Record<string, unknown>)
      : null;

    const candidates = [
      contentObj?.error,
      vtpassJson.response_description,
      vtpassJson.message,
      vtpassJson.error,
      contentObj?.message,
    ];

    for (const candidate of candidates) {
      if (typeof candidate === "string" && candidate.trim().length > 0) {
        const cleaned = candidate.trim();
        if (cleaned !== "000") {
          return cleaned;
        }
      }
    }
  }

  const trimmedRaw = rawText.trim();
  if (trimmedRaw.length > 0 && trimmedRaw.length <= 280) {
    return trimmedRaw;
  }
  return `VTpass gateway rejected request (HTTP ${httpStatus}).`;
}

function extractElectricityToken(
  vtpassJson: Record<string, unknown> | null,
): { purchasedCode: string | null; cleanToken: string | null; units: string | null } {
  if (!vtpassJson) {
    return { purchasedCode: null, cleanToken: null, units: null };
  }
  const contentObj = vtpassJson.content && typeof vtpassJson.content === "object"
    ? (vtpassJson.content as Record<string, unknown>)
    : null;
  const txObj = contentObj?.transactions && typeof contentObj.transactions === "object"
    ? (contentObj.transactions as Record<string, unknown>)
    : null;

  const rawCandidates = [
    vtpassJson.purchased_code,
    vtpassJson.token,
    vtpassJson.mainToken,
    vtpassJson.Token,
    txObj?.purchased_code,
    contentObj?.purchased_code,
  ];

  let purchasedCode: string | null = null;
  for (const cand of rawCandidates) {
    if (typeof cand === "string" && cand.trim().length > 0) {
      purchasedCode = cand.trim();
      break;
    }
  }

  let cleanToken: string | null = null;
  if (purchasedCode) {
    const stripped = purchasedCode.replace(/^token\s*:\s*/i, "").trim();
    cleanToken = stripped.length > 0 ? stripped : purchasedCode;
  }

  const unitCandidates = [
    vtpassJson.units,
    vtpassJson.mainTokenUnits,
    vtpassJson.Units,
    txObj?.units,
  ];
  let units: string | null = null;
  for (const cand of unitCandidates) {
    if ((typeof cand === "string" || typeof cand === "number") && String(cand).trim().length > 0) {
      units = String(cand).trim();
      break;
    }
  }

  return { purchasedCode, cleanToken, units };
}

function normalizePhoneForVtpass(rawPhone: string): string {
  const digits = rawPhone.replace(/\D/g, "");
  if (digits.startsWith("234") && digits.length === 13) {
    return `0${digits.slice(3)}`;
  }
  if (digits.length === 10 && /^[789][01]/.test(digits)) {
    return `0${digits}`;
  }
  return digits;
}

function safeJsonParse(raw: string): Record<string, unknown> | null {
  try {
    return raw ? (JSON.parse(raw) as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

async function refundVtpassDebit(
  supabaseAdmin: ReturnType<typeof createClient>,
  params: {
    journalId: string;
    userId: string;
    refundAmount: number;
    reference: string;
    reason: string;
    vtpassCode?: string | null;
    vtpassStatus?: string | null;
    existingMetadata?: Record<string, unknown>;
  },
): Promise<{ newAvailableBalance: number; newSettledBalance: number }> {
  const {
    journalId,
    userId,
    refundAmount,
    reference,
    reason,
    vtpassCode = null,
    vtpassStatus = "FAILED",
    existingMetadata = {},
  } = params;

  const reversalRef = `${reference}-REV`;

  const { data: existingReversal } = await supabaseAdmin
    .from("ledger_entries")
    .select("id, balance_after")
    .eq("journal_id", journalId)
    .eq("reference", reversalRef)
    .eq("direction", "CREDIT")
    .maybeSingle();

  const { data: walletRow } = await supabaseAdmin
    .from("wallet_accounts")
    .select("id, available_balance, settled_balance")
    .eq("user_id", userId)
    .eq("currency", "NGN")
    .maybeSingle();

  if (existingReversal) {
    return {
      newAvailableBalance: Number(walletRow?.available_balance ?? existingReversal.balance_after ?? 0),
      newSettledBalance: Number(walletRow?.settled_balance ?? walletRow?.available_balance ?? 0),
    };
  }

  let newAvailable = Number(walletRow?.available_balance ?? 0);
  let newSettled = Number(walletRow?.settled_balance ?? 0);
  const nowIso = new Date().toISOString();

  if (walletRow) {
    newAvailable = Number((newAvailable + refundAmount).toFixed(2));
    newSettled = Number((newSettled + refundAmount).toFixed(2));

    await supabaseAdmin
      .from("wallet_accounts")
      .update({
        available_balance: newAvailable,
        settled_balance: newSettled,
        updated_at: nowIso,
      })
      .eq("id", walletRow.id);

    await supabaseAdmin.from("ledger_entries").insert({
      journal_id: journalId,
      account_id: walletRow.id,
      user_id: userId,
      direction: "CREDIT",
      amount: refundAmount,
      balance_after: newAvailable,
      currency: "NGN",
      narration: `REFUND: Bill payment failed - ${reason.slice(0, 180)}`,
      reference: reversalRef,
      created_at: nowIso,
    });
  }

  await supabaseAdmin
    .from("journal_entries")
    .update({
      metadata: {
        ...existingMetadata,
        status: "FAILED_REFUNDED",
        vtpass_code: vtpassCode,
        vtpass_status: vtpassStatus,
        failure_reason: reason.slice(0, 220),
        refunded_at: nowIso,
      },
    })
    .eq("id", journalId);

  return {
    newAvailableBalance: newAvailable,
    newSettledBalance: newSettled,
  };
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
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const supabaseServiceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    const vtpassApiKey = (Deno.env.get("VTPASS_API_KEY") ?? "").trim();
    const vtpassPublicKey = (Deno.env.get("VTPASS_PUBLIC_KEY") ?? "").trim();
    const vtpassSecretKey = (Deno.env.get("VTPASS_SECRET_KEY") ?? "").trim();
    const vtpassBaseUrl = (Deno.env.get("VTPASS_BASE_URL") ?? "https://sandbox.vtpass.com/api")
      .trim()
      .replace(/\/+$/, "");

    if (!supabaseUrl || !supabaseServiceKey) {
      return jsonResponse(500, {
        status: "error",
        error: "Supabase server environment is not configured.",
      });
    }

    if (!vtpassApiKey || !vtpassBaseUrl) {
      return jsonResponse(503, {
        status: "error",
        error: "VTpass credentials (VTPASS_API_KEY / VTPASS_BASE_URL) are not configured.",
      });
    }

    let body: Record<string, unknown>;
    try {
      body = (await req.json()) as Record<string, unknown>;
    } catch {
      return jsonResponse(400, {
        status: "error",
        error: "Invalid JSON request body.",
      });
    }

    const action = String(body?.action ?? "").trim().toLowerCase();
    if (!["variations", "verify", "pay"].includes(action)) {
      return jsonResponse(400, {
        status: "error",
        error: "Unsupported action. Use 'variations', 'verify', or 'pay'.",
      });
    }

    // ------------------------------------------------------------------
    // ACTION 1: Fetch Live Service Variations (Data / Cable / Electricity)
    // ------------------------------------------------------------------
    if (action === "variations") {
      if (!vtpassPublicKey) {
        return jsonResponse(503, {
          status: "error",
          error: "VTpass VTPASS_PUBLIC_KEY is not configured.",
        });
      }

      const rawCategory = String(body?.bill_type ?? body?.product_type ?? "");
      const rawService = String(
        body?.serviceID ?? body?.service_id ?? body?.network ?? body?.provider ?? "",
      );
      const inferredCategory = inferBillCategory(rawCategory, rawService);
      const serviceID = resolveServiceId(rawService, inferredCategory);

      if (!serviceID) {
        return jsonResponse(400, {
          status: "error",
          error: "serviceID is required to fetch VTpass variations.",
        });
      }

      const url = `${vtpassBaseUrl}/service-variations?serviceID=${encodeURIComponent(serviceID)}`;
      const vtpassRes = await fetch(url, {
        method: "GET",
        headers: {
          "api-key": vtpassApiKey,
          "public-key": vtpassPublicKey,
          "Accept": "application/json",
        },
      });

      const rawText = await vtpassRes.text();
      const vtpassJson = safeJsonParse(rawText);
      const contentObj = vtpassJson?.content && typeof vtpassJson.content === "object"
        ? (vtpassJson.content as Record<string, unknown>)
        : null;

      // VTpass returns either `variations` or `varations`
      const rawList = Array.isArray(contentObj?.variations)
        ? contentObj.variations
        : Array.isArray(contentObj?.varations)
          ? contentObj.varations
          : [];

      if (!vtpassRes.ok || (rawList.length === 0 && String(vtpassJson?.code ?? vtpassJson?.response_description ?? "") !== "000")) {
        return jsonResponse(400, {
          status: "error",
          error: extractVtpassError(vtpassJson, rawText, vtpassRes.status),
        });
      }

      const variations = rawList
        .map((item) => {
          const obj = item && typeof item === "object" ? (item as Record<string, unknown>) : {};
          const code = String(obj.variation_code ?? "").trim();
          const name = String(obj.name ?? "").trim();
          const amount = Number(obj.variation_amount ?? obj.amount ?? 0);
          const fixedPrice = String(obj.fixedPrice ?? obj.fixed_price ?? "Yes");
          return {
            variation_code: code,
            name,
            amount: Number.isFinite(amount) ? amount : 0,
            variation_amount: Number.isFinite(amount) ? amount : 0,
            fixedPrice,
          };
        })
        .filter((v) => v.variation_code.length > 0 && v.name.length > 0);

      const categoryForService = inferBillCategory(rawCategory, serviceID);
      const feeNgn = categoryForService === "ELECTRICITY" || categoryForService === "CABLE"
        ? CONVENIENCE_FEE_NGN
        : 0.00;

      return jsonResponse(200, {
        status: "success",
        serviceID,
        service_name: String(contentObj?.ServiceName ?? contentObj?.serviceName ?? serviceID),
        convenience_fee: feeNgn,
        variations,
      });
    }

    // ------------------------------------------------------------------
    // Require authenticated Supabase user JWT for 'verify' and 'pay'
    // ------------------------------------------------------------------
    const authHeader = req.headers.get("Authorization");
    if (!authHeader?.startsWith("Bearer ")) {
      return jsonResponse(401, {
        status: "error",
        error: "Unauthorized: Missing bearer token.",
      });
    }

    const supabaseAuth = createClient(supabaseUrl, supabaseAnonKey || supabaseServiceKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userErr } = await supabaseAuth.auth.getUser();
    if (userErr || !userData?.user) {
      return jsonResponse(401, {
        status: "error",
        error: "Invalid or expired session token. Please sign in again.",
      });
    }

    const userId = userData.user.id;
    const supabaseAdmin = createClient(supabaseUrl, supabaseServiceKey);

    if (!vtpassSecretKey) {
      return jsonResponse(503, {
        status: "error",
        error: "VTpass VTPASS_SECRET_KEY is not configured.",
      });
    }

    // ------------------------------------------------------------------
    // ACTION 2: Verify Electricity Meter or Cable Smartcard
    // ------------------------------------------------------------------
    if (action === "verify") {
      const rawCategory = String(body?.bill_type ?? body?.product_type ?? "");
      const rawService = String(body?.serviceID ?? body?.service_id ?? body?.provider ?? "");
      const category = inferBillCategory(rawCategory, rawService);
      const serviceID = resolveServiceId(rawService, category);
      const billersCode = String(body?.billersCode ?? body?.billers_code ?? "").trim();
      const rawType = String(body?.type ?? body?.meter_type ?? "").trim().toLowerCase();

      if (!serviceID || !billersCode) {
        return jsonResponse(400, {
          status: "error",
          error: "serviceID and billersCode (meter or smartcard number) are required.",
        });
      }

      const verifyPayload: Record<string, unknown> = {
        billersCode,
        serviceID,
      };
      if (rawType === "prepaid" || rawType === "postpaid") {
        verifyPayload.type = rawType;
      }

      const vtpassRes = await fetch(`${vtpassBaseUrl}/merchant-verify`, {
        method: "POST",
        headers: {
          "api-key": vtpassApiKey,
          "secret-key": vtpassSecretKey,
          "Content-Type": "application/json",
          "Accept": "application/json",
        },
        body: JSON.stringify(verifyPayload),
      });

      const rawText = await vtpassRes.text();
      const vtpassJson = safeJsonParse(rawText);
      const contentObj = vtpassJson?.content && typeof vtpassJson.content === "object"
        ? (vtpassJson.content as Record<string, unknown>)
        : null;

      const code = String(vtpassJson?.code ?? "").trim();
      const contentError = typeof contentObj?.error === "string" ? contentObj.error.trim() : "";

      if (!vtpassRes.ok || code !== "000" || contentError.length > 0 || contentObj?.WrongBillersCode === true) {
        return jsonResponse(400, {
          status: "error",
          error: contentError || extractVtpassError(vtpassJson, rawText, vtpassRes.status),
        });
      }

      const customerName = String(
        contentObj?.Customer_Name ??
          contentObj?.customer_name ??
          contentObj?.Name ??
          contentObj?.name ??
          "",
      ).trim();

      if (!customerName) {
        return jsonResponse(400, {
          status: "error",
          error: "Unable to verify customer details for the supplied meter/smartcard number.",
        });
      }

      const address = String(
        contentObj?.Address ?? contentObj?.Customer_Address ?? "",
      ).trim() || null;
      const meterNumber = String(
        contentObj?.Meter_Number ?? contentObj?.meter_number ?? contentObj?.Customer_Number ?? billersCode,
      ).trim();
      const currentBouquet = String(
        contentObj?.Current_Bouquet ?? contentObj?.current_bouquet ?? "",
      ).trim() || null;
      const dueDate = String(
        contentObj?.Due_Date ?? contentObj?.due_date ?? "",
      ).trim() || null;
      const customerType = String(
        contentObj?.Customer_Account_Type ?? contentObj?.Customer_District ?? contentObj?.Meter_Type ?? rawType,
      ).trim() || null;
      const renewalAmount = contentObj?.Renewal_Amount != null
        ? Number(contentObj.Renewal_Amount)
        : null;

      return jsonResponse(200, {
        status: "success",
        serviceID,
        billersCode,
        customer_name: customerName,
        address,
        meter_number: meterNumber,
        current_bouquet: currentBouquet,
        due_date: dueDate,
        customer_type: customerType,
        renewal_amount: Number.isFinite(renewalAmount) ? renewalAmount : null,
        content: contentObj,
      });
    }

    // ------------------------------------------------------------------
    // ACTION 3: Authorize & Pay Bill via RimontPay NGN Wallet + VTpass
    // ------------------------------------------------------------------
    const pinVerified = body?.pin_or_biometric_verified === true;
    if (!pinVerified) {
      return jsonResponse(403, {
        status: "error",
        error: "Bill payment must be authorized via Transaction PIN or Biometrics.",
      });
    }

    const { data: profileRow, error: profileErr } = await supabaseAdmin
      .from("profiles")
      .select("has_transaction_pin, phone_number")
      .eq("user_id", userId)
      .maybeSingle();

    if (profileErr) {
      return jsonResponse(500, {
        status: "error",
        error: `Failed to check security profile: ${profileErr.message}`,
      });
    }

    if (!profileRow || profileRow.has_transaction_pin !== true) {
      return jsonResponse(403, {
        status: "error",
        error: "Please create your 4-digit Transaction PIN before paying bills.",
      });
    }

    const rawCategory = String(body?.bill_type ?? body?.product_type ?? "");
    const rawService = String(
      body?.serviceID ?? body?.service_id ?? body?.network ?? body?.provider ?? "",
    );
    const billCategory = inferBillCategory(rawCategory, rawService);
    const serviceID = resolveServiceId(rawService, billCategory);

    const amount = Number(Number(body?.amount ?? 0).toFixed(2));
    const rawPhone = String(body?.phone ?? profileRow.phone_number ?? "").trim();
    const cleanPhone = normalizePhoneForVtpass(rawPhone);
    const billersCode = String(body?.billersCode ?? body?.billers_code ?? cleanPhone).trim();
    const variationCode = String(body?.variation_code ?? body?.variationCode ?? "").trim();
    const planName = String(body?.plan_name ?? body?.planName ?? "").trim();
    const customerName = String(body?.customer_name ?? "").trim();
    const meterType = String(body?.type ?? body?.meter_type ?? "").trim().toLowerCase();
    const subscriptionType = String(body?.subscription_type ?? "").trim().toLowerCase();
    const idempotencyKey = String(
      body?.idempotency_key ?? req.headers.get("x-idempotency-key") ?? crypto.randomUUID(),
    ).trim();

    if (!serviceID) {
      return jsonResponse(400, {
        status: "error",
        error: "Valid VTpass serviceID is required.",
      });
    }

    if (!Number.isFinite(amount) || amount <= 0) {
      return jsonResponse(400, {
        status: "error",
        error: "Bill payment amount must be greater than ₦0.00.",
      });
    }

    if (billCategory === "AIRTIME" && (amount < 50 || amount > 50000)) {
      return jsonResponse(400, {
        status: "error",
        error: "Airtime recharge amount must be between ₦50.00 and ₦50,000.00.",
      });
    }

    if (billCategory === "ELECTRICITY" && (amount < 100 || amount > 500000)) {
      return jsonResponse(400, {
        status: "error",
        error: "Electricity payment amount must be between ₦100.00 and ₦500,000.00.",
      });
    }

    if (cleanPhone.length < 10 || cleanPhone.length > 15) {
      return jsonResponse(400, {
        status: "error",
        error: "Please enter a valid Nigerian mobile phone number.",
      });
    }

    if (
      (billCategory === "ELECTRICITY" || billCategory === "CABLE") &&
      billersCode.length < 6
    ) {
      return jsonResponse(400, {
        status: "error",
        error: "Valid meter or smartcard number (billersCode) is required.",
      });
    }

    if ((billCategory === "DATA" || billCategory === "CABLE") && !variationCode) {
      return jsonResponse(400, {
        status: "error",
        error: "Please select a valid plan/bouquet (variation_code).",
      });
    }

    // RimontPay Fee Schedule:
    // - ₦0.00 for Airtime and Data
    // - ₦100.00 convenience fee for Electricity and Cable TV
    const fee = billCategory === "ELECTRICITY" || billCategory === "CABLE"
      ? CONVENIENCE_FEE_NGN
      : 0.00;
    const totalDebit = Number((amount + fee).toFixed(2));

    // Check idempotency key on journal_entries before touching wallet
    const { data: existingJournal } = await supabaseAdmin
      .from("journal_entries")
      .select("id, reference, fee_amount, metadata")
      .eq("initiator_user_id", userId)
      .eq("idempotency_key", idempotencyKey)
      .maybeSingle();

    if (existingJournal) {
      const existingMeta =
        existingJournal.metadata && typeof existingJournal.metadata === "object"
          ? (existingJournal.metadata as Record<string, unknown>)
          : {};
      const existingStatus = String(existingMeta.status ?? "PENDING").toUpperCase();

      if (existingStatus === "FAILED_REFUNDED") {
        return jsonResponse(400, {
          status: "error",
          error: String(existingMeta.failure_reason ?? "Previous bill payment attempt failed and was refunded."),
          refunded: true,
        });
      }

      const { data: walletNow } = await supabaseAdmin
        .from("wallet_accounts")
        .select("available_balance, settled_balance")
        .eq("user_id", userId)
        .eq("currency", "NGN")
        .maybeSingle();

      return jsonResponse(200, {
        status: "success",
        already_processed: true,
        journal_id: existingJournal.id,
        reference: existingJournal.reference,
        request_id: existingMeta.request_id ?? existingJournal.reference,
        vtpass_status: existingMeta.vtpass_status ?? existingStatus.toLowerCase(),
        vtpass_code: existingMeta.vtpass_code ?? "000",
        transaction_id: existingMeta.vtpass_transaction_id ?? null,
        bill_type: billCategory,
        service_id: serviceID,
        amount,
        fee_charged: Number(existingJournal.fee_amount ?? fee),
        total_debited: Number(existingMeta.total_debit ?? totalDebit),
        purchased_code: existingMeta.purchased_code ?? null,
        token: existingMeta.token ?? null,
        units: existingMeta.units ?? null,
        new_settled_balance: Number(walletNow?.settled_balance ?? walletNow?.available_balance ?? 0),
        new_available_balance: Number(walletNow?.available_balance ?? 0),
      });
    }

    // Lock / Fetch user's NGN wallet
    const { data: walletRow, error: walletErr } = await supabaseAdmin
      .from("wallet_accounts")
      .select("id, status, available_balance, settled_balance")
      .eq("user_id", userId)
      .eq("currency", "NGN")
      .maybeSingle();

    if (walletErr || !walletRow) {
      return jsonResponse(400, {
        status: "error",
        error: walletErr?.message ?? "Active NGN wallet account not found.",
      });
    }

    if (String(walletRow.status ?? "").toUpperCase() !== "ACTIVE") {
      return jsonResponse(403, {
        status: "error",
        error: "Your NGN wallet is currently inactive.",
      });
    }

    const availableBal = Number(walletRow.available_balance ?? 0);
    const settledBal = Number(walletRow.settled_balance ?? availableBal);

    if (availableBal < totalDebit) {
      return jsonResponse(400, {
        status: "error",
        error: `Insufficient wallet balance. Available: ₦${availableBal.toFixed(2)}, Required: ₦${totalDebit.toFixed(2)} (Amount: ₦${amount.toFixed(2)} + Fee: ₦${fee.toFixed(2)})`,
      });
    }

    const newAvailable = Number((availableBal - totalDebit).toFixed(2));
    const newSettled = Number(Math.max(settledBal - totalDebit, 0).toFixed(2));
    const nowIso = new Date().toISOString();

    // Atomic optimistic-locked wallet debit
    const { data: updatedWallet, error: debitErr } = await supabaseAdmin
      .from("wallet_accounts")
      .update({
        available_balance: newAvailable,
        settled_balance: newSettled,
        updated_at: nowIso,
      })
      .eq("id", walletRow.id)
      .eq("available_balance", walletRow.available_balance)
      .gte("available_balance", totalDebit)
      .select("id, available_balance, settled_balance")
      .maybeSingle();

    if (debitErr || !updatedWallet) {
      return jsonResponse(409, {
        status: "error",
        error: debitErr?.message ?? "Wallet balance changed concurrently. Please retry.",
      });
    }

    const requestId = generateVtpassRequestId();
    const targetDisplay = customerName
      ? `${customerName} (${billersCode})`
      : billersCode;
    const baseNarration = planName
      ? `${serviceID.toUpperCase()} ${planName} for ${targetDisplay}`
      : `${serviceID.toUpperCase()} ${billCategory} for ${targetDisplay}`;

    const initialMeta: Record<string, unknown> = {
      status: "PENDING",
      request_id: requestId,
      bill_type: billCategory,
      service_id: serviceID,
      billers_code: billersCode,
      phone: cleanPhone,
      variation_code: variationCode || null,
      plan_name: planName || null,
      customer_name: customerName || null,
      meter_type: meterType || null,
      amount,
      fee,
      total_debit: totalDebit,
    };

    const { data: journalRow, error: journalInsertErr } = await supabaseAdmin
      .from("journal_entries")
      .insert({
        reference: requestId,
        operation: "BILL_PAYMENT",
        currency: "NGN",
        narration: baseNarration,
        idempotency_key: idempotencyKey,
        initiator_user_id: userId,
        fee_amount: fee,
        metadata: initialMeta,
        created_at: nowIso,
      })
      .select("id, reference")
      .single();

    if (journalInsertErr || !journalRow) {
      // Roll back optimistic debit if journal creation failed
      await supabaseAdmin
        .from("wallet_accounts")
        .update({
          available_balance: walletRow.available_balance,
          settled_balance: walletRow.settled_balance,
          updated_at: new Date().toISOString(),
        })
        .eq("id", walletRow.id);

      return jsonResponse(500, {
        status: "error",
        error: `Failed to record bill payment journal: ${journalInsertErr?.message ?? "Unknown error"}`,
      });
    }

    const journalId = String(journalRow.id);

    await supabaseAdmin.from("ledger_entries").insert({
      journal_id: journalId,
      account_id: walletRow.id,
      user_id: userId,
      direction: "DEBIT",
      amount: totalDebit,
      balance_after: newAvailable,
      currency: "NGN",
      narration: `PENDING: ${baseNarration}`,
      reference: requestId,
      created_at: nowIso,
    });

    // Build VTpass /pay payload
    const vtpassPayPayload: Record<string, unknown> = {
      request_id: requestId,
      serviceID,
      amount,
      phone: cleanPhone,
    };

    if (billCategory === "DATA") {
      vtpassPayPayload.billersCode = billersCode || cleanPhone;
      vtpassPayPayload.variation_code = variationCode;
    } else if (billCategory === "ELECTRICITY") {
      vtpassPayPayload.billersCode = billersCode;
      vtpassPayPayload.variation_code =
        variationCode || (meterType === "postpaid" ? "postpaid" : "prepaid");
    } else if (billCategory === "CABLE") {
      vtpassPayPayload.billersCode = billersCode;
      vtpassPayPayload.variation_code = variationCode;
      vtpassPayPayload.subscription_type =
        subscriptionType === "renew" ? "renew" : "change";
    }

    let vtpassSuccess = false;
    let vtpassCode = "";
    let vtpassStatus = "failed";
    let vtpassTransactionId: string | null = null;
    let vtpassErrorMsg = "";
    let tokenData = {
      purchasedCode: null as string | null,
      cleanToken: null as string | null,
      units: null as string | null,
    };

    try {
      const vtpassRes = await fetch(`${vtpassBaseUrl}/pay`, {
        method: "POST",
        headers: {
          "api-key": vtpassApiKey,
          "secret-key": vtpassSecretKey,
          "Content-Type": "application/json",
          "Accept": "application/json",
        },
        body: JSON.stringify(vtpassPayPayload),
      });

      const rawVtpassText = await vtpassRes.text();
      const vtpassJson = safeJsonParse(rawVtpassText);
      const contentObj = vtpassJson?.content && typeof vtpassJson.content === "object"
        ? (vtpassJson.content as Record<string, unknown>)
        : null;
      const txObj = contentObj?.transactions && typeof contentObj.transactions === "object"
        ? (contentObj.transactions as Record<string, unknown>)
        : null;

      vtpassCode = String(vtpassJson?.code ?? "").trim();
      vtpassStatus = String(txObj?.status ?? vtpassJson?.status ?? "")
        .trim()
        .toLowerCase();
      vtpassTransactionId = txObj?.transactionId != null
        ? String(txObj.transactionId)
        : vtpassJson?.transactionId != null
          ? String(vtpassJson.transactionId)
          : null;

      const isExplicitFailure =
        vtpassStatus === "failed" ||
        vtpassStatus === "reversed" ||
        vtpassStatus === "error";

      if (
        vtpassRes.ok &&
        vtpassCode === "000" &&
        !isExplicitFailure &&
        (vtpassStatus === "delivered" ||
          vtpassStatus === "pending" ||
          vtpassStatus === "initiated" ||
          vtpassStatus === "")
      ) {
        vtpassSuccess = true;
        if (!vtpassStatus) vtpassStatus = "delivered";
        tokenData = extractElectricityToken(vtpassJson);
      } else {
        vtpassErrorMsg = extractVtpassError(vtpassJson, rawVtpassText, vtpassRes.status);
      }
    } catch (netErr) {
      vtpassErrorMsg = `VTpass connection error: ${netErr instanceof Error ? netErr.message : String(netErr)}`;
    }

    // Immediate compensating refund on VTpass failure
    if (!vtpassSuccess) {
      const reason = vtpassErrorMsg || "VTpass failed to fulfill bill payment.";
      const refundResult = await refundVtpassDebit(supabaseAdmin, {
        journalId,
        userId,
        refundAmount: totalDebit,
        reference: requestId,
        reason,
        vtpassCode: vtpassCode || null,
        vtpassStatus: vtpassStatus || "failed",
        existingMetadata: initialMeta,
      });

      return jsonResponse(400, {
        status: "error",
        error: `${reason} (₦${totalDebit.toFixed(2)} refunded to your wallet)`,
        vtpass_code: vtpassCode || null,
        vtpass_status: vtpassStatus || "failed",
        refunded: true,
        new_settled_balance: refundResult.newSettledBalance,
        new_available_balance: refundResult.newAvailableBalance,
      });
    }

    // Finalize successful / pending VTpass fulfillment on journal & ledger
    const finalJournalStatus = vtpassStatus === "pending" || vtpassStatus === "initiated"
      ? "PENDING"
      : "SUCCESS";
    const settledIso = new Date().toISOString();

    await supabaseAdmin
      .from("journal_entries")
      .update({
        metadata: {
          ...initialMeta,
          status: finalJournalStatus,
          vtpass_code: vtpassCode,
          vtpass_status: vtpassStatus,
          vtpass_transaction_id: vtpassTransactionId,
          purchased_code: tokenData.purchasedCode,
          token: tokenData.cleanToken,
          units: tokenData.units,
          settled_at: settledIso,
        },
      })
      .eq("id", journalId);

    const completedNarration = tokenData.cleanToken
      ? `${baseNarration} • Token: ${tokenData.cleanToken}`
      : baseNarration;

    await supabaseAdmin
      .from("ledger_entries")
      .update({ narration: completedNarration })
      .eq("journal_id", journalId)
      .eq("direction", "DEBIT");

    return jsonResponse(200, {
      status: "success",
      journal_id: journalId,
      reference: requestId,
      request_id: requestId,
      vtpass_code: vtpassCode,
      vtpass_status: vtpassStatus,
      transaction_id: vtpassTransactionId,
      bill_type: billCategory,
      service_id: serviceID,
      billers_code: billersCode,
      customer_name: customerName || null,
      amount,
      fee_charged: fee,
      total_debited: totalDebit,
      purchased_code: tokenData.purchasedCode,
      token: tokenData.cleanToken,
      units: tokenData.units,
      new_settled_balance: newSettled,
      new_available_balance: newAvailable,
    });
  } catch (err) {
    return jsonResponse(500, {
      status: "error",
      error: err instanceof Error ? err.message : String(err),
    });
  }
});
