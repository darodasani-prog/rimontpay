import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const FLW_TOKEN_URL =
  "https://idp.flutterwave.com/realms/flutterwave/protocol/openid-connect/token";
const FLW_SANDBOX_BASE_URL = "https://developersandbox-api.flutterwave.com";
const FLW_LIVE_BASE_URL = "https://f4bexperience.flutterwave.com";

const SANDBOX_BANK_LABELS: Record<string, string> = {
  "044": "Access Bank",
  "023": "Citibank Nigeria",
  "050": "Ecobank Nigeria",
  "070": "Fidelity Bank",
  "011": "First Bank",
  "214": "FCMB",
  "058": "GTBank",
  "082": "Keystone Bank",
  "50211": "Kuda Bank",
  "090267": "Kuda Bank",
  "50515": "Moniepoint MFB",
  "090405": "Moniepoint MFB",
  "100004": "OPay (Paycom)",
  "999992": "OPay",
  "100033": "PalmPay",
  "999991": "PalmPay",
  "076": "Polaris Bank",
  "101": "Providus Bank",
  "221": "Stanbic IBTC",
  "232": "Sterling Bank",
  "032": "Union Bank",
  "033": "UBA",
  "035": "Wema Bank",
  "057": "Zenith Bank",
};

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-trace-id",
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

function resolveFlwConfig(): { baseUrl: string; isSandbox: boolean } {
  const flwEnv = (Deno.env.get("FLW_ENV") ?? "sandbox").trim().toLowerCase();
  const isLive = flwEnv === "live" || flwEnv === "production" || flwEnv === "prod";
  return {
    baseUrl: isLive ? FLW_LIVE_BASE_URL : FLW_SANDBOX_BASE_URL,
    isSandbox: !isLive,
  };
}

function extractFlutterwaveError(
  flwData: Record<string, unknown> | null,
  rawText: string,
  httpStatus: number,
): string {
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
      nestedData?.message,
    ];

    for (const candidate of candidates) {
      if (typeof candidate === "string" && candidate.trim().length > 0) {
        return candidate.trim();
      }
    }
  }

  const trimmed = rawText.trim();
  if (trimmed.length > 0 && trimmed.length <= 280) {
    return trimmed;
  }
  return `Flutterwave account resolution failed (HTTP ${httpStatus}).`;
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

async function fetchFlutterwaveAccessToken(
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
    const detail = extractFlutterwaveError(tokenJson, rawTokenText, tokenRes.status);
    throw new Error(`Flutterwave OAuth2 authentication failed: ${detail}`);
  }

  const accessToken = typeof tokenJson?.access_token === "string"
    ? tokenJson.access_token.trim()
    : "";

  if (!accessToken) {
    throw new Error("Flutterwave OAuth2 response did not include an access_token.");
  }

  return accessToken;
}

function pickNonEmptyString(
  sources: Array<Record<string, unknown> | null>,
  keys: string[],
): string {
  for (const obj of sources) {
    if (!obj) continue;
    for (const key of keys) {
      const value = obj[key];
      if (typeof value === "string" && value.trim().length > 0) {
        return value.trim();
      }
    }
  }
  return "";
}

function isSandboxUnsupportedBankError(httpStatus: number, message: string): boolean {
  if (httpStatus === 401 || httpStatus === 403) {
    return false;
  }
  if (httpStatus === 400 || httpStatus === 404 || httpStatus === 422) {
    return true;
  }
  return /bank|unsupported|not found|not supported|invalid|resolve|unable|sandbox/i.test(
    message,
  );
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
    // 1. Verify Supabase authenticated caller
    const authHeader = req.headers.get("Authorization");
    if (!authHeader?.startsWith("Bearer ")) {
      return jsonResponse(401, {
        status: "error",
        error: "Unauthorized: Missing bearer token.",
      });
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    if (!supabaseUrl || !supabaseAnonKey) {
      return jsonResponse(500, {
        status: "error",
        error: "Supabase server environment variables are not configured.",
      });
    }

    const supabase = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });
    const { data: userData, error: userErr } = await supabase.auth.getUser();
    if (userErr || !userData?.user) {
      return jsonResponse(401, {
        status: "error",
        error: "Invalid or expired session token. Please sign in again.",
      });
    }

    // 2. Parse and validate request payload
    let body: Record<string, unknown>;
    try {
      body = (await req.json()) as Record<string, unknown>;
    } catch {
      return jsonResponse(400, {
        status: "error",
        error: "Invalid JSON request body.",
      });
    }

    const nestedAccount = body?.account && typeof body.account === "object"
      ? (body.account as Record<string, unknown>)
      : null;

    const bankCode = String(
      body?.bank_code ?? body?.account_bank ?? nestedAccount?.code ?? "",
    ).trim();
    const accountNumber = String(
      body?.account_number ?? nestedAccount?.number ?? "",
    ).trim();

    if (!bankCode) {
      return jsonResponse(400, {
        status: "error",
        error: "bank_code is required.",
      });
    }
    if (!/^\d{10}$/.test(accountNumber)) {
      return jsonResponse(400, {
        status: "error",
        error: "account_number must be a valid 10-digit NUBAN.",
      });
    }

    // 3. Validate Flutterwave v4 OAuth2 secrets
    const flwClientId = (Deno.env.get("FLW_CLIENT_ID") ?? "").trim();
    const flwClientSecret = (Deno.env.get("FLW_CLIENT_SECRET") ?? "").trim();
    if (!flwClientId || !flwClientSecret) {
      return jsonResponse(503, {
        status: "error",
        error: "Flutterwave v4 credentials (FLW_CLIENT_ID / FLW_CLIENT_SECRET) are not configured.",
      });
    }

    // 4. Route Flutterwave OAuth2 + /banks/account-resolve through FLW_PROXY_URL when configured
    const { baseUrl: flwBaseUrl, isSandbox } = resolveFlwConfig();
    const traceId = crypto.randomUUID();
    const proxyClient = createFlwProxyClient();

    let flwRes: Response;
    let rawFlwText = "";
    try {
      let flwAccessToken: string;
      try {
        flwAccessToken = await fetchFlutterwaveAccessToken(
          flwClientId,
          flwClientSecret,
          proxyClient,
        );
      } catch (authErr) {
        return jsonResponse(502, {
          status: "error",
          error: authErr instanceof Error ? authErr.message : String(authErr),
        });
      }

      flwRes = await flwFetch(
        `${flwBaseUrl}/banks/account-resolve`,
        {
          method: "POST",
          headers: {
            "Authorization": `Bearer ${flwAccessToken}`,
            "Content-Type": "application/json",
            "Accept": "application/json",
            "X-Trace-Id": traceId,
          },
          body: JSON.stringify({
            account: {
              code: bankCode,
              number: accountNumber,
            },
            currency: "NGN",
          }),
        },
        proxyClient,
      );

      rawFlwText = await flwRes.text();
    } finally {
      proxyClient?.close();
    }
    let flwData: Record<string, unknown> | null = null;
    try {
      flwData = rawFlwText ? (JSON.parse(rawFlwText) as Record<string, unknown>) : null;
    } catch {
      flwData = null;
    }

    if (!flwRes.ok) {
      const errorMsg = extractFlutterwaveError(flwData, rawFlwText, flwRes.status);

      if (isSandbox && isSandboxUnsupportedBankError(flwRes.status, errorMsg)) {
        const bankLabel = SANDBOX_BANK_LABELS[bankCode] ?? `Bank ${bankCode}`;
        return jsonResponse(200, {
          account_name: `SANDBOX TEST (${bankLabel.toUpperCase()})`,
          account_number: accountNumber,
          bank_code: bankCode,
          sandbox_fallback: true,
          message:
            `Flutterwave sandbox does not support live lookup for ${bankLabel} (${bankCode}): ${errorMsg}. Using sandbox test account name.`,
          trace_id: traceId,
        });
      }

      return jsonResponse(flwRes.status >= 400 && flwRes.status < 500 ? 400 : 502, {
        status: "error",
        error: errorMsg,
        trace_id: traceId,
      });
    }

    const dataObj = flwData?.data && typeof flwData.data === "object"
      ? (flwData.data as Record<string, unknown>)
      : null;
    const dataAccountObj = dataObj?.account && typeof dataObj.account === "object"
      ? (dataObj.account as Record<string, unknown>)
      : null;

    const resolvedName = pickNonEmptyString(
      [dataObj, dataAccountObj, flwData],
      ["account_name", "accountName", "name", "account_holder_name"],
    );
    const resolvedNumber = pickNonEmptyString(
      [dataObj, dataAccountObj, flwData],
      ["account_number", "accountNumber", "number"],
    ) || accountNumber;
    const resolvedBankCode = pickNonEmptyString(
      [dataObj, dataAccountObj, flwData],
      ["bank_code", "bankCode", "code"],
    ) || bankCode;

    if (!resolvedName) {
      const missingNameError = extractFlutterwaveError(
        flwData,
        "Account name could not be resolved for the supplied bank and account number.",
        flwRes.status,
      );

      if (isSandbox) {
        const bankLabel = SANDBOX_BANK_LABELS[bankCode] ?? `Bank ${bankCode}`;
        return jsonResponse(200, {
          account_name: `SANDBOX TEST (${bankLabel.toUpperCase()})`,
          account_number: accountNumber,
          bank_code: bankCode,
          sandbox_fallback: true,
          message:
            `Flutterwave sandbox returned no account name for ${bankLabel} (${bankCode}): ${missingNameError}. Using sandbox test account name.`,
          trace_id: traceId,
        });
      }

      return jsonResponse(404, {
        status: "error",
        error: missingNameError,
        trace_id: traceId,
      });
    }

    return jsonResponse(200, {
      account_name: resolvedName,
      account_number: resolvedNumber,
      bank_code: resolvedBankCode,
    });
  } catch (err) {
    return jsonResponse(500, {
      status: "error",
      error: err instanceof Error ? err.message : String(err),
    });
  }
});
