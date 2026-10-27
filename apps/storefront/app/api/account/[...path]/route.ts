import { NextRequest, NextResponse } from "next/server";
import { appendSetCookies, setClientForwardedFor, setRequestId } from "@/lib/upstream-headers";
import { upstreamPathSuffix } from "@/lib/upstream-path";

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

async function proxy(
  request: NextRequest,
  context: { params: Promise<{ path: string[] }> },
) {
  const { path } = await context.params;
  const suffix = upstreamPathSuffix(path);
  if (suffix === null || suffix === "") return NextResponse.json({ error: "not_found" }, { status: 404 });
  const target = new URL(`${apiBase()}/api/v1/account${suffix}`);
  request.nextUrl.searchParams.forEach((value, key) => target.searchParams.append(key, value));

  const headers = new Headers();
  headers.set("accept", request.headers.get("accept") ?? "application/json");
  const contentType = request.headers.get("content-type");
  if (contentType) headers.set("content-type", contentType);
  const cookie = request.headers.get("cookie");
  if (cookie) headers.set("cookie", cookie);
  const csrf = request.headers.get("x-csrf-token");
  if (csrf) headers.set("x-csrf-token", csrf);
  setClientForwardedFor(headers, request.headers);
  setRequestId(headers, request.headers);

  const method = request.method;
  const body = method === "GET" || method === "HEAD" ? undefined : await request.arrayBuffer();
  const upstream = await fetch(target, {
    method,
    headers,
    body,
    cache: "no-store",
    redirect: "manual",
  });

  const responseHeaders = new Headers();
  const upstreamContentType = upstream.headers.get("content-type");
  if (upstreamContentType) responseHeaders.set("content-type", upstreamContentType);
  // Needed for the KVKK data export download and for rate-limit feedback.
  for (const name of ["content-disposition", "retry-after", "cache-control"]) {
    const value = upstream.headers.get(name);
    if (value) responseHeaders.set(name, value);
  }
  appendSetCookies(upstream.headers, responseHeaders);

  return new NextResponse(upstream.body, {
    status: upstream.status,
    headers: responseHeaders,
  });
}

export const dynamic = "force-dynamic";
export const GET = proxy;
export const POST = proxy;
export const PUT = proxy;
export const DELETE = proxy;
