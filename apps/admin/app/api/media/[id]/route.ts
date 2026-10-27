import { NextRequest, NextResponse } from "next/server";

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

export async function GET(
  _request: NextRequest,
  context: { params: Promise<{ id: string }> },
) {
  const { id } = await context.params;
  if (!/^\d+$/.test(id)) return new NextResponse(null, { status: 400 });

  const upstream = await fetch(`${apiBase()}/api/v1/catalog/media/${id}`, {
    cache: "no-store",
  });
  const headers = new Headers();
  const type = upstream.headers.get("content-type");
  if (type) headers.set("content-type", type);
  const length = upstream.headers.get("content-length");
  if (length) headers.set("content-length", length);
  headers.set(
    "cache-control",
    upstream.ok ? "public, max-age=21600" : "no-store",
  );

  return new NextResponse(upstream.body, {
    status: upstream.status,
    headers,
  });
}

export const dynamic = "force-dynamic";
