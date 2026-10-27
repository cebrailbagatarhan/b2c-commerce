import { headers } from "next/headers";
import { jsonLdString, nonceFromCsp } from "@/lib/seo";

/**
 * Structured data block. The nonce comes from the request's CSP header (set in proxy.ts), so the
 * script tag stays valid under an enforced policy and is never opened up with 'unsafe-inline'.
 * Pages are rendered per request (force-dynamic), so reading headers() costs nothing extra.
 */
export async function JsonLd({ data }: { data: unknown }) {
  const requestHeaders = await headers();
  const nonce = nonceFromCsp(requestHeaders.get("content-security-policy") ?? requestHeaders.get("content-security-policy-report-only"));
  return <script type="application/ld+json" nonce={nonce} dangerouslySetInnerHTML={{ __html: jsonLdString(data) }} />;
}
