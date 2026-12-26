import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import { address, multistatus } from "../src/sync/dav"
import { marksOf } from "../src/sync/shape"
import { define, ended, failure, fresh, happens, held, login, page, served, server, signedIn as browser, store, tab, text } from "./browser"

const P = "profile.Librera/", MINUTE = 60_000, NFD = "Thơ".normalize("NFD")
const library = {
	"Books/Emma.epub": "emma", "Books/Novels/Flatland.epub": "flatland", "Books/Left out.pdf": "x", "Books/Half.epub.part": "x", "Books/.hidden/No.epub": "x",
	"Books/.covers/Emma.epub.json": { title: "Emma", author: "Jane Austen", year: "bad" }, "Books/.covers/Emma.epub.jpg": "picture",
	[P + "app-Progress.json"]: { "Emma.epub": { p: 0.5, pt: "words", t: Date.now() - MINUTE, dv: "Pixel 8" } },
	[P + "app-Recent.json"]: [{ path: "internal-storage:/Yggdrasil/Books/Novels/Flatland.epub", time: 5000 }, { path: "internal-storage:/Download/Virgil.epub", time: 7000 }, { path: "internal-storage:/Yggdrasil/Books/Deleted.epub", time: 7000 }],
	[P + "app-Favorite.json"]: [{ path: "internal-storage:/Other/Flatland.epub", time: 1 }],
	[P + "app-Exclude.json"]: [{ path: "internal-storage:/Yggdrasil/Books/Left out.pdf", time: 0 }],
	[P + "app-Tags2.json"]: { classics: ["/storage/emulated/0/Yggdrasil/Books/Emma.epub"], thơ: ["/x/Emma.epub", "/x/Emma.epub"], broken: 3 },
	[P + "app-Bookmarks.json"]: { 1000: { path: "a/Emma.epub", text: "here", p: 0.25, t: 1000, isF: true }, 1001: { text: "no book" }, 1002: null },
	[P + ".changed"]: "Pixel 8 1",
}

let data: AppData
const signedIn = async (tree: Record<string, string | object> = library) => data = await browser(tree)
/** All tabs were closed. */
const closed = () => {
	store.clear()
	held.delete("ygg.visit")
}
const book = (key: string, of = data) => of.get().books.find(b => b.key === key)

beforeEach(fresh)
afterEach(() => expect(ended().filter(m => m !== "PROPFIND" && m !== "GET")).toEqual([]))

test("only addresses the relay passes on are taken, and shown as typed", () => {
	expect(address(" app.koofr.net/dav/Koofr/Thơ của tôi ")).toEqual({ url: "https://app.koofr.net/dav/Koofr/Thơ của tôi/", path: "/dav/Koofr/Th%C6%A1%20c%E1%BB%A7a%20t%C3%B4i/" })
	expect(address("https://app.koofr.net/dav/Koofr/100%/").path).toBe("/dav/Koofr/100%25/")
	for (const no of ["", "https://example.com/dav/", "https://app.koofr.net/", "https://app.koofr.net/dav/../x/", "ftp://app.koofr.net/dav/", "https://me:secret@app.koofr.net/dav/", "https://app.koofr.net.evil.com/dav/x"])
		expect(() => address(no), no).toThrow("host")
})

test("reads listings of any style, and none that is not whole", () => {
	const one = (href: string, props: string) => `<D:response><D:href>${href}</D:href>${props}</D:response>`
	const ok = (prop: string) => `<D:propstat><D:prop>${prop}</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>`
	const all = `<?xml version="1.0"?><D:multistatus xmlns:D="DAV:"><!-- <D:response/> -->${one("https://h/dav/a/", ok(`<D:resourcetype><D:collection xmlns:x="y"/></D:resourcetype>`))}`
		+ one("/dav/a/R&amp;D%20%231.pdf", `<D:propstat><D:prop><D:getetag/></D:prop><D:status>HTTP/1.1 404 Not Found</D:status></D:propstat>` + ok(`<D:resourcetype/><D:getcontentlength>12</D:getcontentlength><D:getetag><![CDATA["a&b"]]></D:getetag>`))
		+ one("/dav/a/50%.epub", ok(`<D:resourcetype xmlns="q"/><D:getlastmodified>Tue, 06 Oct 2026 10:15:00 GMT</D:getlastmodified>`)) + "</D:multistatus>"
	expect(multistatus(all)).toEqual([
		{ at: ["dav", "a"], name: "a", dir: true, size: -1, modified: 0, tag: ":-1" },
		{ at: ["dav", "a", "R&D #1.pdf"], name: "R&D #1.pdf", dir: false, size: 12, modified: 0, tag: `"a&b"` },
		{ at: ["dav", "a", "50%.epub"], name: "50%.epub", dir: false, size: -1, modified: Date.UTC(2026, 9, 6, 10, 15), tag: "Tue, 06 Oct 2026 10:15:00 GMT:-1" },
	])
	expect(multistatus(all.replaceAll("D:", ""))).toEqual(multistatus(all))
	expect(multistatus(all.slice(0, -20))).toBeNull()
	expect(multistatus("<!doctype html><title>Sign in</title>")).toBeNull()
})

test("books with odd names are listed and opened", async () => {
	const names = ["a b#1.epub", "100%.epub", "50%25.epub", "what?.epub", "it's \"so\" & <so>.epub", "Thơ.epub", NFD + ".epub", "a+b;c=d.epub"]
	await signedIn(Object.fromEntries([["profile.Librera/app-Progress.json", {}], ...names.map(n => [`Books/${NFD} #?%/${n}`, "in " + n])]))
	expect(data.get().books.map(b => b.key).sort()).toEqual([...names].sort())
	for (const n of names)
		expect(await text(await data.open(n))).toBe("in " + n)
})

test("puts the phone's lists on the books by file name", async () => {
	await signedIn()
	expect(data.get()).toMatchObject({ state: "ready", profile: "profile.Librera", syncing: false, problem: undefined, elsewhere: [{ key: "Virgil.epub", recent: 7000 }] })
	expect(data.get().books.map(b => b.key).sort()).toEqual(["Emma.epub", "Flatland.epub"])
	expect(book("Emma.epub")).toMatchObject({ title: "Emma", author: "Jane Austen", type: "EPUB", readable: true, cover: true, here: false, favourite: false, tags: ["classics", "thơ"], place: { p: 0.5, dv: "Pixel 8" } })
	expect(book("Emma.epub")!.recent).toBe(0) // a place alone does not put it on the list
	expect(book("Flatland.epub")).toMatchObject({ title: "Flatland", author: "", path: "Novels/Flatland.epub", favourite: true, tags: [], recent: 5000, cover: false })
	expect(data.get().bookmarks).toEqual([{ t: 1000, book: "Emma.epub", path: "a/Emma.epub", text: "here", pt: undefined, p: 0.25, floating: true }])
	expect(await text((await data.cover("Emma.epub"))!)).toBe("picture")
	expect(await data.cover("Flatland.epub")).toBeNull()
})

test("fetches only what changed, and forgets what is gone", async () => {
	await signedIn()
	await data.open("Emma.epub")
	server.asked()
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("GET"))).toEqual([])
	server.put(P + "app-Progress.json", { "Flatland.epub": { p: 0.1, t: 9000 } })
	server.files.delete("Books/Emma.epub")
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("GET"))).toEqual(["GET " + P + "app-Progress.json"])
	expect(data.get().books.map(b => b.key)).toEqual(["Flatland.epub"])
	expect((await data.usage()).books).toBe(0)
})

test("works without ETags", async () => {
	await signedIn()
	server.tags = false
	await data.sync()
	server.asked()
	server.put(P + "app-Progress.json", { "Emma.epub": { p: 0.9, t: 9000 } })
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("GET"))).toEqual(["GET " + P + "app-Progress.json"])
	expect(book("Emma.epub")!.place!.p).toBe(0.9)
})

test("of two files with one name the newer one is the book, the other is not forgotten", async () => {
	await signedIn()
	expect(data.get().doubles).toEqual([])
	server.put("Books/Austen/Emma.epub", "a newer one") // the newest first or last, as the folders come
	server.put("Books/A/Austen/Emma.epub", "the newest")
	await data.sync()
	expect(book("Emma.epub")!.path).toBe("A/Austen/Emma.epub")
	expect(data.get().doubles.map(d => [d.key, d.path, d.size]).sort()).toEqual([["Emma.epub", "Austen/Emma.epub", 11], ["Emma.epub", "Emma.epub", expect.any(Number)]])
})

test("a listing that fails part way changes nothing", async () => {
	await signedIn()
	server.files.delete("Books/Emma.epub")
	for (const [fault, kind] of [[500, "server"], ["cut", "offline"], ["drop", "offline"], [429, "locked"], [404, "server"]] as const) {
		server.fault = (_, path) => path === "Books/Novels" ? fault : undefined
		await data.sync()
		expect([fault, data.get().problem?.kind, data.get().books.length]).toEqual([fault, kind, 2])
	}
	server.fault = () => undefined
	await data.sync()
	expect([data.get().problem, data.get().books.length]).toEqual([undefined, 1])
})

test("one file the server cannot give does not hold up the others", async () => {
	await signedIn()
	server.put(P + "app-Recent.json", [])
	server.put("Books/.covers/Flatland.epub.json", { title: "New" })
	for (const status of [500, 403]) {
		server.fault = (_, path) => path.endsWith("app-Recent.json") ? status : undefined
		await data.sync()
		expect([data.get().problem, book("Flatland.epub")!.title, book("Flatland.epub")!.recent]).toEqual([{ kind: "server", status }, "New", 5000])
	}
	server.fault = () => 403
	await data.sync()
	expect(data.get().problem).toEqual({ kind: "locked", status: 403 })
})

test("the first list shown is the right one already", async () => {
	await served(library)
	data = await tab()
	await data.start()
	const first = new Promise<string[]>(done => data.subscribe(() => data.get().books.length && done(data.get().books.map(b => `${b.key} ${b.place?.p ?? 0}`))))
	server.fault = (_, path) => path.endsWith("app-Tags2.json") ? 500 : undefined // one that fails does not hold it up
	await data.connect(login(), true)
	expect((await first).sort()).toEqual(["Emma.epub 0.5", "Flatland.epub 0"])
	await data.sync()
})

test("after one 401 nothing is sent, by any tab, until the next sign-in", async () => {
	await signedIn()
	const other = await tab()
	await other.start()
	server.password = "changed"
	server.asked()
	await data.sync()
	expect([server.asked().length, data.get().problem?.kind, data.get().books.length]).toEqual([1, "login", 2])
	const later = await tab()
	await later.start()
	for (const d of [data, other, later]) {
		await d.sync()
		expect(await failure(d.open("Emma.epub"))).toBe("login")
		expect(await d.cover("Emma.epub")).toBeNull()
	}
	expect(server.asked()).toEqual([])
	expect(await failure(data.connect(login({ password: "wrong" }), true))).toBe("login")
	expect(server.asked().length).toBe(1)
	await data.connect(login(), true)
	await data.sync()
	expect(data.get().problem).toBeUndefined()
	expect(await text(await later.open("Emma.epub"))).toBe("emma")
})

test("a login in front of the relay is not a refused password: nothing is lost, and it goes on after it", async () => {
	await signedIn()
	for (const fault of ["door", "moved"] as const) {
		server.fault = () => fault
		await data.sync()
		expect([data.get().problem?.kind, data.get().state, data.get().books.length]).toEqual(["door", "ready", 2])
		if (fault === "door")
			expect(data.get().problem).toEqual({ kind: "door", status: 401 }) // the message shows the number
		expect(await failure(data.test(login()))).toBe("door")
		server.fault = () => undefined
		await data.sync()
		expect(data.get().problem).toBeUndefined()
	}
})

test("a wrong password is sent once, however much is waiting", async () => {
	await signedIn({ ...library, ...Object.fromEntries([1, 2, 3, 4, 5, 6].flatMap(n => [[`Books/${n}.epub`, "x"], [`Books/.covers/${n}.epub.jpg`, "x"]])) })
	server.password = "changed"
	const later = await tab(), started = later.start()
	server.asked()
	await vi.waitFor(() => expect(later.get().books.length).toBe(8))
	await Promise.all([1, 2, 3, 4, 5, 6].map(n => later.cover(n + ".epub")))
	await started
	expect(server.asked().length).toBe(1)
})

test("the newest place wins, unless its clock is a day ahead", async () => {
	await signedIn()
	const phone = book("Emma.epub")!.place!, DAY = 24 * 60 * MINUTE
	const saved = data.savePlace("Emma.epub", { p: 0.6, pt: "next" })
	expect(book("Emma.epub")!.place).toMatchObject({ p: 0.6, pt: "next", dv: "Web" }) // before it is written
	await saved
	const mine = data.ownPlace("Emma.epub")!
	expect(mine.t).toBeGreaterThan(phone.t)
	const at = async (t: number) => {
		server.put(P + "app-Progress.json", { "Emma.epub": { p: 0.7, t, dv: "Tab" }, "Flatland.epub": { p: "x", t }, 3: null })
		await data.sync()
		return book("Emma.epub")!.place!.p
	}
	expect(await at(mine.t - 1)).toBe(0.6)
	expect(await at(Date.now() + 2 * DAY)).toBe(0.6)
	expect(await at(Date.now() + DAY / 2)).toBe(0.7)
	expect([data.ownPlace("Emma.epub")!.p, book("Flatland.epub")!.place]).toEqual([0.6, undefined])
	// the reader moves on here: newer than what it replaces, though this clock is behind
	await data.savePlace("Emma.epub", { p: 0.8, pt: "" })
	expect(book("Emma.epub")!.place!.p).toBe(0.8)
	const later = await tab()
	await later.start()
	expect([book("Emma.epub", later)!.place!.p, later.ownPlace("Emma.epub")!.p]).toEqual([0.8, 0.8])
})

test("AI results from before a clear are left out, and marks that make no sense", async () => {
	const ai = (updated: number, times: number[]) => ({ version: 2, updated, summaries: times.map(time => ({ key: "k" + time, title: "T", text: "S", time })), highlights: [{ key: "a", time: 900, quotes: [{ text: "q", page: 3, idea: 7 }, { text: 5 }], paragraphs: [{ text: "all of it", category: "main" }], ideas: [{ id: 7, text: "why" }] }] })
	const good = { t: 2, k: "highlight", col: "#FF0000", txt: { pre: "a", suf: "b", pg: 1, pc: 9 } }
	await signedIn({
		...library, [P + "ai-cleared.json"]: { "Emma.epub.json": { t: 500 }, "Flatland.epub.json": { t: 5000 } },
		[P + "ai/Emma.epub.json"]: ai(1000, [100, 800]), [P + "ai/Flatland.epub.json"]: ai(1000, [800]), [P + "ai/assist/Emma.epub.json"]: {},
		[P + "marks/Emma.epub.json"]: { good, bad: { ...good, k: "glitter" }, nowhere: { t: 1, k: "highlight" }, no: 5, ink: { t: 1, k: "ink", col: "red;x:y", ink: [{ pg: 0, p: [0, 0, 1, 1] }, { pg: 0, p: [0, 0, 1] }] } },
	})
	const emma = await data.ai("Emma.epub")
	expect(emma!.summaries.map(s => s.key)).toEqual(["k800"])
	expect(emma!.highlights[0].quotes).toEqual([{ text: "q", page: 3, idea: "why" }, { text: "all of it", category: "main", whole: true }])
	expect(await data.ai("Flatland.epub")).toBeNull()
	expect(await data.ai("None.epub")).toBeNull()
	expect((await data.marks("Emma.epub")).map(m => [m.id, m.col, m.ink?.length])).toEqual([["good", "#FF0000", undefined], ["ink", "#ffd400", 1]])
	expect(marksOf(["x"])).toEqual([])
})

test("brings what the AI tools of the phone made, without what was removed or cleared", async () => {
	await signedIn({
		...library, [P + "ai-cleared.json"]: { "Flatland.epub.json": { t: 5000 } },
		[P + "ai/Emma.epub.json"]: { version: 2, updated: 9, summaries: [] }, [P + "ai/study/Emma.epub.json"]: { "@book": { t: 9 } }, [P + "ai/map/Emma.epub.json"]: { "@book": { premise: "p", t: 9 } },
		[P + "ai/assist/Emma.epub.json"]: { "xray:a": { t: 9, ratings: [] }, "lens:bridge:a": { t: 9, del: true }, broken: 3 }, [P + "ai/other/Emma.epub.json"]: {},
		[P + "ai/assist/Flatland.epub.json"]: { "xray:a": { t: 4000 }, "xray:b": { t: 6000 } }, [P + "ai/study/Flatland.epub.json"]: { "@book": { t: 4000 } },
	})
	const { ai, assist, study, map } = await data.aiFiles("Emma.epub")
	expect([ai, study, map].map(x => JSON.parse(x))).toEqual([{ version: 2, updated: 9, summaries: [] }, { "@book": { t: 9 } }, { "@book": { premise: "p", t: 9 } }])
	expect(assist).toEqual({ "xray:a": { t: 9, ratings: [] } })
	expect(await data.aiFiles("Flatland.epub")).toEqual({ ai: "", assist: { "xray:b": { t: 6000 } }, study: "", map: "" })
	expect(await data.aiFiles("None.epub")).toEqual({ ai: "", assist: {}, study: "", map: "" })
	expect(server.asked().filter(x => x.includes("/ai/other/"))).toEqual([])
	server.put(P + "ai/assist/Emma.epub.json", { "xray:a": { t: 10, ratings: [1] } })
	await data.sync()
	expect((await data.aiFiles("Emma.epub")).assist).toEqual({ "xray:a": { t: 10, ratings: [1] } })
})

test("a damaged file keeps the last good copy", async () => {
	await signedIn()
	for (const damage of ["", "{", "[]", "null", "\"x\""]) {
		server.put(P + "app-Progress.json", damage)
		server.put(P + "app-Recent.json", damage === "[]" ? "{}" : damage)
		await data.sync()
		expect([damage, data.get().problem, book("Emma.epub")!.place?.p, book("Flatland.epub")!.recent]).toEqual([damage, undefined, 0.5, 5000])
	}
	server.asked()
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("GET"))).toEqual([]) // damaged for good: not asked again and again
	server.put(P + "app-Progress.json", {})
	await data.sync()
	expect(book("Emma.epub")!.place).toBeUndefined()
})

test("a download is shared, shown, stopped and kept", async () => {
	const big = "x".repeat(3_000_000)
	await signedIn({ ...library, "Books/Emma.epub": big })
	const shares = new Set<number>(), off = data.subscribe(() => shares.add(data.get().downloads["Emma.epub"]))
	server.asked()
	const [a, b] = await Promise.all([data.open("Emma.epub"), data.open("Emma.epub")])
	off()
	expect([a.name, a.size, b.size, server.asked()]).toEqual(["Emma.epub", big.length, big.length, ["GET Books/Emma.epub"]])
	expect([shares.has(0), [...shares].some(s => s > 0 && s < 1), data.get().downloads, book("Emma.epub")!.here]).toEqual([true, true, {}, true])

	await data.remove("Emma.epub")
	expect(book("Emma.epub")!.here).toBe(false)
	const stopped = [failure(data.open("Emma.epub")), failure(data.open("Emma.epub"))]
	await vi.waitFor(() => expect(data.get().downloads["Emma.epub"]).toBeDefined())
	data.stop("Emma.epub")
	const again = data.open("Emma.epub") // at once, while the first one is still ending
	expect(await Promise.all(stopped)).toEqual(["AbortError", "AbortError"])
	expect((await again).size).toBe(big.length)
	expect(data.get().downloads).toEqual({})

	// opens without a connection, also when the server had a newer one
	server.put("Books/Emma.epub", "second edition")
	await data.sync()
	server.fault = () => "drop"
	expect((await data.open("Emma.epub")).size).toBe(big.length)
	expect(await failure(data.open("Flatland.epub"))).toBe("offline")
	// or when the reader does not want to wait for it
	server.fault = () => "silent"
	const old = data.open("Emma.epub", true)
	await vi.waitFor(() => expect(data.get().downloads["Emma.epub"]).toBeDefined())
	data.stop("Emma.epub")
	expect((await old).size).toBe(big.length)
	const copy = failure(data.open("Emma.epub")) // but whoever saves it as a file wants the new one or none
	await vi.waitFor(() => expect(data.get().downloads["Emma.epub"]).toBeDefined())
	data.stop("Emma.epub")
	expect(await copy).toBe("AbortError")
	server.fault = () => undefined
	expect(await text(await data.open("Emma.epub"))).toBe("second edition")
})

test("a book of another length than listed is an error", async () => {
	await signedIn()
	for (const fault of ["short", "cut"] as const) {
		server.fault = method => method === "GET" ? fault : undefined
		expect(await failure(data.open("Emma.epub"))).toBe(fault === "short" ? "server" : "offline")
		expect(book("Emma.epub")!.here).toBe(false)
	}
})

test("what is not to be kept is gone at the next start", async () => {
	await signedIn()
	await data.connect(login(), false)
	await data.sync()
	expect(JSON.stringify(data.get())).not.toContain(server.password)
	await data.open("Emma.epub")
	await data.savePlace("Emma.epub", { p: 0.9, pt: "" }) // no great loss
	const reloaded = await tab()
	await reloaded.start()
	expect(reloaded.get().state).toBe("ready")
	closed()
	server.asked()
	const next = await tab()
	await next.start()
	expect(next.get()).toMatchObject({ state: "signed-out", books: [], account: undefined, waiting: [] })
	expect([(await next.usage()).books, server.asked()]).toEqual([0, []])
}, 10_000)

test("marks that were not sent outlive the visit, for the same person only, and the page can say so", async () => {
	const mark = (note: string) => ({ t: 5, ct: 5, k: "highlight" as const, col: "#ffd400", q: "words", note, txt: { pre: "", suf: "", pg: 0, pc: 9 } })
	for (const same of [true, false]) {
		await fresh()
		await signedIn({ ...library, [P + "marks/Emma.epub.json"]: { m1: mark("old"), m2: mark("private") }, [P + "marks/Flatland.epub.json"]: { m1: mark("private") }, [P + "ai/Emma.epub.json"]: { version: 2, summaries: [{ key: "a", text: "private" }] } })
		await data.connect(login(), false)
		await data.sync()
		await data.open("Emma.epub")
		await data.saveMark("Emma.epub", { id: "m1", ...mark("new") }, { id: "m1", ...mark("old") })
		await data.savePlace("Emma.epub", { p: 0.9, pt: "" })
		closed()
		const waiting = [{ kind: "marks", book: "Emma.epub", count: 1 }, { kind: "place" }], next = await tab(), other = await tab(), account = { user: server.user }
		await Promise.all([next.start(), other.start()])
		for (const { get } of [next, other])
			await vi.waitFor(() => expect(get()).toMatchObject({ state: "signed-out", books: [], account, waiting }))
		const { entries } = await import("../src/sync/store"), here = Object.fromEntries(await Promise.all((["kept", "tags", "copies", "kv"] as const).map(async name => [name, await entries<any>(name)])))
		expect([here.kept, here.tags, here.copies]).toEqual([[[P + "marks/Emma.epub.json", { m1: mark("old") }]], [], []])
		expect(here.kv.map(([name]: [string]) => name)).toEqual(["account", "device", "listing"])
		expect(JSON.stringify(here)).not.toMatch(/private|Austen/)
		if (!same)
			server.user = "someone@example.com"
		await next.connect(login(), true)
		expect([(await next.marks("Emma.epub")).map(m => m.note), next.get().waiting.length, next.ownPlace("Emma.epub")?.p]).toEqual(same ? [["new"], 2, 0.9] : [[], 0, undefined])
	}
}, 10_000)

test("a note that had two texts outlives the visit, and what is left of one can be saved to a file", async () => {
	const mark = { t: 5, ct: 5, k: "highlight" as const, col: "#ffd400", q: "words", note: "old", txt: { pre: "", suf: "", pg: 0, pc: 9 } }, path = P + "marks/Emma.epub.json"
	await fresh()
	await signedIn({ ...library, [path]: { m1: mark } })
	expect(data.get().account).toMatchObject({ kept: true })
	await data.connect(login(), false)
	await data.sync()
	expect(data.get().account).toMatchObject({ kept: false })
	const seen = (await data.marks("Emma.epub"))[0]
	server.put(path, { m1: { ...mark, note: "phone", t: Date.now() + 5000 } })
	await data.sync()
	await data.saveMark("Emma.epub", { ...seen, note: "web" }, seen)
	const next = await tab(), textOf = async () => JSON.parse(await (await next.copy()).text())
	closed()
	await next.start()
	await vi.waitFor(() => expect(next.get()).toMatchObject({ state: "signed-out", account: { user: server.user, kept: false }, waiting: [{ kind: "marks" }], clashes: [{ other: "phone" }] }))
	expect(await textOf()).toMatchObject({ earlier: [{ other: "phone" }], files: { [path]: { m1: { note: "web" } } } })

	// the pair alone is enough to stay
	await next.connect(login(), false)
	await next.sync()
	const { transaction } = await import("../src/sync/store")
	await transaction(["outbox"], "readwrite", s => void s.outbox.clear())
	closed()
	const last = await tab()
	await last.start()
	await vi.waitFor(() => expect(last.get()).toMatchObject({ state: "signed-out", waiting: [], clashes: [{ other: "phone" }] }))
	expect((await last.usage()).books).toBe(0)
	await last.connect(login(), true)
	await last.sync()
	expect(last.get().clashes).toMatchObject([{ other: "phone", now: "phone" }])
	await last.signOut(true)
	expect(last.get()).toMatchObject({ state: "signed-out", account: undefined, waiting: [], clashes: [] })
	await expect(last.copy()).rejects.toThrow()
}, 10_000)

test("while the tab of a visit is open but asleep, a new one says what waits there, and takes nothing of it away", async () => {
	await signedIn()
	await data.connect(login(), false)
	await data.sync()
	await data.saveMark("Emma.epub", { id: "m1", t: 5, ct: 5, k: "highlight", col: "#ffd400", note: "mine", txt: { pre: "", suf: "", pg: 0, pc: 9 } })
	store.clear() // it does not answer
	const next = await tab(), there = { state: "ready", waiting: [{ kind: "marks", book: "Emma.epub", count: 1 }] }
	await next.start()
	expect(next.get()).toMatchObject({ ...there, state: "signed-out", account: { user: server.user } })
	expect(await text(await next.copy())).toContain("mine")
	expect(data.get()).toMatchObject(there)
	await next.connect(login(), true)
	expect(next.get()).toMatchObject(there)
}, 10_000)

test("while a visit is at the login in front of the app, another tab takes nothing of it away", async () => {
	await signedIn()
	await data.connect(login(), false)
	await data.sync()
	await data.open("Emma.epub")
	await data.savePlace("Emma.epub", { p: 0.9, pt: "" })
	await data.saveMark("Emma.epub", { id: "m1", t: 5, ct: 5, k: "highlight", col: "#ffd400", txt: { pre: "", suf: "", pg: 0, pc: 9 } })
	const { read } = await import("../src/sync/store"), door = async () => (await read<{ door?: number }>("kv", "account"))!.door
	expect(happens("beforeunload")).toBe(false)
	data.leaving()
	expect(happens("beforeunload")).toBe(true) // nothing is asked on that way
	await vi.waitFor(async () => expect(await door()).toBeGreaterThan(0))
	const own = store.get("ygg.visit")!
	held.delete("ygg.visit") // the page is gone
	store.clear()
	const other = await tab()
	await other.start()
	expect([other.get().state, ...other.get().waiting.map(w => w.kind).sort()]).toEqual(["signed-out", "marks", "place"]) // the newest first, and both may be of one millisecond
	store.set("ygg.visit", own)
	const back = await tab()
	await back.start()
	expect([back.get().state, back.ownPlace("Emma.epub")!.p, book("Emma.epub", back)!.here, await door()]).toEqual(["ready", 0.9, true, undefined])
}, 10_000)

test("a tab of an older visit neither sends its password nor ends the newer visit", async () => {
	await signedIn()
	await data.connect(login(), false)
	await data.sync()
	await data.open("Emma.epub")
	const older = store.get("ygg.visit")!
	await new Promise(r => setTimeout(r, 2))
	await data.connect(login(), false)
	await data.sync()
	expect(store.get("ygg.visit")).not.toBe(older)
	store.set("ygg.visit", older) // as that tab has it; the newer one gives no answer either, both read the same store here
	server.asked()
	const next = await tab()
	await next.start()
	expect([next.get().state, server.asked(), (await next.usage()).books]).toEqual(["signed-out", [], 4])
}, 10_000)

test("the late answer of a tab that slept does not take the place of the newer visit", async () => {
	await signedIn()
	await data.connect(login(), false)
	const other = new BroadcastChannel("yggdrasil"), mine = JSON.parse(store.get("ygg.visit")!)
	other.postMessage({ visit: ["1", "old"] })
	other.postMessage({ ask: mine[0] })
	expect(await new Promise(got => other.onmessage = e => got(e.data))).toEqual({ visit: mine })
}, 10_000)

test("signing out keeps the books for the same person only", async () => {
	await signedIn()
	await data.open("Emma.epub")
	await data.savePlace("Emma.epub", { p: 0.9, pt: "" })
	await data.signOut(false)
	expect(data.get()).toMatchObject({ state: "signed-out", books: [], account: { user: server.user }, waiting: [{ kind: "place", count: 1 }] })
	server.asked()
	await data.sync()
	const later = await tab()
	await later.start()
	expect([later.get().state, later.get().waiting.length, server.asked()]).toEqual(["signed-out", 1, []])
	const { transaction, read } = await import("../src/sync/store"), account = await read<object>("kv", "account"), older = await tab()
	await transaction(["kv"], "readwrite", s => void s.kv.put({ ...account, waiting: undefined }, "account")) // signed out by a version that did not note it
	await older.start()
	expect(older.get()).toMatchObject({ state: "signed-out", account: { user: server.user }, waiting: [{ kind: "place", count: 1 }] })
	server.user = "Reader@Example.com" // the same person
	await later.connect(login(), true)
	expect([book("Emma.epub", later)!.here, later.ownPlace("Emma.epub")!.p]).toEqual([true, 0.9])
	await later.sync()

	server.user = "someone@example.com"
	await later.connect(login(), true)
	expect([(await later.usage()).books, later.ownPlace("Emma.epub")]).toEqual([0, undefined])
	await later.sync()
	expect(book("Emma.epub", later)!.here).toBe(false)
	await later.signOut(true)
	expect(later.get()).toMatchObject({ state: "signed-out", account: undefined, waiting: [] })
})

test("shows the profile last used, and none that was deleted", async () => {
	await signedIn({ ...library, "profile.Demo/app-Progress.json": { "Emma.epub": { p: 0.1, t: 1 } }, "profile.Old/app-Progress.json": {}, ".deleted-profiles.json": { "profile.Old": 1 } })
	expect(data.get()).toMatchObject({ profile: "profile.Librera", profiles: ["profile.Demo", "profile.Librera"] })
	await data.savePlace("Emma.epub", { p: 0.7, pt: "" })
	await data.useProfile("profile.Demo")
	expect([data.get().profile, book("Emma.epub")!.place!.p, data.ownPlace("Emma.epub"), data.get().books.length]).toEqual(["profile.Demo", 0.1, undefined, 3])
	const later = await tab()
	await later.start()
	expect(later.get().profile).toBe("profile.Demo")
	const seen: string[] = []
	data.subscribe(() => data.get().profile === "profile.New" && seen.push(String(book("Emma.epub")!.place?.p)))
	server.put("profile.New/app-Progress.json", { "Emma.epub": { p: 0.2, t: 1 } })
	await data.sync()
	await data.useProfile("profile.New")
	expect([seen[0], seen.at(-1), data.get().syncing]).toEqual(["0.2", "0.2", false]) // never a list without its places
	// of two choices at once the last one counts, and a comparison asked for meanwhile undoes neither
	await Promise.all([later.useProfile("profile.New"), later.sync(), later.useProfile("profile.Demo"), later.sync()])
	expect(later.get()).toMatchObject({ profile: "profile.Demo", syncing: false })
	server.put(".deleted-profiles.json", { "profile.Old": 1, "profile.Demo": 2 })
	await later.sync()
	expect([later.get().profile, book("Emma.epub", later)!.place!.p]).toEqual(["profile.Librera", 0.7])
})

test("test() keeps nothing, and names what is wrong with an address", async () => {
	await signedIn()
	expect(await data.test(login())).toEqual({ books: 3, profiles: 1 })
	const kinds = [login({ url: "https://example.com/dav/" }), login({ url: "app.koofr.net/dav/Koofr/Yggdrasil/None" }), login({ url: "app.koofr.net/dav/Koofr/Yggdrasil/Books" }), login({ password: "wrong" })]
	expect(await Promise.all(kinds.map(l => failure(data.test(l))))).toEqual(["host", "address", "address", "login"])
	server.fault = () => 405
	expect(await failure(data.test(login()))).toBe("notWebdav")
	server.fault = () => undefined
	await data.sync()
	expect(data.get().problem).toBeUndefined()
})

test("looks for news by itself, less often after failures, and not while hidden", async () => {
	// a minute lasts 40 ms here, and the half minute a request is waited for 300 ms
	const real = setTimeout
	vi.stubGlobal("setTimeout", (f: () => void, ms = 0, ...rest: []) => real(f, ms >= MINUTE ? ms / 1500 : ms === 30_000 ? 300 : ms, ...rest))
	const pause = (ms: number) => new Promise(r => real(r, ms))
	await signedIn()
	server.asked()
	await pause(150)
	expect(new Set(server.asked())).toEqual(new Set(["PROPFIND " + P + ".changed"]))
	server.put(P + "app-Progress.json", { "Emma.epub": { p: 0.9, t: 9 } })
	server.put(P + ".changed", "Tab 2")
	await vi.waitFor(() => expect(book("Emma.epub")!.place!.p).toBe(0.9))

	server.fault = () => 503
	await vi.waitFor(() => expect(data.get().problem).toEqual({ kind: "server", status: 503 }))
	server.asked()
	await pause(300)
	expect(server.asked().length).toBeLessThan(4) // after 1, 2 and 5 "minutes"
	server.fault = () => undefined
	await vi.waitFor(async () => { // a comparison under way may still end with the fault
		await data.sync()
		expect(data.get().problem).toBeUndefined()
	})

	page.hidden = true
	page.dispatchEvent(new Event("visibilitychange"))
	await pause(50)
	server.asked()
	await pause(150)
	expect(server.asked()).toEqual([])
	server.fault = () => "silent"
	await data.sync()
	expect(data.get().problem).toMatchObject({ kind: "offline", detail: "no answer" })
	vi.unstubAllGlobals()
})

test("other tabs hear of news and places", async () => {
	await signedIn()
	const other = await tab()
	await other.start()
	server.put(P + "app-Progress.json", { "Emma.epub": { p: 0.9, t: 9 } })
	await data.sync()
	await data.open("Flatland.epub")
	await vi.waitFor(() => expect([book("Emma.epub", other)!.place!.p, book("Flatland.epub", other)!.here]).toEqual([0.9, true]))
	await other.savePlace("Emma.epub", { p: 0.95, pt: "" })
	await vi.waitFor(() => expect(book("Emma.epub")!.place!.p).toBe(0.95))
	await data.signOut(true)
	await vi.waitFor(() => expect(other.get().state).toBe("signed-out"))
})

test("a browser that keeps nothing says so instead of hanging", async () => {
	define(globalThis, "indexedDB", undefined)
	await served(library)
	const data = await tab()
	await data.start()
	expect(data.get()).toMatchObject({ state: "signed-out", problem: { kind: "space" } })
	expect(await failure(data.connect(login(), true))).toBe("space")
})
