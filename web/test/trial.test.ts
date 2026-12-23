// Small days at random: a phone and two tabs change the same marks and bookmarks while answers are lost,
// the browser is full and a tab dies. In the end all have the same, and what each did last is there or was
// told as a note with two texts. "SEED=1000 TRIALS=200 npx vitest run test/trial" tries others.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { merge } from "../src/core"
import { lookOf } from "../src/reader/pages"
import { Session, type Tools } from "../src/reader/session"
import type { AppData } from "../src/state/contract"
import { usual } from "../src/state/settings"
import type { Mark } from "../src/types"
import { ended, fresh, server, signedIn, tab } from "./browser"

const P = "profile.Librera/", MARKS = P + "marks/Emma.epub.json", BOOKMARKS = P + "app-Bookmarks.json", FILES = [MARKS, BOOKMARKS], COLOURS = ["#ffd400", "#ff6666", "#33a1fd", "#5fb236"]
const { SEED = 1, TRIALS = 4, ROUNDS = 5 } = process.env
type Json = Record<string, any>

let seed = 1
const random = (n: number) => (seed = seed * 48271 % 0x7fffffff) % n, pick = <T>(all: T[]) => all[random(all.length)]
const sleep = (ms: number) => new Promise(done => setTimeout(done, ms))

/** What a reader sees of a mark or a bookmark. */
const seen = ({ col = "", k = "", note, text }: Json) => ({ col, k, note: String(note ?? text ?? "").trim() })
type Seen = Map<string, ReturnType<typeof seen>>
const all = (...files: (Json | undefined)[]): Seen => new Map(files.flatMap(file => Object.entries(file ?? {})).map(([id, x]) => [id, seen(x)]))

/** A phone has its own files and the merge of its app. It takes the later one of two versions of a mark whole. */
class Phone {
	name = "phone"
	files: Json = {}
	#base: Json = {}
	#tags: Json = {}
	sync() {
		for (const path of FILES) {
			const there = server.files.get(path)!, mine = JSON.stringify(this.files[path]), moved = there.tag !== this.#tags[path], changed = !!mine && mine !== this.#base[path]
			const now = !changed ? server.text(path)! : moved ? merge(path.slice(P.length), this.#base[path], mine, server.text(path)!)! : mine
			if (changed) {
				server.put(path, now)
				server.put(P + ".changed", `Pixel ${Date.now()} v1.4.0`)
			}
			this.files[path] = JSON.parse(now)
			this.#base[path] = JSON.stringify(this.files[path])
			this.#tags[path] = server.files.get(path)!.tag
		}
	}
	seen = () => all(this.files[MARKS], this.files[BOOKMARKS])
	act(note: string) {
		const marks = this.files[MARKS], id = pick(Object.keys(marks)), what = random(7), t = Math.max(Date.now(), (marks[id]?.t ?? 0) + 1), bookmark = pick(Object.keys(this.files[BOOKMARKS]))
		if (!id || !what)
			marks["m" + note.split(" ").at(-1)!.padStart(16, "0")] = { t: Date.now(), ct: Date.now(), k: "highlight", col: pick(COLOURS), q: "words", note, txt: { pre: "a", suf: "b", pg: 0, pc: 9 } }
		else if (what === 1)
			delete marks[id]
		else if (what < 4)
			Object.assign(marks[id], { note, t })
		else if (what < 6)
			Object.assign(marks[id], { col: pick(COLOURS.filter(c => c !== marks[id].col)), t })
		else if (bookmark)
			this.files[BOOKMARKS][bookmark].text = note
	}
}

/** The first tab or another one, with the book open in it. */
async function opened(name: string, first?: AppData) {
	if (!first)
		vi.resetModules() // each has a connection to the store of its own
	const data = first ?? await tab(), said: { text: string, run?: () => void }[] = []
	if (!first)
		await data.start()
	const engine = {
		open: async () => ({ flow: true, title: "", author: "" }), layout: async () => ({ pages: 100, toc: [], chapters: [] }), draw: async ({ page }: Json) => ({ page, width: 1, height: 1, view: [0, 0, 1, 1], picture: { close() {} } }),
		words: async (page: number) => ({ page, words: [], links: [] }), overlay: async ({ page }: Json) => ({ page, marks: [], quotes: [], find: [] }), locate: async ({ p }: Json) => Math.round(p * 100) - 1,
		markPages: async (marks: Mark[]) => marks.map(() => 0), place: async (page: number) => ({ p: (page + 1) / 100, pt: "" }), close: async () => {}, quit() {},
	}
	const s = new Session("Emma.epub", { engine, data, toast: (text: string, action?: { run: () => void }) => (said.push({ text, run: action?.run }), () => {}) } as unknown as Tools)
	await s.open()
	await s.arrange(lookOf(520, 700, { ...usual, mode: "pages" }, true, 1))
	let store: IDBDatabase
	await (await import("../src/sync/store")).transaction(["kv"], "readonly", (_, tx) => void (store = tx.db))
	return {
		name, data,
		seen: () => all(Object.fromEntries(s.get().marks.map(m => [m.mark.id, m.mark])), Object.fromEntries(s.get().bookmarks.map(b => [b.bookmark.t, b.bookmark]))),
		act(note: string) {
			const mark = pick(s.get().marks)?.mark, bookmark = pick(s.get().bookmarks)?.bookmark, what = random(14)
			if (!what)
				s.add({ k: "highlight", col: pick(COLOURS), q: note, txt: { pre: "a", suf: "b", pg: 0, pc: 9 } })
			else if (what === 1)
				s.draw([{ pg: 0, w: (1 + random(9)) * .77 / 595, p: [.1, .1, .2, .2 + random(9) / 77] }], "#000000")
			else if (what < 5 && mark)
				s.change(mark.id, { col: pick(COLOURS) })
			else if (what < 7 && mark)
				s.change(mark.id, { note: random(4) ? note : "" })
			else if (what === 7 && mark)
				s.removeMark(mark.id)
			else if (what === 8 && bookmark)
				s.saveBookmark({ ...bookmark, text: note })
			else if (what === 9 && bookmark && !random(3))
				void s.removeBookmark(bookmark)
			else if (what === 10)
				said.findLast(x => /deleted|Undone/.test(x.text))?.run?.()
			else if (what > 10)
				void s.undo()
		},
		/** The changes there was no room for. */
		again: () => said.findLast(x => /could not keep/.test(x.text))?.run?.(),
		/** From now on it reaches neither the store nor, as it asks there first, the server. */
		kill: () => store.transaction = () => { throw new Error("killed") },
	}
}

beforeEach(fresh)
afterEach(() => void ended())
test.each(Array.from({ length: +TRIALS }, (_, n) => +SEED + n))("seed %i", async first => {
	seed = first * 7919 + 13
	const offline = first % 2 === 0 // the phone hears of nothing for a while, and its rule is the coarser one
	const old = Date.now() - 3_600_000, path = "internal-storage:/Yggdrasil/Books/Emma.epub", mark = (n: number) => ({ t: old, ct: old, k: "highlight", col: COLOURS[n % 4], q: "words", ...n % 2 && { note: "old " + n }, txt: { pre: "a", suf: "b", pg: 0, pc: 9 } })
	const one = await signedIn({
		"Books/Emma.epub": "emma", [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0", [P + "app-Progress.json"]: {}, [MARKS]: Object.fromEntries([1, 2, 3, 4, 5, 6].map(n => ["m" + n, mark(n)])),
		[BOOKMARKS]: { 1000: { path, text: "one", p: .2, t: 1000, isF: false }, 2000: { path, text: "two", p: .3, t: 2000, isF: false } },
	})
	const idle = ({ data }: typeof A) => vi.waitFor(() => expect([data.get().writing.sending, data.get().syncing]).toEqual([false, false]), 10_000)
	let A = await opened("tab 1", one), B = await opened("tab 2"), tabs = 2
	await one.setWriting(true)
	await idle(A)
	const phone = new Phone()
	phone.sync()

	let trouble = false, full = 0, texts = 0, log: string[] = [], touches: { who: string, id: string, what: string, was: unknown, now: unknown }[] = []
	const say = (what: string) => log.push(`${Date.now() % 100_000} ${what}`)
	/** Does one thing somewhere and writes down what a reader sees of it. */
	const act = (by: Pick<Phone, "name" | "seen" | "act">) => {
		const before = by.seen(), who = by.name
		by.act(`${who} ${++texts}`)
		const after = by.seen()
		for (const id of new Set([...before.keys(), ...after.keys()])) {
			const [was, now] = [before.get(id), after.get(id)]
			if (JSON.stringify(was) === JSON.stringify(now))
				continue
			say(`${who} ${id} ${JSON.stringify(was)} -> ${JSON.stringify(now)}`)
			for (const what of ["there", "col", "k", "note"] as const)
				if (what === "there" ? !was !== !now : now && (offline || was?.[what] !== now[what]))
					touches.push({ who, id, what, was: what === "there" ? !!was : was?.[what], now: what === "there" ? !!now : now![what] })
		}
	}
	const onPhone = () => {
		if (!offline)
			phone.sync()
		act(phone)
		if (!offline)
			phone.sync()
	}
	server.fault = (method, path) => {
		if (trouble && !random(12))
			onPhone()
		const fault = trouble && method === "PUT" && !random(4) ? pick(["lost", "lost", "drop", 503] as const) : undefined
		if (method === "PUT")
			say(`PUT ${path} ${fault ?? ""}`)
		return fault
	}
	const { put } = IDBObjectStore.prototype
	vi.spyOn(IDBObjectStore.prototype, "put").mockImplementation(function (this: IDBObjectStore, value, key) {
		const done = put.call(this, value, key)
		return full > 1 || full && this.name !== "kv" ? this.add(value, key) : done // there is one, so the whole transaction is given up
	})

	for (let round = 0; round < +ROUNDS; round++) {
		const start = all(server.json(MARKS), server.json(BOOKMARKS))
		touches = []
		log = []
		trouble = true
		for (let n = 5 + random(8); n; n--) {
			const what = random(12)
			if (what < 3)
				act(A)
			else if (what < 6)
				act(B)
			else if (what < 8)
				onPhone()
			else if (what === 8)
				void pick([A, B]).data.send()
			else if (what === 9)
				void pick([A, B]).data.sync()
			else if (what === 10)
				say("full " + (full = full ? 0 : 1 + random(2)))
			else if (!full) {
				A.again()
				await sleep(20)
				say(A.name + " dies")
				A.kill();
				[A, B] = [B, await opened("tab " + ++tabs)]
			}
			if (offline && !random(3))
				phone.sync()
			await sleep(pick([0, 0, 2, 5, 15, 30]))
		}
		trouble = false
		full = 0
		say("end")
		for (const tab of [A, B, A, B, A, B]) {
			tab.again()
			await sleep(10)
			await tab.data.send()
			await idle(tab)
			await tab.data.sync()
			await idle(tab)
			phone.sync()
		}

		const end = all(server.json(MARKS), server.json(BOOKMARKS)), wrong: string[] = [], { waiting, writing, clashes, bookmarks } = A.data.get()
		const sorted = (view: Seen) => Object.fromEntries([...view].sort(([a], [b]) => a < b ? -1 : 1))
		await vi.waitFor(() => expect([A, B, phone].map(x => sorted(x.seen())), log.join("\n")).toEqual([end, end, end].map(sorted)))
		expect([waiting, writing.problem, bookmarks.map(b => b.t).sort()]).toEqual([[], undefined, Object.values<Json>(server.json(BOOKMARKS)).map(b => b.t)])
		expect(clashes.filter((c, i) => clashes.findIndex(x => x.id === c.id && x.other === c.other) !== i)).toEqual([]) // none told twice
		for (const id of new Set([...start.keys(), ...end.keys(), ...touches.map(x => x.id)])) {
			const here = touches.filter(x => x.id === id), last = (what: string, or: unknown) => {
				const of = here.filter(x => x.what === what)
				return of.length ? [...new Map(of.map(x => [x.who, x.now])).values()] : [or]
			}
			const now = end.get(id), was = start.get(id), there = last("there", !!was), moved = here.some(x => x.what === "there"), several = new Set(here.map(x => x.who)).size > 1
			if (!there.includes(!!now) && (now ? !several : true))
				wrong.push(`${id} is ${now ? "there again" : "lost"}`)
			if (!now || !was || moved && several)
				continue
			for (const what of ["col", "k", "note"] as const)
				if (!last(what, was[what]).includes(now[what]))
					wrong.push(`${id}: ${what} is ${now[what]}, not ${last(what, was[what])}`)
			if (offline || moved || +id)
				continue
			// a text is lost knowingly when the one who wrote the next saw it
			const notes = here.filter(x => x.what === "note"), knew = (text: unknown, who: string) => (x: typeof notes[0]) => x.was === text || (x.who === "phone") === (who === "phone")
			for (const [n, { now: text, who }] of notes.entries())
				if (text && text !== now.note && text !== was.note && !notes.slice(n + 1).some(knew(text, who)) && !clashes.some(c => c.id === id && c.other === text))
					wrong.push(`${id}: nobody told of ${text}`)
		}
		expect(wrong, `round ${round}\n${touches.filter(x => wrong.some(w => w.startsWith(x.id))).map(x => JSON.stringify(x)).join("\n")}\n${log.join("\n")}\n${JSON.stringify(clashes)}`).toEqual([])
	}
}, 120_000)
