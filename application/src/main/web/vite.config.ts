import { appendFileSync, readFileSync } from "node:fs";
import path from "node:path";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import license from "rollup-plugin-license";
import { defineConfig, type Plugin } from "vite";

// The build output goes into the application jar, which the serve command serves from
// META-INF/scalardb-analytics/web/. Gradle passes the output directory in WEB_UI_OUT_DIR.
// `pnpm dev` proxies the API to a running serve.
const outDir = process.env.WEB_UI_OUT_DIR ?? path.resolve(import.meta.dirname, "dist");
const notices = path.join(outDir, "THIRD-PARTY-NOTICES.txt");

// The fonts reach the build through CSS, which rollup-plugin-license does not see, so their
// licenses are added to the notices in the same form.
const FONTS = ["@fontsource/inter", "@fontsource/noto-sans-jp", "@fontsource/jetbrains-mono"];

function fontNotices(): Plugin {
  return {
    name: "font-notices",
    apply: "build",
    closeBundle() {
      for (const font of FONTS) {
        const root = path.resolve(import.meta.dirname, "node_modules", font);
        const manifest: { name: string; version: string; license: string } = JSON.parse(
          readFileSync(path.join(root, "package.json"), "utf8"),
        );
        const text = readFileSync(path.join(root, "LICENSE"), "utf8").trim();
        appendFileSync(
          notices,
          `\n\n---\n\nName: ${manifest.name}\nVersion: ${manifest.version}\nLicense: ${manifest.license}\nLicense Text:\n===\n\n${text}`,
        );
      }
    },
  };
}

// Fontsource's CSS lists a woff fallback after each woff2 file. Every browser the Web UI supports
// reads woff2, so the fallbacks would only add their weight to the jar: drop them from the CSS and
// leave the woff files out of the bundle.
function woff2Only(): Plugin {
  return {
    name: "woff2-only",
    apply: "build",
    generateBundle(_, bundle) {
      for (const output of Object.values(bundle)) {
        if (output.type === "asset" && output.fileName.endsWith(".css")) {
          output.source = String(output.source).replace(
            /,\s*url\([^)]*\.woff\)\s*format\(["']?woff["']?\)/g,
            "",
          );
        }
      }
      for (const name of Object.keys(bundle)) {
        if (name.endsWith(".woff")) delete bundle[name];
      }
    },
  };
}

export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    license({
      thirdParty: {
        includePrivate: false,
        output: { file: notices },
      },
    }),
    fontNotices(),
    woff2Only(),
  ],
  resolve: { alias: { "@": path.resolve(import.meta.dirname, "src") } },
  build: {
    outDir,
    emptyOutDir: true,
    assetsDir: "assets",
    // Keep every font slice a file: inlined, the small ones would load with the CSS whether or not
    // the page uses their characters.
    assetsInlineLimit: (file) => (/\.woff2?$/.test(file) ? false : undefined),
  },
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
