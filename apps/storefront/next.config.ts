import path from "node:path";
import type { NextConfig } from "next";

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
        destination: "http://127.0.0.1:8081/api/:path*",
      },
      {
        source: "/api-health",
        destination: "http://127.0.0.1:8081/actuator/health",
      },
      {
        source: "/api-info",
        destination: "http://127.0.0.1:8081/api/v1/system/info",
      },
    ];
  },
};

export default nextConfig;
