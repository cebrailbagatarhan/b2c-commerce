import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./live-e2e",
  timeout: 90_000,
  workers: 1,
  retries: 0,
  use: { trace: "retain-on-failure" },
});
