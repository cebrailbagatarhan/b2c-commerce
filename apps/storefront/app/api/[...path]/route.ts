import { NextRequest } from "next/server";
import { setClientForwardedFor, setRequestId } from "@/lib/upstream-headers";
import { isStaffOnlyApiPath, upstreamPathSuffix } from "@/lib/upstream-path";

export const dynamic = "force-dynamic";

const allowedMethods = new Set(["GET", "POST", "PUT", "PATCH", "DELETE"]);

async function proxy(request: NextRequest, context: { params: Promise<{ path: string[] }> }) {
  const baseUrl = process.env.COMMERCE_API_SERVER_URL ?? process.env.COMMERCE_API_BASE_URL;
  if (!baseUrl) {
    return Response.json({ error: "commerce_api_not_configured" }, { status: 503 });
  }

  const { path } = await context.params;
  const suffix = upstreamPathSuffix(path);
  if (isStaffOnlyApiPath(path)) return Response.json({ error: "not_found" }, { status: 404 });
  if (suffix === null || suffix === "") return Response.json({ error: "not_found" }, { status: 404 });
  const upstreamUrl = new URL(`/api${suffix}`, baseUrl);
  request.nextUrl.searchParams.forEach((value, key) => upstreamUrl.searchParams.append(key, value));

  const headers = new Headers(request.headers);
  headers.delete("host");
  // The commerce API has no bearer authentication; never relay one from a browser.
  headers.delete("authorization");
  headers.delete("content-length");
  headers.delete("connection");
  headers.delete("forwarded");
  headers.delete("x-real-ip");
  setClientForwardedFor(headers, request.headers);
  setRequestId(headers, request.headers);

  const method = request.method.toUpperCase();
  const response = await fetch(upstreamUrl, {
    method,
    headers,
    body: allowedMethods.has(method) && !["GET"].includes(method) ? await request.arrayBuffer() : undefined,
    cache: "no-store",
    redirect: "manual",
  });

  const responseHeaders = new Headers(response.headers);
  responseHeaders.delete("transfer-encoding");
  responseHeaders.delete("connection");

  return new Response(response.body, {
    status: response.status,
    headers: responseHeaders,
  });
}

export const GET = proxy;
export const POST = proxy;
export const PUT = proxy;
export const PATCH = proxy;
export const DELETE = proxy;
