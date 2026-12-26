// The phone's lists about the library: the favourites and the books read last, [{path, time}], and the tags,
// {tag: [paths]}. They are no objects of entries as the other files are, so they are opened into one here: an entry for
// each book, or for each book of a tag. A change can then name what it touches (outbox.ts). Closed again, all that
// was not touched stays as the phone wrote it, in its order.
import type { Json } from "./outbox"
import { object, same } from "./shape"

export const RECENT = "/app-Recent.json", FAVOURITES = "/app-Favorite.json", TAGS = "/app-Tags2.json"
const isTags = (path: string) => path.endsWith(TAGS), isRows = (path: string) => path.endsWith(RECENT) || path.endsWith(FAVOURITES)
export const isShelf = (path: string) => isTags(path) || isRows(path)

const array = (v: unknown): unknown[] => Array.isArray(v) ? v : []
const nameOf = (path: unknown) => String(path ?? "").split("/").pop()!
/** The book of a row: the phone too goes by the file name alone (ProfileMerge.mergeBookList). */
const bookOf = (row: unknown) => nameOf(object(row).path || object(row).name)
const time = (row: unknown) => Number(object(row).time) || 0
/** The phone gives a row this name when it writes the list again (AppData.readSimpleMeta1): that is no change of it. */
export const NAMELESS = { name: "" }
/** The name of an entry: no book has a "/" in its name, but a tag may. */
export const tagged = (tag: string, book: string) => tag + "/" + book

/** The entries of any file of a profile, by their names. */
export function opened(path: string, json: unknown): Json {
	if (isTags(path)) {
		const out: Record<string, { paths: unknown[] }> = {}
		for (const [tag, paths] of Object.entries(object(json)))
			for (const at of array(paths))
				(out[tagged(tag, nameOf(at))] ??= { paths: [] }).paths.push(at)
		return out
	}
	if (!isRows(path))
		return object(json)
	const rows = new Map<string, unknown>()
	for (const row of array(json))
		if (bookOf(row) && !(time(rows.get(bookOf(row))) > time(row)))
			rows.set(bookOf(row), { ...NAMELESS, ...object(row) })
	return Object.fromEntries(rows)
}

/** The file with these entries, made from what it `was`. A tag without books stays one, as on the phone. */
export function closed(path: string, now: Json, was?: unknown): unknown {
	if (!isShelf(path))
		return now
	const before = opened(path, was), changed = [...new Set([...Object.keys(before), ...Object.keys(now)])].filter(name => !same(before[name], now[name]))
	if (isRows(path))
		return [...array(was).filter(row => !changed.includes(bookOf(row))), ...changed.flatMap(name => now[name] ?? [])]
	const out = { ...object(was) }
	for (const name of changed) {
		const at = name.lastIndexOf("/"), tag = name.slice(0, at)
		out[tag] = [...array(out[tag]).filter(path => nameOf(path) !== name.slice(at + 1)), ...array(object(now[name]).paths)]
	}
	return out
}
