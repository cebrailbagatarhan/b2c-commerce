"use client";

import { brand } from "@29harf/ui/brand";

// Last-resort boundary: replaces the root layout, so it renders its own <html>/<body> and uses
// inline styles only (global CSS may not be available here).
export default function GlobalError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return (
    <html lang="tr">
      <body style={{ margin: 0, fontFamily: "system-ui, sans-serif", background: "#f7f7fc", color: "#202039" }}>
        <main style={{ minHeight: "100vh", display: "grid", placeItems: "center", textAlign: "center", padding: 24 }}>
          <div style={{ maxWidth: 520 }}>
            <p style={{ margin: 0, color: "#8e279c", fontSize: 12, fontWeight: 800, letterSpacing: ".09em", textTransform: "uppercase" }}>{brand.name}</p>
            <h1 style={{ margin: "8px 0", fontSize: 30 }}>Mağaza şu anda açılamıyor.</h1>
            <p role="alert" style={{ color: "#667085", lineHeight: 1.6 }}>Beklenmeyen bir sorun oluştu. Sayfayı yenileyip tekrar deneyebilirsin.</p>
            <button
              type="button"
              onClick={reset}
              style={{ minHeight: 44, padding: "0 20px", border: 0, borderRadius: 10, background: "#5140b8", color: "#fff", fontWeight: 800, cursor: "pointer" }}
            >Tekrar dene</button>
            {" "}
            <a href="/" style={{ display: "inline-block", minHeight: 44, lineHeight: "44px", padding: "0 12px", color: "#5140b8", fontWeight: 700 }}>Ana sayfaya dön</a>
          </div>
        </main>
      </body>
    </html>
  );
}
