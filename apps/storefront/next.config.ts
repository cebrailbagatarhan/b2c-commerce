import path from "node:path";
import type { NextConfig } from "next";

const commerceApiBaseUrl = process.env.COMMERCE_API_BASE_URL ?? "http://127.0.0.1:8081";

const nextConfig: NextConfig = {
  reactStrictMode: true,
  transpilePackages: ["@29harf/ui"],
  turbopack: {
    root: path.resolve(process.cwd(), "../.."),
  },
  async rewrites() {
    return [
      {
        source: "/api/:path*",
        destination: `${commerceApiBaseUrl}/api/:path*`,
      },
      {
        source: "/api-health",
        destination: `${commerceApiBaseUrl}/actuator/health`,
      },
      {
        source: "/api-info",
        destination: `${commerceApiBaseUrl}/api/v1/system/info`,
      },
    ];
  },
};

export default nextConfig;
