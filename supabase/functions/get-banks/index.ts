import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const FLW_TOKEN_URL =
  "https://idp.flutterwave.com/realms/flutterwave/protocol/openid-connect/token";
const FLW_SANDBOX_BASE_URL = "https://developersandbox-api.flutterwave.com";
const FLW_LIVE_BASE_URL = "https://f4bexperience.flutterwave.com";

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-trace-id",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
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
  return `Flutterwave bank directory request failed (HTTP ${httpStatus}).`;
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

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { status: 200, headers: corsHeaders });
  }

  if (req.method !== "GET" && req.method !== "POST") {
    return jsonResponse(405, {
      status: "error",
      error: "Method not allowed. Use GET or POST.",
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

    // 2. Resolve country parameter (default: NG)
    const url = new URL(req.url);
    let requestedCountry = url.searchParams.get("country") ?? "";
    if (!requestedCountry && req.method === "POST") {
      try {
        const body = (await req.json()) as Record<string, unknown>;
        requestedCountry = String(body?.country ?? "");
      } catch {
        requestedCountry = "";
      }
    }

    const country = (requestedCountry || "NG").trim().toUpperCase();
    if (!/^[A-Z]{2}$/.test(country)) {
      return jsonResponse(400, {
        status: "error",
        error: "country must be a 2-letter ISO code (e.g., NG).",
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

    // 4. Route Flutterwave OAuth2 + GET /banks?country=NG through FLW_PROXY_URL when configured
    const { baseUrl: flwBaseUrl } = resolveFlwConfig();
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
        `${flwBaseUrl}/banks?country=${encodeURIComponent(country)}`,
        {
          method: "GET",
          headers: {
            "Authorization": `Bearer ${flwAccessToken}`,
            "Accept": "application/json",
            "X-Trace-Id": traceId,
          },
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
      return jsonResponse(flwRes.status >= 400 && flwRes.status < 500 ? 400 : 502, {
        status: "error",
        error: errorMsg,
        trace_id: traceId,
      });
    }

    const rawList = Array.isArray(flwData?.data)
      ? (flwData.data as Array<Record<string, unknown>>)
      : Array.isArray(flwData)
      ? (flwData as unknown as Array<Record<string, unknown>>)
      : [];

    const dedupedByCode = new Map<
      string,
      { id: string | number | null; code: string; name: string }
    >();

    for (const item of rawList) {
      if (!item || typeof item !== "object") continue;
      const code = String(item.code ?? "").trim();
      const name = String(item.name ?? "").trim();
      if (!code || !name) continue;
      if (!dedupedByCode.has(code)) {
        const rawId = item.id;
        const id = typeof rawId === "number" || typeof rawId === "string"
          ? rawId
          : null;
        dedupedByCode.set(code, { id, code, name });
      }
    }

    const banks = Array.from(dedupedByCode.values()).sort((a, b) =>
      a.name.localeCompare(b.name, "en", { sensitivity: "base" })
    );

    if (banks.length === 0) {
      return jsonResponse(502, {
        status: "error",
        error: `Flutterwave returned an empty bank directory for country ${country}.`,
        trace_id: traceId,
      });
    }

    return jsonResponse(200, {
      status: "success",
      country,
      count: banks.length,
      banks,
      data: banks,
      trace_id: traceId,
    });
  } catch (err) {
    return jsonResponse(500, {
      status: "error",
      error: err instanceof Error ? err.message : String(err),
    });
  }
});
