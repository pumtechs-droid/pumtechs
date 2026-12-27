// Supabase Edge Function: validate an authenticated peer and relay a BLE sighting.
// Deploy with SUPABASE_URL, SUPABASE_ANON_KEY, and SUPABASE_SERVICE_ROLE_KEY.
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const url = Deno.env.get("SUPABASE_URL")!;
const anon = Deno.env.get("SUPABASE_ANON_KEY")!;
const serviceRole = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin = createClient(url, serviceRole, { auth: { persistSession: false } });
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const TOKEN = /^[0-9a-f]{32}$/i;

function reply(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

async function sha256(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return [...new Uint8Array(bytes)].map((n) => n.toString(16).padStart(2, "0")).join("");
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") return reply(405, { error: "method_not_allowed" });
  const auth = request.headers.get("Authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return reply(401, { error: "authentication_required" });

  const userClient = createClient(url, anon, {
    global: { headers: { Authorization: auth } },
    auth: { persistSession: false },
  });
  const { data: userResult, error: userError } = await userClient.auth.getUser();
  if (userError || !userResult.user) return reply(401, { error: "invalid_session" });

  let body: any;
  try {
    const raw = await request.text();
    if (raw.length > 2048) return reply(413, { error: "request_too_large" });
    body = JSON.parse(raw);
  } catch {
    return reply(400, { error: "invalid_json" });
  }

  const reporterId = body.reporter_device_id;
  const token = body.lost_token;
  const latitude = body.latitude;
  const longitude = body.longitude;
  const accuracy = body.accuracy_meters;
  const rssi = body.rssi;
  if (!UUID.test(reporterId ?? "") || !TOKEN.test(token ?? "") ||
      !Number.isFinite(latitude) || latitude < -90 || latitude > 90 ||
      !Number.isFinite(longitude) || longitude < -180 || longitude > 180 ||
      (accuracy != null && (!Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100000)) ||
      (rssi != null && (!Number.isInteger(rssi) || rssi < -127 || rssi > 20))) {
    return reply(400, { error: "invalid_sighting" });
  }

  const { data: reporter } = await admin.from("devices")
    .select("id").eq("id", reporterId).eq("owner_id", userResult.user.id).maybeSingle();
  if (!reporter) return reply(403, { error: "reporter_not_owned" });

  const { data: allowed, error: rateError } = await admin.rpc("consume_relay_rate_limit", {
    p_reporter: reporterId,
  });
  if (rateError) return reply(503, { error: "rate_check_unavailable" });
  if (!allowed) return reply(429, { error: "rate_limited" });

  const digest = await sha256(token.toLowerCase());
  const { data: beacon } = await admin.from("ble_tokens")
    .select("device_id").eq("token_hash", digest).gt("expires_at", new Date().toISOString()).maybeSingle();
  if (!beacon || beacon.device_id === reporterId) return reply(404, { error: "beacon_not_found" });

  const { error: insertError } = await admin.from("sightings").insert({
    device_id: beacon.device_id,
    reporter_device_id: reporterId,
    reporter_type: "PEER_BLE_MESH",
    latitude,
    longitude,
    accuracy_meters: accuracy ?? null,
    rssi: rssi ?? null,
  });
  if (insertError) return reply(503, { error: "sighting_not_saved" });
  return reply(202, { accepted: true });
});
