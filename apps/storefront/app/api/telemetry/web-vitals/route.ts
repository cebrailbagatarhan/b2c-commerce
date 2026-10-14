import { NextRequest } from "next/server";
import { setClientForwardedFor, setRequestId } from "@/lib/upstream-headers";

export const dynamic = "force-dynamic";

// Anonymous field web vitals (N20). Unlike the generic /api proxy this route forwards ONLY the beacon
// body: no cookies, no Authorization header, no User-Agent. The client address is passed solely so the
// API can rate-limit (it is not stored). The API validates the payload strictly; this route just caps
// the size so an oversized body is never buffered.
const MAX_BODY_BYTES = 4096;

export async function POST(request: NextRequest) {
  const declared = Number(request.headers.get("content-length") ?? "0");
  if (declared > MAX_BODY_BYTES) return new Response(null, { status: 413 });
  const body = await request.arrayBuffer();
  if (body.byteLength === 0 || body.byteLength > MAX_BODY_BYTES) {
    return new Response(null, { status: body.byteLength === 0 ? 400 : 413 });
  }

  // Fixture/unconfigured storefronts drop beacons silently.
  const baseUrl = process.env.COMMERCE_API_SERVER_URL ?? process.env.COMMERCE_API_BASE_URL;
  if (!baseUrl) return new Response(null, { status: 204 });

  const headers = new Headers({ "content-type": "application/json" });
  setClientForwardedFor(headers, request.headers);
  headers.delete("user-agent");
  setRequestId(headers, request.headers);

  try {
    const upstream = await fetch(new URL("/api/v1/telemetry/web-vitals", baseUrl), {
      method: "POST",
      headers,
      body,
      cache: "no-store",
      redirect: "manual",
      signal: AbortSignal.timeout(3000),
    });
    // Beacons ignore the response; keep the status for tests and diagnostics without echoing the body.
    return new Response(null, { status: upstream.status });
  } catch {
    // Telemetry must never surface errors to visitors.
    return new Response(null, { status: 204 });
  }
}
