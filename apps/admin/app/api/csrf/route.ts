import { NextRequest, NextResponse } from "next/server";

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

export async function GET(request: NextRequest) {
  const upstream = await fetch(`${apiBase()}/api/v1/account/csrf`, {
    headers: {
      accept: "application/json",
      ...(request.headers.get("cookie")
        ? { cookie: request.headers.get("cookie") as string }
        : {}),
    },
    cache: "no-store",
  });

  const headers = new Headers();
  const type = upstream.headers.get("content-type");
  if (type) headers.set("content-type", type);
  const setCookie = upstream.headers.get("set-cookie");
  if (setCookie) headers.append("set-cookie", setCookie);

  return new NextResponse(upstream.body, {
    status: upstream.status,
    headers,
  });
}

export const dynamic = "force-dynamic";
