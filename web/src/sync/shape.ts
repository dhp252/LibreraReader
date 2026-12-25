// Turns the raw files of the server into what the screens show. Everything in them was written by
// other devices: every number and text is checked here, and an entry that is broken is left out
// without the others.
import { afterClears, fileName } from "../core"
import { opens } from "../engine/api"
import type { Snapshot } from "../state/contract"
import type { AiBook, AiFiles, Book, Bookmark, CoverMeta, Mark, Place } from "../types"
import type { Listing } from "./walk"

type Json = Record<string, unknown>
export const object = (v: unknown) => (v && typeof v === "object" && !Array.isArray(v) ? v : {}) as Json
const sortedByName = (v: unknown): unknown => Array.isArray(v) ? v.map(sortedByName) : v && typeof v === "object" ? Object.entries(v).filter(([, x]) => x !== undefined).sort(([a], [b]) => a < b ? -1 : 1).map(([k, x]) => [k, sortedByName(x)]) : v
/** Equal as data: the order of the names does not count. */
export const same = (a: unknown, b: unknown) => JSON.stringify(sortedByName(a)) === JSON.stringify(sortedByName(b))
const array = (v: unknown): unknown[] => Array.isArray(v) ? v : []
const text = (v: unknown) => typeof v === "string" ? v : ""
const number = (v: unknown, min: number, max = Infinity) => typeof v === "number" && v >= min && v <= max ? v : undefined
const last = (path: string) => path.slice(path.lastIndexOf("/") + 1)

/**
 * The book formats of the phone (BookType and ExtUtils.updateSearchExts), without those that are
 * mostly not books in a library folder: .json, .xml, .log, .ini, .playlist and pictures.
 */
const BOOK = /\.(epub|pdf|fb2|fbd|mobi|azw|azw3|azw4|prc|pdb|djvu|xps|oxps|cbz|cbr|docx?|odt|rtf|txt|md|x?html?|mht|mhtml|shtml|zip|okular)$/i
export const isBook = (name: string) => BOOK.test(name)

/** The shape the phone gives each file. Anything else, an empty file too, is damage, never "nothing left". */
export const isSound = (path: string, json: unknown) => !!json && typeof json === "object" && Array.isArray(json) === /\/app-(Recent|Favorite|Exclude)\.json$/.test(path)

const DAY = 24 * 60 * 60 * 1000
/** The newest place, passing over any of a device whose clock runs more than a day ahead, as the phone does. */
export const newest = (places: (Place | undefined)[], now = Date.now()) =>
	places.reduce((a, b) => b && b.t <= now + DAY && (!a || b.t > a.t) ? b : a, undefined)

function placeOf(json: unknown): Place | undefined {
	const { p, pt, t, dv } = object(json), share = number(p, 0, 1), time = number(t, 1)
	return share === undefined || !time ? undefined : { p: share, t: time, pt: text(pt) || undefined, dv: text(dv) || undefined }
}

const WORDS = ["title", "author", "sequence", "genre", "annotation", "lang", "pubDate", "publisher", "isbn"] as const
function metaOf(json: unknown): CoverMeta {
	const from = object(json), meta: CoverMeta = { pages: number(from.pages, 1), year: number(from.year, 1) }
	for (const name of WORDS)
		meta[name] = text(from[name]).trim() || undefined
	return meta
}

/** "Some_book.epub" is "Some book". Which part of "A - B" is the author nobody can tell, so all of it stays. */
export const titleOf = (key: string) => key.replace(/\.[^.]*$/, "").replaceAll("_", " ").trim() || key

/** Book name to time, from a list like app-Recent.json: [{path, time}]. */
const times = (json: unknown, now: number) => new Map(array(json).map(object).filter(x => text(x.path)).map(x =>
	[last(text(x.path)), { path: text(x.path), time: number(x.time, 0, now + DAY) ?? 0 }]))

/** `files` are the JSON files by path; `own` gives a place read to here that the server does not have yet; `here` says whether a book's file is in this browser. */
export function shape({ profile, books, doubles = [], covers }: Listing, files: Map<string, unknown>, own: (key: string) => Place | undefined, here: (key: string) => boolean, now = Date.now()): Pick<Snapshot, "books" | "doubles" | "bookmarks" | "tags" | "elsewhere"> {
	const file = (name: string) => files.get(`${profile}/${name}`)
	const left = times(file("app-Exclude.json"), now), recent = times(file("app-Recent.json"), now), favourites = times(file("app-Favorite.json"), now)
	const places = new Map(Object.entries(object(file("app-Progress.json"))))
	const tags = new Map<string, string[]>(), allTags = Object.entries(object(file("app-Tags2.json")))
	for (const [tag, paths] of allTags)
		for (const key of new Set(array(paths).map(p => last(text(p)))))
			tags.set(key, [...tags.get(key) ?? [], tag])

	const shown = [...books].filter(([key]) => !left.has(key)).map(([key, entry]): Book => {
		const described = files.get(`Books/.covers/${key}.json`), meta = described ? metaOf(described) : undefined
		const place = newest([placeOf(places.get(key)), own(key)], now)
		return {
			key, path: entry.path.slice("Books/".length), size: entry.size, modified: entry.modified,
			type: key.split(".").pop()!.toUpperCase(), readable: opens(key),
			title: meta?.title ?? titleOf(key), author: meta?.author ?? "", meta, cover: covers.has(key), here: here(key),
			place, favourite: favourites.has(key), tags: tags.get(key) ?? [], recent: recent.has(key) ? Math.max(recent.get(key)!.time, place?.t ?? 0) : 0,
		}
	})
	const bookmarks = Object.entries(object(file("app-Bookmarks.json"))).flatMap(([at, json]): Bookmark[] => {
		const b = object(json), t = +at || (number(b.t, 1) ?? 0), book = last(text(b.path))
		return book && t > 0 ? [{ t, book, path: text(b.path), text: text(b.text), pt: text(b.pt) || undefined, p: number(b.p, 0, 1) ?? 0, floating: b.isF === true }] : []
	})
	// a book that was in the library folder and is no longer listed there was deleted
	const elsewhere = [...recent].filter(([key, r]) => r.time && isBook(key) && !books.has(key) && !left.has(key) && !/\/(Yggdrasil|Librera)\/Books\//.test(r.path))
	const others = doubles.filter(e => !left.has(e.name)).map(({ name, path, size, modified }) => ({ key: name, path: path.slice("Books/".length), size, modified }))
	return { books: shown, doubles: others, bookmarks, tags: allTags.map(([tag]) => tag), elsewhere: elsewhere.map(([key, { time }]) => ({ key, recent: time })) }
}

const KINDS = ["highlight", "underline", "strike", "ink"] as const
/** Numbers of a mark: at least four, in groups of `by`; null when one is none. */
const numbers = (json: unknown, by: number) => {
	const all = array(json)
	return all.length >= 4 && all.length % by === 0 && all.every(n => number(n, -Infinity) !== undefined) ? all as number[] : null
}

/** Reads marks/<book>.json as the phone does (Mark.fromJson). */
export const marksOf = (file: unknown): Mark[] => Object.entries(object(file)).flatMap(([id, json]) => {
	const m = object(json), t = number(m.t, 0) ?? 0, k = KINDS.find(x => x === (m.k ?? "highlight")), page = (v: unknown) => number(v, 0) ?? 0
	const pdf = array(m.pdf).map(object).flatMap(x => {
		const r = numbers(x.r, 4)
		return r ? [{ pg: page(x.pg), r }] : []
	})
	const ink = array(m.ink).map(object).flatMap(x => {
		const p = numbers(x.p, 2)
		return p ? [{ pg: page(x.pg), w: number(x.w, 0, 1) ?? 0.003, p }] : []
	})
	const at = object(m.txt), txt = m.txt === at ? { pre: text(at.pre), suf: text(at.suf), pg: page(at.pg), pc: page(at.pc) } : undefined
	if (!k || !(pdf.length || ink.length || txt))
		return []
	return [{
		id, t, ct: number(m.ct, 0) ?? t, k, col: /^#[\da-f]{6}$/i.test(text(m.col)) ? text(m.col) : "#ffd400",
		note: text(m.note).trim() ? text(m.note) : undefined, q: text(m.q) || undefined,
		pdf: pdf.length ? pdf : undefined, txt, ink: ink.length ? ink : undefined,
	}]
})

/** What is left of an AI file of a book, as text, without what some device cleared since; "" for nothing. */
const kept = (folder: string, key: string, file: unknown, cleared: unknown) =>
	file ? afterClears(folder + "/" + fileName(key), JSON.stringify(file), cleared ? JSON.stringify(cleared) : "") : ""

/** The four files with what an AI made for a book. */
export function aiFilesOf(key: string, { ai, assist, study, map }: Record<keyof AiFiles, unknown>, cleared: unknown): AiFiles {
	// one that was removed stays in the file for the other devices
	const items = Object.entries(object(JSON.parse(kept("ai/assist", key, assist, cleared) || "{}"))).filter(([, item]) => !object(item).del && item === object(item))
	return { ai: kept("ai", key, ai, cleared), assist: Object.fromEntries(items) as AiFiles["assist"], study: kept("ai/study", key, study, cleared), map: kept("ai/map", key, map, cleared) }
}

/** Reads ai/<book>.json as the phone does (AiStore.fromJson), without what some device cleared since. */
export function aiOf(key: string, file: unknown, cleared: unknown): AiBook | null {
	const left = kept("ai", key, file, cleared)
	if (!left)
		return null
	const ai = object(JSON.parse(left)), version = number(ai.version, 1) ?? 1
	const results = (json: unknown) => array(json).map(object).filter(x => text(x.key)).map(x => ({
		x, about: { key: text(x.key), title: text(x.title), model: text(x.model) || undefined, time: number(x.time, 1) },
	}))
	return {
		version, updated: number(ai.updated, 1), goal: text(ai.goal) || undefined,
		summaries: results(ai.summaries).map(({ x, about }) => ({ ...about, text: text(x.text) })),
		// from before there were categories: the phone does not show them either
		highlights: results(version < 2 ? [] : ai.highlights).map(({ x, about }) => {
			const ideas = new Map(array(x.ideas).map(object).map(i => [i.id, text(i.text)]))
			return {
				...about,
				quotes: [x.quotes, x.paragraphs].flatMap((list, whole) => array(list).map(object).filter(q => text(q.text)).map(q => ({
					text: text(q.text), page: number(q.page, 0), category: text(q.category) || undefined,
					// the phone writes the number of the idea it belongs to
					idea: text(q.idea) || ideas.get(q.idea) || undefined, ...whole && { whole: true as const },
				}))),
			}
		}),
		chapterKeys: ai.chapterKeys ? array(ai.chapterKeys).map(text) : undefined,
	}
}
