// What was changed here and is not on the server yet. A change names only the entries the reader
// touched, so that sending it can never remove anything else: the server's file is taken as it is then,
// and only those entries are joined into it, by the phone's own rules.
import { fileName, merge } from "../core"
import type { Place } from "../types"
import { CLOSE } from "./dav"
import { object, same } from "./shape"
import { closed, isShelf, opened } from "./shelf"

export type Json = Record<string, unknown>
/** The touched entries as the server had them before the first change, and as they are here now. One that is missing is not there. */
export interface Change {
	base: Json
	mine: Json
	/** What was written last without an answer yet, null for an entry that was removed: the server has either this or still `base`. */
	tried?: Json
	book?: string
	since: number
}
type Entries = Pick<Change, "base" | "mine" | "tried">

/** Below the profile: "marks/Emma.epub.json". */
export const inner = (path: string) => path.slice(path.indexOf("/") + 1)
export const profileOf = (path: string) => path.slice(0, path.indexOf("/"))
export const BOOKMARKS = "/app-Bookmarks.json"
/** What a profile has about one book, in "marks", "ai" or a folder of it. The phone cuts a long name even inside an emoji, and has "?" for the half that is left in the address. */
export const aboutBook = (profile: string | undefined, folder: "marks" | "ai" | `ai/${"assist" | "study" | "map"}`, book: string) => `${profile}/${folder}/${fileName(book).replace(/\p{Surrogate}/gu, "?")}`
export const touched = ({ base, mine, tried = {} }: Entries) => [...new Set([base, mine, tried].flatMap(x => Object.keys(x)))]
export const only = (json: Json, keys: string[]): Json => Object.fromEntries(keys.filter(k => Object.hasOwn(json, k)).map(k => [k, json[k]]))

/** Whether two states of an entry have at most another time: then nothing was changed. */
export const still = (a: unknown, b: unknown) => same({ ...object(a), t: 0 }, { ...object(b), t: 0 })

/**
 * What a change goes out from, seen from what the server has now. An entry that is there as it was tried
 * came through although its answer was lost, and so did each field of one that a device changed since.
 */
function known({ base, tried = {} }: Entries, theirs: Json): Json {
	const out = { ...base }
	for (const [key, written] of Object.entries(tried)) {
		const [before, was, now] = [base[key], written, theirs[key]].map(object)
		if (written && theirs[key])
			out[key] = { ...before, ...Object.fromEntries(Object.keys({ ...before, ...was, ...now }).filter(k => same(was[k], now[k])).map(k => [k, now[k]])) }
		else if (!written && !theirs[key])
			delete out[key]
	}
	return out
}

/**
 * One entry that both sides have: each field by the side that changed it, and by the later one when both
 * did. The phone's rule would take one of the two whole, and a new colour here would undo a note written
 * there. Theirs when only the time is another, so that a change taken back is not sent.
 */
function both(key: string, base: Json, mine: Json, theirs: Json): Json {
	const time = ({ t }: Json) => Number(t) || 0, [late, early] = time(theirs) > time(mine) ? [theirs, mine] : [mine, theirs]
	const own = Object.keys({ ...base, ...early }).filter(k => k !== "t" && !same(early[k], base[k]) && same(late[k], base[k]))
	const out: Json = { ...late, ...Object.fromEntries(own.map(k => [k, early[k]])) }
	// a bookmark is named by its time, which never moves
	return still(out, theirs) ? theirs : { ...out, t: +key || Math.max(time(mine), time(theirs) + 1) }
}
/** One that is not there any more, and was not changed here after all, goes here too. */
const each = (keys: string[], base: Json, mine: Json, theirs: Json): Json => Object.fromEntries(keys.filter(k => Object.hasOwn(mine, k)).map(k =>
	[k, Object.hasOwn(theirs, k) ? both(k, object(base[k]), object(mine[k]), object(theirs[k])) : still(mine[k], base[k]) ? base[k] : mine[k]]))

/**
 * The change with one more entry set, or removed by undefined; undefined when nothing is left to send. `now` is
 * the server's file as last seen, and what `value` was made from. Was the entry written there since it was
 * tried, then what was tried came through before that, or never will.
 */
export function change(before: Change | undefined, now: Json, key: string, value: unknown, about: { book?: string, since: number }): Change | undefined {
	const { base, mine, tried = {} }: Entries = before ?? { base: {}, mine: {} }, others = (json: Json) => only(json, Object.keys(json).filter(k => k !== key))
	const next: Change = {
		...about, ...before,
		base: { ...others(base), ...only(now, [key]) },
		mine: { ...others(mine), ...value !== undefined && { [key]: JSON.parse(JSON.stringify(value)) } },
		tried: same(now[key], base[key]) ? tried : others(tried),
	}
	return touched(next).length ? next : undefined
}

/** A bookmark says its own name as its time: one that says another, or none, the phone can neither delete nor rename. */
const named = (json: Json): Json => Object.fromEntries(Object.entries(json).map(([k, v]) => [k, +k && object(v).path ? { ...object(v), t: +k } : v]))

/** The server's file with the change joined in. Every other entry stays as it is. */
export function apply(path: string, change: Entries, theirs: Json): Json {
	const keys = touched(change), base = known(change, theirs)
	const mine = isShelf(path) ? change.mine : each(keys, base, change.mine, theirs) // a row of a list is a path and a time: the later one is taken whole
	const joined = opened(path, JSON.parse(merge(inner(path), ...[base, mine, only(theirs, keys)].map(x => JSON.stringify(closed(path, x))) as [string, string, string])!))
	const out = { ...theirs }
	for (const key of keys)
		if (Object.hasOwn(joined, key))
			out[key] = joined[key]
		else
			delete out[key]
	return path.endsWith(BOOKMARKS) ? named(out) : out
}

/** Of a change that was `sent` and gave `server`: what the reader did at the same entries since. It goes out from what they saw, which is the one sent over what was there by then. */
export function again(path: string, now: Change, sent: Change, server: Json): Change {
	const keys = touched(sent).filter(k => !same(now.mine[k], sent.mine[k]))
	// one that was erased, but not there, is put back over what it was
	return { ...now, tried: undefined, base: only({ ...only(now.base, Object.keys(server)), ...apply(path, sent, now.base) }, keys), mine: only(now.mine, keys) }
}

/**
 * What is left of a change after `sent` was joined into `server`: only what the reader touched again
 * meanwhile, over what the server has now. An entry made and sent, and removed while it was on its way, is in `now` no more.
 * With `theirs` it is only about to be written over that, and all of it waits on as what was tried.
 */
export function left(path: string, now: Change | undefined, sent: Change, server: Json, theirs?: Json): Change | undefined {
	const change: Change = now ?? { ...sent, base: {}, mine: {} }, { base, mine } = change, before = touched(sent)
	const fresh = touched({ base, mine }).filter(k => !before.includes(k)), joined = apply(path, again(path, change, sent, server), server)
	const rest = theirs ? before : before.filter(k => !same(joined[k], server[k]))
	const next: Change = {
		...change, tried: theirs && Object.fromEntries(before.map(k => [k, server[k] ?? null])),
		base: { ...only(base, fresh), ...only(theirs ?? server, rest) },
		mine: { ...only(mine, fresh), ...only(joined, rest) },
	}
	return touched(next).length ? next : undefined
}

/** What the reader wrote at a mark or a bookmark. */
export const textOf = (entry: unknown) => String(object(entry).note ?? object(entry).text ?? "").trim()
/** Two texts of one note: both sides changed it since they last agreed, and only one of them is in the file now. */
export function clashes(change: Change, theirs: Json, now: Json) {
	const { mine } = change, base = known(change, theirs)
	return Object.keys(mine).flatMap(id => {
		const [here, there, before] = [mine[id], theirs[id], base[id]].map(textOf)
		if (!Object.hasOwn(theirs, id) || here === there || here === before || there === before)
			return []
		const won = textOf(now[id]) === here, { q, pt } = object(now[id]), words = q ?? pt
		return [{ id, q: typeof words === "string" ? words : undefined, mine: won, shown: won ? here : there, other: won ? there : here }]
	}).filter(c => c.other)
}

const DAY = 24 * 60 * 60 * 1000
/** app-Progress.json with the places read to here, where they are the newest. The rest of a record, the phone's view of the book, stays. */
export function withPlaces(theirs: Json, places: Map<string, Place>, now = Date.now()): Json {
	const out = { ...theirs }
	for (const [key, { p, pt, t: made, dv }] of places) {
		const { pt: _, ...there } = object(theirs[key]), time = typeof there.t === "number" ? there.t : 0
		// the clock ran ahead when it was made, here or on the device whose place it follows
		const t = made > now + CLOSE ? Math.max(now, Math.min(made, time + 1)) : made
		if (t > time || time > now + DAY)
			out[key] = { ...there, p, ...pt && { pt }, t, dv }
	}
	return out
}

/** Where the phone keeps its books, as its lists write it: "internal-storage:/Yggdrasil/Books/". Learned from them, as an old phone may have another folder; `books`, the paths below it, tell it from others called Books. */
export function booksFolder(files: (name: string) => unknown, books: Set<string>): string {
	const found = [files("app-Recent.json"), Object.values(object(files("app-Bookmarks.json"))), Object.values(object(files("app-Tags2.json"))).flat()].flatMap(list => Array.isArray(list) ? list : [])
		.map(x => String(typeof x === "string" ? x : object(x).path ?? "").replace("/storage/emulated/0", "internal-storage:"))
		.flatMap(path => !path.startsWith("internal-storage:/") ? [] : [...path.matchAll(/\/Books\//g)].map(({ index, 0: name }) => index + name.length).filter(end => books.has(path.slice(end))).map(end => path.slice(0, end)))
	const times = new Map<string, number>()
	found.forEach(folder => times.set(folder, (times.get(folder) ?? 0) + 1))
	return [...times].sort(([, a], [, b]) => b - a)[0]?.[0] ?? "internal-storage:/Yggdrasil/Books/"
}
