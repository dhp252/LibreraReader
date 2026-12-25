// Finds what there is in the folder, by PROPFIND. Any part that cannot be listed ends the walk
// with an error, so half a listing is never taken for the whole.
import { DataError } from "../state/contract"
import type { Dav, Entry } from "./dav"
import { isBook } from "./may"
import { object } from "./shape"

/**
 * What is on the server, as last seen whole, and the profile shown here. Books go by their file name,
 * which is all that names them on the phone; covers has the tags of their pictures. Of files with one name
 * the newest is the book, and the others (which an older version did not keep) are in `doubles`.
 */
export interface Listing { profile: string, profiles: string[], books: Map<string, Entry>, doubles?: Entry[], covers: Map<string, string> }

/** What a new phone names its profile. While there is none, what is changed here waits under that name. */
export const NEW = "profile.Yggdrasil"
/** The one shown before, else the one most have. */
export const choose = (profiles: string[], before?: string) => [before, "profile.Librera", NEW, ...profiles].find(p => p && profiles.includes(p)) ?? NEW

const DELETED = ".deleted-profiles.json"
/** Below "ai": what the tools of the AI menu made, the studied books, the book maps. */
const MADE = ["assist", "study", "map"]
const LISTS = /^(app-(Progress|Bookmarks|Recent|Favorite|Exclude|Tags2)|ai-cleared)\.json$/
/** Hidden, or half written: the phone passes these over too. */
const skipped = (name: string) => /^\.|\.(part|tmp)$/.test(name)

/** The profiles, without those `deleted` on a phone, and whether there is a library. `json` gives the content of a file. */
export async function front(dav: Dav, json: (e: Entry) => Promise<unknown>, signal?: AbortSignal) {
	const root = await dav.list("", signal), folders = root.filter(e => e.dir).map(e => e.name)
	const profiles = folders.filter(n => /^profile\../.test(n)).sort(), library = folders.includes("Books")
	if (!profiles.length && !library)
		throw new DataError({ kind: "address", detail: "neither Books nor a profile in it" })
	const list = root.find(e => e.name === DELETED && !e.dir), deleted = object(list && await json(list))
	return { library, profiles: profiles.filter(p => !Object.hasOwn(deleted, p)), deleted: Object.keys(deleted) }
}

/** The JSON files of a profile that this app reads, the lists of the whole library first, and the tag of its marker. */
export async function profileFiles(dav: Dav, profile: string, signal?: AbortSignal) {
	const top = await dav.list(profile, signal)
	const inside = (name: string) => top.some(e => e.dir && e.name === name) ? dav.list(`${profile}/${name}`, signal) : []
	const [marks, ai] = await Promise.all([inside("marks"), inside("ai")])
	const more = await Promise.all(ai.filter(e => e.dir && MADE.includes(e.name)).map(e => dav.list(e.path, signal)))
	return {
		marker: top.find(e => e.name === ".changed")?.tag,
		files: [...top.filter(e => !e.dir && LISTS.test(e.name)), ...[marks, ai, ...more].flat().filter(isJson)],
	}
}

/** All books, the cover pictures, and the JSON files that describe books. */
export async function library(dav: Dav, signal?: AbortSignal) {
	const top = await dav.list("Books", signal), books = new Map<string, Entry>(), doubles: Entry[] = []
	const below = async (list: Entry[]): Promise<Entry[]> => (await Promise.all(list.filter(e => !skipped(e.name)).map(async e =>
		e.dir ? below(await dav.list(e.path, signal)) : isBook(e.name) ? [e] : []))).flat()
	for (const e of await below(top)) {
		const other = books.get(e.name)
		if (!other || e.modified > other.modified)
			books.set(e.name, e)
		if (other)
			doubles.push(e.modified > other.modified ? other : e)
	}
	const beside = top.some(e => e.dir && e.name === ".covers") ? await dav.list("Books/.covers", signal) : []
	return {
		books, doubles,
		covers: new Map(beside.filter(e => !e.dir && e.name.endsWith(".jpg")).map(e => [e.name.slice(0, -".jpg".length), e.tag])),
		files: beside.filter(e => isJson(e) && books.has(e.name.slice(0, -".json".length))),
	}
}

const isJson = (e: Entry) => !e.dir && !skipped(e.name) && e.name.endsWith(".json")
