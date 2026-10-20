import { NextRequest, NextResponse } from "next/server";
import {
  buildContentSecurityPolicy,
  createNonce,
  cspHeaderName,
  parseCspMode,
  parseOrigins,
} from "@29harf/ui/csp";
import { brand } from "@29harf/ui/brand";
import { CSP_REPORT_PATH, parseReportingEnabled, reportingEndpointsHeader } from "@29harf/ui/csp-report";

function escapeHtml(value: string): string {
  return value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

const MAINTENANCE_HTML = `<!doctype html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${escapeHtml(brand.name)} · Bakım</title>
  <style>
    :root{color-scheme:light;font-family:Arial,Helvetica,sans-serif}
    *{box-sizing:border-box}
    body{margin:0;min-height:100vh;display:grid;place-items:center;background:#f4f6f5;color:#172033;padding:24px}
    main{width:min(560px,100%);padding:34px;border:1px solid #dce2df;border-radius:22px;background:#fff;box-shadow:0 18px 60px rgba(23,32,51,.08)}
    .brand{width:74px;height:74px;display:grid;place-items:center;border-radius:20px;background:#123f36;color:#fff;font-size:34px;font-weight:900}
    h1{margin:22px 0 10px;font-size:34px;letter-spacing:-.04em}
    p{margin:0;color:#667085;line-height:1.65}
    small{display:block;margin-top:18px;color:#17614f;font-weight:800}
  </style>
</head>
<body>
  <main>
    <div class="brand" aria-hidden="true">${escapeHtml(brand.initials)}</div>
    <h1>Kısa bir bakım yapıyoruz.</h1>
    <p>Mağaza üzerinde ürün, kampanya ve yönetim ekranlarını iyileştiriyoruz. Kısa süre sonra tekrar açılacak.</p>
    <small>${escapeHtml(brand.name)}</small>
  </main>
</body>
</html>`;

/**
 * Per-request CSP (Next.js nonce pattern): the nonce goes into the request's own CSP header so the
 * renderer stamps it on framework scripts, and into the response header for the browser. The root
 * layout is force-dynamic, so every page is rendered per request and can carry a nonce.
 * STOREFRONT_CSP_MODE: enforce (default) | report-only | off.
 * STOREFRONT_CSP_REPORTING=true adds report-uri/report-to pointing at /api/csp-report.
 */
function withContentSecurityPolicy(request: NextRequest): NextResponse {
  const mode = parseCspMode(process.env.STOREFRONT_CSP_MODE);
  if (mode === "off" || request.nextUrl.pathname.startsWith("/api/")) return NextResponse.next();

  const reporting = parseReportingEnabled(process.env.STOREFRONT_CSP_REPORTING);
  const policy = buildContentSecurityPolicy({
    nonce: createNonce(),
    reportPath: reporting ? CSP_REPORT_PATH : undefined,
    dev: process.env.NODE_ENV === "development",
    mediaOrigins: parseOrigins(process.env.STOREFRONT_CSP_MEDIA_ORIGINS, process.env.CATALOG_MEDIA_CDN_BASE_URL),
    connectOrigins: parseOrigins(process.env.STOREFRONT_CSP_CONNECT_ORIGINS),
    formActionOrigins: parseOrigins(process.env.STOREFRONT_CSP_FORM_ACTION_ORIGINS),
  });
  const headerName = cspHeaderName(mode);
  const requestHeaders = new Headers(request.headers);
  requestHeaders.set(headerName, policy);
  const response = NextResponse.next({ request: { headers: requestHeaders } });
  response.headers.set(headerName, policy);
  if (reporting) response.headers.set("Reporting-Endpoints", reportingEndpointsHeader());
  return response;
}

export function proxy(request: NextRequest) {
  if (process.env.STOREFRONT_MAINTENANCE_MODE !== "true") {
    return withContentSecurityPolicy(request);
  }

  const path = request.nextUrl.pathname;
  if (
    path === "/health"
    || path.startsWith("/_next/")
    || path === "/favicon.ico"
    || path === "/robots.txt"
  ) {
    return NextResponse.next();
  }

  return new NextResponse(MAINTENANCE_HTML, {
    status: 503,
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store, max-age=0",
      "Retry-After": "300",
      "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'self'",
    },
  });
}

export const config = {
  matcher: ["/((?!_next/static|_next/image).*)"],
};
