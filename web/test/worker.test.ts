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

test.each(["PUT", "DELETE", "MOVE", "COPY", "MKCOL", "PROPPATCH", "LOCK", "POST", "PATCH", "HEAD", "OPTIONS"])("%s is refused", async method => {
	expect((await ask(ROOT + "a", { method })).status).toBe(405)
	expect(server).not.toHaveBeenCalled()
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
