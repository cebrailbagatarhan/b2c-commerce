import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./admin-e2e",
  timeout: 30_000,
  use: { baseURL: "http://127.0.0.1:3001", trace: "retain-on-failure" },
  outputDir: "test-results/admin",
  webServer: {
    command: "npm run start --prefix ../admin",
    url: "http://127.0.0.1:3001",
    reuseExistingServer: false,
    timeout: 60_000,
  },
});
