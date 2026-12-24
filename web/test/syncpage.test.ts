// What the page about the sync counts, says and saves, and that what is left of a visit still goes.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import type { Mark } from "../src/types"
import { define, ended, fresh, login, served, server, signedIn, tab, text } from "./browser"

const P = "profile.Librera/", EMMA = P + "marks/Emma.epub.json", MINUTE = 60_000
const mark = (id: string): Mark => ({ id, t: 0, ct: 0, k: "highlight", col: "#ffd400", q: "words", txt: { pre: "a", suf: "b", pg: 0, pc: 9 } })
const library = { "Books/Emma.epub": "emma", [EMMA]: { m1: mark("m1") }, [P + "app-Progress.json"]: {}, "profile.Demo/app-Progress.json": {} }
const idle = (data: AppData) => vi.waitFor(() => expect([data.get().writing.sending, data.get().syncing]).toEqual([false, false]))
async function changed(data: AppData) {
	await data.savePlace("Emma.epub", { p: 0.4, pt: "words" })
	await data.saveMark("Emma.epub", mark("m2"))
	await data.removeMark("Emma.epub", "m1")
	await data.saveEvents([{ e: "page", b: "Emma.epub", pg: 3, raw: 2 * MINUTE }])
}

beforeEach(fresh)
afterEach(() => void ended())

test("the app goes through the login in front by itself, but does not run in circles", async () => {
	const { again } = await import("../src/screens/door"), at = 100 * 24 * 60 * MINUTE
	const after = (minutes: number, { times = 1, synced = 0, through = false } = {}) => again([at, times], at + minutes * MINUTE, synced && at + synced, through)
	expect(again([0, 0], at, 0, false)).toBe(true)
	// it did not help: whoever has to type a password there is left alone with the books for a day
	expect([after(1), after(60), after(23 * 60), after(25 * 60)]).toEqual([false, false, false, true])
	// it helped, so it may again, but not every minute
	expect([after(1, { synced: 1 }), after(6, { synced: 1 })]).toEqual([false, true])
	// something got through and the next was refused, as in a first sign-in: at once, up to three in a row
	expect([1, 2, 3].map(times => after(0.1, { times, through: true }))).toEqual([true, true, false])
})

test("counts what waits, says where it is, and saves it to a file", async () => {
	const data = await signedIn(library)
	define(globalThis, "location", { origin: server.url, pathname: "/sync", search: "" })
	const { waitWords, clashWords, problemWords } = await import("../src/screens/Shell"), { setSettings } = await import("../src/state/settings")
	expect(waitWords(data.get())).toBe("")
	await changed(data)
	const now = data.get()
	expect([waitWords(now), waitWords({ ...now, writing: { on: true, sending: false } }), waitWords({ ...now, waiting: now.waiting.slice(0, 1) })]).toEqual(["4 changes only in this browser", "4 changes waiting", "1 change only in this browser"])
	setSettings({ lang: "vi" })
	expect(waitWords(now)).toBe("4 thay đổi chỉ có trong trình duyệt này")
	setSettings({ lang: "auto" })
	// without a connection the library speaks of the books, and what waits of itself
	expect([problemWords({ kind: "offline" })[1], problemWords({ kind: "offline" }, true)[1]]).toEqual([expect.stringContaining("Your books"), expect.stringContaining("is sent when")])
	// a folder that may only be read is a trouble of sending
	expect([problemWords({ kind: "server", status: 403 })[1], problemWords({ kind: "server", status: 403 }, true)[1]]).toEqual([expect.stringContaining("usually passes"), expect.stringContaining("read-only")])
	const clash = { at: 1, profile: "profile.Librera", book: "Emma.epub", id: "m1", mine: true, shown: "a", now: "a", other: "b" }
	expect([[], [clash], [clash, clash]].map(clashes => clashWords({ ...now, clashes }))).toEqual(["", "1 note changed in two places", "2 notes changed in two places"])

	const file = await data.copy(), { files } = JSON.parse(await text(file)), log = Object.keys(files).find(f => f.includes("/stats/"))!
	expect(file.name).toMatch(/^yggdrasil-waiting-\d{4}-\d\d-\d\d\.json$/)
	expect(files).toMatchObject({ [P + "app-Progress.json"]: { "Emma.epub": { p: 0.4, pt: "words" } }, [EMMA]: { m1: null, m2: { q: "words" } } })
	expect(files[P + "app-Progress.json"]["Emma.epub"]).not.toHaveProperty("due")
	expect(JSON.parse(files[log])).toMatchObject({ e: "page", pg: 3 })
})

test("what a visit could not send goes with the next one, the reading time too", async () => {
	const data = await signedIn(library)
	await data.setWriting(true)
	await idle(data)
	server.fault = method => method === "PUT" ? 500 : undefined
	await changed(data)
	await data.send()
	expect(data.get().waiting.length).toBe(3)
	server.fault = () => undefined
	const later = await tab()
	await later.start()
	await vi.waitFor(() => expect(later.get()).toMatchObject({ state: "ready", waiting: [] }), 8000)
	expect([...server.files.keys()].filter(f => f.includes("/stats/")).length).toBe(1)
}, 15_000)

test("changes of a profile that was deleted wait for nothing and are not counted", async () => {
	const data = await signedIn(library)
	await data.useProfile("profile.Demo")
	await changed(data)
	expect(data.get().waiting.length).toBe(3)
	server.put(".deleted-profiles.json", { "profile.Demo": 1 })
	await data.sync()
	expect(data.get()).toMatchObject({ profile: "profile.Librera", waiting: [] })
	await data.connect(login(), true)
	expect(data.get().waiting).toEqual([])
})

test("a mark made while the page closes is there at the next visit, once", async () => {
	const data = await signedIn(library), { transaction } = IDBDatabase.prototype
	await data.saveMark("Emma.epub", { ...mark("m1"), note: "before" })
	let asked = 0
	const closing = vi.spyOn(IDBDatabase.prototype, "transaction").mockImplementation(function (this: IDBDatabase, ...of: Parameters<typeof transaction>) {
		if (asked++)
			throw new Error("the page is gone")
		return transaction.apply(this, of)
	})
	await data.saveMark("Emma.epub", { ...mark("m1"), note: "typed last" }).catch(() => {})
	closing.mockRestore()
	const later = await tab()
	await later.start()
	expect([(await later.marks("Emma.epub")).map(m => m.note), later.get().waiting.map(w => [w.kind, w.count])]).toEqual([["typed last"], [["marks", 1]]])
	await later.removeMark("Emma.epub", "m1")
	await data.sync() // the first tab was only slow: it does not bring it back
	expect(await data.marks("Emma.epub")).toEqual([])
})

test("trying again finds the phone that was there meanwhile, and so does the next look", async () => {
	for (const how of ["send", "sync"] as const) {
		await fresh()
		const data = await signedIn({ "Books/Emma.epub": "emma" })
		await data.setWriting(true)
		await data.send()
		expect(data.get().writing).toMatchObject({ on: true, trying: true, problem: { kind: "noProfile" } })
		server.put(P + "app-Progress.json", {})
		await data[how]()
		await vi.waitFor(() => expect(data.get().writing).toEqual({ on: true, sending: false }))
	}
})

test("sending turned on at the sign-in waits for the first look, and stays on when that fails", async () => {
	await served({ "Books/Emma.epub": "emma", [P + "app-Progress.json"]: {} })
	define(globalThis, "location", { origin: server.url, pathname: "/connect", search: "" })
	const { data } = await import("../src/state/data"), { turn } = await import("../src/screens/sending")
	await data.start()
	await data.connect(login(), true)
	expect(data.get().profiles).toEqual([])
	await turn(true)
	expect([data.get().writing.on, data.get().profiles]).toEqual([true, ["profile.Librera"]])
	await data.savePlace("Emma.epub", { p: 0.4, pt: "words" })
	await data.send()
	expect(server.json(P + "app-Progress.json")["Emma.epub"].p).toBe(0.4)
	await data.signOut(true)
	expect(data.get().writing.on).toBe(false)
	server.fault = (_, path) => path === "Books" ? 500 : undefined
	await data.connect(login(), true)
	server.asked()
	await turn(true)
	expect([data.get().writing, data.get().problem?.kind, server.asked().filter(x => x.startsWith("PUT"))]).toEqual([{ on: true, trying: true, sending: false }, "server", []]) // nothing of today to make a copy of
	server.fault = () => undefined
	await data.sync()
	await vi.waitFor(() => expect(data.get().writing).toEqual({ on: true, sending: false }))
})

test("a no, or another sign-in, ends a trial that is under way", async () => {
	await served({ "Books/Emma.epub": "emma", [P + "app-Progress.json"]: {} })
	define(globalThis, "location", { origin: server.url, pathname: "/connect", search: "" })
	const { data } = await import("../src/state/data"), { turn } = await import("../src/screens/sending"), { settings } = await import("../src/state/settings")
	await data.start()
	await data.connect(login(), true)
	const trying = turn(true)
	await turn(false)
	await trying
	expect([data.get().writing.on, settings().offer]).toEqual([false, false])
	await data.sync()
	expect(server.asked().filter(x => x.startsWith("PUT") && x !== "PUT .web-check")).toEqual([])
	const before = turn(true)
	await data.signOut(true)
	server.user = "another"
	await data.connect(login(), true)
	await before
	await idle(data)
	expect(data.get().writing.on).toBe(false) // the other one did not say so
	await turn(true)
	expect([data.get().writing, settings().offer]).toEqual([{ on: true, sending: false }, true])
})
