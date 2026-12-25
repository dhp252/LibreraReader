// Two devices and one folder: what is sent, when, and that nothing of the other device is lost.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import type { Bookmark, Mark } from "../src/types"
import type { Fault } from "./dav"
import { ended, failure, fresh, happens, held, login, page, server, signedIn as browser, store, tab, text } from "./browser"

const P = "profile.Librera/", MINUTE = 60_000, EMMA = P + "marks/Emma.epub.json", PLACES = P + "app-Progress.json", BOOKMARKS = P + "app-Bookmarks.json"
const long = Date.now() - 60 * MINUTE
const theirs = { t: long, ct: long, k: "highlight", col: "#ffd400", q: "handsome, clever, and rich", note: "first", txt: { pre: "a", suf: "b", pg: 0, pc: 9 }, later: "a field of a newer phone app" }
const library = {
	"Books/Emma.epub": "emma", "Books/Novels/Flatland.epub": "flatland",
	[PLACES]: { "Emma.epub": { p: 0.5, pt: "words", t: long, dv: "Pixel 8", view: { z: 100 } }, "Other.epub": { p: 0.123456789, t: 5 } },
	[P + "app-Recent.json"]: [{ path: "internal-storage:/Yggdrasil/Books/Novels/Flatland.epub", time: 5000 }],
	[BOOKMARKS]: { 1000: { path: "internal-storage:/Yggdrasil/Books/Emma.epub", text: "here", p: 0.25, t: 1000, isF: true, x: 1 } },
	[EMMA]: { m1: theirs, m2: { ...theirs, note: undefined } },
	[P + "app-State.json"]: { settings: true },
	[P + ".changed"]: "Pixel 8 1766400000000 v1.4.0",
}

let data: AppData
const signedIn = async (tree: Record<string, string | object> = library) => data = await browser(tree)
const writing = async (tree?: Record<string, string | object>) => {
	await signedIn(tree)
	await data.setWriting(true)
	await idle()
	server.asked()
	return data
}
/** Waits until nothing is being sent. */
const idle = (of = data) => vi.waitFor(() => expect([of.get().writing.sending, of.get().syncing]).toEqual([false, false]))
const mark = (id: string, more: Partial<Mark> = {}): Mark => ({ id, t: 0, ct: 0, k: "highlight", col: "#5fb236", q: "words", txt: { pre: "x", suf: "y", pg: 1, pc: 9 }, ...more })
const writes = () => server.asked().filter(x => /^(PUT|MKCOL|DELETE|MOVE)/.test(x))
const find = async (id: string, of = data) => (await of.marks("Emma.epub")).find(m => m.id === id)
/** The phone writes something else at some marks. */
const phone = (marks: object) => {
	server.put(EMMA, { ...server.json(EMMA), ...marks })
	server.put(P + ".changed", `Pixel 8 ${Date.now()} v1.4.0`)
}
/** This browser has no room for one kind of things. */
const full = (kind: string) => {
	const { put } = IDBObjectStore.prototype
	return vi.spyOn(IDBObjectStore.prototype, "put").mockImplementation(function (this: IDBObjectStore, value, key) {
		const done = put.call(this, value, key)
		return this.name === kind ? this.add(value, key) : done // refused, as there is one, and with it the whole step
	})
}
/** What goes wrong at the next file that is written: "lost" is written all the same. */
const once = (fault: Fault, then?: () => unknown) => {
	server.fault = (method, path) => {
		if (method !== "PUT" || path.endsWith(".changed"))
			return
		server.fault = () => undefined
		then?.()
		return fault
	}
}
/** Does something once a request for the marks is made, and before it reaches the server. */
const during = (method: string, work: () => Promise<unknown>) => {
	const real = fetch
	vi.stubGlobal("fetch", async (...ask: Parameters<typeof fetch>) => {
		if (ask[1]?.method === method && String(ask[0]).endsWith(EMMA)) {
			vi.unstubAllGlobals()
			await work()
		}
		return real(...ask)
	})
}

beforeEach(fresh)
afterEach(() => {
	vi.unstubAllGlobals() // a test that failed must not leave its clock to the next one
	expect(ended().filter(m => !["PROPFIND", "GET", "PUT", "MKCOL"].includes(m))).toEqual([])
})

test("nothing is written before it is allowed, and all of it is shown and waits", async () => {
	await signedIn()
	await data.savePlace("Emma.epub", { p: 0.6, pt: "next" })
	await data.saveMark("Emma.epub", mark("m3", { note: " " }))
	await data.saveMark("Emma.epub", { ...(await find("m1"))!, col: "#ff6666" })
	await data.removeMark("Emma.epub", "m2")
	await data.saveBookmark({ t: 2000, book: "Flatland.epub", text: "a line", p: 0.1, floating: false })
	await data.saveEvents([{ e: "page", b: "Emma.epub", pg: 3, w: 200, raw: 2 * MINUTE, m: "read" }])
	await data.send()
	happens("online")
	await data.sync()
	expect(writes()).toEqual([])
	expect((await data.marks("Emma.epub")).map(m => [m.id, m.col, m.note])).toEqual([["m1", "#ff6666", "first"], ["m3", "#5fb236", undefined]])
	expect(data.get().bookmarks.map(b => b.book)).toEqual(["Emma.epub", "Flatland.epub"])
	expect(data.get().waiting.map(({ kind, book, count }) => [kind, book, count])).toEqual([["place", "Emma.epub", 1], ["marks", "Emma.epub", 3], ["bookmarks", undefined, 1], ["time", undefined, 2]])
	const later = await tab() // and they outlive the page
	await later.start()
	expect([(await find("m3", later))!.q, later.get().waiting.length, later.get().bookmarks.length]).toEqual(["words", 4, 2])
	// taken back before it was ever sent: nothing is left of it
	await data.removeBookmark(2000)
	await data.removeMark("Emma.epub", "m3")
	expect(data.get().waiting.map(({ kind, count }) => [kind, count])).toEqual([["place", 1], ["marks", 2], ["time", 2]])
})

test("a change writes only what is different in it, over what came meanwhile, and into the profile it was made in", async () => {
	await signedIn({ ...library, "profile.Demo/marks/Emma.epub.json": {}, "profile.Demo/app-Bookmarks.json": {} })
	const seen = (await find("m1"))!, { m1, m2 } = server.json(EMMA)
	server.put(EMMA, { m1: { ...m1, note: "from the phone", t: Date.now() - 1000 }, m2 })
	server.put(P + ".changed", "Pixel 8 1766400000001 v1.4.0")
	await data.sync()
	await data.saveMark("Emma.epub", { ...seen, col: "#ff6666" }, seen)
	expect(await find("m1")).toMatchObject({ col: "#ff6666", note: "from the phone" })
	await data.removeMark("Emma.epub", "m1")
	await data.saveMark("Emma.epub", { ...seen, note: "again" }, seen) // it was taken away meanwhile: all of it comes back
	expect(await find("m1")).toEqual({ ...seen, note: "again", t: expect.any(Number) })
	await data.useProfile("profile.Demo")
	await data.saveMark("Emma.epub", { ...seen, note: "typed in the other one" }, seen, "profile.Librera")
	await data.saveBookmark({ t: 2000, book: "Emma.epub", text: "a", p: 0.1, floating: false }, undefined, "profile.Librera")
	expect([await data.marks("Emma.epub"), data.get().bookmarks]).toEqual([[], []])
	await data.useProfile("profile.Librera")
	expect([(await find("m1"))!.note, data.get().bookmarks.map(b => b.t).sort()]).toEqual(["typed in the other one", [1000, 2000]])
	await data.signOut(true)
	expect(await failure(data.saveMark("Emma.epub", seen))).toBe("login")
})

test("sends what changed, in the phone's own shape, and leaves everything else as it is", async () => {
	await writing()
	const before = { ...server.json(PLACES) }, t = Date.now()
	await data.savePlace("Emma.epub", { p: 0.6, pt: "next" })
	await data.savePlace("Flatland.epub", { p: 0.2, pt: "" })
	await data.saveMark("Emma.epub", mark("m3", { note: "mine", pdf: [{ pg: 1, r: [0.1234567, 0.2, 0.3, 0.4] }] }))
	await data.saveMark("Emma.epub", { ...(await find("m1"))!, col: "#ff6666" })
	await data.removeMark("Emma.epub", "m2")
	await data.saveBookmark({ t: 2000, book: "Flatland.epub", text: "a line", pt: "words", p: 0.1, floating: false })
	await data.saveBookmark({ ...data.get().bookmarks[0], text: "renamed" }, data.get().bookmarks[0])
	await data.saveEvents([{ e: "open", b: "Emma.epub", pgs: 9 }, { e: "page", b: "Emma.epub", pg: 3, w: 200, raw: 1000, m: "read" }])
	await data.send()
	expect(data.get()).toMatchObject({ waiting: [], writing: { on: true, sending: false, problem: undefined }, clashes: [] })

	const places = server.json(PLACES), marks = server.json(EMMA)
	expect(places).toEqual({ ...before, "Emma.epub": { p: 0.6, pt: "next", t: places["Emma.epub"].t, dv: "Web", view: { z: 100 } }, "Flatland.epub": { p: 0.2, t: places["Flatland.epub"].t, dv: "Web" } })
	expect(places["Emma.epub"].t).toBeGreaterThanOrEqual(t)
	expect(marks).toEqual({
		m1: { ...theirs, col: "#ff6666", t: marks.m1.t },
		m3: { t: marks.m3.t, ct: marks.m3.t, k: "highlight", col: "#5fb236", note: "mine", q: "words", txt: { pre: "x", suf: "y", pg: 1, pc: 9 }, pdf: [{ pg: 1, r: [0.12346, 0.2, 0.3, 0.4] }] },
	})
	expect(marks.m1.t).toBeGreaterThanOrEqual(t)
	expect(server.json(BOOKMARKS)).toEqual({
		1000: { path: "internal-storage:/Yggdrasil/Books/Emma.epub", text: "renamed", p: 0.25, t: 1000, isF: true, x: 1 },
		2000: { path: "internal-storage:/Yggdrasil/Books/Novels/Flatland.epub", text: "a line", pt: "words", p: 0.1, t: 2000, isF: false },
	})
	const [log] = [...server.files.keys()].filter(f => f.includes("/stats/")), lines = server.text(log)!.split("\n")
	expect(log).toMatch(/^profile\.Librera\/stats\/[\da-f]{8}\/\d{4}-\d\d\.jsonl$/)
	expect(lines.pop()).toBe("")
	expect(lines.map(l => JSON.parse(l)).map(({ ts, tz, ...l }) => [ts >= t, tz === -new Date().getTimezoneOffset(), l])).toEqual([
		[true, true, { e: "dev", id: log.split("/")[2], name: "Web" }], [true, true, { e: "open", b: "Emma.epub", pgs: 9 }], [true, true, { e: "page", b: "Emma.epub", pg: 3, w: 200, raw: 1000, m: "read" }],
	])
	expect(server.text(P + ".changed")).toMatch(/^Web \d{13} web$/)

	const asked = writes()
	expect(asked.at(-1)).toBe("PUT " + P + ".changed") // the word comes last, and once
	expect(asked.filter(x => x.endsWith(".changed")).length).toBe(1)
	await data.send()
	expect(writes()).toEqual([])
	// a comparison finds its own work and fetches nothing
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("GET"))).toEqual([])
	expect([data.get().books.find(b => b.key === "Emma.epub")!.place!.p, (await data.marks("Emma.epub")).map(m => m.id), data.get().log[0].sent]).toEqual([0.6, ["m1", "m3"], 3])
	// the log is added to
	await data.saveEvents([{ e: "close", b: "Emma.epub", p: 0.3 }])
	await data.send()
	expect(server.text(log)!.startsWith(lines.join("\n") + "\n")).toBe(true)
	expect(server.text(log)!.split("\n").length).toBe(5)
})

test("a tag made weak on the way costs no second look", async () => {
	await writing()
	server.packed = true
	await data.saveMark("Emma.epub", mark("m3"))
	server.asked()
	await data.send()
	expect([server.asked().filter(a => a.endsWith(EMMA)), server.json(EMMA).m3.q, data.get().waiting]).toEqual([["GET " + EMMA, "PUT " + EMMA], "words", []])
})

test("folders and files that are missing are made", async () => {
	await writing({ "Books/Emma.epub": "emma", [P + "app-State.json"]: {} })
	await data.saveMark("Emma.epub", mark("m3"))
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	await data.saveBookmark({ t: 2000, book: "Emma.epub", text: "a", p: 0.1, floating: false })
	await data.saveEvents([{ e: "open", b: "Emma.epub" }])
	await data.send()
	expect(data.get()).toMatchObject({ waiting: [], writing: { problem: undefined } })
	expect([Object.keys(server.json(EMMA)), server.json(PLACES)["Emma.epub"].p, server.json(BOOKMARKS)[2000].path]).toEqual([["m3"], 0.6, "internal-storage:/Yggdrasil/Books/Emma.epub"])
	expect(server.asked().filter(x => x.startsWith("MKCOL")).map(x => x.replace(/[\da-f]{8}$/, "id"))).toEqual(["MKCOL " + P + "marks", "MKCOL " + P + "stats", "MKCOL " + P + "stats/id"])
})

test("what the phone writes at the same moment stays, and the later text wins", async () => {
	await writing()
	const note = async (text: string) => find("m1").then(m1 => data.saveMark("Emma.epub", { ...m1!, note: text }, m1))
	await note("from the web")
	await data.saveMark("Emma.epub", mark("m3"))
	once(undefined, () => phone({ m4: { ...theirs, note: "new on the phone" }, m1: { ...theirs, note: "from the phone", t: Date.now() + 1000 }, m2: undefined })) // right before our file arrives
	await data.send()
	const now = server.json(EMMA)
	expect([Object.keys(now).sort(), now.m1.note, now.m1.later, now.m4.note]).toEqual([["m1", "m3", "m4"], "from the phone", theirs.later, "new on the phone"])
	expect(data.get().clashes).toMatchObject([{ book: "Emma.epub", id: "m1", q: theirs.q, mine: false, shown: "from the phone", other: "from the web" }])
	expect([data.get().waiting, (await find("m1"))!.note]).toEqual([[], "from the phone"])

	// the text that lost can be taken after all
	await data.settle(data.get().clashes[0], true)
	expect([data.get().clashes, (await find("m1"))!.note]).toEqual([[], "from the web"])
	await data.send()
	expect([server.json(EMMA).m1.note, data.get().clashes]).toEqual(["from the web", []])

	// and the other way round: the one written here is the later one
	await note("late")
	phone({ m1: { ...server.json(EMMA).m1, note: "earlier", t: server.json(EMMA).m1.t + 1 } })
	await new Promise(r => setTimeout(r, 5))
	await note("latest")
	await data.send()
	expect(server.json(EMMA).m1.note).toBe("latest")
	expect(data.get().clashes).toMatchObject([{ mine: true, shown: "latest", other: "earlier" }])
	await data.settle(data.get().clashes[0], false)
	expect([data.get().clashes, data.get().waiting]).toEqual([[], []])
})

test("the newest place wins on the server too", async () => {
	await writing()
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	server.put(PLACES, { ...server.json(PLACES), "Emma.epub": { p: 0.7, t: Date.now() + 5000, dv: "Pixel 8" }, "Other.epub": { p: 0.9, t: 6 } })
	const before = server.text(PLACES)
	await data.send()
	expect([server.text(PLACES), data.get().waiting, data.get().books.find(b => b.key === "Emma.epub")!.place!.p]).toEqual([before, [], 0.7])
	expect(writes()).toEqual([]) // nothing to say, nothing written, and no word left
})

test("a change made while another is on its way is not lost, nor one taken back", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	await data.saveMark("Emma.epub", mark("m5"))
	const [kept] = await Promise.all([new Promise<void>(done => {
		server.fault = (method, path) => {
			if (method === "PUT" && path === EMMA) {
				server.fault = () => undefined
				void Promise.all([data.removeMark("Emma.epub", "m3"), data.saveMark("Emma.epub", mark("m5", { note: "more" })), data.removeMark("Emma.epub", "m1")]).then(() => done())
			}
			return undefined
		}
	}), data.send()])
	await kept
	expect((await data.marks("Emma.epub")).map(m => [m.id, m.note])).toEqual([["m2", undefined], ["m5", "more"]])
	await data.send()
	expect(Object.keys(server.json(EMMA)).sort()).toEqual(["m2", "m5"])
	expect([server.json(EMMA).m5.note, data.get().waiting, data.get().clashes]).toEqual(["more", [], []])
})

test("when the answer is lost, the next try repeats nothing", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	await data.saveEvents([{ e: "open", b: "Emma.epub" }])
	server.fault = (method, path) => method === "PUT" && path === EMMA ? "lost" : undefined
	await data.send()
	expect(data.get()).toMatchObject({ waiting: [{ kind: "marks", count: 1 }, { kind: "time" }], writing: { problem: { kind: "offline" } } })
	expect(server.json(EMMA).m3.q).toBe("words") // it is there all the same
	server.fault = (method, path) => method === "PUT" && path.includes("/stats/") ? "lost" : undefined
	await data.send()
	await data.saveEvents([{ e: "close", b: "Emma.epub" }])
	server.fault = () => undefined
	server.asked()
	happens("online")
	await vi.waitFor(() => expect(data.get()).toMatchObject({ waiting: [], writing: { problem: undefined, sending: false } }))
	expect(writes().filter(x => x.startsWith("PUT") && !x.includes("/stats/"))).toEqual(["PUT " + P + ".changed"]) // the others are told of the mark
	const [log] = [...server.files.keys()].filter(f => f.includes("/stats/"))
	expect(server.text(log)!.trim().split("\n").map(l => JSON.parse(l).e)).toEqual(["dev", "open", "close"])
	expect(data.get().clashes).toEqual([])
})

test("what something between the server and this browser answers does not count as sent", async () => {
	await writing()
	const read = (n: number) => data.saveEvents([{ e: "page", b: "Emma.epub", pg: n, raw: MINUTE }]), all = [{ kind: "marks", count: 1 }, { kind: "place" }, { kind: "time", count: 1 }]
	const log = () => server.text([...server.files.keys()].find(f => f.includes("/stats/"))!)!, pages = () => log().trim().split("\n").map(l => JSON.parse(l).pg)
	const change = async (n: number) => {
		await data.saveMark("Emma.epub", mark("m3", { note: "web " + n }), await find("m3"))
		await data.savePlace("Emma.epub", { p: n / 10, pt: "" })
		await read(n)
	}
	const well = async (n: number) => {
		server.fault = () => undefined
		await data.send()
		expect([data.get().waiting, server.json(EMMA).m3.note, server.json(PLACES)["Emma.epub"].p, pages()]).toEqual([[], "web " + n, n / 10, [undefined, ...Array.from({ length: n }, (_, i) => i + 1)]])
	}
	await change(1)
	server.fault = method => method === "PUT" ? "page" : undefined
	await data.send()
	expect([data.get().waiting, data.get().writing.problem?.kind]).toMatchObject([all, "server"])
	await well(1)
	// the log is only added to: what comes in its place, or comes cut off, is not it
	for (const [n, fault] of [[2, "page"], [3, "short"]] as const) {
		await change(n)
		const before = log()
		server.fault = (method, path) => method === "GET" && path.includes("/stats/") ? fault : undefined
		await data.send()
		expect([log(), data.get().waiting, data.get().writing.problem?.kind]).toMatchObject([before, [{ kind: "time" }], "damaged"])
		await well(n)
	}
	// one that is so on the server is gone on with, as nobody else would mend it; it may end within a letter
	const path = [...server.files.keys()].find(f => f.includes("/stats/"))!, cut = Buffer.from(log().slice(0, -9))
	for (const half of [[], [0xc4], [0xe1], [0xe1, 0xba], [0xf0], [0xf0, 0x9f, 0x93]]) { // of nothing, "đ", "ế" and a picture
		server.put(path, Buffer.from([...cut, ...half]))
		await read(4)
		await data.send()
		expect([log().startsWith(cut + (half.length ? "\ufffd" : "") + "\n{"), data.get().waiting]).toEqual([true, []])
	}
})

test("what is taken back after a lost answer stays taken back, on the server too", async () => {
	await writing()
	const [m1, m2] = [(await find("m1"))!, (await find("m2"))!], [bookmark] = data.get().bookmarks, red = { ...m1, col: "#ff6666" }, noted = { ...m2, note: "typed" }, renamed = { ...bookmark, text: "renamed" }
	const steps: [change: () => Promise<void>, back: () => Promise<void>][] = [
		[() => data.saveMark("Emma.epub", mark("m3")), () => data.removeMark("Emma.epub", "m3")],
		[() => data.saveMark("Emma.epub", red, m1), () => data.saveMark("Emma.epub", m1, red)],
		[() => data.saveMark("Emma.epub", noted, m2), () => data.saveMark("Emma.epub", m2, noted)],
		[() => data.removeMark("Emma.epub", "m1"), () => data.saveMark("Emma.epub", m1)],
		[() => data.saveBookmark(renamed, bookmark), () => data.saveBookmark(bookmark, renamed)],
	]
	const seen = () => JSON.parse(JSON.stringify([server.json(EMMA), server.json(BOOKMARKS)], (name, v) => ["t", "later"].includes(name) ? undefined : v)), before = seen()
	for (const meanwhile of [false, true]) // after the answer is lost, or before
		for (const [change, back] of steps) {
			await change()
			let done: Promise<void> | undefined
			once("lost", () => meanwhile && (done = back()))
			await data.send()
			expect(seen()).not.toEqual(before)
			await (done ?? back())
			await data.send()
			await data.sync()
			expect([seen(), data.get().waiting, data.get().clashes]).toEqual([before, [], []])
		}
	expect([await find("m3"), (await find("m1"))!.col, (await find("m2"))!.note, data.get().bookmarks[0].text]).toEqual([undefined, m1.col, undefined, "here"])
})

test("a mark touched while another is on its way keeps what the phone wrote at it", async () => {
	for (const change of [{ col: "#33a1fd" }, { note: "from the web" }]) {
		await fresh()
		await writing()
		const [m1, m2] = [(await find("m1"))!, (await find("m2"))!]
		phone({ m2: { ...theirs, note: "from the phone", t: Date.now() - 1000 } })
		await data.saveMark("Emma.epub", { ...m1, col: "#ff6666" }, m1)
		let done: Promise<void> | undefined
		server.fault = (method, path) => {
			if (method === "GET" && path === EMMA)
				done ??= data.saveMark("Emma.epub", { ...m2, ...change }, m2)
			return undefined
		}
		await data.send()
		await done
		await data.send()
		expect([server.json(EMMA).m2, data.get().clashes]).toMatchObject(change.note ? [change, [{ id: "m2", shown: "from the web", other: "from the phone" }]] : [{ ...change, note: "from the phone" }, []])
	}
})

test("what is changed again while it is sent goes on from what the reader saw", async () => {
	const start = async () => {
		await fresh()
		await writing()
		const m2 = (await find("m2"))!, red = { ...m2, col: "#ff6666" }
		await data.saveMark("Emma.epub", red, m2)
		return red
	}
	for (const [ahead, won, lost] of [[-1000, "from the web", "from the phone"], [1000, "from the phone", "from the web"]] as const) {
		const red = await start()
		during("GET", async () => {
			await data.saveMark("Emma.epub", { ...red, note: "from the web" }, red)
			phone({ m2: { ...theirs, note: "from the phone", t: Date.now() + ahead } })
		})
		await data.send()
		await data.send()
		expect([server.json(EMMA).m2, data.get().clashes]).toMatchObject([{ col: "#ff6666", note: won }, [{ id: "m2", shown: won, now: won, other: lost }]])
	}
	// a note that was only seen here is none of ours
	await start()
	phone({ m2: { ...theirs, note: "phone 1", t: Date.now() - 2000 } })
	await data.sync()
	const seen = (await find("m2"))!
	during("GET", async () => {
		await data.saveMark("Emma.epub", { ...seen, col: "#33a1fd" }, seen)
		phone({ m2: { ...theirs, note: "phone 2", t: Date.now() - 1000 } })
	})
	await data.send()
	await data.send()
	expect([seen.note, server.json(EMMA).m2, data.get().clashes]).toMatchObject(["phone 1", { note: "phone 2", col: "#33a1fd" }, []])
})

test("of a note that is typed on while another comes, only the other is told", async () => {
	await writing()
	const m1 = (await find("m1"))!, pairs = () => data.get().clashes.map(c => c.other)
	await data.saveMark("Emma.epub", { ...m1, note: "a thought that" }, m1)
	phone({ m1: { ...theirs, note: "from the phone", t: Date.now() + 1000 } })
	await data.sync()
	await data.send()
	expect([(await find("m1"))!.note, pairs()]).toEqual(["from the phone", ["a thought that"]])
	const now = (await find("m1"))!, typed = { ...now, note: "a thought that goes on" }
	await data.saveMark("Emma.epub", typed, { ...now, note: "a thought that" })
	expect([(await find("m1"))!.note, pairs()]).toEqual(["a thought that goes on", ["from the phone"]])
	await data.saveMark("Emma.epub", { ...typed, col: "#33a1fd" }, typed) // a colour is no answer to a text
	await data.send()
	expect([server.json(EMMA).m1, pairs()]).toMatchObject([{ note: "a thought that goes on", col: "#33a1fd" }, ["from the phone"]])
})

test("a note that came when the page could not show it yet outlives the erasing of its mark", async () => {
	await writing()
	const [m1, m2] = [(await find("m1"))!, (await find("m2"))!], note = async () => {
		await data.send()
		await data.send()
		return [server.json(EMMA).m2?.note, (await find("m2"))?.note, data.get().waiting, data.get().clashes]
	}
	phone({ m2: { ...theirs, note: "phone 1", t: Date.now() - 2000 } })
	await data.saveMark("Emma.epub", { ...m1, col: "#ff6666" }, m1)
	during("PUT", () => data.removeMark("Emma.epub", "m2", m2)) // the file was read and is kept, but not shown
	expect(await note()).toEqual(["phone 1", "phone 1", [], []])
	// erased and put back
	phone({ m2: { ...theirs, note: "phone 2", t: Date.now() - 1000 } })
	await data.sync()
	await data.removeMark("Emma.epub", "m2", { ...m2, note: "phone 1" })
	await data.saveMark("Emma.epub", { ...m2, note: "phone 1" }, { ...m2, note: "phone 1" })
	expect(await note()).toEqual(["phone 2", "phone 2", [], []])
	// one that was seen goes with its mark, and comes back with it
	const seen = (await find("m2"))!
	await data.removeMark("Emma.epub", "m2", seen)
	expect(await note()).toEqual([undefined, undefined, [], []])
	await data.saveMark("Emma.epub", seen, seen)
	expect(await note()).toEqual(["phone 2", "phone 2", [], []])
	// written at on a phone that did not know of the erasing yet: put back over a note that was not shown, it says so
	await data.removeMark("Emma.epub", "m2", seen)
	await note()
	phone({ m2: { ...theirs, note: "phone 3", t: Date.now() } })
	await data.sync()
	await data.saveMark("Emma.epub", seen)
	expect(await note()).toMatchObject(["phone 2", "phone 2", [], [{ id: "m2", mine: true, shown: "phone 2", other: "phone 3" }]])
})

test("a note with two texts is told of, and once", async () => {
	await writing()
	const m1 = (await find("m1"))!, others = () => data.get().clashes.map(c => c.other)
	// written over the phone's, and the answer is lost
	phone({ m1: { ...theirs, note: "phone 1", t: Date.now() - 1000 } })
	await data.saveMark("Emma.epub", { ...m1, note: "web 1" }, m1)
	once("lost")
	await data.send()
	await data.send()
	expect([server.json(EMMA).m1.note, others()]).toEqual(["web 1", ["phone 1"]])
	// the phone's is compared before, and then the colour is changed here
	await data.setWriting(false)
	const now = (await find("m1"))!
	await data.saveMark("Emma.epub", { ...now, note: "web 2" }, now)
	phone({ m1: { ...theirs, note: "phone 2", t: Date.now() + 1000 } })
	await data.sync()
	const seen = (await find("m1"))!
	await data.saveMark("Emma.epub", { ...seen, col: "#ff6666" }, seen)
	await data.setWriting(true)
	await idle()
	expect([server.json(EMMA).m1, others()]).toMatchObject([{ note: "phone 2", col: "#ff6666" }, ["web 2", "phone 1"]])
	// written here over one that was not on the page yet
	phone({ m1: { ...theirs, note: "phone 3", t: Date.now() + 2000 } })
	await data.sync()
	await data.saveMark("Emma.epub", { ...seen, note: "web 3" }, seen)
	await data.send()
	expect([server.json(EMMA).m1.note, others()]).toEqual(["web 3", ["phone 3", "web 2", "phone 1"]])
	// and a bookmark
	const [bookmark] = data.get().bookmarks
	server.put(BOOKMARKS, { 1000: { ...server.json(BOOKMARKS)[1000], text: "named on the phone" } })
	await data.saveBookmark({ ...bookmark, text: "named here" }, bookmark)
	await data.send()
	expect(data.get().clashes[0]).toMatchObject({ profile: "profile.Librera", book: "Emma.epub", id: "1000", shown: "named here", now: "named here", other: "named on the phone" })
	await data.settle(data.get().clashes[0], true)
	await data.send()
	expect([server.json(BOOKMARKS)[1000].text, others()]).toEqual(["named on the phone", ["phone 3", "web 2", "phone 1"]])
})

test("what the phone wrote at a bookmark stays or is told of, when the reader did not see it", async () => {
	await writing()
	const [bookmark] = data.get().bookmarks, name = (text: string) => server.put(BOOKMARKS, { 1000: { ...server.json(BOOKMARKS)[1000], text } }), pairs = () => data.get().clashes.map(c => [c.shown, c.other])
	name("phone 1")
	await data.sync()
	await data.saveBookmark({ ...bookmark, text: "web 1" }, bookmark) // typed over the one before
	await data.send()
	expect([server.json(BOOKMARKS)[1000].text, pairs()]).toEqual(["web 1", [["web 1", "phone 1"]]])
	const [seen] = data.get().bookmarks
	name("phone 2")
	await data.sync()
	await data.removeBookmark(1000, seen)
	await data.saveBookmark(seen, seen) // the message "Bookmark deleted" offers that
	await data.send()
	expect([server.json(BOOKMARKS)[1000].text, data.get().bookmarks[0].text, pairs().length]).toEqual(["phone 2", "phone 2", 1])
})

test("a bookmark that is deleted and put back leads to the same file on the phone", async () => {
	const elsewhere = { path: "internal-storage:/Download/Virgil.epub", text: "Arma", pt: "Arma virumque", p: 0.4, t: 2000, isF: false }
	await writing({ ...library, [BOOKMARKS]: { 2000: elsewhere } })
	const [bookmark] = data.get().bookmarks
	for (const sent of [false, true]) {
		await data.removeBookmark(2000, bookmark)
		if (sent)
			await data.send()
		await data.saveBookmark(bookmark, bookmark)
		await data.send()
		expect(server.json(BOOKMARKS)).toEqual({ 2000: elsewhere })
	}
})

test("the text that lost is taken wherever its note is now", async () => {
	await writing({ ...library, "profile.Demo/marks/Emma.epub.json": {} })
	const both = async (text: string) => {
		const now = (await find("m1"))!
		await data.saveMark("Emma.epub", { ...now, note: "web " + text }, now)
		phone({ m1: { ...server.json(EMMA).m1, note: "phone " + text, t: Math.max(Date.now(), server.json(EMMA).m1.t) + 1000 } })
		await data.send()
		expect(data.get().clashes).toMatchObject([{ shown: "phone " + text, now: "phone " + text, other: "web " + text }])
	}
	await both("1")
	await data.useProfile("profile.Demo") // which has no such mark
	expect(data.get().clashes[0]).toMatchObject({ profile: "profile.Librera", now: "phone 1" })
	await data.settle(data.get().clashes[0], true)
	await data.useProfile("profile.Librera")
	expect([(await find("m1"))!.note, data.get().clashes]).toEqual(["web 1", []])
	await data.send()

	// a third text is there by now: the two change places, and it can be brought back
	await both("2")
	phone({ m1: { ...server.json(EMMA).m1, note: "phone 3", t: Math.max(Date.now(), server.json(EMMA).m1.t) + 1000 } })
	await data.sync()
	expect(data.get().clashes).toMatchObject([{ shown: "phone 2", now: "phone 3" }])
	await data.settle(data.get().clashes[0], true)
	expect([(await find("m1"))!.note, data.get().clashes]).toMatchObject(["web 2", [{ shown: "web 2", now: "web 2", other: "phone 3" }]])
	await data.settle(data.get().clashes[0], true)
	expect([(await find("m1"))!.note, data.get().clashes]).toEqual(["phone 3", []])
	await data.send()

	// and when there is no mark, the text that is only here stays
	await both("4")
	phone({ m1: undefined })
	await data.sync()
	const [clash] = data.get().clashes
	expect([clash.now, await failure(data.settle(clash, true)), data.get().clashes.length]).toEqual([undefined, "gone", 1])
	await data.settle(clash, false)
	expect(data.get().clashes).toEqual([])
})

test("what was erased here and written at on the phone has both, and a change taken back is not sent", async () => {
	await writing()
	const m1 = (await find("m1"))!, m2 = (await find("m2"))!
	await data.removeMark("Emma.epub", "m1")
	await data.send()
	phone({ m1: { ...theirs, col: "#33a1fd", note: "from the phone", t: Date.now() + 1000 } })
	await data.saveMark("Emma.epub", { ...m1, k: "underline" }) // taken back, and it is not known here yet
	await data.send()
	expect(server.json(EMMA).m1).toMatchObject({ note: "from the phone" })

	await data.saveMark("Emma.epub", { ...m2, col: "#ff6666" }, m2)
	await data.saveMark("Emma.epub", m2, { ...m2, col: "#ff6666" })
	server.asked()
	await data.send()
	expect([writes(), data.get().waiting]).toEqual([[], []])
	// nor does it bring back what was erased on the phone meanwhile
	await data.setWriting(false)
	await data.saveMark("Emma.epub", { ...m2, col: "#ff6666" }, m2)
	await data.saveMark("Emma.epub", m2, { ...m2, col: "#ff6666" })
	phone({ m2: undefined })
	await data.sync()
	expect(await find("m2")).toBeUndefined()
	await data.setWriting(true)
	await idle()
	expect([server.json(EMMA).m2, data.get().waiting]).toEqual([undefined, []])
	// one that both erased and that is put back here is new
	await data.setWriting(false)
	const now = (await find("m1"))!
	await data.removeMark("Emma.epub", "m1", now)
	phone({ m1: undefined })
	await data.sync()
	await data.saveMark("Emma.epub", now, now)
	await data.setWriting(true)
	await idle()
	expect(server.json(EMMA).m1).toMatchObject({ note: "from the phone" })
	// a pen as wide as the phone can hold it: another width would be a change there, and bring a stroke back that was erased here
	await data.saveMark("Emma.epub", mark("m3", { k: "ink", ink: [{ pg: 0, w: 0.0123, p: [0.1, 0.2, 0.3, 0.4] }] }))
	await data.send()
	expect(server.json(EMMA).m3.ink[0].w).toBe(Math.fround(0.0123))
})

test("a full browser says what it did not keep, and still opens the library", async () => {
	await writing()
	await data.setWriting(false)
	const m1 = (await find("m1"))!, blue = { ...m1, col: "#33a1fd" }, refusing = full("outbox")
	expect([await failure(data.saveMark("Emma.epub", { ...m1, col: "#ff6666" }, m1)), (await find("m1"))!.col, data.get().waiting]).toEqual(["space", m1.col, []])
	const { transaction, entries } = await import("../src/sync/store"), id = JSON.stringify(["/dav/Koofr/Yggdrasil/", server.user])
	expect(await entries("kv", "late ")).toEqual([])
	// one that a tab wrote down before it was closed: it waits, and those after it
	const late = { id, path: EMMA, key: "m2", set: { col: "#ff6666", t: Date.now() }, book: "Emma.epub", since: Date.now() }
	await transaction(["kv"], "readwrite", s => void s.kv.put(late, "late 1"))
	const later = await tab()
	await later.start()
	expect([later.get().state, later.get().books.length, (await find("m2", later))!.col, await failure(later.saveMark("Emma.epub", blue, m1))]).toEqual(["ready", 2, theirs.col, "space"])
	refusing.mockRestore()
	await later.saveMark("Emma.epub", blue, m1)
	expect([(await find("m1", later))!.col, (await find("m2", later))!.col, later.get().waiting]).toMatchObject([blue.col, "#ff6666", [{ count: 2 }]])
	// what a tab of another account wrote down last goes nowhere, but that of an earlier sign-in of this one does
	await transaction(["kv"], "readwrite", s => {
		s.kv.put({ ...late, id: "another", key: "m1", set: { col: "#000000", t: Date.now() } }, "late 2")
		s.kv.put({ ...late, set: { col: "#5fb236", t: Date.now() } }, "late 3")
	})
	await later.sync()
	expect([(await find("m1", later))!.col, (await find("m2", later))!.col, await entries("kv", "late ")]).toEqual([blue.col, "#5fb236", []])
})

test("one file the server does not take holds up nothing else, and says so", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	await data.saveMark("Flatland.epub", mark("m1"))
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	server.fault = (method, path) => method === "PUT" && path === EMMA ? 403 : undefined
	await data.send()
	expect(data.get()).toMatchObject({ waiting: [{ kind: "marks", book: "Emma.epub", status: 403 }], writing: { problem: { kind: "server", status: 403 } } })
	expect(data.get().writing.next).toBeGreaterThan(Date.now())
	expect([server.json(PLACES)["Emma.epub"].p, Object.keys(server.json(P + "marks/Flatland.epub.json"))]).toEqual([0.6, ["m1"]])
	expect(server.text(P + ".changed")).toMatch(/^Web /)
	// locked by itself, which says nothing about the others; without any room there nothing goes, and that is about no file
	for (const [status, kind, there] of [[423, "server", true], [507, "full", false]] as const) {
		const id = "m" + status
		server.fault = (method, path) => method === "PUT" && path === EMMA ? status : undefined
		await data.setWriting(false)
		await data.setWriting(true) // forgets the refusals before
		await idle()
		expect(data.get().waiting.map(w => w.status)).toEqual([there ? status : undefined])
		await data.saveMark("Flatland.epub", mark(id))
		server.put(EMMA, { ...server.json(EMMA), m2: { ...theirs, note: "phone " + status } })
		const { changes } = data.get()
		await data.send()
		expect([(await find("m2"))!.note, data.get().changes > changes]).toEqual(["phone " + status, true]) // it was read, though ours was not taken
		expect([data.get().writing.problem, id in server.json(P + "marks/Flatland.epub.json"), data.get().waiting.find(w => w.book === "Emma.epub")!.status]).toEqual([{ kind, status }, there, there ? status : undefined])
	}
	// cut off on the server: never taken for an empty list
	server.fault = () => undefined
	for (const damage of ["", "{\"m1\":", "[]"]) {
		server.put(EMMA, damage)
		await data.send()
		expect([server.text(EMMA), data.get().writing.problem]).toEqual([damage, { kind: "damaged", detail: EMMA }])
	}
	server.put(EMMA, { m9: theirs })
	await data.send()
	expect([Object.keys(server.json(EMMA)), data.get().waiting]).toEqual([["m9", "m3"], []])
})

test("after a refused login everything waits for the next one", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	const { password } = server
	server.password = "changed"
	await data.send()
	expect(server.asked().length).toBe(1)
	await data.send()
	expect([server.asked().length, data.get().problem?.kind, data.get().waiting.length]).toEqual([0, "login", 1])
	server.password = password
	await data.connect(login(), true)
	await vi.waitFor(() => expect(Object.keys(server.json(EMMA))).toContain("m3"), 5000)
	// signed out with something left: it is sent after the next sign-in of the same person
	await data.saveMark("Emma.epub", mark("m4"))
	await data.signOut(false)
	await data.connect(login(), true)
	await vi.waitFor(() => expect(Object.keys(server.json(EMMA))).toContain("m4"), 5000)
}, 15_000)

test("what waits behind a login in front goes as soon as another tab got through", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	server.fault = () => "door"
	for (let i = 0; i < 4; i++) { // by now it would wait a quarter of an hour
		await data.send()
		await data.sync()
	}
	expect(data.get()).toMatchObject({ problem: { kind: "door" }, writing: { problem: { kind: "door" } }, waiting: [{ kind: "marks" }] })
	server.fault = () => undefined
	const other = await tab()
	await other.start()
	await vi.waitFor(() => expect(data.get()).toMatchObject({ problem: undefined, writing: { problem: undefined }, waiting: [] }), 5000)
	expect(Object.keys(server.json(EMMA))).toContain("m3")
}, 15_000)

test("only a server that keeps two devices apart is written to, and only with the right time", async () => {
	await signedIn()
	await data.saveMark("Emma.epub", mark("m4"))
	const held = async () => {
		await data.send()
		const { writing, waiting } = data.get()
		expect([writing.on, writing.trying, writing.next! > Date.now(), waiting.length, writes().filter(x => x !== "PUT .web-check")]).toEqual([true, true, true, 1, []])
		return writing.problem
	}
	server.careful = false
	await data.setWriting(true)
	expect(await held()).toEqual({ kind: "unsafe", detail: "new" })
	server.careful = true
	server.tags = false
	expect(await held()).toEqual({ kind: "unsafe", detail: "no tag" })
	server.tags = true
	server.ahead = -5 * MINUTE
	expect(await held()).toEqual({ kind: "clock", detail: "-5" })
	server.ahead = MINUTE
	server.put(P + ".changed", "Pixel 8 1766400000000")
	expect(await held()).toEqual({ kind: "phone", detail: "Pixel 8" })
	expect(await data.copies()).toEqual([])
	server.files.delete(P + ".changed")
	await data.send()
	expect([data.get().writing, data.get().waiting, server.json(EMMA).m4.q, (await data.copies()).length]).toEqual([{ on: true, sending: false }, [], "words", 1])
	server.ahead = 5 * MINUTE
	await data.saveMark("Emma.epub", mark("m3"))
	await data.send()
	expect([data.get().writing.problem, server.json(EMMA).m3]).toEqual([{ kind: "clock", detail: "5" }, undefined])
	// ended again
	server.ahead = 0
	await data.setWriting(false)
	server.asked()
	await data.send()
	expect([writes(), data.get().writing, data.get().waiting.length]).toEqual([[], { on: false, sending: false, problem: undefined, next: undefined }, 1])
})

test("what is in the way of the first try leaves it on, also at the next visit, and it goes by itself later", async () => {
	await signedIn()
	await data.saveMark("Emma.epub", mark("m3"))
	server.fault = method => method === "PUT" ? 400 : undefined
	await data.setWriting(true)
	expect(data.get().writing).toMatchObject({ on: true, trying: true, problem: { kind: "server", status: 400 } })
	expect(Math.round((data.get().writing.next! - Date.now()) / MINUTE)).toBe(1)
	await data.send()
	expect(Math.round((data.get().writing.next! - Date.now()) / MINUTE)).toBe(2)
	// a tab of an earlier version knows nothing of it, so it sends nothing
	const { read } = await import("../src/sync/store")
	expect([await read("kv", "writing"), writes().filter(x => x !== "PUT .web-check")]).toEqual([undefined, []])
	const later = await tab() // opened anew: it tries again once it has looked at the folder
	await later.start()
	await vi.waitFor(() => expect(later.get().writing).toMatchObject({ on: true, trying: true, sending: false, problem: { status: 400 } }))
	const asked = server.asked()
	expect([server.json(EMMA).m3, asked.filter(x => x.startsWith("PUT")), asked.indexOf("PROPFIND Books") < asked.indexOf("PUT .web-check")]).toEqual([undefined, ["PUT .web-check"], true])
	await later.setWriting(false)
	await vi.waitFor(() => expect([later.get().writing, data.get().writing]).toEqual([{ on: false, sending: false }, { on: false, sending: false }]))
	await later.send()
	expect(writes()).toEqual([])

	// a minute lasts 30 ms here: nobody does anything, and the server is well again
	const real = setTimeout, now = Date.now
	await later.setWriting(true)
	const began = now()
	vi.spyOn(Date, "now").mockImplementation(() => began + (now() - began) * 2000)
	vi.stubGlobal("setTimeout", (f: () => void, ms = 0, ...rest: []) => real(f, ms === 30_000 ? ms : ms / 2000, ...rest))
	server.fault = () => undefined
	await vi.waitFor(() => expect([server.json(EMMA).m3?.q, later.get().waiting, later.get().writing]).toEqual(["words", [], { on: true, sending: false }]), 5000)
	// a tab that heard of it does not try the server again
	await vi.waitFor(() => expect(data.get().writing).toEqual({ on: true, sending: false }), 5000)
}, 15_000)

test("a phone with an older app is asked about once, and the answer holds", async () => {
	await signedIn({ ...library, [P + ".changed"]: "Pixel 8 1766400000000" })
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	await data.setWriting(true)
	expect(data.get().writing).toMatchObject({ on: true, trying: true, problem: { kind: "phone", detail: "Pixel 8" } })
	server.asked()
	server.fault = method => method === "GET" ? 500 : undefined
	await data.setWriting(true, true)
	expect(data.get().writing).toMatchObject({ on: true, trying: undefined, problem: { kind: "server", status: 500 } })
	server.fault = () => undefined
	await data.send() // nothing is asked again, and the server passed before
	expect([data.get().writing, data.get().waiting, server.json(PLACES)["Emma.epub"].p, writes().includes("PUT .web-check")]).toEqual([{ on: true, sending: false }, [], 0.6, false])
})

test("turned off while it is tried, it stays off and nothing goes", async () => {
	await signedIn()
	await data.saveMark("Emma.epub", mark("m3"))
	for (const fault of [500, undefined] as const) {
		let off: Promise<void> | undefined
		server.fault = (method, path) => {
			if (method !== "PUT" || path !== ".web-check")
				return
			off ??= data.setWriting(false)
			return fault
		}
		await data.setWriting(true)
		await off
		await idle()
		expect([!!off, data.get().writing, data.get().waiting.length, writes().filter(x => x !== "PUT .web-check")]).toEqual([true, { on: false, sending: false }, 1, []])
	}
})

test("signed out while it is tried, what waits is still told, and the next one starts anew", async () => {
	await signedIn()
	await data.saveMark("Emma.epub", mark("m3"))
	const { Dav } = await import("../src/sync/dav"), { trial } = Dav.prototype
	let answer: (() => void) | undefined
	const held = vi.spyOn(Dav.prototype, "trial").mockImplementation(() => new Promise(go => answer = () => go(undefined)))
	const first = data.setWriting(true)
	await vi.waitFor(() => expect(answer).toBeDefined())
	await data.signOut(false)
	answer!()
	await first
	expect(data.get()).toMatchObject({ state: "signed-out", waiting: [{ kind: "marks", count: 1 }] })
	// another one signs in while an answer about the server of the first is on its way
	answer = undefined
	await data.connect(login(), true)
	await vi.waitFor(() => expect(answer).toBeDefined()) // it goes on by itself
	await data.signOut(true)
	server.user = "another"
	await data.connect(login(), true)
	answer!()
	await idle()
	held.mockImplementation(trial)
	expect([data.get().writing.on, await data.copies()]).toEqual([false, []])
	server.careful = false
	await data.setWriting(true)
	expect(data.get().writing.problem).toEqual({ kind: "unsafe", detail: "new" }) // it was tried
})

test("another profile does not answer for a phone with an older app, and is copied before it is written to", async () => {
	const there = "profile.Else/marks/Emma.epub.json"
	await signedIn({ ...library, [P + ".changed"]: "Pixel 8 1766400000000", "profile.Demo/app-Progress.json": {}, [there]: { m1: theirs } })
	await data.saveMark("Emma.epub", mark("m3"))
	await data.setWriting(true)
	expect(data.get().writing.problem?.kind).toBe("phone")
	await data.useProfile("profile.Demo")
	await data.send()
	expect([data.get().writing.problem, server.json(EMMA).m3, await data.copies()]).toEqual([{ kind: "phone", detail: "Pixel 8" }, undefined, []])
	server.files.delete(P + ".changed")
	// while the marks of a profile are not here yet, nothing is tried
	let early: Promise<object[]> | undefined
	server.fault = (method, path) => {
		if (method === "GET" && path === there)
			early ??= data.send().then(data.copies)
		return undefined
	}
	await data.useProfile("profile.Else")
	expect(await early).toEqual([])
	await data.send()
	const [copy] = await data.copies(), { files } = JSON.parse(await text(await data.copy(copy.at)))
	expect([data.get().writing, server.json(EMMA).m3.q, Object.keys(files).includes(there)]).toEqual([{ on: true, sending: false }, "words", true])
})

/** The clock of this computer goes wrong by so many hours, while the server's stays right. */
const clock = (hours: number) => {
	const { now } = Date
	vi.spyOn(Date, "now").mockImplementation(() => now() + hours * 60 * MINUTE)
	server.ahead = -hours * 60 * MINUTE
	return () => {
		vi.restoreAllMocks()
		server.ahead = 0
	}
}
const right = (t: number) => Math.abs(t - Date.now()) < MINUTE
const place = () => data.get().books.find(b => b.key === "Emma.epub")!.place!

test("what was made while the clock ran ahead is dated now when it is sent", async () => {
	await writing()
	const mend = clock(7), m1 = await find("m1")
	await data.savePlace("Emma.epub", { p: 0.7, pt: "" })
	await data.saveMark("Emma.epub", mark("m3"))
	await data.saveMark("Emma.epub", { ...m1!, note: "from the web" }, m1)
	mend()
	await data.send()
	const now = server.json(EMMA), sent = server.json(PLACES)["Emma.epub"]
	expect([sent.p, now.m1.note, now.m1.ct, data.get().waiting]).toEqual([0.7, "from the web", long, []])
	expect([sent.t, now.m1.t, now.m3.t].map(right)).toEqual([true, true, true])
	// what is read on the phone from then on is newer, here too
	server.put(PLACES, { "Emma.epub": { p: 0.8, t: Date.now() + 1000, dv: "Pixel 8" } })
	await data.sync()
	expect(place().p).toBe(0.8)
	// and where it is the phone's clock that runs ahead, reading goes on from its place all the same
	const theirs = Date.now() + 7 * 60 * MINUTE
	server.put(PLACES, { "Emma.epub": { p: 0.8, t: theirs, dv: "Pixel 8" } })
	await data.sync()
	await data.savePlace("Emma.epub", { p: 0.9, pt: "" })
	await data.send()
	expect([server.json(PLACES)["Emma.epub"], data.get().waiting, place().p]).toEqual([{ p: 0.9, t: theirs + 1, dv: "Web" }, [], 0.9])
})

test("a place of a clock that ran ahead keeps the date it was first sent with, as the answer may be lost", async () => {
	await writing()
	await data.send() // else what was put off before the clock went on would go in the midst of this
	const mend = clock(7)
	await data.savePlace("Emma.epub", { p: 0.7, pt: "" })
	mend()
	once("lost")
	await data.send()
	const sent = server.json(PLACES)["Emma.epub"], phones = { p: 0.8, t: sent.t + 1, dv: "Pixel 8" }
	expect([sent.p, right(sent.t), data.get().waiting]).toMatchObject([0.7, true, [{ kind: "place" }]])
	// it came through, and the phone reads on from there
	server.put(PLACES, { "Emma.epub": phones })
	await new Promise(done => setTimeout(done, 5))
	await data.send()
	expect([server.json(PLACES)["Emma.epub"], data.get().waiting]).toEqual([phones, []])
	await data.sync()
	expect(place().p).toBe(0.8)
})

test("where the server says that this clock is wrong, the right time is written down", async () => {
	for (const hours of [-48, 7]) {
		await fresh()
		await writing()
		const mend = clock(hours), read = Date.now() - hours * 60 * MINUTE - MINUTE / 2
		server.put(PLACES, { "Emma.epub": { p: 0.6, t: read, dv: "Pixel 8" } })
		await data.sync()
		expect(place().p).toBe(0.6) // not passed over as one of a wrong clock
		await data.savePlace("Emma.epub", { p: 0.7, pt: "" })
		await data.saveMark("Emma.epub", mark("m3"))
		await data.saveEvents([{ e: "page", b: "Emma.epub", pg: 3, w: 200, raw: 1000, m: "read" }])
		expect([place().p, right(place().t + hours * 60 * MINUTE), right(data.time() + hours * 60 * MINUTE)]).toEqual([0.7, true, true])
		mend()
		await data.sync()
		expect(place().p).toBe(0.7)
		await data.send()
		const sent = server.json(PLACES)["Emma.epub"], log = [...server.files.keys()].find(path => path.includes("/stats/"))!
		expect([sent.p, data.get().waiting]).toEqual([0.7, []])
		expect([sent.t, server.json(EMMA).m3.t, JSON.parse(server.text(log)!.trim().split("\n")[1]).ts].map(right)).toEqual([true, true, true])
	}
})

test("a copy is taken before the first change, and can be saved", async () => {
	await signedIn()
	expect(await data.copies()).toEqual([])
	await data.setWriting(true)
	const [first] = await data.copies(), file = await data.copy(first.at), { at, files } = JSON.parse(await text(file))
	expect([file.name, at, first.size > 100]).toEqual([`yggdrasil-${new Date(at).toLocaleDateString("sv")}.json`, first.at, true])
	expect(Object.keys(files).sort()).toEqual([BOOKMARKS, PLACES, P + "app-Recent.json", EMMA].sort())
	expect(files[EMMA].m1.note).toBe("first")
	await data.send()
	expect((await data.copies()).length).toBe(1)
	for (let n = 0; n < 5; n++) {
		await data.setWriting(false)
		await data.setWriting(true)
	}
	expect((await data.copies()).length).toBe(1) // the one from before the first change stays
	expect(await failure(data.copy(1))).toBe("address")
})

test("after a visit that was not kept the next copy is whole too, and comes before what waited is sent", async () => {
	await writing()
	await data.connect(login(), false)
	await data.sync()
	server.fault = method => method === "PUT" ? "drop" : undefined
	await data.saveMark("Emma.epub", mark("m3"))
	await data.send()
	store.clear() // all tabs were closed
	held.delete("ygg.visit")
	data = await tab()
	await data.start()
	expect([data.get().state, data.get().waiting.length, (await data.copies()).length]).toEqual(["signed-out", 1, 0])
	server.fault = () => undefined
	await data.connect(login(), false)
	await data.send() // while it is being compared
	expect([server.json(EMMA).m3, (await data.copies()).length]).toEqual([undefined, 0])
	await data.sync()
	await data.send()
	const [copy] = await data.copies(), { files } = JSON.parse(await text(await data.copy(copy.at)))
	expect([server.json(EMMA).m3.q, data.get().waiting, Object.keys(files).sort()]).toEqual(["words", [], [BOOKMARKS, PLACES, P + "app-Recent.json", EMMA].sort()])
})

test("without room for a new copy the changes go all the same, but never without a first one", async () => {
	await signedIn()
	const refusing = full("copies")
	await data.setWriting(true)
	expect(data.get().writing).toMatchObject({ on: true, trying: true, problem: { kind: "space" } })
	refusing.mockRestore()
	await data.send()
	expect(data.get().writing).toEqual({ on: true, sending: false })
	await idle()
	const { transaction } = await import("../src/sync/store"), at = Date.now() - 8 * 24 * 60 * MINUTE
	await transaction(["copies"], "readwrite", s => {
		s.copies.clear()
		s.copies.put({ at, files: {} }, String(at))
	})
	full("copies")
	await data.saveMark("Emma.epub", mark("m3"))
	await data.send()
	expect([data.get().writing.problem, data.get().waiting, (await data.copies()).map(c => c.at), server.json(EMMA).m3.q]).toEqual([undefined, [], [at], "words"])
})

test("a long name that is cut inside an emoji is sent as the phone names it", async () => {
	const book = "a" + "\u{1F4D6}".repeat(60) + ".epub"
	await writing({ ...library, ["Books/" + book]: "x" })
	await data.saveMark(book, mark("m3"))
	await data.send()
	expect([data.get().writing.problem, data.get().waiting]).toEqual([undefined, []])
	const [file] = [...server.files.keys()].filter(f => f.startsWith(P + "marks/a"))
	expect(file).toMatch(/marks\/a\u{1F4D6}+\?-[\da-f]+\.json$/u)
	await data.sync()
	expect((await data.marks(book)).map(m => m.id)).toEqual(["m3"])
})

test("a comparison under way does not take back what was sent meanwhile", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	server.put(EMMA, { ...server.json(EMMA), m9: theirs }) // so that it is fetched
	server.put(P + "app-Recent.json", [])
	await data.saveMark("Flatland.epub", mark("m1")) // and this file is not in its listing yet
	const get = new Promise<void>(go => {
		const old = server.fault
		server.fault = (method, path) => {
			if (method === "GET" && path === EMMA) {
				server.fault = old
				go()
			}
			return undefined
		}
	})
	const compared = data.sync()
	await get
	await Promise.all([data.send(), compared])
	expect((await data.marks("Emma.epub")).map(m => m.id).sort()).toEqual(["m1", "m2", "m3", "m9"])
	expect((await data.marks("Flatland.epub")).length).toBe(1)
	await data.sync()
	expect((await data.marks("Emma.epub")).map(m => m.id).sort()).toEqual(["m1", "m2", "m3", "m9"])
	expect(data.get().waiting).toEqual([])
})

test("tabs send together, each thing once, and an older version of the app sends nothing", async () => {
	await writing()
	const other = await tab()
	await other.start()
	await idle(other)
	server.asked()
	await Promise.all([data.saveMark("Emma.epub", mark("m3")), other.saveMark("Emma.epub", mark("m4")), other.saveBookmark({ t: 3000, book: "Emma.epub", text: "b", p: 0.3, floating: false } satisfies Bookmark)])
	await vi.waitFor(async () => expect([(await find("m4"))?.id, (await find("m3", other))?.id, data.get().bookmarks.length]).toEqual(["m4", "m3", 2]))
	await Promise.all([data.send(), other.send()])
	expect(Object.keys(server.json(EMMA)).sort()).toEqual(["m1", "m2", "m3", "m4"])
	expect(writes().sort()).toEqual(["PUT " + P + ".changed", "PUT " + BOOKMARKS, "PUT " + EMMA].sort())
	await vi.waitFor(() => expect([data.get().waiting, other.get().waiting]).toEqual([[], []]))

	await other.setWriting(false)
	await vi.waitFor(() => expect(data.get().writing.on).toBe(false))
	await other.setWriting(true)
	await idle(other)
	const { transaction } = await import("../src/sync/store")
	await transaction(["kv"], "readwrite", s => void s.kv.put(Date.now() + MINUTE, "build"))
	server.asked()
	await data.saveMark("Emma.epub", mark("m5"))
	await data.send()
	expect([writes(), data.get().writing]).toMatchObject([[], { problem: { kind: "old" }, next: undefined }])
})

test("a new bookmark is written down with its time, as a tab of an earlier version may be the one that joins it", async () => {
	await signedIn()
	const put = vi.spyOn(IDBObjectStore.prototype, "put")
	await data.saveBookmark({ t: 2000, book: "Emma.epub", text: "a", p: 0.1, floating: false })
	expect(put.mock.calls.filter(([, name]) => String(name).startsWith("late ")).map(([late]) => late.once)).toMatchObject([{ path: "internal-storage:/Yggdrasil/Books/Emma.epub", t: 2000 }])
})

test("goes by itself: soon after a mark, when the page is left, and when the network is back", async () => {
	// a second lasts 5 ms here
	const real = setTimeout
	vi.stubGlobal("setTimeout", (f: () => void, ms = 0, ...rest: []) => real(f, ms === 30_000 ? ms : ms / 200, ...rest))
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	await vi.waitFor(() => expect(server.json(EMMA).m3).toBeDefined())
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	await vi.waitFor(() => expect(server.json(PLACES)["Emma.epub"].p).toBe(0.6))
	await idle()
	vi.unstubAllGlobals()

	await data.saveEvents([{ e: "page", b: "Emma.epub", raw: 5 }]) // may wait
	await data.savePlace("Emma.epub", { p: 0.7, pt: "" })
	page.hidden = true
	page.dispatchEvent(new Event("visibilitychange"))
	await vi.waitFor(() => expect([server.json(PLACES)["Emma.epub"].p, data.get().waiting]).toEqual([0.7, []]))
	page.hidden = false
	await idle()

	server.fault = () => "drop"
	await data.saveMark("Emma.epub", mark("m4"))
	await data.send()
	expect(data.get().writing.problem?.kind).toBe("offline")
	server.fault = () => undefined
	happens("online")
	await vi.waitFor(() => expect([server.json(EMMA).m4?.q, data.get().writing.problem]).toEqual(["words", undefined]))
	// or the server was gone for a while: the next good comparison says that it is back
	await idle()
	server.fault = () => 502
	await data.saveMark("Emma.epub", mark("m5"))
	await data.send()
	expect(data.get().writing.problem).toEqual({ kind: "server", status: 502 })
	server.fault = () => undefined
	await data.sync()
	await vi.waitFor(() => expect([server.json(EMMA).m5?.q, data.get().writing.problem]).toEqual(["words", undefined]))
})

test("its own word is no news here, but one of another device is", async () => {
	await writing()
	await data.saveMark("Emma.epub", mark("m3"))
	await data.send()
	const real = setTimeout // it asks all the time, also between the moment the word is written and that it is noted here
	vi.stubGlobal("setTimeout", (f: () => void, ms = 0, ...rest: []) => real(f, ms === MINUTE ? 1 : ms, ...rest))
	await data.sync()
	server.asked()
	await new Promise(r => real(r, 100))
	expect(new Set(server.asked())).toEqual(new Set(["PROPFIND " + P + ".changed"]))
	await data.saveMark("Emma.epub", mark("m4"))
	await data.send()
	await new Promise(r => real(r, 100))
	expect(server.asked()).not.toContain("PROPFIND Books") // no comparison, also while it was sending
	server.put(BOOKMARKS, {})
	server.put(P + ".changed", "Pixel 8 1766400000001 v1.4.0")
	await vi.waitFor(() => expect(data.get().bookmarks).toEqual([]))
})

test("changes of a profile that was deleted go nowhere", async () => {
	await writing({ ...library, "profile.Demo/app-Progress.json": {} })
	await data.useProfile("profile.Demo")
	await data.setWriting(false)
	await data.savePlace("Emma.epub", { p: 0.9, pt: "" })
	server.put(".deleted-profiles.json", { "profile.Demo": 1 })
	await data.sync()
	expect(data.get().profile).toBe("profile.Librera")
	await data.setWriting(true)
	await idle()
	server.asked()
	await data.send()
	expect([writes(), server.json("profile.Demo/app-Progress.json"), data.get().writing.problem]).toEqual([[], {}, undefined])
	await new Promise(r => setTimeout(r, 50))
	expect([data.get().writing.sending, server.asked()]).toEqual([false, []])
})

test("in a folder without a profile the changes wait for the one a phone makes", async () => {
	const books = { "Books/Emma.epub": "emma" }, mine = "profile.Mine", usual = "profile.Yggdrasil"
	const cases: [there: string[], to: string, how?: "deleted" | "old"][] = [
		[[usual], usual], [[mine], mine], [[mine, usual], usual], [["profile.A", "profile.B"], "profile.A"], [[mine], mine, "deleted"], [[usual], usual, "old"], [[mine], mine, "old"],
	]
	for (const [names, to, how] of cases) {
		await fresh()
		await signedIn(books)
		expect(data.get()).toMatchObject({ profile: usual, profiles: [] })
		await data.saveMark("Emma.epub", mark("m1"))
		await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
		await data.saveEvents([{ e: "open", b: "Emma.epub" }])
		await data.setWriting(true)
		expect([(await find("m1"))?.q, data.get().waiting.length, data.get().writing]).toMatchObject(["words", 3, { on: true, trying: true, problem: { kind: "noProfile" } }])
		await data.setWriting(false)
		if (how === "old") { // an earlier version had no name for it
			const { transaction, entries } = await import("../src/sync/store"), all = await Promise.all([entries<object>("outbox"), entries<object>("places"), entries<{ path: string }>("time")])
			const [outbox, places, time] = all, nameless = (path: string) => path.slice(usual.length)
			await transaction(["outbox", "places", "time"], "readwrite", s => {
				s.outbox.clear()
				s.places.clear()
				outbox.forEach(([path, c]) => s.outbox.put(c, nameless(path)))
				places.forEach(([name, p]) => s.places.put(p, nameless(name)))
				time.forEach(([key, l]) => s.time.put({ ...l, path: nameless(l.path) }, key))
			})
			data = await tab()
			await data.start()
			expect([data.get().waiting.length, (await find("m1"))?.q]).toEqual([3, "words"])
		}
		if (how === "deleted") // that a phone deleted one of that name says nothing about what was changed when there was none
			server.put(".deleted-profiles.json", { [usual]: 1 })
		names.forEach(name => server.put(name + "/app-Progress.json", {}))
		await data.sync()
		expect([data.get().profile, data.get().waiting.length, (await find("m1"))?.q]).toEqual([to, 3, "words"])
		await data.setWriting(true)
		await idle()
		expect([server.json(to + "/marks/Emma.epub.json").m1.q, server.json(to + "/app-Progress.json")["Emma.epub"].p, data.get().waiting]).toEqual(["words", 0.6, []])
		expect([...server.files.keys()].filter(f => f.startsWith(to + "/stats/")).length).toBe(1)
	}
}, 15_000)

test("the page asks before the last of a visit is lost", async () => {
	await signedIn()
	await data.connect(login(), false)
	await data.sync()
	await data.setWriting(true)
	await idle()
	expect(happens("beforeunload")).toBe(true)
	server.fault = method => method === "PUT" ? 500 : undefined
	await data.saveMark("Emma.epub", mark("m3"))
	expect(happens("beforeunload")).toBe(false)
	server.fault = () => undefined
	await data.send()
	expect(happens("beforeunload")).toBe(true)
	// nothing may be sent: a place and the reading time wait after each page, but a mark is work
	await data.setWriting(false)
	await data.savePlace("Emma.epub", { p: 0.6, pt: "" })
	await data.saveEvents([{ e: "page", b: "Emma.epub", raw: MINUTE }])
	expect([data.get().waiting.length, happens("beforeunload")]).toEqual([2, true])
	await data.removeMark("Emma.epub", "m3")
	expect(happens("beforeunload")).toBe(false)
})

test("many lines of the reading log are kept as few, and none twice", async () => {
	await signedIn()
	for (let n = 0; n < 130; n++)
		await data.saveEvents([{ e: "page", b: "Emma.epub", pg: n, raw: MINUTE }])
	const later = await tab()
	await later.start()
	expect(later.get().waiting).toMatchObject([{ kind: "time", count: 130 }])
	const { entries } = await import("../src/sync/store")
	expect((await entries("time")).length).toBeLessThan(40)
	await data.setWriting(true)
	await idle()
	await data.send()
	const [log] = [...server.files.keys()].filter(f => f.includes("/stats/"))
	expect(server.text(log)!.trim().split("\n").map(l => JSON.parse(l).pg)).toEqual([undefined, ...Array(130).keys()])
})

test("a sweep of the eraser is written down at once and joined in one go", async () => {
	const ids = Array.from({ length: 100 }, (_, n) => "m" + n)
	await signedIn({ ...library, [EMMA]: Object.fromEntries(ids.map(id => [id, theirs])) })
	const steps = vi.spyOn(IDBDatabase.prototype, "transaction")
	await Promise.all(ids.map(id => data.removeMark("Emma.epub", id)))
	expect([await data.marks("Emma.epub"), data.get().waiting]).toMatchObject([[], [{ kind: "marks", count: 100 }]])
	expect(steps.mock.calls.length).toBeLessThan(150) // what is written down next waits behind them, and is lost with a tab that closes then
})

test("of changes made at once those there is room for are kept", async () => {
	await signedIn()
	const { put } = IDBObjectStore.prototype
	vi.spyOn(IDBObjectStore.prototype, "put").mockImplementation(function (this: IDBObjectStore, value, key) {
		const done = put.call(this, value, key)
		return this.name === "outbox" && value.mine.m4 ? this.add(value, key) : done
	})
	expect(await Promise.all(["m3", "m4"].map(id => failure(data.saveMark("Emma.epub", mark(id)))))).toEqual(["none", "space"])
	expect((await data.marks("Emma.epub")).map(m => m.id)).toEqual(["m1", "m2", "m3"])
})

test("the open book is told of a change once it is written down, as it shows its own version until then", async () => {
	await signedIn()
	let kept = false, { changes } = data.get()
	const read: boolean[] = []
	data.subscribe(() => {
		if (changes !== (changes = data.get().changes))
			void data.marks("Emma.epub").then(() => read.push(kept))
	})
	await data.saveMark("Emma.epub", mark("m3")).then(() => kept = true)
	await vi.waitFor(() => expect(read.at(-1)).toBe(true))
})
