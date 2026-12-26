// What an AI made for the books, in ai/<book>.json and the folders beside it, and what was cleared of it.
// A result is one thing: it is never joined field by field like a note, the later one is taken whole.
import { afterClears } from "../core"
import { inner, type Json } from "./outbox"
import { object } from "./shape"

export const CLEARED = "/ai-cleared.json"
export const isMade = (path: string) => /^[^/]+\/ai(\/|-cleared\.json$)/.test(path)

/** The entries of ai/<book>.json, which is no {name: entry} by itself. An entry has its time in `t`; `del`: it is taken away. */
export const SUMMARY = "summary ", PASSAGES = "passages ", GOAL = "goal", CHAPTERS = "chapters"
const LISTS = [[SUMMARY, "summaries"], [PASSAGES, "highlights"]] as const

const time = (entry: unknown, name = "t") => Number(object(entry)[name]) || 0
const list = (v: unknown) => (Array.isArray(v) ? v : []) as unknown[]

/** When the entry was made that the file has under this name, 0 for none. */
export function madeAt(path: string, file: Json, name: string) {
	const [, inside] = LISTS.find(([start]) => name.startsWith(start)) ?? []
	return !isBook(path) ? time(file[name]) : inside ? time(list(file[inside]).find(x => object(x).key === keyOf(name)), "time") : 0
}
const isBook = (path: string) => /^[^/]+\/ai\/[^/]+$/.test(path)
const keyOf = (name: string) => name.slice(name.indexOf(" ") + 1)

/** The file with the entries that are newer than what it has. The same file when there is none: then nothing has to be written. */
export function join(path: string, mine: Json, theirs: Json): Json {
	if (isBook(path))
		return joinBook(path, mine, theirs)
	const out = { ...theirs }
	let changed = false
	for (const [name, entry] of Object.entries(mine)) {
		const there = Object.hasOwn(theirs, name), { del } = object(entry), goes = del && !path.includes("/assist/") // there the phone looks for a sign that it was taken away
		if (goes && !there || there && time(entry) <= time(theirs[name]))
			continue
		changed = true
		if (goes)
			delete out[name]
		else
			out[name] = entry
	}
	return changed ? out : theirs
}

function joinBook(path: string, mine: Json, theirs: Json): Json {
	// before version 2 passages had no category, and the phone drops them
	const old = !(Number(theirs.version) >= 2), lists: Record<string, unknown[]> = { summaries: list(theirs.summaries), highlights: old ? [] : list(theirs.highlights) }
	const out: Json = { ...theirs }
	let empty = list(theirs.emptyKeys), latest = 0
	for (const [name, entry] of Object.entries(mine)) {
		const { t, del, none, goal, chapters, ...made } = object(entry), key = keyOf(name), [, inside] = LISTS.find(([start]) => name.startsWith(start)) ?? []
		if (inside) {
			const there = lists[inside].some(x => object(x).key === key), known = name.startsWith(PASSAGES) && empty.includes(key)
			if (there ? time(entry) <= madeAt(path, theirs, name) : none ? known : del && !known)
				continue
			lists[inside] = [...lists[inside].filter(x => object(x).key !== key), ...del || none ? [] : [{ ...made, key, time: t }]]
			if (name.startsWith(PASSAGES))
				empty = [...empty.filter(k => k !== key), ...none ? [key] : []]
		} else if (name === GOAL && goal !== theirs.goal)
			out.goal = goal
		else if (name === CHAPTERS && JSON.stringify(chapters) !== JSON.stringify(theirs.chapterKeys))
			out.chapterKeys = chapters
		else
			continue
		latest = Math.max(latest, Number(t))
	}
	if (!latest)
		return theirs
	const { emptyKeys: _, ...rest } = out
	// of two such files the phones take the one written last
	return { ...rest, version: 2, updated: Math.max(latest, time(theirs, "updated") + 1), ...lists, ...empty.length && { emptyKeys: empty } }
}

/** The file without what some device cleared since it was made; `clears` is ai-cleared.json. */
export function uncleared(path: string, file: Json, clears: Json): Json {
	const left = Object.keys(file).length && Object.keys(clears).length ? afterClears(inner(path), JSON.stringify(file), JSON.stringify(clears)) : undefined
	return left === undefined ? file : object(left && JSON.parse(left))
}
