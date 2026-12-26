// Long work of an AI on a whole book, for the screens that ask no AI themselves: what is at work just now, and
// what did not come to its end and can go on. What does the work is tasks.ts, which comes with the AI menu.
import { useSyncExternalStore } from "react"
import type { Row } from "../core/tools"
import { data } from "../state/data"
import { setSettings, settings, useSettings, type Settings } from "../state/settings"
import type { Far, Left, Order, Whole } from "./tasks"

/** What a tab holds while it is at long work: one at a time in this browser. */
const LOCK = "ygg.whole-book"
/** Runs it, unless another tab is at some: then undefined. */
export const alone = <T>(work: () => Promise<T>): Promise<T | undefined> => navigator.locks ? navigator.locks.request(LOCK, { ifAvailable: true }, lock => lock ? work() : undefined) : work()
/** Whether this tab or another one is at long work. */
export const isRunning = async () => !!now || !!(await navigator.locks?.query())?.held?.some(l => l.name === LOCK)

/** name, at: in the language of now; at: "chapter 9 of 20", or "" while that is not known. n of `of` chapters. share: 0 to 1, undefined while it cannot be told. panel: where it is seen in full. */
export interface AtWork { row: Row, name: () => string, at: () => string, book: { key: string, title: string }, panel: string, n?: number, of?: number, share?: number, stop: () => void }
let now: AtWork | undefined
const hearers = new Set<() => void>()
export function setAtWork(work?: AtWork) {
	if (!work && !now)
		return
	now = work
	hearers.forEach(f => f())
}
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}
export const useAtWork = () => useSyncExternalStore(subscribe, () => now, () => now)

/** What is left of long work: `n` chapters of `of` were done. stopped: the reader knows, by stopping it or by the message at its end. */
export interface Unfinished extends Pick<Whole, "since" | "none"> { row: Row, n: number, of: number, stopped: boolean, left: Left[] }
type What = Whole["what"]
/** Each profile has its own results, and so its own work that is left. */
const nameOf = (what: What, book: string, profile = data.get().profile) => `${what} ${profile}/${book}`
const without = (name: string) => {
	const { [name]: _, ...runs } = settings().runs
	return runs
}
export const unfinished = (what: What, book: string, s: Settings = settings()) => s.runs[nameOf(what, book)] as Unfinished | undefined
export const useUnfinished = (what: What, book: string) => unfinished(what, book, useSettings())
/** So many chapters are done. */
export const doneOf = ({ key, n, left }: Far) => n - +!!key - left.length
/** Long work on this book that ended with its tab, and the reader does not know. */
export function interrupted(book: string): ["marks" | "map", Unfinished] | undefined {
	const what = (["marks", "map"] as const).find(w => unfinished(w, book)?.stopped === false)
	return what && [what, unfinished(what, book)!]
}
export function known(what: What, book: string) {
	const { runs } = settings(), name = nameOf(what, book)
	if (runs[name])
		setSettings({ runs: { ...runs, [name]: { ...runs[name], stopped: true } } })
}

/** Takes down how far it is; what is done is forgotten here, and also making all again that was stopped before it made anything. */
export function note({ row, whole, book }: Order, how: "runs" | "stopped" | "over", far: Far, profile?: string) {
	const { of, none } = far, { what, since, left: before = [] } = whole!, name = nameOf(what, book.key, profile), runs = without(name), n = doneOf(far)
	// those of the run before stay named until this one has come to them
	const left = [...far.left, ...before.filter(b => !far.left.some(l => l.key === b.key))]
	const mine: Unfinished = { row, since, none, n, of, stopped: how !== "runs", left }
	setSettings({ runs: how === "over" ? far.left.length ? { ...runs, [name]: { ...mine, left: far.left } } : runs : how === "stopped" && since && !n ? runs : { ...runs, [name]: mine } })
}
/** The reader wants no more of it. */
export const drop = (what: What, book: string) => setSettings({ runs: without(nameOf(what, book)) })
/** The results of a book, or of all in this profile, are cleared: nothing goes on. */
export function forget(book?: string) {
	const all = (["marks", "map"] as const).map(what => nameOf(what, book ?? "")), wide = book === undefined
	setSettings({ runs: Object.fromEntries(Object.entries(settings().runs).filter(([name]) => !all.some(a => wide ? name.startsWith(a) : name === a))) })
	wished = undefined
}

/** "Go on" was pressed outside the panel: it opens, and the work goes on there. A book that took too long to open is not worked on unasked. */
let wished: { name: string, until: number } | undefined
const PATIENCE = 5 * 60_000
export function wish(what: What, book: string) {
	wished = { name: nameOf(what, book), until: Date.now() + PATIENCE }
	hearers.forEach(f => f())
}
export const useWished = () => useSyncExternalStore(subscribe, () => wished, () => wished)
/** Whether this is what was wished for: it is told only once, so whoever asks takes it up or it is gone. */
export function granted(what: What, book: string) {
	if (wished?.name !== nameOf(what, book))
		return false
	const mine = wished.until > Date.now()
	wished = undefined
	return mine
}
