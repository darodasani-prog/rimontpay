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
        JSON.stringify({ status: "error", error: "Unauthorized" }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const supabase = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userErr } = await supabase.auth.getUser();
    if (userErr || !userData?.user) {
      return new Response(
        JSON.stringify({ status: "error", error: "Invalid session" }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const body = await req.json();
    const recipientIdentifier = String(body?.recipient_identifier ?? "").trim();
    const amount = Number(body?.amount ?? 0);
    const narration = body?.narration != null ? String(body.narration).trim() : null;
    const idempotencyKey = String(body?.idempotency_key ?? "").trim();
    const pinOrBiometricVerified = Boolean(body?.pin_or_biometric_verified);

    if (!recipientIdentifier || !Number.isFinite(amount) || amount <= 0 || !idempotencyKey || !pinOrBiometricVerified) {
      return new Response(
        JSON.stringify({ status: "error", error: "Invalid transfer request parameters." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    const { data, error } = await supabase.rpc("transfer_p2p_instant", {
      recipient_identifier: recipientIdentifier,
      amount,
      narration,
      idempotency_key: idempotencyKey,
      pin_or_biometric_verified: pinOrBiometricVerified,
    });

    if (error) {
      return new Response(
        JSON.stringify({ status: "error", error: error.message }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } },
      );
    }

    return new Response(JSON.stringify(data), {
      status: 200,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  } catch (err) {
    return new Response(
      JSON.stringify({ status: "error", error: String(err) }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } },
    );
  }
});
