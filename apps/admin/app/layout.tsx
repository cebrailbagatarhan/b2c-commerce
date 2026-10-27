import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import "./globals.css";

// Every request gets its own CSP nonce (proxy.ts), so no page may be prerendered at build time.
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: `${brand.name} Yönetim`,
  description: `${brand.name} personel uygulaması`,
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="tr"><body>{children}</body></html>;
}
