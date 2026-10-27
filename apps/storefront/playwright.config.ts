import { defineConfig } from "@playwright/test";

const port = process.env.STOREFRONT_E2E_PORT ?? "3000";

export default defineConfig({
  testDir: "./e2e",
  timeout: 30_000,
  use: {
    baseURL: `http://127.0.0.1:${port}`,
    trace: "retain-on-failure",
  },
  webServer: {
    command: `npx next start -p ${port}`,
    url: `http://127.0.0.1:${port}`,
    reuseExistingServer: false,
    timeout: 60_000,
    env: {
      ...process.env,
      STOREFRONT_CATALOG_SOURCE: process.env.STOREFRONT_CATALOG_SOURCE ?? "fixture",
      // Every page view reports in tests (production default is a low sample); see e2e/web-vitals.spec.ts.
      STOREFRONT_VITALS_SAMPLE_RATE: process.env.STOREFRONT_VITALS_SAMPLE_RATE ?? "1",
      // Server-rendered card ratings are cached for 30 s in production; tests publish a review and expect it at once.
      STOREFRONT_RATINGS_CACHE_SECONDS: process.env.STOREFRONT_RATINGS_CACHE_SECONDS ?? "0",
    },
  },
});
