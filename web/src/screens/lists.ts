// Which books and bookmarks the screens show and in what order. No words and no React in here.
import type { LibraryFilter, LibrarySort } from "../state/settings"
import type { Problem, Waiting } from "../state/contract"
import { titleOf } from "../sync/shape"
import type { Book, Bookmark, Double } from "../types"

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

/** The book to go on with: of those on the list of books read last the first that is not finished and opens now. */
export const current = (books: Book[], p?: Problem) => books.filter(b => b.recent && reading(b) && opensNow(b, p)).reduce<Book | undefined>((a, b) => a && lastRead(a) >= lastRead(b) ? a : b, undefined)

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

/** The tags somebody typed: a "," parts them, as on the phone, and one there is already keeps its capitals. */
export const tagNames = (typed: string, all: string[]) => [...new Set(typed.split(",").map(s => s.trim().replace(/^@\s*/, "").replace(/\s+/g, " ").normalize()).filter(Boolean)
	.map(name => all.find(tag => tag.normalize().toLowerCase() === name.toLowerCase()) ?? name))]

/** One of the fixed ones, or "@" and a tag. */
export type Filter = LibraryFilter | `@${string}`
const FITS: Record<LibraryFilter, (b: Book) => boolean> = {
	folders: () => true, all: () => true, here: b => b.here, reading, favourites: b => b.favourite, epub: b => b.type === "EPUB", pdf: b => b.type === "PDF",
}
export const fits = (b: Book, f: Filter) => f in FITS ? FITS[f as LibraryFilter](b) : b.tags.includes(f.slice(1))

/** The books, and the other files with the name of one: those of its size are the same book, the rest open on the phone only. */
export function everywhere(books: Book[], doubles: Double[]): Book[] {
	const byKey = new Map(books.map(b => [b.key, b]))
	return [...books, ...doubles.flatMap((file): Book[] => {
		const book = byKey.get(file.key)
		return !book ? [] : [file.size === book.size ? { ...book, ...file, copy: true } : {
			...file, type: book.type, readable: false, title: titleOf(file.key), author: "", cover: false, here: false, favourite: false, tags: [], recent: 0, instead: book.path,
		}]
	})]
}
/** Tells the rows of the library apart: the name of a book, or the path of a second file with that name. */
export const idOf = (b: Book) => b.copy || b.instead ? "/" + b.path : b.key

/** The filters worth showing, with how many books each has; the folders with how many there are at the top. */
export function filters(books: Book[], chosen: Filter): [Filter, number][] {
	const tags = [...new Set(books.flatMap(b => b.tags))].sort((a, b) => a.localeCompare(b)).map((t): Filter => `@${t}`)
	const all = [...Object.keys(FITS) as Filter[], ...tags]
	return all.map((f): [Filter, number] => [f, f === "folders" ? folders(books, "", "en").length : books.filter(b => !b.copy && fits(b, f)).length]).filter(([f, n]) => n || f === "all" || f === chosen)
}

// Folders are named as on the server, below Books/: "Novels/Austen", and "" for Books/ itself.
const above = (path: string) => path.slice(0, Math.max(path.lastIndexOf("/"), 0))
/** Whether a book is in a folder or anywhere below it. */
export const within = (folder: string) => (b: Book) => !folder || b.path.startsWith(folder + "/")
/** Whether a book is right in a folder. */
export const rightIn = (folder: string) => (b: Book) => above(b.path) === folder
/** A folder, or if no book is left in it the nearest one above that has some. */
export const nearest = (books: Book[], folder: string): string => !folder || books.some(within(folder)) ? folder : nearest(books, above(folder))

export interface Folder { path: string, name: string, books: number }
/** The folders right in a folder, by name, with how many books are in and below each. One without books is not known here. */
export function folders(books: Book[], folder: string, lang: string): Folder[] {
	const found = new Map<string, number>(), from = folder ? folder.length + 1 : 0, { compare } = new Intl.Collator(lang, { numeric: true })
	for (const { path } of books.filter(within(folder))) {
		const sub = path.slice(0, Math.max(path.indexOf("/", from), 0))
		if (sub)
			found.set(sub, (found.get(sub) ?? 0) + 1)
	}
	return [...found].map(([path, books]) => ({ path, name: path.slice(from), books })).sort((a, b) => compare(a.name, b.name))
}
/** A folder and those above it, the outermost first. */
export const way = (folder: string) => folder.split("/").filter(Boolean).map((name, i, all) => ({ name, path: all.slice(0, i + 1).join("/") }))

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
	[...books.map(book => ({ key: book.key, at: book.recent && lastRead(book), book })), ...elsewhere.map(e => ({ key: e.key, at: e.recent }))]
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
