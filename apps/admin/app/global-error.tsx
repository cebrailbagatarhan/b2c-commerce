"use client";

import { brand } from "@29harf/ui/brand";

// Last-resort boundary: replaces the root layout, so it renders its own <html>/<body> with inline
// styles. It deliberately shows no error details (they may contain internal information).
export default function AdminGlobalError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return (
    <html lang="tr">
      <body style={{ margin: 0, fontFamily: "system-ui, sans-serif", background: "#f7f7fc", color: "#172033" }}>
        <main style={{ minHeight: "100vh", display: "grid", placeItems: "center", textAlign: "center", padding: 24 }}>
          <div style={{ maxWidth: 520 }}>
            <p style={{ margin: 0, color: "#5140b8", fontSize: 12, fontWeight: 900, letterSpacing: ".12em", textTransform: "uppercase" }}>{brand.name} Yönetim</p>
            <h1 style={{ margin: "8px 0", fontSize: 28 }}>Yönetim paneli açılamadı.</h1>
            <p role="alert" style={{ color: "#667085", lineHeight: 1.6 }}>Beklenmeyen bir sorun oluştu. Tekrar denemek için aşağıdaki düğmeyi kullanın.</p>
            <button
              type="button"
              onClick={reset}
              style={{ minHeight: 44, padding: "0 20px", border: 0, borderRadius: 10, background: "#5140b8", color: "#fff", fontWeight: 800, cursor: "pointer" }}
            >Tekrar dene</button>
          </div>
        </main>
      </body>
    </html>
  );
}
