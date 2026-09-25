import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "29 Harf AVM Yönetim",
  description: "29 Harf AVM personel uygulaması",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="tr"><body>{children}</body></html>;
}
