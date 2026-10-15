import { NextRequest, NextResponse } from "next/server";
import { appendSetCookies, setClientForwardedFor, setRequestId } from "../../../../lib/upstream-headers";
import { upstreamPathSuffix } from "../../../../lib/upstream-path";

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
  const target = new URL(`${apiBase()}/api/v1/admin${suffix}`);
  request.nextUrl.searchParams.forEach((value, key) =>
    target.searchParams.append(key, value)
  );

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

  const body =
    request.method === "GET" || request.method === "HEAD"
      ? undefined
      : await request.arrayBuffer();

  const upstream = await fetch(target, {
    method: request.method,
    headers,
    body,
    cache: "no-store",
    redirect: "manual",
  });

  const responseHeaders = new Headers();
  responseHeaders.set("cache-control", "no-store");
  const upstreamContentType = upstream.headers.get("content-type");
  if (upstreamContentType) responseHeaders.set("content-type", upstreamContentType);
  // Invoice documents and carrier labels need the attachment filename; responses stay no-store.
  const disposition = upstream.headers.get("content-disposition");
  if (disposition) responseHeaders.set("content-disposition", disposition);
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
export const PATCH = proxy;
export const DELETE = proxy;
