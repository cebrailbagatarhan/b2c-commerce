import type { Metadata } from "next";
import { CartProvider } from "@/app/cart/cart-provider";
import "./globals.css";
import { robotsMeta, siteUrl } from "@/lib/seo";
import { parseSampleRate } from "@/lib/web-vitals-report";
import { ComparisonProvider } from "./components/comparison-selection";
import { WebVitalsReporter } from "./components/web-vitals-reporter";

// Indexing flag and site URL are runtime env values, so metadata must not be frozen at build time.
export const dynamic = "force-dynamic";

export function generateMetadata(): Metadata {
  const base = siteUrl();
  return {
    ...(base ? { metadataBase: new URL(base) } : {}),
    title: { default: "29 Harf AVM", template: "%s | 29 Harf AVM" },
    description: "29 Harf AVM: kırtasiye, ev, elektronik ve günlük ihtiyaçlar için güvenilir online mağaza.",
    robots: robotsMeta(),
    openGraph: { siteName: "29 Harf AVM", locale: "tr_TR", type: "website" },
  };
}

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  // Field web vitals (N20). Runtime env, so the rate can change without a rebuild; 0 renders nothing.
  const vitalsRate = parseSampleRate(process.env.STOREFRONT_VITALS_SAMPLE_RATE);
  return (
    <html lang="tr">
      <body>
        <CartProvider><ComparisonProvider>{children}</ComparisonProvider></CartProvider>
        {vitalsRate > 0 && <WebVitalsReporter sampleRate={vitalsRate} />}
      </body>
    </html>
  );
}
