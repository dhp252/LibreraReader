import { execSync } from "node:child_process"
import { readFileSync } from "node:fs"
import react from "@vitejs/plugin-react"
import { defineConfig } from "vitest/config"
import { offline } from "./scripts/offline.ts"
import { RELAY } from "./src/sync/may.ts"

// In development /dav goes to a WebDAV server on this computer (DAV=http://...), as the relay does
// it in production (worker/). The password question of the browser itself is kept away the same way.
const dav = {
	"/dav": {
		target: process.env.DAV ?? "http://127.0.0.1:8801", changeOrigin: true,
		configure: (proxy: { on(e: "proxyRes", f: (res: { headers: Record<string, unknown> }) => void): void }) =>
			proxy.on("proxyRes", res => {
				delete res.headers["www-authenticate"]
				res.headers[RELAY] = "1"
			}),
	},
}
/** What the link to the source leads to. */
function commit() {
	const known = process.env.VERCEL_GIT_COMMIT_SHA || process.env.WORKERS_CI_COMMIT_SHA // built by Vercel, by Cloudflare
	if (known)
		return known
	try {
		return execSync("git rev-parse HEAD", { stdio: ["ignore", "pipe", "ignore"], encoding: "utf8" }).trim()
	} catch {
		return "HEAD" // not in a clone
	}
}

/** The phone app and this one start with the same model. */
const model = /CLAUDE_MODEL = "(.+?)"/.exec(readFileSync(new URL("../app/src/main/java/com/foobnix/ai/AiSettings.java", import.meta.url), "utf8"))![1]

export default defineConfig({
	plugins: [react(), offline()],
	worker: { format: "es" },
	define: { COMMIT: JSON.stringify(commit()), BUILD: String(Date.now()), CLAUDE_MODEL: JSON.stringify(model) },
	build: { target: "es2023", assetsInlineLimit: 0, chunkSizeWarningLimit: 700, license: { fileName: "licenses.md" } },
	server: {
		fs: { allow: [".."] }, // the phone app's own style sheet is read from ../app
		proxy: dav,
	},
	preview: { proxy: dav },
	test: { include: ["test/**/*.test.ts"], environment: "node", css: true },
})
