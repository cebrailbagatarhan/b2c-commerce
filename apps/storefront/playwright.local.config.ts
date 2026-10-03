import { defineConfig } from "@playwright/test";

// Real Docker stack, started by the local launcher; no webServer or API mocks.
export default defineConfig({
  testDir: "./local-e2e",
  outputDir: "test-results/local-browser",
  workers: 1,
  timeout: 60_000,
  use: { baseURL: "http://127.0.0.1:3000", trace: "off" },
});
