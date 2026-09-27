import { NextRequest, NextResponse } from "next/server";

const MAINTENANCE_HTML = `<!doctype html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>29 Harf AVM · Bakım</title>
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
    <div class="brand">29</div>
    <h1>Kısa bir bakım yapıyoruz.</h1>
    <p>Mağaza üzerinde ürün, kampanya ve yönetim ekranlarını iyileştiriyoruz. Kısa süre sonra tekrar açılacak.</p>
    <small>29 Harf AVM</small>
  </main>
</body>
</html>`;

export function proxy(request: NextRequest) {
  if (process.env.STOREFRONT_MAINTENANCE_MODE !== "true") {
    return NextResponse.next();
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
    },
  });
}

export const config = {
  matcher: ["/((?!_next/static|_next/image).*)"],
};
