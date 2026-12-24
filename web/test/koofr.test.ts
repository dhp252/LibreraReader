import "fake-indexeddb/auto"
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { problemOf } from "../src/sync/writer"
import relay from "../worker/index"
import { put, tagOf } from "../worker/koofr"
import { serve } from "./dav"

// Koofr as it is taken to be: over WebDAV it writes whatever the file is by now; its own interface can be told.
const SITE = "https://app.example", ROOT = "/dav/Koofr/Yggdrasil/", P = "profile.Test/", BASIC = { user: "reader@example.com", password: "mật khẩu" }
const direct = fetch
let server: Awaited<ReturnType<typeof serve>>
beforeEach(async () => {
	server = await serve({ [P + "app-Progress.json"]: { a: { t: 1 } }, "Books/a.epub": "a book" })
	server.careful = false
	server.mounts = [{ id: "d-1", name: "Dropbox", isPrimary: false }, { id: "k-1", name: "Koofr", isPrimary: true }]
	vi.stubGlobal("location", { origin: SITE })
	vi.stubGlobal("fetch", (to: string, init: RequestInit) => !to.startsWith(SITE) ? direct(to, init)
		: relay.fetch(new Request(to, { ...init, headers: { ...init.headers, "sec-fetch-site": "same-origin" } }), { ASSETS: { fetch: direct }, UPSTREAM: server.url, ROOT, KOOFR: server.url }))
})
afterEach(() => {
	server.close()
	vi.unstubAllGlobals()
})
const open = async () => new (await import("../src/sync/dav")).Dav(ROOT, BASIC)
const status = (work: Promise<unknown>) => work.then(() => 0, e => problemOf(e).status)

test("a file is written only while it is as it was read, which Koofr's WebDAV does not see to", async () => {
	const dav = await open(), path = P + "app-Progress.json"
	expect(await dav.trial()).toBeUndefined()
	expect(await dav.trial()).toBeUndefined() // the file for it is there now
	const old = (await dav.look(path))!
	expect(old.tag).toBe(tagOf(new TextEncoder().encode(old.text).buffer as ArrayBuffer))
	server.put(path, { a: { t: 2 } }) // the phone was faster
	expect([await status(dav.put(path, "{}", old.tag)), await status(dav.put(path, "{}")), server.json(path)]).toEqual([412, 412, { a: { t: 2 } }])
	const now = (await dav.look(path))!, tag = await dav.put(path, '{"a":{"t":3}}', now.tag)
	expect([server.json(path), (await dav.look(path))!.tag]).toEqual([{ a: { t: 3 } }, tag])
	server.files.delete(path)
	expect(await status(dav.put(path, "{}", tag))).toBe(412)
	expect(server.files.has(path)).toBe(false)
})

test("a new file with letters of any kind, in a folder that is made first", async () => {
	const dav = await open(), path = P + "marks/Số đỏ + 100% & #1.epub.json"
	expect(await status(dav.put(path, "{}"))).toBe(404)
	await dav.folder(P + "marks")
	await dav.put(path, "{}")
	expect(server.text(path)).toBe("{}")
})

test("the word for the other devices and all that is read go by WebDAV", async () => {
	const dav = await open()
	await dav.word("profile.Test", "Web 1 web")
	expect([server.text(P + ".changed"), await (await dav.get("Books/a.epub")).text(), (await dav.list("Books")).length]).toEqual(["Web 1 web", "a book", 1])
	expect(server.log.some(x => x.path.includes("api"))).toBe(false)
})

test("nothing counts as safe when Koofr does not keep to it", async () => {
	const dav = await open()
	await dav.trial()
	server.careless = "over"
	expect(await dav.trial()).toBe("new")
	server.careless = "renames"
	expect(problemOf(await dav.trial().catch(e => e))).toMatchObject({ kind: "server", status: 502, detail: "put renamed" })
})

test("what Koofr's interface refuses does not sign the reader out, and says what it was", async () => {
	const dav = await open(), failure = async () => problemOf(await dav.trial().catch(e => e))
	server.fault = (_, path) => path.startsWith("/api") ? 401 : undefined
	expect(await failure()).toEqual({ kind: "server", status: 502, detail: "mounts 401" })
	server.fault = (_, path) => path.startsWith("/content") ? 403 : undefined
	expect(await failure()).toEqual({ kind: "server", status: 403, detail: "put 403" })
	server.fault = (_, path) => path.startsWith("/content") ? 507 : undefined
	expect(await failure()).toEqual({ kind: "full", status: 507, detail: "put 507" })
	server.fault = (_, path) => path.startsWith("/api") ? 429 : undefined
	expect(await failure()).toEqual({ kind: "locked", status: 429, detail: "mounts 429" }) // the app waits then
	server.fault = () => undefined
	server.mounts = [{ id: "d-1", name: "Dropbox", isPrimary: false }]
	expect(await failure()).toEqual({ kind: "server", status: 502, detail: "no mount" })
	server.mounts = [{ id: "k-1", name: "My files", isPrimary: true }] // the main place has another name there
	expect(await dav.trial()).toBeUndefined()
})

test("each way in which Koofr's interface may fail has its own words", async () => {
	const place = { id: "k", name: "Koofr", isPrimary: true }, body = new TextEncoder().encode("{}").buffer as ArrayBuffer
	const says = (...answers: (Response | Error)[]) => asked(null, ...answers), asked = (match: string | null, ...answers: (Response | Error)[]) => {
		vi.stubGlobal("fetch", async () => {
			const next = answers.shift() ?? new TypeError("no connection")
			if (next instanceof Error)
				throw next
			return next
		})
		return put("https://koofr.example", "Koofr/Yggdrasil/" + P + "marks/Số đỏ.epub.json", body, "Basic x", match)
	}
	const mounts = () => Response.json({ mounts: [place] }), hash = tagOf(body).slice(1, -1), broken = () => new Response('{"name":"S', { status: 200 })
	expect(await says(new TypeError("no connection"))).toEqual({ status: 502, why: "mounts no answer" })
	expect(await says(new Response("<html>"))).toEqual({ status: 502, why: "mounts not a list" })
	expect(await says(mounts(), new TypeError("cut off"))).toEqual({ status: 502, why: "put no answer" })
	expect(await says(mounts(), Response.json({ error: { code: "InvalidName", message: "Số đỏ.epub.json" } }, { status: 400 }))).toEqual({ status: 400, why: "put 400 error:code:InvalidName,message:S .epub.json" })
	expect(await says(mounts(), new Response(null, { status: 302 }))).toEqual({ status: 502, why: "put 302" })
	expect(await says(mounts(), broken())).toEqual({ status: 201, tag: undefined }) // the app looks at the file then
	expect(await says(mounts(), Response.json({ name: "Số đỏ.epub.json".normalize("NFD"), hash }))).toEqual({ status: 201, tag: tagOf(body) })
	// 400 may mean anything: what is there then tells
	const no = (status: number) => new Response("Bad request", { status }), file = (hash: string) => Response.json({ hash }), gone = () => new Response(null, { status: 404 }), tag = tagOf(body)
	expect(await says(mounts(), no(400), file("x"))).toEqual({ status: 412, why: "put 400 Bad request" }) // the name is taken
	expect(await says(mounts(), no(400), gone())).toEqual({ status: 404, why: "put 400 Bad request" }) // the folder is missing
	expect(await says(mounts(), no(400))).toEqual({ status: 400, why: "put 400 Bad request" })
	for (const status of [400, 404, 409]) {
		expect(await asked(tag, mounts(), no(status), file("x"))).toMatchObject({ status: 412 })
		expect(await asked(tag, mounts(), no(status), gone())).toMatchObject({ status: 412 })
		expect(await asked(tag, mounts(), no(status), file(hash))).toMatchObject({ status }) // it is as it should be, and refused all the same
	}
	expect([(await asked(tag, mounts(), no(409))).status, (await asked(tag, mounts(), no(400))).status]).toEqual([412, 400])
})
