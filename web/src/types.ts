// Shapes shared by all parts of the web app. The first half is what the phone app writes into the
// WebDAV folder (see .agents: web app plan, sync contract); read it, do not extend it.

/** One record of app-Progress.json, for one book. */
export interface Place {
	/** Page / pages, counted from 1: the end of the page on screen. */
	p: number
	/** The first words of that page; finds it again in another layout. */
	pt?: string
	/** When the reader last moved, ms. */
	t: number
	/** The device that moved. */
	dv?: string
}

/** One entry of app-Bookmarks.json. */
export interface Bookmark {
	/** Creation time, ms; also its key in the file. */
	t: number
	/** The book: its file name. */
	book: string
	/** Where a phone has the file; a new bookmark gets the place of the library's. */
	path?: string
	text: string
	pt?: string
	p: number
	/** Shown floating over the page on the phone. */
	floating: boolean
}

/** One entry of marks/<book>.json. */
export interface Mark {
	id: string
	t: number
	ct: number
	k: "highlight" | "underline" | "strike" | "ink"
	/** #rrggbb */
	col: string
	note?: string
	/** The marked words. */
	q?: string
	/** Fixed pages: per page (0-based) left, top, right, bottom of each line, as shares of the page. */
	pdf?: { pg: number, r: number[] }[]
	/** Reflowing books: the letters around the quote, and page pg of pc in the layout it was made in. */
	txt?: { pre: string, suf: string, pg: number, pc: number }
	/** Pen lines: w is a share of the page width, p is x, y, x, y... as shares of the page. */
	ink?: { pg: number, w: number, p: number[] }[]
}

/**
 * All that AI made for a book, as the files hold it: ai/<book>.json, the entries of ai/assist/<book>.json
 * by their key ("xray:<chapter>"), ai/study/<book>.json and ai/map/<book>.json. An empty text is no file.
 * Read them with src/core/tools.ts.
 */
/** The folders of a profile with what an AI made for the books. The book maps in ai/map are only read here. */
export type AiFolder = "ai" | "ai/assist" | "ai/study"
export interface AiFiles { ai: string, assist: Record<string, Record<string, unknown>>, study: string, map: string }

/** ai/<book>.json: what the phone (or the owner's agent) had an AI write about a book. */
export interface AiBook {
	version: number
	updated?: number
	goal?: string
	summaries: AiSummary[]
	highlights: AiHighlights[]
	/** The chapter keys of the phone, in the order of the book. */
	chapterKeys?: string[]
}
export interface AiSummary { key: string, title: string, text: string, model?: string, time?: number }
export interface AiHighlights {
	key: string
	title: string
	model?: string
	time?: number
	quotes: Passage[]
}
/** What the AI marked: key sentences, and paragraphs to read in full. */
export interface Passage {
	text: string
	/** 0-based page it was found on when it was marked; it holds for fixed pages only. */
	page?: number
	category?: string
	/** The idea it carries, in the AI's words. */
	idea?: string
	/** A paragraph to read in full: a bar stands beside it, a sentence is filled. */
	whole?: true
}

/** Books/.covers/<file>.json */
export interface CoverMeta {
	title?: string
	author?: string
	sequence?: string
	genre?: string
	annotation?: string
	lang?: string
	pubDate?: string
	publisher?: string
	isbn?: string
	pages?: number
	year?: number
}

/** A book as the screens see it. */
export interface Book {
	/** The file name: the phone's name for a book everywhere. */
	key: string
	/** Below Books/, with folders: "Novels/Flatland.epub". */
	path: string
	size: number
	/** ms, 0 if the server does not say. */
	modified: number
	/** File type in capitals: EPUB, PDF, ... */
	type: string
	/** Whether this web app can open it. */
	readable: boolean
	title: string
	author: string
	meta?: CoverMeta
	/** Whether a cover picture is on the server or here: ask {@link AppData.cover}. */
	cover: boolean
	/** Kept in this browser, so it opens without a connection. */
	here: boolean
	/** The newest place any device read, this one included. */
	place?: Place
	favourite: boolean
	tags: string[]
	/** When it was last read on some device, ms, or 0 when it is not on the list of those read last. */
	recent: number
	/** The same file once more, in another folder. */
	copy?: true
	/** Another file has this name too and is newer, at this path below Books/. Places, marks and what is kept here go by the name, so that one opens and not this. */
	instead?: string
}
/** A file in the library whose name a newer one in another folder has too. */
export type Double = Pick<Book, "key" | "path" | "size" | "modified">

/** A line of the reading log as the phone writes it (stats/StatsEvent.java); `ts` and `tz` are added when it is saved. */
export type ReadEvent = { e: "open" | "resume" | "pause" | "close" | "page" | "jump" | "hl" | "note" | "bm" | "search", b: string } & Record<string, string | number>

/** Contents list row. page is 0-based, -1 if the entry leads nowhere. */
export interface TocRow { title: string, level: number, page: number }

/** A chapter as AI results are stored by: pages from to (to excluded), 0-based. */
export interface Chapter { from: number, to: number, title: string, key: string }
