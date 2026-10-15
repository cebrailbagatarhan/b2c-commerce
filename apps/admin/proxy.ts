import { NextRequest, NextResponse } from "next/server";
import {
  buildContentSecurityPolicy,
  createNonce,
  cspHeaderName,
  parseCspMode,
  parseOrigins,
} from "@29harf/ui/csp";

/**
 * Per-request CSP for the staff panel (Next.js nonce pattern). The nonce goes into the request's own
 * CSP header so the renderer stamps it on framework scripts, and into the response header for the
 * browser. ADMIN_CSP_MODE: enforce (default) | report-only | off.
 */
export function proxy(request: NextRequest) {
  const mode = parseCspMode(process.env.ADMIN_CSP_MODE);
  if (mode === "off" || request.nextUrl.pathname.startsWith("/api/")) return NextResponse.next();

  const policy = buildContentSecurityPolicy({
    nonce: createNonce(),
    dev: process.env.NODE_ENV === "development",
    mediaOrigins: parseOrigins(process.env.ADMIN_CSP_MEDIA_ORIGINS, process.env.CATALOG_MEDIA_CDN_BASE_URL),
    connectOrigins: parseOrigins(process.env.ADMIN_CSP_CONNECT_ORIGINS),
  });
  const headerName = cspHeaderName(mode);
  const requestHeaders = new Headers(request.headers);
  requestHeaders.set(headerName, policy);
  const response = NextResponse.next({ request: { headers: requestHeaders } });
  response.headers.set(headerName, policy);
  return response;
}

export const config = {
  matcher: ["/((?!_next/static|_next/image|favicon.ico).*)"],
};
