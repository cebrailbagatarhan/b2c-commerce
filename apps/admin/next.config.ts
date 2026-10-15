import path from "node:path";
import type { NextConfig } from "next";

// Baseline response headers for the staff panel. The nonce-based Content-Security-Policy is set per
// request in proxy.ts. The panel is never meant to be framed by another origin.
const securityHeaders = [
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "X-Frame-Options", value: "SAMEORIGIN" },
  { key: "Referrer-Policy", value: "same-origin" },
];

const nextConfig: NextConfig = {
  reactStrictMode: true,
  transpilePackages: ["@29harf/ui"],
  turbopack: {
    root: path.resolve(process.cwd(), "../.."),
  },
  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
};

export default nextConfig;
