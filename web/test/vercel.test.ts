import { execFileSync } from "node:child_process"
import { existsSync, readFileSync } from "node:fs"
import { expect, test, vi } from "vitest"

interface Route { src?: string, dest?: string, handle?: string, headers?: Record<string, string>, continue?: boolean }
const { routes, ignoreCommand } = JSON.parse(readFileSync("vercel.json", "utf8")) as { routes: Route[], ignoreCommand: string }
/** public/_headers, which only Cloudflare reads. */
const cloudflare = Object.fromEntries(readFileSync("public/_headers", "utf8").replace(/^#.*\n/gm, "").split(/^(?=\S)/m).filter(b => b.trim()).map(block => {
	const [path, ...lines] = block.trim().split("\n")
	return [path, Object.fromEntries(lines.map(line => line.trim().split(/: (.*)/, 2)))]
}))

test("Vercel sends the files with the same headers as Cloudflare", () => {
	const before = routes.findIndex(r => r.handle === "filesystem"), found = routes.findIndex(r => r.handle === "hit")
	expect(routes.slice(0, before).find(r => r.headers)).toEqual({ src: "/.*", headers: cloudflare["/*"], continue: true })
	expect(routes.slice(found).find(r => r.headers)).toEqual({ src: "/assets/.*", headers: cloudflare["/assets/*"], continue: true })
})

test("every address is the relay, a file, or the page of the app, but not a file that is gone", () => {
	const goes = (path: string) => routes.find(r => r.dest && new RegExp(`^${r.src}$`).test(path))?.dest
	for (const [path, dest] of Object.entries({ "/dav/door": "/api/dav", "/dav/Koofr/Yggdrasil/a%20b.epub": "/api/dav", "/dav/": "/api/dav", "/": "/index.html", "/read/x": "/index.html", "/davos": "/index.html", "/assets/old-123.js": undefined, "/api/other": undefined }))
		expect([path, goes(path)]).toEqual([path, dest])
})

test("the relay is the same one, for the folder on Koofr or the one that was set", async () => {
	const server = vi.fn(async (_: string) => new Response("a book")), own = { "sec-fetch-site": "same-origin" }
	vi.stubGlobal("fetch", server)
	const status = async (path: string) => {
		vi.resetModules()
		return (await (await import("../api/dav")).default.fetch(new Request("https://app.example" + path, { headers: own }))).status
	}
	expect(await status("/dav/Koofr/Yggdrasil/a")).toBe(200)
	expect(await status("/dav/Koofr/Other/a")).toBe(404)
	expect(await status("/api/dav")).toBe(404)
	vi.stubEnv("UPSTREAM", "https://dav.example")
	vi.stubEnv("ROOT", "/dav/books/")
	expect(await status("/dav/books/a")).toBe(200)
	expect(server.mock.calls.map(([url]) => url)).toEqual(["https://app.koofr.net/dav/Koofr/Yggdrasil/a", "https://dav.example/dav/books/a"])
	vi.unstubAllEnvs()
	vi.unstubAllGlobals()
})

test("a build is left out only when nothing it is made of changed", () => {
	for (const path of ignoreCommand.match(/\.\.\/\S+/g)!)
		expect([path, existsSync(path)]).toEqual([path, true])
	// 0: left out, 1: built. An older state that is not known here counts as another one
	const code = (since: string | undefined, command = ignoreCommand) => {
		try {
			execFileSync("sh", ["-c", command], { env: { ...process.env, VERCEL_GIT_PREVIOUS_SHA: since }, stdio: "ignore" })
			return 0
		} catch (e) {
			return (e as { status: number }).status
		}
	}
	expect([code("HEAD"), code(undefined), code(""), code("0123456789012345678901234567890123456789")]).toEqual([0, 1, 1, 1])
})
