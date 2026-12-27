import preact from "@preact/preset-vite";
import { defineConfig } from "vitest/config";

// In development the page runs on Vite's port and talks to the Kotlin dev server on 8080.
const backend = process.env.KTV_BACKEND ?? "http://localhost:8080";

export default defineConfig({
  plugins: [preact()],
  // Unit tests only; the Playwright specs in e2e/ run with "pnpm e2e".
  test: { include: ["src/**/*.test.ts"] },
  build: { outDir: "dist", emptyOutDir: true, target: "es2020" },
  server: {
    host: true,
    proxy: {
      "/api": backend,
      "/ws": { target: backend.replace(/^http/, "ws"), ws: true },
    },
  },
});
