import { beforeEach, expect, test, vi } from "vitest"
import relay from "../worker/index"

const SITE = "https://app.example", ROOT = "/dav/Koofr/Yggdrasil/", OWN = { "sec-fetch-site": "same-origin", "sec-fetch-dest": "empty" }
const server = vi.fn<(url: string, init: { method: string, headers: [string, string][], redirect: string }) => Promise<Response>>()
vi.stubGlobal("fetch", server)
beforeEach(() => void server.mockReset().mockImplementation(async () => new Response("a book")))

const env = { ASSETS: { fetch: async (url: URL) => new Response("the page at " + url.pathname) }, UPSTREAM: "https://dav.example", ROOT }
const ask = (path: string, { method = "GET", headers = OWN as Record<string, string>, body }: { method?: string, headers?: Record<string, string>, body?: string } = {}) =>
	relay.fetch(new Request(SITE + path, { method, headers, body }), env)

test("passes a read on with the named headers only", async () => {
	await ask(ROOT + "Books/a%20b%5C.c.epub", { headers: { ...OWN, authorization: "Basic x", depth: "0", cookie: "c=1", "x-other": "1" } })
	const [url, init] = server.mock.calls[0]
	expect(url).toBe("https://dav.example" + ROOT + "Books/a%20b%5C.c.epub")
	expect(Object.fromEntries(init.headers)).toEqual({ authorization: "Basic x", depth: "0" })
	expect(init.redirect).toBe("manual")
})

test("gives back the named headers only, and never a password question", async () => {
	server.mockResolvedValue(new Response("no", { status: 401, headers: { "www-authenticate": "Basic", "set-cookie": "a=b", etag: "e", "cache-control": "public" } }))
	const answer = await ask(ROOT, { method: "PROPFIND", headers: { ...OWN, depth: "1" }, body: "<a/>" })
	expect(answer.status).toBe(401)
	expect(answer.headers.get("etag")).toBe("e")
	expect(answer.headers.get("cache-control")).toBe("no-store")
	expect(answer.headers.has("www-authenticate") || answer.headers.has("set-cookie")).toBe(false)
})

test("repeats a file's tag where nothing on the way weakens it, and gives no length that is not true", async () => {
	const head = { etag: '"v1"', "content-length": "20", "content-encoding": "gzip" }
	server.mockResolvedValueOnce(new Response("unpacked by the runtime", { headers: head })).mockResolvedValueOnce(new Response("a book", { headers: { "content-length": "6" } }))
	const packed = await ask(ROOT + "a.json"), plain = await ask(ROOT + "a.epub")
	expect([packed.headers.get("x-tag"), packed.headers.has("content-encoding"), packed.headers.has("content-length")]).toEqual(['"v1"', false, false])
	expect([plain.headers.get("x-tag"), plain.headers.get("content-length")]).toEqual([null, "6"])
})

test.each(["COPY", "PROPPATCH", "LOCK", "POST", "PATCH", "HEAD", "OPTIONS"])("%s is refused", async method => {
	expect((await ask(ROOT + "a", { method })).status).toBe(405)
	expect(server).not.toHaveBeenCalled()
})

test("a new book: up under a hidden name, then to its real one, or away again", async () => {
	const part = ROOT + "Books/.web-0123456789abcdef.part", to = ROOT + "Books/T%C3%B4i%20%26%20%231%20100%25/a.epub", F = { overwrite: "F" }
	const good = [["PUT", part, {}], ["MOVE", part, { destination: to, ...F }], ["MOVE", part, { destination: ROOT + "Books/a.PDF", overwrite: "T" }], ["DELETE", part, {}]] as const
	for (const [method, path, more] of good) {
		expect([method, (await ask(path, { method, headers: { ...OWN, ...more }, body: method === "PUT" ? "a book" : undefined })).status]).toEqual([method, 200])
		const [url, init] = server.mock.lastCall!, { "content-type": _, ...sent } = Object.fromEntries(init.headers)
		expect([url, init.method, sent]).toEqual(["https://dav.example" + path, method, "destination" in more ? { ...more, destination: "https://dav.example" + more.destination } : {}])
	}
	server.mockClear()
	const book = ROOT + "Books/a.epub", bad = [
		["DELETE", book, {}], ["DELETE", ROOT + "Books", {}], ["DELETE", ROOT + "Books/.covers/a.epub.jpg", {}], ["DELETE", ROOT + "Books/.web-x.part", {}], ["DELETE", ROOT + "Books/a/.web-0123456789abcdef.part", {}],
		["MOVE", book, { destination: to, ...F }], ["MOVE", part, F], ["MOVE", part, { destination: to }], ["MOVE", part, { destination: to, overwrite: "f" }],
		...["https://evil.example" + to, "//evil.example/a.epub", "/dav/Koofr/Other/a.epub", ROOT + "a.epub", ROOT + "Books/../a.epub", ROOT + "Books/%2e%2e/a.epub", ROOT + "Books/a%2f..%2fb.epub", ROOT + "Books/.covers/a.epub",
			ROOT + "Books/.a.epub", ROOT + "Books//a.epub", ROOT + "Books/a", ROOT + "Books/a.json", ROOT + "Books/a?x.epub", ROOT + "Books/a#x.epub", P + "a.epub"].map(destination => ["MOVE", part, { destination, ...F }] as const),
	] as const
	for (const [method, path, more] of bad)
		expect([method, path, more, (await ask(path, { method, headers: { ...OWN, ...more } })).status]).toEqual([method, path, more, 403])
	expect(server).not.toHaveBeenCalled()
})

test("tells of the way past it for what is too big, where there is one", async () => {
	const wide = async (more = {}) => (await relay.fetch(new Request(SITE + ROOT + "a", { headers: OWN }), { ...env, ...more })).headers.get("x-wide")
	expect([await wide(), await wide({ PAST: "/wide" })]).toEqual([null, "/wide"])
})

const P = ROOT + "profile.My%20Books/", TAG = { "if-match": '"v1"' }, NEW = { "if-none-match": "*" }
test("passes on the few writes the app makes, with what they hang on", async () => {
	const good = [
		["PUT", P + "app-Progress.json", TAG], ["PUT", P + "app-Bookmarks.json", NEW], ["PUT", P + "app-Favorite.json", TAG], ["PUT", P + "app-Recent.json", NEW], ["PUT", P + "app-Tags2.json", TAG], ["PUT", P + "marks/a%20b%23.epub.json", TAG], ["PUT", P + "stats/0a1b2c3d/2026-12.jsonl", NEW],
		["PUT", P + "ai/a%20b.epub.json", TAG], ["PUT", P + "ai/assist/%40library.json", TAG], ["PUT", P + "ai/study/a.epub.json", NEW], ["PUT", P + "ai/map/a.epub.json", NEW], ["PUT", P + "ai-cleared.json", TAG],
		["PUT", ROOT + ".web-check", NEW], ["PUT", P + ".changed", {}], ["MKCOL", ROOT + "Books", {}], ["MKCOL", P + "marks", {}], ["MKCOL", P + "stats", {}], ["MKCOL", P + "stats/0a1b2c3d", {}], ["MKCOL", P + "ai", {}], ["MKCOL", P + "ai/study", {}], ["MKCOL", P + "ai/map", {}],
	] as const
	for (const [method, path, more] of good) {
		const answer = await ask(path, { method, headers: { ...OWN, ...more }, body: method === "PUT" ? "{}" : undefined })
		expect([path, answer.status]).toEqual([path, 200])
		const [url, init] = server.mock.lastCall!
		expect([url, init.method, Object.fromEntries(init.headers)]).toEqual(["https://dav.example" + path, method, method === "PUT" ? { "content-type": "text/plain;charset=UTF-8", ...more } : more])
	}
})

test("and no other write", async () => {
	const bad = [
		[P + "app-Progress.json", {}], [P + "app-Progress.json", { "if-match": "*" }], [P + "app-Progress.json", { "if-match": 'W/"v1"' }], [P + "app-Progress.json", { "if-match": '"v1", "v2"' }], [P + "app-Progress.json", { ...TAG, ...NEW }],
		[P + "app-State.json", TAG], [P + "app-Exclude.json", TAG], [P + "app-Tags.json", TAG], [P + "app-Playlist.json", TAG], [P + "app-Recent.json", {}], [P + "ai/other/a.json", TAG], [P + "ai/a.epub", TAG], [P + "ai/study/a/b.json", TAG], [P + "ai/a.json", {}], [P + "ai/batches/a.json", TAG], [P + "marks/a/b.json", TAG], [P + "marks/a.epub", TAG], [P + "stats/me/2026-12.jsonl", TAG], [P + "stats/cleared.txt", TAG],
		[ROOT + "Books/a.epub", TAG], [ROOT + "Books/a.epub", NEW], [ROOT + ".deleted-profiles.json", TAG], [ROOT + "app-Progress.json", TAG], [ROOT + "Books/profile.x/app-Progress.json", TAG], [ROOT + ".changed", {}], [ROOT + ".web-check", {}],
	] as const
	for (const [path, more] of bad)
		expect([path, (await ask(path, { method: "PUT", headers: { ...OWN, ...more }, body: "{}" })).status]).toEqual([path, 403])
	expect((await ask(P + "app-Progress.json", { method: "PUT", headers: { ...OWN, ...TAG }, body: "" })).status).toBe(403)
	expect((await ask(ROOT + "profile.x/%2e%2e/Books/a", { method: "PUT", headers: { ...OWN, ...TAG }, body: "{}" })).status).toBe(403)
	for (const path of [ROOT, ROOT + "Books/x", ROOT + "profile.New", P + "ai/other", ROOT + "ai", P + "marks/x"])
		expect((await ask(path, { method: "MKCOL" })).status).toBe(403)
	expect(server).not.toHaveBeenCalled()
	const long = new Request(SITE + ROOT + "Books/a.epub", { method: "PUT", headers: { ...OWN, ...NEW }, body: "a book of 60 MB" })
	expect([(await relay.fetch(long, env)).status, long.bodyUsed]).toEqual([403, false])
})

test.each([
	"/dav/", "/dav/Koofr/Other/x", "/dav/Koofr/Yggdrasil2/x", ROOT + "../Other/x", ROOT + "%2e%2e/Other/x", ROOT + "..%2fOther", ROOT + "..%5cOther", ROOT + "a%5c..%5c..%5cOther",
	ROOT + "..;/Other", ROOT + "a%00", ROOT + "%ff", ROOT + "a?x=1",
])("%s is outside the folder", async path => {
	expect((await ask(path)).status).toBe(404)
	expect(server).not.toHaveBeenCalled()
})

test("answers this app's own code only", async () => {
	const status = async (headers: Record<string, string>) => (await ask(ROOT + "a", { headers })).status
	expect(await status({ "sec-fetch-site": "cross-site", origin: SITE })).toBe(403)
	expect(await status({ "sec-fetch-site": "none" })).toBe(403)
	expect(await status({ origin: "https://evil.example" })).toBe(403)
	expect(await status({})).toBe(403)
	expect(await status({ ...OWN, "sec-fetch-dest": "document" })).toBe(403)
	expect(await status({ ...OWN, "sec-fetch-dest": "script" })).toBe(403)
	expect(server).not.toHaveBeenCalled()
	expect(await status({ origin: SITE })).toBe(200)
})

test("every answer says it is the relay's, and the way out of a login in front leads to the app", async () => {
	server.mockResolvedValue(new Response("no", { status: 401 }))
	for (const [path, more] of [[ROOT], [ROOT + "a", { method: "DELETE" }], ["/dav/x"], [ROOT + "a", { headers: {} }]] as const)
		expect((await ask(path, more)).headers.get("x-relay")).toBe("1")
	const out = await ask("/dav/door", { headers: { "sec-fetch-site": "cross-site", "sec-fetch-dest": "document" } })
	expect([out.status, out.headers.get("location")]).toEqual([303, "/"])
})

test("does not follow the server elsewhere, and says so when it is gone", async () => {
	server.mockResolvedValue(new Response(null, { status: 302, headers: { location: "https://evil.example/" } }))
	const answer = await ask(ROOT + "a")
	expect([answer.status, answer.headers.get("location")]).toEqual([502, null])
	server.mockRejectedValue(new TypeError("down"))
	expect((await ask(ROOT + "a")).status).toBe(502)
})

test("every address of the app is its page, but not a file that is gone", async () => {
	expect(await (await ask("/read/x")).text()).toBe("the page at /")
	expect((await ask("/assets/old-123.js")).status).toBe(404)
})
