import path from "node:path";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import license from "rollup-plugin-license";
import { defineConfig } from "vite";

// The build output goes into the application jar, which the serve command serves from
// META-INF/scalardb-analytics/web/. Gradle passes the output directory in WEB_UI_OUT_DIR.
// `pnpm dev` proxies the API to a running serve.
const outDir = process.env.WEB_UI_OUT_DIR ?? path.resolve(import.meta.dirname, "dist");

export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    license({
      thirdParty: {
        includePrivate: false,
        output: { file: path.join(outDir, "THIRD-PARTY-NOTICES.txt") },
      },
    }),
  ],
  resolve: { alias: { "@": path.resolve(import.meta.dirname, "src") } },
  build: { outDir, emptyOutDir: true, assetsDir: "assets" },
  server: {
    proxy: {
      // serve accepts only requests for its own host and origin, as the page it serves sends.
      "/api": {
        target: "http://127.0.0.1:7466",
        changeOrigin: true,
        configure: (proxy) => proxy.on("proxyReq", (request) => request.removeHeader("origin")),
      },
    },
  },
});
