import type { Metadata } from "next";
import "./globals.css";

// Every request gets its own CSP nonce (proxy.ts), so no page may be prerendered at build time.
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "29 Harf AVM Yönetim",
  description: "29 Harf AVM personel uygulaması",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="tr"><body>{children}</body></html>;
}
