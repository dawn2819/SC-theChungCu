import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  server: {
    proxy: {
      "/api": loadEnv(mode, ".", "PORTAL_").PORTAL_BACKEND_URL || "http://localhost:8080",
    },
  },
}));
