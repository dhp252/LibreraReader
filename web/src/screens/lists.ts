// Which books and bookmarks the screens show and in what order. No words and no React in here.
import type { LibraryFilter, LibrarySort } from "../state/settings"
import type { Problem, Waiting } from "../state/contract"
import type { Book, Bookmark } from "../types"

/** Letters as they are looked for: small, without accents, đ as d, one kind of apostrophe. */
export const fold = (s: string) => s.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/đ/g, "d").replace(/[‘’]/g, "'")

/** Tells whether every word of the query stands in a text. */
export function finder(query: string) {
	const words = fold(query).split(/\s+/).filter(Boolean)
	return (text: string) => {
		const t = fold(text)
		return words.every(w => t.includes(w))
	}
}
/** What a book is found by; a tag also as "@tag". */
export const textOf = (b: Book) => [b.title, b.author, b.key, ...b.tags.map(t => "@" + t)].join(" ")

export const lastRead = (b: Book) => Math.max(b.recent, b.place?.t ?? 0)
/** From here on the phone calls a book finished too (CoverState.FINISHED_AT). */
export const finished = (b: Book) => (b.place?.p ?? 0) >= .99
export const reading = (b: Book) => !!b.place?.p && !finished(b)

/** Nothing can be fetched now, so only books kept here open. */
export const stuck = (p?: Problem) => !!p && p.kind !== "server" && p.kind !== "space"
export const opensNow = (b: Book, p?: Problem) => b.readable && (b.here || !stuck(p))

/** The book to go on with: the one read last that is not finished and opens now. */
export const current = (books: Book[], p?: Problem) => books.filter(b => reading(b) && opensNow(b, p)).reduce<Book | undefined>((a, b) => a && lastRead(a) >= lastRead(b) ? a : b, undefined)

export function sorted(books: Book[], by: LibrarySort, lang: string): Book[] {
	const { compare } = new Intl.Collator(lang, { numeric: true })
	const title = (a: Book, b: Book) => compare(a.title, b.title)
	return books.toSorted({
		title,
		read: (a: Book, b: Book) => lastRead(b) - lastRead(a) || title(a, b),
		author: (a: Book, b: Book) => +!a.author - +!b.author || compare(a.author, b.author) || title(a, b),
		new: (a: Book, b: Book) => b.modified - a.modified || title(a, b),
	}[by])
}

/** One of the fixed ones, or "@" and a tag. */
export type Filter = LibraryFilter | `@${string}`
const FITS: Record<LibraryFilter, (b: Book) => boolean> = {
	all: () => true, here: b => b.here, reading, favourites: b => b.favourite, epub: b => b.type === "EPUB", pdf: b => b.type === "PDF",
}
export const fits = (b: Book, f: Filter) => f in FITS ? FITS[f as LibraryFilter](b) : b.tags.includes(f.slice(1))

/** The filters worth showing, with how many books each has. */
export function filters(books: Book[], chosen: Filter): [Filter, number][] {
	const tags = [...new Set(books.flatMap(b => b.tags))].sort((a, b) => a.localeCompare(b)).map((t): Filter => `@${t}`)
	const all = [...Object.keys(FITS) as Filter[], ...tags]
	return all.map((f): [Filter, number] => [f, books.filter(b => fits(b, f)).length]).filter(([f, n]) => n || f === "all" || f === chosen)
}

/** How many changes wait; the reading log counts as one. */
export const changes = (waiting: Waiting[]) => waiting.reduce((n, w) => n + (w.kind === "time" ? 1 : w.count), 0)

/** In the order in which the groups first come up. */
export function grouped<T>(items: T[], of: (x: T) => string): [string, T[]][] {
	const groups = new Map<string, T[]>()
	for (const x of items) {
		const id = of(x)
		if (!groups.get(id)?.push(x))
			groups.set(id, [x])
	}
	return [...groups]
}

export interface Read { key: string, at: number, book?: Book }
/** Everything read on some device, newest first; without a book it is not in the library. */
export const readLately = (books: Book[], elsewhere: { key: string, recent: number }[]): Read[] =>
	[...books.map(book => ({ key: book.key, at: lastRead(book), book })), ...elsewhere.map(e => ({ key: e.key, at: e.recent }))]
		.filter(r => r.at > 0).sort((a, b) => b.at - a.at)

/** "today", "yesterday", "week" (since Monday), or the month, such as "2026-11". */
export function dayGroup(at: number, now = Date.now()): string {
	const start = (ms: number) => new Date(ms).setHours(0, 0, 0, 0), d = new Date(at)
	const days = Math.round((start(now) - start(at)) / 86400000)
	return days <= 0 ? "today" : days === 1 ? "yesterday" : days <= (new Date(now).getDay() + 6) % 7 ? "week" : `${d.getFullYear()}-${d.getMonth() + 1}`
}

/** Bookmarks found by their words or their book, newest first. */
export function foundMarks(marks: Bookmark[], books: Map<string, Book>, query: string): Bookmark[] {
	const found = finder(query)
	return marks.filter(m => {
		const b = books.get(m.book)
		return found([m.text, m.book, b?.title, b?.author].join(" "))
	}).sort((a, b) => b.t - a.t)
}

/** A text with letters only Vietnamese has is set in the Vietnamese typeface, also between English words. */
export const langOf = (text: string) => /[ăđơư\u1EA0-\u1EF9]/i.test(text.normalize()) ? "vi" : undefined

/** The name of a profile as the phone shows it: the folder of an older install goes by the app's name (OldNames.java), and one that really has that name beside it is the second. */
export function profileName(folder: string, all: string[]) {
	const name = folder.replace(/^profile\./, ""), app = "Yggdrasil", old = "Librera"
	return name === old ? app : name === app && all.includes("profile." + old) ? app + " 2" : name
}
