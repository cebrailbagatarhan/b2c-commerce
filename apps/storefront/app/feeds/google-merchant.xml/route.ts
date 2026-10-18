import { NextRequest } from "next/server";

export const dynamic = "force-dynamic";

/**
 * Stable public URL for the Google Merchant Center product feed (`/feeds/google-merchant.xml`).
 * All business rules (eligibility, price, availability, GTIN, caching, feature flag, token) live in the
 * commerce API; this route only forwards the optional `token` query parameter and conditional-GET headers.
 * A disabled feed answers 404 exactly like any unknown path.
 */
export async function GET(request: NextRequest) {
  const baseUrl = (process.env.COMMERCE_API_SERVER_URL ?? process.env.COMMERCE_API_BASE_URL ?? "").replace(/\/$/, "");
  if (!baseUrl) return new Response("Not found", { status: 404 });

  const upstream = new URL("/api/v1/catalog/feeds/google-merchant.xml", baseUrl);
  const token = request.nextUrl.searchParams.get("token");
  if (token) upstream.searchParams.set("token", token);

  const headers = new Headers({ Accept: "application/xml" });
  const ifNoneMatch = request.headers.get("if-none-match");
  if (ifNoneMatch) headers.set("If-None-Match", ifNoneMatch);

  let response: Response;
  try {
    response = await fetch(upstream, { headers, cache: "no-store", redirect: "manual" });
  } catch {
    return new Response("Feed unavailable", { status: 503, headers: { "Cache-Control": "no-store" } });
  }

  if (response.status === 304) {
    return new Response(null, { status: 304, headers: forwarded(response) });
  }
  if (response.status !== 200) {
    // Never relay upstream bodies for failures; 404 (disabled), 403 (bad token), 503 (no feed yet).
    const status = [403, 404, 503].includes(response.status) ? response.status : 502;
    return new Response(status === 404 ? "Not found" : "Feed unavailable", {
      status,
      headers: { "Cache-Control": "no-store" },
    });
  }
  return new Response(response.body, { status: 200, headers: forwarded(response) });
}

function forwarded(response: Response): Headers {
  const out = new Headers();
  for (const name of ["content-type", "cache-control", "etag", "x-robots-tag"]) {
    const value = response.headers.get(name);
    if (value) out.set(name, value);
  }
  return out;
}
