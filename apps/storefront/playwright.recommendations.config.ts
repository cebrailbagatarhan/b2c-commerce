import { defineConfig } from "@playwright/test";

// Fixture-mode run for the co-purchase shelf and the "Son baktıkların" rail. The storefront renders fixture
// products, while a tiny mock API (recommendations-e2e/mock-api.mjs) answers the public catalog lookups.
const mockPort = process.env.MOCK_API_PORT ?? "8792";
const port = process.env.RECOMMENDATIONS_E2E_PORT ?? "3100";

export default defineConfig({
  testDir: "./recommendations-e2e",
  timeout: 30_000,
  outputDir: "test-results/recommendations",
  use: { baseURL: `http://127.0.0.1:${port}`, trace: "retain-on-failure" },
  webServer: [
    {
      command: "node recommendations-e2e/mock-api.mjs",
      url: `http://127.0.0.1:${mockPort}/api/v1/catalog/ratings`,
      // The mock answers 200 for ratings with no slugs.
      reuseExistingServer: false,
      timeout: 15_000,
      env: { ...process.env, MOCK_API_PORT: mockPort },
    },
    {
      command: `npx next start -p ${port}`,
      url: `http://127.0.0.1:${port}`,
      reuseExistingServer: false,
      timeout: 60_000,
      env: {
        ...process.env,
        STOREFRONT_CATALOG_SOURCE: "fixture",
        STOREFRONT_ALSO_BOUGHT_FIXTURE: "1",
        STOREFRONT_RATINGS_CACHE_SECONDS: "0",
        COMMERCE_API_SERVER_URL: `http://127.0.0.1:${mockPort}`,
        COMMERCE_API_BASE_URL: `http://127.0.0.1:${mockPort}`,
      },
    },
  ],
});
