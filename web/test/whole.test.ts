// Long work of an AI on a whole book: chapter by chapter, kept as it goes, and gone on with later. The AI and the store are played here.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { AiError, type Ask, type Fault } from "../src/ai/client"
import { alone, doneOf, drop, forget, granted, interrupted, isRunning, known, note, unfinished, wish } from "../src/ai/long"
import { Tasks, type Order, type Read, type Task, type Tools, type Whole } from "../src/ai/tasks"
import { chapters as chaptersIn } from "../src/core"
import { mapped, marks, unread } from "../src/core/asking"
import { bookMap, cast, timeline } from "../src/core/tools"
import type { LaidOut } from "../src/engine/api"
import type { AppData, Snapshot } from "../src/state/contract"
import { setSettings, usual } from "../src/state/settings"
import { join } from "../src/sync/made"
import { aiFilesOf } from "../src/sync/shape"
import type { AiFiles, TocRow } from "../src/types"

vi.mock("../src/state/data", () => ({ data: { get: () => snapshot } }))

const KEY = "A book.epub", PAGES = 25, toc: TocRow[] = ["Contents", "The pin factory", "The market", "Money", "Prices"].map((title, i) => ({ title, level: 0, page: i * 5 })), chapters = chaptersIn(toc, PAGES), [contents, pins, market, money, prices] = chapters
const said = (page: number, n: number) => `Workman ${"abcdefghij"[n]} of shop ${page + 1} draws out the wire and hands it on to his neighbour.`
const laid = { pages: PAGES, toc, chapters } as LaidOut
const read = vi.fn<Read>(async (which, need, at) => {
	const { from, to } = typeof which === "function" ? which(laid)! : { from: 0, to: PAGES }
	at(to - from, to - from)
	return { laid, text: Array.from({ length: to - from }, (_, i) => {
		const plain = Array.from({ length: 10 }, (_, n) => said(from + i, n)).join(" ")
		return { page: from + i, plain, ...need === "words" && { words: plain.split(" ") } }
	}) }
})
const order = (whole: Whole): Order => ({ row: ({ marks: "MARK_BOOK", map: "BOOK_MAP", cast: "WHOS_WHO", timeline: "WHOS_WHO" } as const)[whole.what], jobs: [], whole, book: { key: KEY, title: "The Wealth of Nations" }, fixed: false, read })

const hearers = new Set<() => void>()
let snapshot: Partial<Snapshot>, files: Record<string, any>, saved: string[], now: number
const kept = (): AiFiles => aiFilesOf(KEY, files as never, undefined)
const data = {
	subscribe: (f: () => void) => {
		hearers.add(f)
		return () => void hearers.delete(f)
	},
	get: () => snapshot as Snapshot,
	aiKey: () => "a key",
	time: () => ++now,
	aiFiles: async (key: string) => key === KEY ? kept() : aiFilesOf(key, {} as never, undefined),
	saveAi: async (key: string, folder: string, name: string, made?: object) => {
		const at = folder === "ai" ? "ai" : folder.slice(3)
		saved.push(name)
		files[at] = join(`p/${folder}/${KEY}.json`, { [name]: { ...made, t: data.time() } }, files[at] ?? {})
	},
} satisfies Pick<AppData, "subscribe" | "get" | "aiKey" | "time" | "aiFiles" | "saveAi">

/** The chapter of a question, by the shops in its text. */
const about = (user: string) => chapters[Math.floor((+/of shop (\d+) draws/.exec(user)![1] - 1) / 5)]
const idea = (page: number, n = 1) => JSON.stringify([{ id: 1, category: "main", idea: "Split the work", parent: 0, sentences: [said(page, n)], paragraphs: [] }])
/** Marks the second sentence of each chapter; `but`: what it says to some, a fault by its name. */
const marker = (but: Record<string, string> = {}) => vi.fn<Ask>(async (_, { user }, on) => {
	const c = about(user), answer = but[c.key] ?? idea(c.from)
	if (["busy", "key", "declined", "refused"].includes(answer))
		throw new AiError(answer as Fault, "in its words")
	on(answer)
	return { text: answer, cut: false }
})
const asked = (ask: { mock: { calls: Parameters<Ask>[] } }) => ask.mock.calls.map(([, { user }]) => about(user).title)
const seen: Task[] = []
function tasks(ask: Ask, more: Partial<Tools> = {}) {
	const ended = vi.fn(), all = new Tasks({ data, ask, online: () => true, ended, noted: note, ...more })
	all.subscribe(() => all.get() && seen.push(all.get()!))
	const run = async (whole: Whole) => {
		all.start(order(whole))
		await vi.waitFor(() => expect(all.busy).toBe(false), 5000)
		return all.get()
	}
	return { all, ended, run }
}
const stages = (since = 0, none: string[] = []) => marks(kept().ai, chapters, since, none).map(([stage]) => stage).join(" ")

beforeEach(() => {
	snapshot = { state: "ready", profile: "profile.X", account: { url: "u", user: "me", kept: true, keys: ["claude"] } }
	files = { ai: undefined, assist: undefined, study: undefined, map: undefined }
	saved = []
	now = Date.UTC(2026, 11, 26)
	seen.length = 0
	read.mockClear()
	setSettings(usual)
})
afterEach(() => void vi.useRealTimers())

test("marks one chapter after the other, each kept as it is done; a contents list is only noted, as on the phone", async () => {
	const ask = marker({ [money.key]: "[]" }), { ended, run } = tasks(ask), end = await run({ what: "marks" })
	expect(end?.failure).toBeUndefined()
	expect(asked(ask)).toEqual(["The pin factory", "The market", "Money", "Prices"])
	expect(saved).toEqual(["passages " + contents.key, "chapters", ...[pins, market, money, prices].map(c => "passages " + c.key)])
	expect(stages()).toBe("side done done none done")
	expect(end?.far).toMatchObject({ n: 4, of: 4, made: 4, marked: 3, lost: 0, left: [] })
	expect([...new Set(seen.filter(s => s.far?.key).map(s => `${s.far!.title} ${s.far!.n}/${s.far!.of}`))]).toEqual(["The pin factory 1/4", "The market 2/4", "Money 3/4", "Prices 4/4"])
	expect(read).toHaveBeenCalledOnce()
	expect(ended).toHaveBeenCalledOnce()
	expect(unfinished("marks", KEY)).toBeUndefined()

	const again = marker()
	await tasks(again).run({ what: "marks" })
	expect(again).not.toHaveBeenCalled()
	// made again: all of them, also those with nothing in them
	const since = data.time()
	await tasks(again).run({ what: "marks", since })
	expect(asked(again)).toHaveLength(4)
	expect(stages(since)).toBe("side done done done done")
})

test("stopped, it goes on with the chapters that are left, and pays for no answer twice", async () => {
	setSettings({ claudeChars: 1000 }) // a chapter in several parts
	let let_go = () => {}
	const parts: string[] = [], ask = vi.fn<Ask>(async (_, { user }, _on, signal) => {
		parts.push(user)
		if (about(user) === market && parts.filter(p => about(p) === market).length === 2)
			await new Promise<void>((yes, no) => {
				let_go = yes
				signal.addEventListener("abort", () => no(signal.reason))
			})
		return { text: idea(+/of shop (\d+) draws/.exec(user)![1] - 1), cut: false }
	})
	const { all } = tasks(ask)
	all.start(order({ what: "marks" }))
	await vi.waitFor(() => expect(parts.filter(p => about(p) === market)).toHaveLength(2))
	expect(unfinished("marks", KEY)).toMatchObject({ row: "MARK_BOOK", n: 1, of: 4, stopped: false })
	expect(interrupted(KEY)?.[0]).toBe("marks")
	all.stop()
	expect(all.get()).toBeUndefined()
	expect(unfinished("marks", KEY)).toMatchObject({ n: 1, of: 4, stopped: true })
	expect(interrupted(KEY)).toBeUndefined()
	expect(stages()).toBe("side done todo todo todo")
	expect(interrupted("Another book.epub")).toBeUndefined()

	all.start(order({ what: "marks" }))
	await vi.waitFor(() => expect(parts.length).toBeGreaterThan(3))
	let_go()
	await vi.waitFor(() => expect(all.busy).toBe(false), 5000)
	expect(stages()).toBe("side done done done done")
	// the first part of the chapter was answered before it was stopped, the second one was not
	const of = parts.filter(p => about(p) === market)
	expect(of.filter(p => p === of[0])).toHaveLength(1)
	expect(of.filter(p => p === of[1])).toHaveLength(2)
	// the pages that were done are not read again
	expect(read.mock.lastCall![0]).toBeTypeOf("function")
	expect(seen.at(-1)!.far).toMatchObject({ made: 3 })
	expect(unfinished("marks", KEY)).toBeUndefined()
})

test("a chapter the model declines is left out and asked for next time; three in a row, or a key that fits no more, end it", async () => {
	const { run, all } = tasks(marker({ [market.key]: "declined" })), end = await run({ what: "marks" })
	expect(end).toMatchObject({ far: { made: 3, left: [{ key: market.key, title: "The market", why: "declined" }] } })
	expect(end?.failure).toBeUndefined()
	expect(stages()).toBe("side done todo done done")
	expect(unfinished("marks", KEY)).toMatchObject({ n: 3, of: 4, stopped: true, left: [{ why: "declined" }] })
	expect(doneOf(end!.far!)).toBe(3)
	const ask = marker()
	await tasks(ask).run({ what: "marks" })
	expect(asked(ask)).toEqual(["The market"])
	expect(unfinished("marks", KEY)).toBeUndefined()
	expect(all.busy).toBe(false)

	files = {}
	const never = marker(Object.fromEntries(chapters.map(c => [c.key, "nonsense"])))
	expect(await tasks(never).run({ what: "marks" })).toMatchObject({ failure: "cut", far: { made: 0 } })
	expect(asked(never)).toHaveLength(3)

	files = {}
	const key = marker({ [market.key]: "key" }), last = tasks(key)
	expect(await last.run({ what: "marks" })).toMatchObject({ failure: "key", far: { made: 1, left: [] } })
	expect(asked(key)).toEqual(["The pin factory", "The market"])
	expect(interrupted(KEY)?.[1]).toMatchObject({ n: 1, of: 4 }) // till the reader is told
	known("marks", KEY)
	expect(interrupted(KEY)).toBeUndefined()
	expect(unfinished("marks", KEY)).toMatchObject({ n: 1, stopped: true })
	forget("Another book.epub")
	expect(unfinished("marks", KEY)).toBeDefined()
	forget(KEY)
	expect(unfinished("marks", KEY)).toBeUndefined()
})

test("chapters that an earlier run could not do stop the next one no more, however many there are in a row", async () => {
	const never = Object.fromEntries([pins, market, money].map(c => [c.key, "declined"])), first = marker(never)
	expect(await tasks(first).run({ what: "marks" })).toMatchObject({ failure: "declined" })
	expect(asked(first)).toEqual(["The pin factory", "The market", "Money"])
	const left = () => unfinished("marks", KEY)!.left
	expect(left().map(l => l.key)).toEqual([pins.key, market.key, money.key])

	// stopped at the second one: the third is still named
	const { all } = tasks(vi.fn<Ask>((service, question, on, signal) => about(question.user) === market ? new Promise((_, no) => signal.addEventListener("abort", () => no(signal.reason))) : marker(never)(service, question, on, signal)))
	all.start(order({ what: "marks", left: left() }))
	await vi.waitFor(() => expect(all.get()?.far?.key).toBe(market.key))
	all.stop()
	expect(left().map(l => l.key)).toEqual([pins.key, market.key, money.key])

	const second = marker(never), end = await tasks(second).run({ what: "marks", left: left() })
	expect(asked(second)).toEqual(["The pin factory", "The market", "Money", "Prices"])
	expect(end).toMatchObject({ far: { made: 1 } })
	expect(end?.failure).toBeUndefined()
	expect(left()).toHaveLength(3)
	await tasks(marker()).run({ what: "marks", left: left() })
	expect(unfinished("marks", KEY)).toBeUndefined()
})

test("passages that a contents list got before go", async () => {
	await tasks(marker()).run({ what: "marks" })
	files.ai = { ...files.ai, highlights: [...files.ai.highlights, { ...files.ai.highlights[0], key: contents.key, title: "Contents" }], emptyKeys: [] }
	expect(marks(kept().ai, chapters)[0].slice(1)).toEqual([1, true])
	const ask = marker()
	await tasks(ask).run({ what: "marks" })
	expect(ask).not.toHaveBeenCalled()
	expect(marks(kept().ai, chapters)[0].slice(1)).toEqual([0, true])
})

test("chapters that went with an older file of a phone are left to do, and the run says so", async () => {
	const ask = vi.fn<Ask>(async (service, question, on, signal) => {
		if (about(question.user) === prices)
			files.ai = { ...files.ai, highlights: files.ai.highlights.filter((h: { key: string }) => h.key !== money.key) }
		return marker()(service, question, on, signal)
	}), end = await tasks(ask).run({ what: "marks" })
	expect(end).toMatchObject({ far: { n: 3, of: 4, left: [] } })
	expect(end?.failure).toBeUndefined()
	expect(unfinished("marks", KEY)).toMatchObject({ n: 3, of: 4, stopped: true })
})

test("each profile has its own work that is left; all again that made nothing leaves nothing behind", async () => {
	const waits: Ask = (_s, _q, _on, signal) => new Promise((_, no) => signal.addEventListener("abort", () => no(signal.reason)))
	const start = async (whole: Whole, ask = waits) => {
		const { all } = tasks(ask)
		all.start(order(whole))
		await vi.waitFor(() => expect(all.get()?.far?.key).toBeTruthy())
		return all
	}
	(await start({ what: "marks" })).stop()
	expect(unfinished("marks", KEY)).toMatchObject({ n: 0, of: 4 })
	const mine = snapshot
	snapshot = { ...snapshot, profile: "profile.Y" }
	expect(unfinished("marks", KEY)).toBeUndefined()
	expect(interrupted(KEY)).toBeUndefined()
	forget()
	snapshot = mine
	expect(unfinished("marks", KEY)).toBeDefined()
	drop("marks", KEY)
	expect(unfinished("marks", KEY)).toBeUndefined();

	(await start({ what: "marks", since: data.time() })).stop()
	expect(unfinished("marks", KEY)).toBeUndefined()

	// the profile is another one before the work has let go: what it says last belongs to the first
	await start({ what: "marks" })
	snapshot = { ...snapshot, profile: "profile.Y" }
	hearers.forEach(f => f())
	expect(unfinished("marks", KEY)).toBeUndefined()
	snapshot = mine
	expect(interrupted(KEY)?.[1]).toMatchObject({ n: 0, of: 4 })
})

test("to go on is granted once, for this work alone, and not long after", () => {
	vi.useFakeTimers()
	wish("marks", KEY)
	expect([granted("map", KEY), granted("marks", "Another book.epub"), granted("marks", KEY), granted("marks", KEY)]).toEqual([false, false, true, false])
	wish("map", KEY)
	vi.advanceTimersByTime(10 * 60_000)
	expect(granted("map", KEY)).toBe(false)
	wish("map", KEY)
	forget(KEY)
	expect(granted("map", KEY)).toBe(false)
})

test("a server on this computer is asked again also without a connection; any other waits for one", async () => {
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] })
	const tries = async (change: Parameters<typeof setSettings>[0]) => {
		setSettings(change)
		const ask = vi.fn<Ask>(async () => {
			throw new AiError("lost")
		}), { all } = tasks(ask, { online: () => false })
		all.start(order({ what: "marks" }))
		await vi.waitFor(() => expect(ask).toHaveBeenCalled())
		await vi.advanceTimersByTimeAsync(3_600_000)
		all.stop()
		return ask.mock.calls.length
	}
	expect(await tries({})).toBe(1)
	expect(await tries({ aiService: "openai", openaiUrl: "http://localhost:1234/v1", openaiModel: "a-model" })).toBe(7)
})

test("marking all again goes on with those that are old, and asks nothing twice of a chapter without passages", async () => {
	await tasks(marker()).run({ what: "marks" })
	const since = data.time(), { all, run } = tasks(marker({ [pins.key]: "[]", [money.key]: "key" }))
	expect(await run({ what: "marks", since })).toMatchObject({ failure: "key" })
	all.stop()
	const rest = unfinished("marks", KEY)!
	expect(rest).toMatchObject({ since, n: 2, of: 4 })
	// a chapter the AI found nothing in has no time: only the note tells that it was asked about
	expect([stages(since), stages(since, rest.none)]).toEqual(["side todo done todo todo", "side none done todo todo"])
	const ask = marker()
	await tasks(ask).run({ what: "marks", since: rest.since, none: rest.none })
	expect(asked(ask)).toEqual(["Money", "Prices"])
})

test("another device or tab may do a chapter meanwhile; one tab at a time does long work here", async () => {
	await tasks(marker()).run({ what: "marks" })
	const theirs = files.ai
	files = {}
	const ask = vi.fn<Ask>(async (service, question, on, signal) => {
		if (about(question.user) === money)
			files.ai = theirs // all of them, also the last one
		return marker()(service, question, on, signal)
	})
	await tasks(ask).run({ what: "marks" })
	expect(asked(ask)).toEqual(["The pin factory", "The market", "Money"])

	expect(await alone(async () => "done")).toBe("done") // a browser without locks
	const held = new Set<string>()
	vi.stubGlobal("navigator", { locks: {
		request: async (name: string, _: LockOptions, work: (lock: unknown) => Promise<unknown>) => {
			if (held.has(name))
				return work(null)
			held.add(name)
			return work({}).finally(() => held.delete(name))
		},
		query: async () => ({ held: [...held].map(name => ({ name })) }),
	} })
	try {
		let let_go = () => {}
		const first = alone(() => new Promise<string>(yes => let_go = () => yes("done"))), other = tasks(marker(), { alone })
		expect(await isRunning()).toBe(true)
		expect(await other.run({ what: "marks" })).toMatchObject({ failure: "elsewhere" })
		let_go()
		expect(await first).toBe("done")
		expect(await isRunning()).toBe(false)
		files = {}
		expect((await other.run({ what: "marks" }))?.failure).toBeUndefined()
	} finally {
		vi.unstubAllGlobals()
	}
})

const moment = (c: { from: number }, thread: string, kind = "introduce") => ({ threads: [{ name: thread, what: "a thread" }], moments: [{ threads: [thread], kind, label: "Seen in " + thread, quote: said(c.from + 1, 2) }] })
const plan = { premise: "Work is split.", threads: [{ id: "a", name: "The work", what: "how it is split", merged: ["Work", "Trade"] }], arcs: [{ from: "2.1", to: "3.1", type: "leads_to", why: "It grows." }], key: ["2.1"] }
/** Reads chapters for the map, and draws it. */
const mapper = (but: Record<string, string> = {}) => vi.fn<Ask>(async (_, { user, does }: any) => {
	if (does === "draw") {
		if (but.draw)
			throw new AiError(but.draw as Fault)
		return { text: JSON.stringify(plan), cut: false }
	}
	if (user.includes("Split the work"))
		return { text: JSON.stringify({ threads: [{ name: "Work" }], moments: [{ idea: 1, threads: ["Work"], kind: "turn", label: "From an idea" }] }), cut: false }
	const c = about(user)
	return { text: but[c.key] ?? JSON.stringify(moment(c, c === pins ? "Work" : "Trade")), cut: false }
})
const mapNow = () => mapped(kept().map, chapters)

test("the book map: every chapter, then the whole book; what is there is used again", async () => {
	const first = mapper({ draw: "refused" }), end = await tasks(first).run({ what: "map" })
	expect(end).toMatchObject({ failure: "refused", far: { key: undefined, made: 4, marked: 4 } })
	expect(first.mock.calls.map(([, q]: any) => q.does)).toEqual(["map", "map", "map", "map", "draw"])
	expect(mapNow()).toMatchObject({ moments: 4, book: false })
	expect(mapNow().chapters.map(([s]) => s).join(" ")).toBe("side done done done done")
	expect(interrupted(KEY)?.[1]).toMatchObject({ n: 4, of: 4 })

	const second = mapper()
	expect((await tasks(second).run({ what: "map" }))?.failure).toBeUndefined()
	expect(second.mock.calls.map(([, q]: any) => q.does)).toEqual(["draw"])
	expect(mapNow()).toMatchObject({ book: true, update: false })
	expect(bookMap(kept(), { toc, pages: PAGES, page: 24, chapter: prices, title: "", flow: true })).toMatchObject({ premise: "Work is split.", lanes: [{ name: "The work" }], moments: expect.objectContaining({ length: 4 }) })
	expect(unfinished("map", KEY)).toBeUndefined()
	// its last step alone
	const third = mapper()
	await tasks(third).run({ what: "map", last: true })
	expect(third).toHaveBeenCalledOnce()
})

test("a chapter of the map whose answer cannot be read is left out, also one that a phone has kept", async () => {
	const once = mapper({ [market.key]: "I cannot help with that." }), end = await tasks(once).run({ what: "map" })
	expect(end).toMatchObject({ far: { made: 3, cut: 0, left: [{ key: market.key, why: "cut" }] } })
	expect(end?.failure).toBeUndefined()
	expect(mapNow().chapters.map(([s]) => s).join(" ")).toBe("side done todo done done")
	expect(mapNow().book).toBe(true)
	files.map[market.key] = { ...files.map[pins.key], moments: [], threads: [], cutOff: true, dropped: 0 }
	expect(mapNow().chapters[2][0]).toBe("todo")
	files.map[market.key].dropped = 1 // there were some, whose words are not in the book
	expect(mapNow().chapters[2][0]).toBe("none")

	files = {}
	const never = mapper(Object.fromEntries(chapters.map(c => [c.key, '{"threads":[{"na'])))
	expect(await tasks(never).run({ what: "map" })).toMatchObject({ failure: "cut", far: { made: 0 } })
	expect(never).toHaveBeenCalledTimes(3)
	// an honest nothing is one
	files = {}
	await tasks(mapper({ [market.key]: '{"threads":[],"moments":[]}' })).run({ what: "map" })
	expect(mapNow().chapters[2][0]).toBe("none")
})

test("a map that another device has drawn meanwhile is not drawn again", async () => {
	await tasks(mapper()).run({ what: "map" })
	const theirs = files.map
	files = {}
	const ask = vi.fn<Ask>(async () => {
		files.map = theirs
		return { text: "I cannot help with that.", cut: false }
	})
	expect((await tasks(ask).run({ what: "map" }))?.failure).toBeUndefined()
	expect(ask).toHaveBeenCalledOnce()
	expect(mapNow().book).toBe(true)
})

test("the book map from the ideas that are marked, and from the text where there are none", async () => {
	await tasks(marker({ [market.key]: "[]" })).run({ what: "marks" })
	const ask = mapper()
	await tasks(ask).run({ what: "map", fromIdeas: true })
	expect(ask.mock.calls.slice(0, 4).map(([, { user }]) => user.includes("draws out the wire") && !user.includes("Split the work"))).toEqual([false, true, false, false])
	expect(files.map[pins.key].moments[0]).toMatchObject({ label: "From an idea" })
	expect(mapNow().book).toBe(true)
})

const person = (id: string, first: number) => ({ id, name: id, first, role: "A workman", as_of: "Draws wire.", moments: [{ ch: first, line: id + " begins" }] })
/** Knows who is met in the text, and what happens there. */
const teller = () => vi.fn<Ask>(async (_, { user, does }: any) => ({
	text: JSON.stringify(does === "people" ? { story: true, people: [person("Adam", 2), ...user.includes("shop 17 ") ? [person("Eve", 4)] : []], relations: [] } : { story: true, here: "The shop", moments: [{ ch: 2, line: "The wire is drawn", quote: said(5, 1) }], places: [] }), cut: false,
}))
const shops = (ask: { mock: { calls: Parameters<Ask>[] } }) => ask.mock.calls.map(([, { user }]) => {
	const all = [...user.matchAll(/of shop (\d+) draws/g)].map(m => +m[1])
	return [Math.min(...all), Math.max(...all)]
})
const at = (page: number) => ({ toc, pages: PAGES, page, chapter: chapters[Math.floor(page / 5)], title: "", flow: true })

test("who's who reads up to the reader's page and never past it, then only what is new", async () => {
	expect(unread(undefined, PAGES, [11, PAGES])).toEqual([0, 12])
	const ask = teller(), { run, ended } = tasks(ask), end = await run({ what: "cast", upTo: [11, PAGES] })
	expect(end?.failure).toBeUndefined()
	expect(Math.max(...shops(ask).flat())).toBe(12)
	expect(ask.mock.calls.every(([, { user }]) => !user.includes("of shop 13 "))).toBe(true)
	expect(saved).toEqual(["fiction:cast"])
	expect(cast(kept(), at(11))).toMatchObject({ state: "at", groups: [{ people: [{ name: "Adam" }] }] })
	expect(unfinished("cast", KEY)).toBeUndefined() // it goes on from what is stored
	expect(ended).toHaveBeenCalledOnce()

	const item = () => kept().assist["fiction:cast"]
	expect(unread(item(), PAGES, [11, PAGES])).toEqual([12, 12])
	expect(unread(item(), PAGES, [16, PAGES])).toEqual([12, 17])
	const none = teller()
	expect(await tasks(none).run({ what: "cast", upTo: [11, PAGES] })).toMatchObject({ result: { same: true } })
	expect(none).not.toHaveBeenCalled()
	const more = teller()
	await tasks(more).run({ what: "cast", upTo: [16, PAGES] })
	expect(shops(more)[0][0]).toBe(13)
	expect(Math.max(...shops(more).flat())).toBe(17)
	expect(JSON.stringify(cast(kept(), at(16)))).toContain("Eve")
	expect(JSON.stringify(cast(kept(), at(11)))).not.toContain("Eve")

	const since = data.time(), again = teller()
	expect(unread(item(), PAGES, [11, PAGES], since)).toEqual([0, 12])
	await tasks(again).run({ what: "cast", upTo: [11, PAGES], since })
	expect(shops(again)[0][0]).toBe(1)
	expect(JSON.stringify(item())).not.toContain("Eve")
})

test("the story so far in several parts, each kept; a book that is none says so", async () => {
	setSettings({ claudeChars: 4000 })
	const ask = teller(), { run } = tasks(ask)
	expect((await run({ what: "timeline", upTo: [14, PAGES] }))?.failure).toBeUndefined()
	expect(ask.mock.calls.length).toBeGreaterThan(1)
	expect(saved).toHaveLength(ask.mock.calls.length)
	expect(Math.max(...shops(ask).flat())).toBe(15)
	expect(new Set(seen.map(s => s.of).filter(of => of && of < 15))).toEqual(new Set([ask.mock.calls.length]))
	expect(timeline(kept(), at(14))).toMatchObject({ here: "The shop", moments: expect.arrayContaining([expect.objectContaining({ line: "The wire is drawn" })]) })

	files = {}
	const no = vi.fn<Ask>(async () => ({ text: '{"story": false}', cut: false }))
	expect(await tasks(no).run({ what: "cast", upTo: [11, PAGES] })).toMatchObject({ failure: "story" })
	expect(no).toHaveBeenCalledOnce()
})

test("who's who is told again from the start only once, though the clock is set back meanwhile", async () => {
	setSettings({ claudeChars: 4000 })
	await tasks(teller()).run({ what: "timeline", upTo: [14, PAGES] })
	now += 86_400_000
	const since = data.time(), ask = teller()
	now -= 3_600_000
	expect((await tasks(ask).run({ what: "timeline", upTo: [14, PAGES], since }))?.failure).toBeUndefined()
	expect(new Set(ask.mock.calls.map(([, { user }]) => user)).size).toBe(ask.mock.calls.length)
	expect(ask.mock.calls.length).toBeLessThan(6)
	expect(Math.max(...shops(ask).flat())).toBe(15)
})

test("in pages laid out anew the reader's place cannot be told, so nothing is sent", async () => {
	const ask = teller()
	expect(await tasks(ask).run({ what: "cast", upTo: [11, PAGES + 5] })).toMatchObject({ failure: "page" })
	expect(ask).not.toHaveBeenCalled()
})

test("signed out, it ends and can go on later; a book left while its pages are read too", async () => {
	const waits: Ask = (_s, _q, _on, signal) => new Promise((_, no) => signal.addEventListener("abort", () => no(signal.reason)))
	const { all, ended } = tasks(waits)
	all.start(order({ what: "marks" }))
	await vi.waitFor(() => expect(all.get()?.does).toBe("ideas"))
	snapshot = { ...snapshot, state: "signed-out", account: undefined }
	hearers.forEach(f => f())
	expect(all.get()).toBeUndefined()
	expect(interrupted(KEY)?.[1]).toMatchObject({ n: 0, of: 4 })
	expect(ended).not.toHaveBeenCalled()

	forget()
	snapshot = { ...snapshot, state: "ready" }
	read.mockImplementationOnce(async which => {
		(which as (l: LaidOut) => unknown)(laid)
		throw new DOMException("", "AbortError")
	})
	const other = tasks(waits)
	other.all.start(order({ what: "marks" }))
	await vi.waitFor(() => expect(other.all.get()).toBeUndefined())
	expect(interrupted(KEY)?.[1]).toMatchObject({ n: 0, of: 4 })
})
