// Supabase Edge Function: proxies OpenRouteService so the ORS key never ships on-device.
// Request body: { "endpoint": "matrix", "profile": "foot-walking" | "cycling-regular" | "driving-car",
//                 "body": { "locations": [[lon, lat], ...] } }
// Only the validated locations are forwarded; the ORS payload is rebuilt server-side.
// Auth: verify_jwt = true (see supabase/config.toml). The anon key is public, so the per-instance
// rate limit below is what protects the ORS free tier.

// api.openrouteservice.org is deprecated (HTTP 410); the same API now lives on api.heigit.org.
const ORS_BASE_URL = "https://api.heigit.org/openrouteservice/v2";
const ALLOWED_ENDPOINTS = new Set(["matrix"]);
const ALLOWED_PROFILES = new Set(["foot-walking", "cycling-regular", "driving-car"]);

const MAX_BODY_BYTES = 4096;
const MIN_LOCATIONS = 2;
const MAX_LOCATIONS = 25;
const UPSTREAM_TIMEOUT_MS = 10_000;

// Best-effort limits, kept per function instance (cold starts reset them).
const CLIENT_WINDOW_MS = 60_000;
const CLIENT_MAX_REQUESTS = 20;
const DAILY_MAX_REQUESTS = 400; // stays under the ORS free tier (~500 matrix requests/day)

const clientHits = new Map<string, number[]>();
let dayStart = Date.now();
let dayCount = 0;

function json(status: number, payload: unknown): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function rateLimited(clientId: string, now: number): boolean {
  if (now - dayStart > 86_400_000) {
    dayStart = now;
    dayCount = 0;
  }
  if (dayCount >= DAILY_MAX_REQUESTS) return true;
  const recent = (clientHits.get(clientId) ?? []).filter((t) => now - t < CLIENT_WINDOW_MS);
  if (recent.length >= CLIENT_MAX_REQUESTS) {
    clientHits.set(clientId, recent);
    return true;
  }
  recent.push(now);
  clientHits.set(clientId, recent);
  if (clientHits.size > 1000) clientHits.clear();
  dayCount += 1;
  return false;
}

function validLocations(value: unknown): [number, number][] | null {
  if (!Array.isArray(value)) return null;
  if (value.length < MIN_LOCATIONS || value.length > MAX_LOCATIONS) return null;
  const out: [number, number][] = [];
  for (const point of value) {
    if (!Array.isArray(point) || point.length !== 2) return null;
    const [lon, lat] = point;
    if (typeof lon !== "number" || typeof lat !== "number") return null;
    if (!Number.isFinite(lon) || !Number.isFinite(lat)) return null;
    if (lon < -180 || lon > 180 || lat < -90 || lat > 90) return null;
    out.push([lon, lat]);
  }
  return out;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json(405, { error: "Use POST" });

  const orsApiKey = Deno.env.get("ORS_API_KEY");
  if (!orsApiKey) return json(500, { error: "Routing unavailable" });

  const declared = Number(req.headers.get("content-length") ?? "0");
  if (declared > MAX_BODY_BYTES) return json(413, { error: "Request too large" });
  const raw = await req.text();
  if (new TextEncoder().encode(raw).length > MAX_BODY_BYTES) {
    return json(413, { error: "Request too large" });
  }

  let payload: { endpoint?: string; profile?: string; body?: { locations?: unknown } };
  try {
    payload = JSON.parse(raw);
  } catch {
    return json(400, { error: "Invalid JSON body" });
  }

  const { endpoint, profile, body } = payload ?? {};
  if (!endpoint || !ALLOWED_ENDPOINTS.has(endpoint)) {
    return json(400, { error: "endpoint must be 'matrix'" });
  }
  if (!profile || !ALLOWED_PROFILES.has(profile)) {
    return json(400, {
      error: "profile must be one of foot-walking, cycling-regular, driving-car",
    });
  }
  const locations = validLocations(body?.locations);
  if (!locations) {
    return json(400, {
      error: `locations must be ${MIN_LOCATIONS}-${MAX_LOCATIONS} finite [lon, lat] pairs`,
    });
  }

  const clientId = req.headers.get("x-forwarded-for")?.split(",")[0].trim() || "unknown";
  if (rateLimited(clientId, Date.now())) {
    return json(429, { error: "Too many requests" });
  }

  try {
    const orsResponse = await fetch(`${ORS_BASE_URL}/matrix/${profile}`, {
      method: "POST",
      headers: { "Authorization": orsApiKey, "Content-Type": "application/json" },
      body: JSON.stringify({ locations, metrics: ["duration"] }),
      signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS),
    });
    if (!orsResponse.ok) {
      // Do not relay upstream error text (it can expose quota or account details).
      return json(502, { error: "Routing provider error", status: orsResponse.status });
    }
    return new Response(await orsResponse.text(), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  } catch {
    return json(504, { error: "Routing provider unreachable" });
  }
});
