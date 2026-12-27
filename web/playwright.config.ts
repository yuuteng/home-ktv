import { defineConfig } from "@playwright/test";

// These tests drive the real page against a running server. Start one first:
//   gradlew :devserver:run --args="8099 30"
export default defineConfig({
  testDir: "e2e",
  timeout: 90_000,
  workers: 1,
  reporter: [["list"]],
  use: {
    baseURL: process.env.KTV_URL ?? "http://localhost:8099",
    viewport: { width: 390, height: 844 },
    deviceScaleFactor: 2,
    hasTouch: true,
    locale: "zh-CN",
  },
});
