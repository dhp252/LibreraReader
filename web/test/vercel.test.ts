import { execFileSync } from "node:child_process"
import { existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { afterEach, expect, test, vi } from "vitest"
import { partOf } from "../src/sync/may"

interface Route { src?: string, dest?: string, methods?: string[], transforms?: object[], handle?: string, headers?: Record<string, string>, continue?: boolean }
const { routes, ignoreCommand } = JSON.parse(readFileSync("vercel.json", "utf8")) as { routes: Route[], ignoreCommand: string }
/** public/_headers, which only Cloudflare reads. */
const cloudflare = Object.fromEntries(readFileSync("public/_headers", "utf8").replace(/^#.*\n/gm, "").split(/^(?=\S)/m).filter(b => b.trim()).map(block => {
	const [path, ...lines] = block.trim().split("\n")
	return [path, Object.fromEntries(lines.map(line => line.trim().split(/: (.*)/, 2)))]
}))

afterEach(() => {
	vi.unstubAllEnvs()
	vi.unstubAllGlobals()
})

test("Vercel sends the files with the same headers as Cloudflare", () => {
	const before = routes.findIndex(r => r.handle === "filesystem"), found = routes.findIndex(r => r.handle === "hit")
	expect(routes.slice(0, before).find(r => r.headers && r.continue)).toEqual({ src: "/.*", headers: cloudflare["/*"], continue: true })
	expect(routes.slice(found).find(r => r.headers)).toEqual({ src: "/assets/.*", headers: cloudflare["/assets/*"], continue: true })
})

test("every address is the relay, a file, or the page of the app, but not a file that is gone", () => {
	const goes = (path: string) => routes.find(r => r.dest && new RegExp(`^${r.src}$`).test(path))?.dest
	for (const [path, dest] of Object.entries({ "/dav/door": "/api/dav", "/dav/Koofr/Yggdrasil/a%20b.epub": "/api/dav", "/dav/": "/api/dav", "/": "/index.html", "/read/x": "/index.html", "/davos": "/index.html", "/assets/old-123.js": undefined, "/api/other": undefined }))
		expect([path, goes(path)]).toEqual([path, dest])
})

test("a big book goes past the relay, straight to its hidden name on Koofr, and nothing else does", async () => {
	const wide = routes.find(r => r.methods)!, to = (path: string) => new RegExp(`^${wide.src}$`).exec(path)?.[1], part = "/dav/Koofr/Yggdrasil/" + partOf("0123456789abcdef")
	expect([wide.methods, wide.dest, to("/wide" + part)]).toEqual([["PUT"], "https://app.koofr.net$1", part])
	for (const path of ["/wide/dav/Koofr/Yggdrasil/Books/a.epub", "/wide/dav/Koofr/Yggdrasil/.web-0123456789abcdef.part", "/wide" + part + "/x", "/wide" + part.replace("0", "%2f"), "/wide/api/v2" + part, "/x/wide" + part])
		expect([path, to(path)]).toEqual([path, undefined])
	expect(wide.headers).toMatchObject({ "X-Relay": "1" }) // or a 403 would be taken for the login in front
	expect(wide.transforms).toContainEqual({ type: "request.headers", op: "delete", target: { key: "cookie" } })
})

test("the relay is the same one, for the folder on Koofr or the one that was set", async () => {
	const server = vi.fn(async (_: string) => new Response("a book")), own = { "sec-fetch-site": "same-origin" }
	vi.stubGlobal("fetch", server)
	vi.stubEnv("UPSTREAM", undefined)
	vi.stubEnv("ROOT", undefined)
	const status = async (path: string) => {
		vi.resetModules()
		return (await (await import("../api/dav")).default.fetch(new Request("https://app.example" + path, { headers: own }))).status
	}
	expect(await status("/dav/Koofr/Yggdrasil/a")).toBe(200)
	expect(await status("/dav/Koofr/Other/a")).toBe(404)
	expect(await status("/api/dav")).toBe(404)
	expect(server.mock.calls.map(([url]) => url)).toEqual(["https://app.koofr.net/dav/Koofr/Yggdrasil/a"])
	const wide = async () => (await (await import("../api/dav")).default.fetch(new Request("https://app.example/dav/Koofr/Yggdrasil/a", { headers: own }))).headers.get("x-wide")
	expect(await wide()).toBe("/wide")
	// typed by hand, with or without the slashes
	for (const [upstream, root] of [["https://dav.example", "/dav/my books/"], ["https://dav.example/", "/dav/my books"], [" https://dav.example ", " dav/my books "]]) {
		server.mockClear()
		vi.stubEnv("UPSTREAM", upstream)
		vi.stubEnv("ROOT", root)
		expect([await status("/dav/my%20books/a"), await status("/dav/my%20books-of-others/a")]).toEqual([200, 404])
		expect(server.mock.calls.map(([url]) => url)).toEqual(["https://dav.example/dav/my%20books/a"])
		expect((await (await import("../api/dav")).default.fetch(new Request("https://app.example/dav/my%20books/a", { headers: own }))).headers.has("x-wide")).toBe(false) // that way leads to Koofr only
	}
})

test("a build is left out only when nothing it is made of changed", () => {
	for (const path of ignoreCommand.match(/\.\.\/\S+/g)!)
		expect([path, existsSync(path)]).toEqual([path, true])
	const home = mkdtempSync(join(tmpdir(), "ygg-")), web = join(home, "web"), css = "app/src/main/assets/app-Yggdrasil.css"
	const git = (...args: string[]) => execFileSync("git", ["-c", "user.name=x", "-c", "user.email=x@x", "-c", "commit.gpgsign=false", ...args], { cwd: home, encoding: "utf8" }).trim()
	const commit = (path: string) => {
		mkdirSync(join(home, path, ".."), { recursive: true })
		writeFileSync(join(home, path), String(Math.random()))
		git("add", ".")
		git("commit", "-qm", path)
		return git("rev-parse", "HEAD")
	}
	/** 0: left out, 1: built. */
	const code = (since: string | undefined) => {
		try {
			execFileSync("sh", ["-c", ignoreCommand], { cwd: web, env: { ...process.env, VERCEL_GIT_PREVIOUS_SHA: since, VERCEL_GIT_COMMIT_SHA: git("rev-parse", "HEAD") }, stdio: "ignore" })
			return 0
		} catch (e) {
			return (e as { status: number }).status
		}
	}
	git("init", "-q")
	const first = commit("web/a"), styles = commit(css), page = commit("web/b"), phone = commit("app/Phone.java")
	expect([code(first), code(styles), code(page)]).toEqual([1, 1, 0])
	expect(code(phone)).toBe(1) // the same state once more: somebody pressed "Redeploy"
	expect([code(undefined), code(""), code("0123456789012345678901234567890123456789")]).toEqual([1, 1, 1]) // the first of a branch, or an older one than Vercel fetches
})
