import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, verif-hash, flutterwave-signature",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const FLW_V3_BASE_URL = "https://api.flutterwave.com/v3";
const FLW_TOKEN_URL =
  "https://idp.flutterwave.com/realms/flutterwave/protocol/openid-connect/token";
const FLW_SANDBOX_BASE_URL = "https://developersandbox-api.flutterwave.com";
const FLW_LIVE_BASE_URL = "https://f4bexperience.flutterwave.com";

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

function resolveFlwV4BaseUrl(): string {
  const flwEnv = (Deno.env.get("FLW_ENV") ?? "sandbox").trim().toLowerCase();
  const isLive = flwEnv === "live" || flwEnv === "production" || flwEnv === "prod";
  return isLive ? FLW_LIVE_BASE_URL : FLW_SANDBOX_BASE_URL;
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
        Accept: "application/json",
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

  if (!tokenRes.ok || typeof tokenJson?.access_token !== "string" || !tokenJson.access_token) {
    throw new Error(
      `Flutterwave v4 OAuth2 authentication failed (HTTP ${tokenRes.status}).`,
    );
  }

  return tokenJson.access_token;
}

interface VerifiedDepositResult {
  verified: boolean;
  source: "v3" | "v4";
  status: string;
  currency: string;
  settledAmount: number;
  chargedAmount: number;
  feeAmount: number;
  txRef: string;
  virtualAccountId: string;
  accountNumber: string;
  customerId: string;
  customerEmail: string;
  customerPhone: string;
  rawData: Record<string, unknown>;
}

function parsePositiveAmount(value: unknown): number {
  const num = Number(value);
  if (!Number.isFinite(num) || num <= 0) return 0;
  return Number(num.toFixed(2));
}

function formatNgnAmount(value: number): string {
  return value.toLocaleString("en-US", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
}

function computeNetSettlement(verifiedObj: Record<string, unknown>): {
  chargedAmount: number;
  settledAmount: number;
  feeAmount: number;
} {
  const rawCharged =
    parsePositiveAmount(verifiedObj.charged_amount) ||
    parsePositiveAmount(verifiedObj.amount);
  const explicitSettled =
    parsePositiveAmount(verifiedObj.amount_settled) ||
    parsePositiveAmount(verifiedObj.settled_amount);
  const chargedAmount = rawCharged || explicitSettled;

  // 1. Prefer Flutterwave's exact net amount_settled / settled_amount whenever it is strictly less than chargedAmount
  if (explicitSettled > 0 && chargedAmount > 0 && explicitSettled < chargedAmount) {
    return {
      chargedAmount,
      settledAmount: explicitSettled,
      feeAmount: Number((chargedAmount - explicitSettled).toFixed(2)),
    };
  }

  // 2. Otherwise extract gateway fees (fee / app_fee / merchant_fee / fees[] + vat / tax) and deduct from chargedAmount
  const combinedAppMerchantFee = Number(
    (
      parsePositiveAmount(verifiedObj.app_fee) +
      parsePositiveAmount(verifiedObj.merchant_fee)
    ).toFixed(2),
  );

  let feesArraySum = 0;
  if (Array.isArray(verifiedObj.fees)) {
    for (const item of verifiedObj.fees) {
      if (item && typeof item === "object") {
        feesArraySum = Number(
          (feesArraySum + parsePositiveAmount((item as Record<string, unknown>).amount)).toFixed(2),
        );
      }
    }
  }

  const baseFee =
    parsePositiveAmount(verifiedObj.fee) ||
    combinedAppMerchantFee ||
    feesArraySum;
  const vatAndTax = Number(
    (
      parsePositiveAmount(verifiedObj.vat) +
      parsePositiveAmount(verifiedObj.tax)
    ).toFixed(2),
  );
  const totalFee = Number((baseFee + vatAndTax).toFixed(2));

  if (chargedAmount > 0 && totalFee > 0 && totalFee < chargedAmount) {
    return {
      chargedAmount,
      settledAmount: Number((chargedAmount - totalFee).toFixed(2)),
      feeAmount: totalFee,
    };
  }

  const settledAmount = explicitSettled > 0 ? explicitSettled : chargedAmount;
  return {
    chargedAmount,
    settledAmount,
    feeAmount: 0,
  };
}

function pickFirstString(...candidates: unknown[]): string {
  for (const candidate of candidates) {
    if (typeof candidate === "string" && candidate.trim().length > 0) {
      return candidate.trim();
    }
  }
  return "";
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value && typeof value === "object" && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

async function verifyDepositWithFlutterwave(
  flwTxId: string,
  proxyClient?: FlwProxyClient,
): Promise<VerifiedDepositResult> {
  const flwSecretKey = (Deno.env.get("FLW_SECRET_KEY") ?? "").trim();
  const flwClientId = (Deno.env.get("FLW_CLIENT_ID") ?? "").trim();
  const flwClientSecret = (Deno.env.get("FLW_CLIENT_SECRET") ?? "").trim();
  const hasV3 = flwSecretKey.length > 0;
  const hasV4 = flwClientId.length > 0 && flwClientSecret.length > 0;

  if (!hasV3 && !hasV4) {
    throw new Error(
      "Flutterwave verification credentials (FLW_SECRET_KEY or FLW_CLIENT_ID/FLW_CLIENT_SECRET) are not configured.",
    );
  }

  const encodedId = encodeURIComponent(flwTxId);
  const errors: string[] = [];

  const verifyViaV3 = async (): Promise<VerifiedDepositResult | null> => {
    if (!hasV3) return null;
    const res = await flwFetch(
      `${FLW_V3_BASE_URL}/transactions/${encodedId}/verify`,
      {
        method: "GET",
        headers: {
          Authorization: `Bearer ${flwSecretKey}`,
          Accept: "application/json",
        },
      },
      proxyClient,
    );
    const rawText = await res.text();
    let parsed: Record<string, unknown> | null = null;
    try {
      parsed = rawText ? (JSON.parse(rawText) as Record<string, unknown>) : null;
    } catch {
      parsed = null;
    }
    const verifiedObj = asRecord(parsed?.data);
    if (!res.ok || !verifiedObj) {
      errors.push(`v3 verify HTTP ${res.status}`);
      return null;
    }

    const metaObj = asRecord(verifiedObj.meta);
    const customerObj = asRecord(verifiedObj.customer);
    const paymentMethodObj = asRecord(verifiedObj.payment_method);

    const status = pickFirstString(verifiedObj.status, parsed?.status).toLowerCase();
    const currency = pickFirstString(verifiedObj.currency).toUpperCase();
    const { chargedAmount, settledAmount, feeAmount } = computeNetSettlement(verifiedObj);

    return {
      verified: true,
      source: "v3",
      status,
      currency,
      settledAmount,
      chargedAmount,
      feeAmount,
      txRef: pickFirstString(verifiedObj.tx_ref, verifiedObj.reference),
      virtualAccountId: pickFirstString(
        metaObj?.virtual_account_id,
        verifiedObj.virtual_account_id,
      ),
      accountNumber: pickFirstString(
        metaObj?.account_number,
        metaObj?.nuban,
        metaObj?.originatoraccountnumber,
        verifiedObj.account_number,
        paymentMethodObj?.account_number,
      ),
      customerId: pickFirstString(
        customerObj?.id != null ? String(customerObj.id) : "",
        verifiedObj.customer_id,
      ),
      customerEmail: pickFirstString(customerObj?.email, verifiedObj.customer_email).toLowerCase(),
      customerPhone: pickFirstString(customerObj?.phone_number, verifiedObj.customer_phone),
      rawData: verifiedObj,
    };
  };

  const verifyViaV4 = async (): Promise<VerifiedDepositResult | null> => {
    if (!hasV4) return null;
    const accessToken = await fetchFlutterwaveV4Token(
      flwClientId,
      flwClientSecret,
      proxyClient,
    );
    const baseUrl = resolveFlwV4BaseUrl();
    const res = await flwFetch(
      `${baseUrl}/charges/${encodedId}`,
      {
        method: "GET",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          Accept: "application/json",
          "X-Trace-Id": crypto.randomUUID(),
        },
      },
      proxyClient,
    );
    const rawText = await res.text();
    let parsed: Record<string, unknown> | null = null;
    try {
      parsed = rawText ? (JSON.parse(rawText) as Record<string, unknown>) : null;
    } catch {
      parsed = null;
    }
    const verifiedObj = asRecord(parsed?.data);
    if (!res.ok || !verifiedObj) {
      errors.push(`v4 verify HTTP ${res.status}`);
      return null;
    }

    const metaObj = asRecord(verifiedObj.meta);
    const customerObj = asRecord(verifiedObj.customer);
    const paymentMethodObj = asRecord(verifiedObj.payment_method);
    const bankAccountObj = asRecord(paymentMethodObj?.bank_account);
    const pmVirtualAccountObj = asRecord(paymentMethodObj?.virtual_account);
    const virtualAccountObj = asRecord(verifiedObj.virtual_account);

    const status = pickFirstString(verifiedObj.status, parsed?.status).toLowerCase();
    const currency = pickFirstString(verifiedObj.currency).toUpperCase();
    const { chargedAmount, settledAmount, feeAmount } = computeNetSettlement(verifiedObj);

    return {
      verified: true,
      source: "v4",
      status,
      currency,
      settledAmount,
      chargedAmount,
      feeAmount,
      txRef: pickFirstString(verifiedObj.reference, verifiedObj.tx_ref),
      virtualAccountId: pickFirstString(
        verifiedObj.virtual_account_id,
        metaObj?.virtual_account_id,
        virtualAccountObj?.id != null ? String(virtualAccountObj.id) : "",
        paymentMethodObj?.virtual_account_id,
        pmVirtualAccountObj?.id != null ? String(pmVirtualAccountObj.id) : "",
      ),
      accountNumber: pickFirstString(
        metaObj?.account_number,
        metaObj?.virtual_account_number,
        metaObj?.nuban,
        verifiedObj.account_number,
        virtualAccountObj?.account_number,
        paymentMethodObj?.account_number,
        pmVirtualAccountObj?.account_number,
        bankAccountObj?.account_number,
      ),
      customerId: pickFirstString(
        verifiedObj.customer_id,
        customerObj?.id != null ? String(customerObj.id) : "",
      ),
      customerEmail: pickFirstString(customerObj?.email, verifiedObj.customer_email).toLowerCase(),
      customerPhone: pickFirstString(customerObj?.phone_number, verifiedObj.customer_phone),
      rawData: verifiedObj,
    };
  };

  // Prioritize Flutterwave v4 OAuth2 verification via FLW_PROXY_URL when v4 credentials are configured,
  // falling back to v3 transaction verification if needed.
  const result = hasV4
    ? ((await verifyViaV4()) ?? (await verifyViaV3()))
    : await verifyViaV3();

  if (!result) {
    throw new Error(
      `Unable to verify transaction ${flwTxId} directly with Flutterwave (${errors.join("; ") || "no response"}).`,
    );
  }

  return result;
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

function isDepositEvent(eventType: string): boolean {
  return (
    eventType === "charge.completed" ||
    eventType === "charge.succeeded" ||
    eventType === "payment.completed" ||
    eventType === "payment.succeeded" ||
    eventType === "virtual_account.credit"
  );
}

function isDepositSuccessStatus(status: string): boolean {
  const normalized = status.trim().toLowerCase();
  return (
    normalized === "successful" ||
    normalized === "succeeded" ||
    normalized === "completed" ||
    normalized === "success"
  );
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

async function resolveDepositUserId(
  // deno-lint-ignore no-explicit-any
  supabaseAdmin: any,
  params: {
    txRef: string;
    virtualAccountId: string;
    accountNumber: string;
    customerId: string;
    customerEmail: string;
    customerPhone: string;
  },
): Promise<{ userId: string | null; matchedBy: string | null }> {
  // 1. Match checkout tx_ref / reference in journal_entries
  if (params.txRef) {
    const { data: journalMatch } = await supabaseAdmin
      .from("journal_entries")
      .select("initiator_user_id")
      .eq("reference", params.txRef)
      .maybeSingle();

    if (journalMatch?.initiator_user_id) {
      return {
        userId: String(journalMatch.initiator_user_id).trim(),
        matchedBy: "journal_entries.reference",
      };
    }
  }

  // 2. Match virtual_account_id in virtual_accounts (if table/column exists)
  if (params.virtualAccountId) {
    for (const column of ["virtual_account_id", "flw_virtual_account_id", "id"]) {
      try {
        const { data: vaById, error: vaByIdErr } = await supabaseAdmin
          .from("virtual_accounts")
          .select("user_id")
          .eq(column, params.virtualAccountId)
          .maybeSingle();

        if (!vaByIdErr && vaById?.user_id) {
          return {
            userId: String(vaById.user_id).trim(),
            matchedBy: `virtual_accounts.${column}`,
          };
        }
      } catch {
        // Ignore if table or column is not provisioned
      }
    }
  }

  // 3. Match virtual account number in virtual_accounts or profiles.rimont_account_number
  if (params.accountNumber) {
    try {
      const { data: vaMatch, error: vaErr } = await supabaseAdmin
        .from("virtual_accounts")
        .select("user_id")
        .eq("account_number", params.accountNumber)
        .maybeSingle();

      if (!vaErr && vaMatch?.user_id) {
        return {
          userId: String(vaMatch.user_id).trim(),
          matchedBy: "virtual_accounts.account_number",
        };
      }
    } catch {
      // virtual_accounts table may not exist in all environments; fall through to profiles
    }

    const { data: profileByAccount } = await supabaseAdmin
      .from("profiles")
      .select("user_id")
      .eq("rimont_account_number", params.accountNumber)
      .maybeSingle();

    if (profileByAccount?.user_id) {
      return {
        userId: String(profileByAccount.user_id).trim(),
        matchedBy: "profiles.rimont_account_number",
      };
    }
  }

  // 4. Match Flutterwave customer_id in virtual_accounts or profiles (if column exists)
  if (params.customerId) {
    for (const [table, column] of [
      ["virtual_accounts", "customer_id"],
      ["virtual_accounts", "flw_customer_id"],
      ["profiles", "flw_customer_id"],
    ] as const) {
      try {
        const { data: custMatch, error: custErr } = await supabaseAdmin
          .from(table)
          .select("user_id")
          .eq(column, params.customerId)
          .maybeSingle();

        if (!custErr && custMatch?.user_id) {
          return {
            userId: String(custMatch.user_id).trim(),
            matchedBy: `${table}.${column}`,
          };
        }
      } catch {
        // Ignore if table or column is not provisioned
      }
    }
  }

  // 5. Match customer.email in profiles, then auth.users
  if (params.customerEmail) {
    const normalizedEmail = params.customerEmail.toLowerCase();
    const { data: profileByEmail } = await supabaseAdmin
      .from("profiles")
      .select("user_id")
      .eq("email", normalizedEmail)
      .maybeSingle();

    if (profileByEmail?.user_id) {
      return {
        userId: String(profileByEmail.user_id).trim(),
        matchedBy: "profiles.email",
      };
    }

    try {
      const { data: authUsersData } = await supabaseAdmin.auth.admin.listUsers({
        page: 1,
        perPage: 1000,
      });
      const matchedAuthUser = authUsersData?.users?.find(
        (u: { id?: string; email?: string | null }) =>
          typeof u.email === "string" && u.email.trim().toLowerCase() === normalizedEmail,
      );
      if (matchedAuthUser?.id) {
        return {
          userId: String(matchedAuthUser.id).trim(),
          matchedBy: "auth.users.email",
        };
      }
    } catch {
      // Ignore auth.admin lookup failure
    }
  }

  // 6. Match customer phone in profiles as a final fallback
  if (params.customerPhone) {
    const { data: profileByPhone } = await supabaseAdmin
      .from("profiles")
      .select("user_id")
      .eq("phone_number", params.customerPhone)
      .maybeSingle();

    if (profileByPhone?.user_id) {
      return {
        userId: String(profileByPhone.user_id).trim(),
        matchedBy: "profiles.phone_number",
      };
    }
  }

  return { userId: null, matchedBy: null };
}

async function handleIncomingDeposit(
  // deno-lint-ignore no-explicit-any
  supabaseAdmin: any,
  eventType: string,
  payload: Record<string, unknown>,
  dataObj: Record<string, unknown> | null,
): Promise<Response> {
  const rawStatus = pickFirstString(dataObj?.status, payload.status).toLowerCase();
  if (!isDepositSuccessStatus(rawStatus)) {
    return jsonResponse(200, {
      status: "ignored",
      event: eventType,
      flw_status: rawStatus || "PENDING",
      message: "Incoming deposit event is not successful; no wallet credit applied.",
    });
  }

  const flwTxId = pickFirstString(
    dataObj?.id != null ? String(dataObj.id) : "",
    dataObj?.flw_ref,
  );
  if (!flwTxId || !/^[A-Za-z0-9_-]{1,128}$/.test(flwTxId)) {
    return jsonResponse(400, {
      status: "error",
      error: "Missing or invalid Flutterwave transaction ID in deposit webhook.",
    });
  }

  const dataMeta = asRecord(dataObj?.meta);
  const dataCustomer = asRecord(dataObj?.customer);
  const dataPaymentMethod = asRecord(dataObj?.payment_method);
  const dataPmVirtualAccount = asRecord(dataPaymentMethod?.virtual_account);
  const dataBankAccount = asRecord(dataPaymentMethod?.bank_account);
  const dataVirtualAccount = asRecord(dataObj?.virtual_account);

  const webhookTxRef = pickFirstString(dataObj?.tx_ref, dataObj?.reference, payload.tx_ref);
  const webhookVirtualAccountId = pickFirstString(
    dataObj?.virtual_account_id,
    dataMeta?.virtual_account_id,
    dataVirtualAccount?.id != null ? String(dataVirtualAccount.id) : "",
    dataPaymentMethod?.virtual_account_id,
    dataPmVirtualAccount?.id != null ? String(dataPmVirtualAccount.id) : "",
  );
  const webhookAccountNumber = pickFirstString(
    dataMeta?.account_number,
    dataMeta?.virtual_account_number,
    dataMeta?.nuban,
    dataMeta?.originatoraccountnumber,
    dataObj?.account_number,
    dataObj?.nuban,
    dataVirtualAccount?.account_number,
    dataPaymentMethod?.account_number,
    dataPmVirtualAccount?.account_number,
    dataBankAccount?.account_number,
  );
  const webhookCustomerId = pickFirstString(
    dataObj?.customer_id,
    dataCustomer?.id != null ? String(dataCustomer.id) : "",
  );
  const webhookEmail = pickFirstString(
    dataCustomer?.email,
    dataObj?.customer_email,
  ).toLowerCase();
  const webhookPhone = pickFirstString(
    dataCustomer?.phone_number,
    dataObj?.customer_phone,
  );

  // 1. Re-verify directly with Flutterwave before crediting any funds
  let proxyClient: FlwProxyClient | undefined;
  let verifiedDeposit: VerifiedDepositResult;
  try {
    proxyClient = createFlwProxyClient();
    verifiedDeposit = await verifyDepositWithFlutterwave(flwTxId, proxyClient);
  } catch (verifyErr) {
    return jsonResponse(502, {
      status: "error",
      flw_tx_id: flwTxId,
      error: verifyErr instanceof Error ? verifyErr.message : String(verifyErr),
    });
  } finally {
    proxyClient?.close();
  }

  if (!isDepositSuccessStatus(verifiedDeposit.status)) {
    return jsonResponse(200, {
      status: "ignored",
      event: eventType,
      flw_tx_id: flwTxId,
      verified_status: verifiedDeposit.status || "UNKNOWN",
      message: "Flutterwave verification status is not successful; deposit not credited.",
    });
  }

  if (verifiedDeposit.currency !== "NGN") {
    return jsonResponse(200, {
      status: "ignored",
      event: eventType,
      flw_tx_id: flwTxId,
      currency: verifiedDeposit.currency,
      message: "Non-NGN deposit ignored for NGN wallet.",
    });
  }

  const grossAmount = verifiedDeposit.chargedAmount > 0
    ? verifiedDeposit.chargedAmount
    : verifiedDeposit.settledAmount;
  const gatewayFee = verifiedDeposit.feeAmount;
  const netCredited = verifiedDeposit.settledAmount;
  const creditAmount = netCredited;
  if (!Number.isFinite(creditAmount) || creditAmount <= 0) {
    return jsonResponse(400, {
      status: "error",
      flw_tx_id: flwTxId,
      error: "Verified Flutterwave deposit net settled amount is invalid or zero.",
    });
  }

  const txRef = verifiedDeposit.txRef || webhookTxRef;
  const virtualAccountId = verifiedDeposit.virtualAccountId || webhookVirtualAccountId;
  const accountNumber = verifiedDeposit.accountNumber || webhookAccountNumber;
  const customerId = verifiedDeposit.customerId || webhookCustomerId;
  const customerEmail = verifiedDeposit.customerEmail || webhookEmail;
  const customerPhone = verifiedDeposit.customerPhone || webhookPhone;

  // 2. Idempotency pre-check in ledger_entries so the same Flutterwave charge/reference is never credited twice
  const depositRef = `FLW-DEP-${flwTxId}`;
  const idempotencyKey = `flw-deposit-${flwTxId}`;
  const refCandidates = Array.from(
    new Set([depositRef, `flw-${flwTxId}`, flwTxId, ...(txRef ? [txRef] : [])]),
  );

  const { data: existingLedgerCredit, error: existingLedgerErr } = await supabaseAdmin
    .from("ledger_entries")
    .select("id, journal_id, user_id, amount, balance_after, reference")
    .eq("direction", "CREDIT")
    .in("reference", refCandidates)
    .limit(1)
    .maybeSingle();

  if (existingLedgerErr) {
    return jsonResponse(500, {
      status: "error",
      error: `Failed to check ledger idempotency: ${existingLedgerErr.message}`,
    });
  }

  if (existingLedgerCredit) {
    return jsonResponse(200, {
      status: "success",
      already_credited: true,
      flw_tx_id: flwTxId,
      tx_ref: txRef || null,
      journal_id: existingLedgerCredit.journal_id,
      user_id: existingLedgerCredit.user_id,
      gross_amount: grossAmount,
      gateway_fee: gatewayFee,
      net_credited: Number(existingLedgerCredit.amount ?? creditAmount),
      credited_amount: Number(existingLedgerCredit.amount ?? creditAmount),
      new_available_balance: Number(existingLedgerCredit.balance_after ?? 0),
    });
  }

  // 3. Identify the RimontPay user
  const { userId, matchedBy } = await resolveDepositUserId(supabaseAdmin, {
    txRef,
    virtualAccountId,
    accountNumber,
    customerId,
    customerEmail,
    customerPhone,
  });

  if (!userId) {
    return jsonResponse(404, {
      status: "error",
      flw_tx_id: flwTxId,
      tx_ref: txRef || null,
      error: "Unable to match verified Flutterwave deposit to a RimontPay user.",
    });
  }

  // 4. Ensure user has an ACTIVE NGN wallet_accounts row
  let { data: walletRow, error: walletErr } = await supabaseAdmin
    .from("wallet_accounts")
    .select("id, available_balance, settled_balance")
    .eq("user_id", userId)
    .eq("currency", "NGN")
    .maybeSingle();

  if (walletErr) {
    return jsonResponse(500, {
      status: "error",
      error: `Failed to query wallet_accounts: ${walletErr.message}`,
    });
  }

  if (!walletRow) {
    const { data: createdWallet, error: createWalletErr } = await supabaseAdmin
      .from("wallet_accounts")
      .insert({
        user_id: userId,
        currency: "NGN",
        status: "ACTIVE",
        available_balance: 0,
        settled_balance: 0,
        pending_balance: 0,
      })
      .select("id, available_balance, settled_balance")
      .single();

    if (createWalletErr) {
      if (createWalletErr.code === "23505") {
        const { data: retryWallet, error: retryErr } = await supabaseAdmin
          .from("wallet_accounts")
          .select("id, available_balance, settled_balance")
          .eq("user_id", userId)
          .eq("currency", "NGN")
          .single();
        if (retryErr || !retryWallet) {
          return jsonResponse(500, {
            status: "error",
            error: retryErr?.message ?? "Failed to load NGN wallet after concurrent creation.",
          });
        }
        walletRow = retryWallet;
      } else {
        return jsonResponse(500, {
          status: "error",
          error: `Failed to create NGN wallet: ${createWalletErr.message}`,
        });
      }
    } else {
      walletRow = createdWallet;
    }
  }

  const nowIso = new Date().toISOString();
  const narration = gatewayFee > 0
    ? `Wallet Deposit (Gross ₦${formatNgnAmount(grossAmount)} • Fee ₦${formatNgnAmount(gatewayFee)})`
    : "Wallet Deposit via Bank Transfer";

  // 5. Insert WALLET_FUNDING journal entry first using UNIQUE reference/idempotency_key as concurrency lock
  const { data: insertedJournal, error: journalInsertErr } = await supabaseAdmin
    .from("journal_entries")
    .insert({
      reference: depositRef,
      operation: "WALLET_FUNDING",
      currency: "NGN",
      narration,
      idempotency_key: idempotencyKey,
      initiator_user_id: userId,
      fee_amount: gatewayFee,
      metadata: {
        source: "flutterwave_webhook",
        event: eventType,
        status: "SUCCESSFUL",
        flw_tx_id: flwTxId,
        tx_ref: txRef || null,
        account_number: accountNumber || null,
        customer_email: customerEmail || null,
        matched_by: matchedBy,
        verified_via: verifiedDeposit.source,
        gross_amount: grossAmount,
        gateway_fee: gatewayFee,
        net_credited: netCredited,
        charged_amount: grossAmount,
        settled_amount: netCredited,
        credited_at: nowIso,
      },
      created_at: nowIso,
    })
    .select("id")
    .single();

  if (journalInsertErr) {
    if (journalInsertErr.code === "23505") {
      // Another concurrent webhook delivery already recorded this deposit
      const { data: existingCredit } = await supabaseAdmin
        .from("ledger_entries")
        .select("journal_id, amount, balance_after")
        .eq("user_id", userId)
        .eq("direction", "CREDIT")
        .eq("reference", depositRef)
        .maybeSingle();

      return jsonResponse(200, {
        status: "success",
        already_credited: true,
        flw_tx_id: flwTxId,
        tx_ref: txRef || null,
        journal_id: existingCredit?.journal_id ?? null,
        user_id: userId,
        gross_amount: grossAmount,
        gateway_fee: gatewayFee,
        net_credited: Number(existingCredit?.amount ?? creditAmount),
        credited_amount: Number(existingCredit?.amount ?? creditAmount),
        new_available_balance: Number(existingCredit?.balance_after ?? 0),
      });
    }

    return jsonResponse(500, {
      status: "error",
      error: `Failed to insert deposit journal entry: ${journalInsertErr.message}`,
    });
  }

  // 6. Optimistic-lock balance update on wallet_accounts (available_balance + settled_balance)
  let newAvailable = 0;
  let newSettled = 0;
  let walletCredited = false;
  let lastUpdateErr = "Concurrent wallet update conflict.";

  for (let attempt = 0; attempt < 5; attempt++) {
    const currentAvail = Number(walletRow.available_balance ?? 0);
    const currentSettled = Number(walletRow.settled_balance ?? 0);
    newAvailable = Number((currentAvail + creditAmount).toFixed(2));
    newSettled = Number((currentSettled + creditAmount).toFixed(2));

    const { data: updatedWallet, error: updateErr } = await supabaseAdmin
      .from("wallet_accounts")
      .update({
        available_balance: newAvailable,
        settled_balance: newSettled,
        updated_at: nowIso,
      })
      .eq("id", walletRow.id)
      .eq("available_balance", walletRow.available_balance)
      .eq("settled_balance", walletRow.settled_balance)
      .select("id")
      .maybeSingle();

    if (updateErr) {
      lastUpdateErr = updateErr.message;
      break;
    }

    if (updatedWallet) {
      walletCredited = true;
      break;
    }

    const { data: refreshedWallet, error: refreshErr } = await supabaseAdmin
      .from("wallet_accounts")
      .select("id, available_balance, settled_balance")
      .eq("id", walletRow.id)
      .single();

    if (refreshErr || !refreshedWallet) {
      lastUpdateErr = refreshErr?.message ?? "Failed to reload wallet for retry.";
      break;
    }
    walletRow = refreshedWallet;
  }

  if (!walletCredited) {
    await supabaseAdmin.from("journal_entries").delete().eq("id", insertedJournal.id);
    return jsonResponse(500, {
      status: "error",
      error: `Failed to credit wallet balance: ${lastUpdateErr}`,
    });
  }

  // 7. Write CREDIT entry to ledger_entries
  const { error: ledgerInsertErr } = await supabaseAdmin.from("ledger_entries").insert({
    journal_id: insertedJournal.id,
    account_id: walletRow.id,
    user_id: userId,
    direction: "CREDIT",
    amount: creditAmount,
    balance_after: newAvailable,
    currency: "NGN",
    narration,
    reference: depositRef,
    created_at: nowIso,
  });

  if (ledgerInsertErr) {
    return jsonResponse(500, {
      status: "error",
      journal_id: insertedJournal.id,
      error: `Wallet credited but failed to record ledger entry: ${ledgerInsertErr.message}`,
    });
  }

  // 8. If a pending checkout journal row exists for txRef, mark it settled as well
  if (txRef && txRef !== depositRef) {
    const { data: pendingCheckout } = await supabaseAdmin
      .from("journal_entries")
      .select("id, metadata")
      .eq("reference", txRef)
      .maybeSingle();

    if (pendingCheckout && pendingCheckout.id !== insertedJournal.id) {
      const pendingMeta = asRecord(pendingCheckout.metadata) ?? {};
      await supabaseAdmin
        .from("journal_entries")
        .update({
          metadata: {
            ...pendingMeta,
            status: "SUCCESSFUL",
            flw_tx_id: flwTxId,
            settled_journal_id: insertedJournal.id,
            gross_amount: grossAmount,
            gateway_fee: gatewayFee,
            net_credited: netCredited,
            settled_amount: creditAmount,
            settled_at: nowIso,
          },
        })
        .eq("id", pendingCheckout.id);
    }
  }

  return jsonResponse(200, {
    status: "success",
    already_credited: false,
    journal_id: insertedJournal.id,
    reference: depositRef,
    tx_ref: txRef || null,
    flw_tx_id: flwTxId,
    user_id: userId,
    matched_by: matchedBy,
    gross_amount: grossAmount,
    gateway_fee: gatewayFee,
    net_credited: netCredited,
    credited_amount: creditAmount,
    new_available_balance: newAvailable,
    new_settled_balance: newSettled,
  });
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

    const eventType = String(payload?.type ?? payload?.event ?? "")
      .trim()
      .toLowerCase();
    const dataObj = asRecord(payload?.data);

    const supabaseAdmin = createClient(supabaseUrl, supabaseServiceKey);

    // 2. Route incoming wallet deposits (charge.completed / payment.completed / virtual account inflows)
    if (isDepositEvent(eventType)) {
      return await handleIncomingDeposit(supabaseAdmin, eventType, payload, dataObj);
    }

    // 3. Parse outbound bank transfer event details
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
        message: "Webhook event acknowledged; no ledger action required.",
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

    // 4. Look up matching journal_entries row using SUPABASE_SERVICE_ROLE_KEY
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
