// One thing asked of an AI, from the pages of a chapter to what is kept of the answers. The AI and the store are played here.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { AiError, type Ask, type Fault } from "../src/ai/client"
import { Tasks, type Order, type Read, type Task } from "../src/ai/tasks"
import { chapters as chaptersIn } from "../src/core"
import type { LaidOut } from "../src/engine/api"
import { DataError, type AppData, type Snapshot } from "../src/state/contract"
import { setSettings, usual } from "../src/state/settings"
import { join } from "../src/sync/made"
import { aiFilesOf } from "../src/sync/shape"
import type { TocRow } from "../src/types"

const KEY = "A book.epub", toc: TocRow[] = ["The pin factory", "The market"].map((title, i) => ({ title, level: 0, page: i * 5 })), chapters = chaptersIn(toc, 10)
const said = (page: number, n: number) => `Workman ${"abcdefghij"[n]} of shop ${page + 1} draws out the wire and hands it on to his neighbour.`
const laid = { pages: 10, toc, chapters } as LaidOut
const read = vi.fn<Read>(async (key, need, at) => {
	const chapter = chapters.find(c => c.key === key), { from, to } = chapter ?? { from: 0, to: 10 }
	at(to - from, to - from)
	return { laid, chapter, text: Array.from({ length: to - from }, (_, i) => ({ page: from + i, plain: Array.from({ length: 10 }, (_, n) => said(from + i, n)).join(" "), ...need === "words" && { words: Array.from({ length: 10 }, (_, n) => said(from + i, n)).join(" ").split(" ") } })) }
})
const order = (more: Partial<Order> = {}): Order => ({ row: "IN_SHORT", jobs: ["summary"], book: { key: KEY, title: "The Wealth of Nations" }, fixed: false, chapter: { key: chapters[0].key, title: "The pin factory" }, read, ...more })

const hearers = new Set<() => void>()
let snapshot: Partial<Snapshot>, files: Record<string, any>, fails: Error | undefined, saved: string[], online: boolean
const data = {
	subscribe: (f: () => void) => {
		hearers.add(f)
		return () => void hearers.delete(f)
	},
	get: () => snapshot as Snapshot,
	aiKey: () => "a key",
	time: () => Date.UTC(2026, 11, 25) + saved.length,
	aiFiles: async (key: string) => aiFilesOf(key, key === KEY ? files as never : { ai: undefined, assist: { "lens:profile": { fields: ["Cooking"], own: "" } }, study: undefined, map: undefined }, undefined),
	saveAi: async (key: string, folder: string, name: string, made?: object, profile?: string) => {
		if (fails)
			throw fails
		const at = folder === "ai" ? "ai" : folder.slice(3)
		saved.push([profile, key, folder, name].join("|"))
		files[at] = join(`p/${folder}/${KEY}.json`, { [name]: { ...made, t: data.time() } }, files[at] ?? {})
	},
} satisfies Pick<AppData, "subscribe" | "get" | "aiKey" | "time" | "aiFiles" | "saveAi">

const ideas = JSON.stringify([{ id: 1, category: "main", idea: "Split the work", parent: 0, sentences: [said(0, 1)], paragraphs: [] }])
const ratings = JSON.stringify({ ratings: [{ id: 1, rating: "strong", label: "Counted", why: "numbers" }], weakest: { id: 1, title: "One shop", explanation: "No other." } })
/** An AI that says these things, one after the other; a word that is a fault is one. */
const says = (...answers: string[]) => vi.fn<Ask>(async (_, { user }, on) => {
	const answer = answers.shift() ?? ""
	expect(user).toBeTruthy()
	if (["busy", "lost", "broken", "key", "declined"].includes(answer))
		throw new AiError(answer as Fault, "in its words")
	on(answer)
	return { text: answer, cut: false }
})
const seen: Task[] = []
const tasks = (ask: Ask) => {
	const ended = vi.fn(), all = new Tasks({ data, ask, online: () => online, ended })
	all.subscribe(() => all.get() && seen.push(all.get()!))
	return { all, ended, over: () => vi.waitFor(() => expect(all.busy).toBe(false), 5000) }
}

beforeEach(() => {
	snapshot = { state: "ready", profile: "profile.X", account: { url: "u", user: "me", kept: true, keys: ["claude"] } }
	files = { ai: undefined, assist: undefined, study: undefined, map: undefined }
	fails = undefined
	online = true
	saved = []
	seen.length = 0
	read.mockClear()
	setSettings(usual)
})
afterEach(() => void vi.useRealTimers())

test("reads the chapter, asks, shows the answer as it comes, keeps it", async () => {
	setSettings({ aiLanguage: " Vietnamese ", aiMaster: "Be kind." })
	const ask = says("They split the work."), { all, ended, over } = tasks(ask)
	all.start(order())
	expect(all.busy).toBe(true)
	all.start(order({ row: "XRAY", jobs: ["xray"] })) // one at a time
	await over()
	expect(seen.map(({ does, text }) => [does, text])).toEqual([["read", ""], ["read", ""], ["write", ""], ["write", "They split the work."], [undefined, ""]])
	expect(read.mock.calls[0].slice(0, 2)).toEqual([chapters[0].key, "text"])
	expect(ask).toHaveBeenCalledOnce()
	expect(ask.mock.calls[0][0]).toMatchObject({ kind: "claude", url: usual.claudeUrl, model: usual.claudeModel, key: "a key" })
	expect(ask.mock.calls[0][1].system).toMatch(/Be kind\.[^]*Vietnamese\./)
	expect(ask.mock.calls[0][1].user).toContain(said(4, 9))
	expect(ask.mock.calls[0][1].user).not.toContain(said(5, 0))
	expect(saved).toEqual([`profile.X|${KEY}|ai|summary ${chapters[0].key}`])
	expect(files.ai.summaries).toMatchObject([{ text: "They split the work.", model: usual.claudeModel }])
	expect(ended).toHaveBeenCalledExactlyOnceWith(all.get())
	expect(all.get()).toMatchObject({ order: { row: "IN_SHORT" }, does: undefined, result: { save: [["ai", expect.any(String), {}]] } })
	expect(hearers.size).toBe(0)
})

test("an X-ray without key passages makes these first, and notes the chapters as the phone does", async () => {
	const { all, over } = tasks(says(ideas, ratings))
	all.start(order({ row: "XRAY", jobs: ["passages", "xray"] }))
	await over()
	expect(all.get()?.failure).toBeUndefined()
	expect(read).toHaveBeenCalledOnce()
	expect(saved.map(x => x.split("|").slice(2).join("|"))).toEqual([`ai|passages ${chapters[0].key}`, "ai|chapters", `ai/assist|xray:${chapters[0].key}`])
	expect(files.ai.chapterKeys).toEqual(chapters.map(c => c.key))
	expect(files.assist["xray:" + chapters[0].key].model).toBe(usual.claudeModel)
	all.start(order({ row: "MARK_CHAPTER", jobs: ["passages"] }))
	await over()
	expect(saved.filter(x => x.endsWith("|chapters"))).toHaveLength(1)

	saved = []
	const none = says("[]")
	const next = tasks(none)
	next.all.start(order({ row: "XRAY", jobs: ["passages", "xray"] }))
	await next.over()
	expect([none.mock.calls.length, next.all.get()?.failure, saved.length]).toEqual([1, undefined, 1])
})

test("the lens is the one for all books", async () => {
	const ask = says(JSON.stringify({ pairs: [{ author: "Splitting", quote: said(0, 2), yours: "Like a kitchen line." }], breaks: "" })), { all, over } = tasks(ask)
	all.start(order({ row: "LENS", jobs: ["lens"] }))
	await over()
	expect(ask.mock.calls[0][1].system).toContain("Cooking")
	expect(files.assist["lens:bridge:" + chapters[0].key].rows[0].quote).toBe(said(0, 2))
})

test("a busy service is asked again, four times, and later each time", async () => {
	vi.useFakeTimers()
	const ask = says("busy", "broken", "They split the work."), { all } = tasks(ask)
	all.start(order())
	await vi.waitFor(() => expect(all.get()).toMatchObject({ does: "write", waits: "busy" }))
	await vi.advanceTimersByTimeAsync(4000) // looking for it above took a little of the time
	expect(ask).toHaveBeenCalledTimes(1)
	await vi.advanceTimersByTimeAsync(1000)
	expect(all.get()).toMatchObject({ waits: "broken" })
	await vi.advanceTimersByTimeAsync(15_000)
	await vi.waitFor(() => expect(all.get()?.result).toBeTruthy())

	const never = says(...Array(9).fill("busy")), other = tasks(never)
	other.all.start(order())
	await vi.advanceTimersByTimeAsync(200_000)
	await vi.waitFor(() => expect(other.all.get()).toMatchObject({ failure: "busy", detail: "in its words", waits: undefined }))
	expect(never).toHaveBeenCalledTimes(5)
	expect(other.ended).toHaveBeenCalledOnce()
})

test("without a connection it waits for one", async () => {
	vi.useFakeTimers()
	online = false
	const window = new EventTarget()
	vi.stubGlobal("addEventListener", window.addEventListener.bind(window))
	vi.stubGlobal("removeEventListener", window.removeEventListener.bind(window))
	const ask = says("lost", "They split the work."), { all } = tasks(ask)
	all.start(order())
	await vi.waitFor(() => expect(all.get()).toMatchObject({ waits: "lost" }))
	await vi.advanceTimersByTimeAsync(3_600_000)
	expect(ask).toHaveBeenCalledOnce()
	const leaves = new Event("beforeunload", { cancelable: true })
	window.dispatchEvent(leaves)
	expect(leaves.defaultPrevented).toBe(true)
	online = true
	window.dispatchEvent(new Event("online"))
	await vi.waitFor(() => expect(all.get()?.result).toBeTruthy())
	const after = new Event("beforeunload", { cancelable: true })
	window.dispatchEvent(after)
	expect(after.defaultPrevented).toBe(false)
	vi.unstubAllGlobals()
})

test("what makes no sense to ask again ends it, with the reason", async () => {
	for (const fault of ["key", "declined"] as const) {
		const ask = says(fault), { all, over } = tasks(ask)
		all.start(order())
		await over()
		expect([ask.mock.calls.length, all.get()]).toMatchObject([1, { failure: fault, detail: "in its words" }])
	}
	const { all, over } = tasks(says("nonsense", ratings))
	all.start(order({ row: "PICTURE", jobs: ["picture"] }))
	await over()
	expect(all.get()).toMatchObject({ failure: "unreadable" })
	expect(saved).toEqual([])
	all.start(order({ row: "XRAY", jobs: ["xray"] }))
	await over()
	expect(all.get()).toMatchObject({ failure: "passages" })
})

test("an answer that could not be kept is not paid for twice", async () => {
	fails = new DataError({ kind: "space" })
	const ask = says("They split the work.", "Another."), { all, over } = tasks(ask)
	all.start(order())
	await over()
	expect(all.get()).toMatchObject({ failure: "unkept", detail: "space" })
	fails = undefined
	all.again()
	await over()
	expect(all.get()?.failure).toBeUndefined()
	expect([ask.mock.calls.length, files.ai.summaries[0].text]).toEqual([1, "They split the work."])
	all.again()
	await over()
	expect([ask.mock.calls.length, files.ai.summaries[0].text]).toEqual([2, "Another."])
})

test("stopped by the reader, by leaving the book or by signing out, it keeps nothing", async () => {
	const waits: Ask = (_s, _q, _on, signal) => new Promise((_, no) => signal.addEventListener("abort", () => no(signal.reason)))
	for (const stop of ["stop", "out", "profile"]) {
		const { all, ended } = tasks(waits)
		all.start(order())
		await vi.waitFor(() => expect(all.get()?.does).toBe("write"))
		if (stop === "stop")
			all.stop()
		else
			snapshot = { ...snapshot, ...stop === "out" ? { state: "signed-out" as const, account: undefined } : { profile: "profile.Y" } }
		hearers.forEach(f => f())
		expect([stop, all.get()]).toEqual([stop, undefined])
		await vi.waitFor(() => expect(hearers.size).toBe(0))
		expect(ended).not.toHaveBeenCalled()
		snapshot = { ...snapshot, state: "ready" }
	}
	const { all, ended, over } = tasks(says("They split the work."))
	all.start(order({ read: () => Promise.reject(new DOMException("", "AbortError")) }))
	await over()
	expect([all.get(), ended.mock.calls.length, saved]).toEqual([undefined, 0, []])
})
