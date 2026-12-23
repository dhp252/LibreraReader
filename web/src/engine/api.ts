// What the page engine offers the screens. It runs in a worker (worker.ts, book.ts); the screens
// use Engine in client.ts, which has these methods as promises.
import type { Bookmark, Chapter, Mark, Place, TocRow } from "../types"
import type { BookStyle } from "./style"

export interface Opened {
	/** True: text that flows (EPUB, FB2...), laid out by {@link BookOps.layout}. False: fixed pages (PDF, CBZ). */
	flow: boolean
	title: string
	author: string
}

export interface Layout {
	/** The text area of one page in CSS pixels; only a flowing book is laid out to it. */
	width: number
	height: number
	style: BookStyle
}

export interface LaidOut {
	pages: number
	toc: TocRow[]
	/** Chapters by the phone's rules, with the keys its AI results are stored under. */
	chapters: Chapter[]
}

export interface DrawAsk {
	/** 0-based page. */
	page: number
	/** The box to fit the page into, in device pixels. */
	width: number
	height: number
	/** "width" fills the width and lets the height follow (scrolling); "box" (default) fits both. */
	fit?: "box" | "width"
	/** Fixed pages only: recolours black and white to these, #rrggbb. */
	paper?: string
	ink?: string
	/** Fixed pages only: cuts the empty margins off, and running heads and page numbers too. */
	crop?: boolean
	dropHeaders?: boolean
}

/** left, top, right, bottom as shares (0..1) of the page. */
export type Box = [number, number, number, number]

export interface Drawn<Picture> {
	page: number
	/** The picture in device pixels. */
	width: number
	height: number
	picture: Picture
	/** The part of the page it shows: [0,0,1,1] unless cropped. All other boxes are shares of the whole page. */
	view: Box
	/** Width and height of the whole page in points, 1/72 inch. */
	points: [number, number]
}

export interface PageLink {
	box: Box
	uri: string
	/** 0-based page inside the book, or -1: `uri` leads out of the book. */
	page: number
	/** The words the link stands on. */
	text: string
	/** Looks like a note ("12", "[3]", "*"): show {@link BookOps.note} instead of going there. */
	note: boolean
}

export interface PageWordsOut {
	page: number
	words: string[]
	/** left, top, right, bottom of each word, shares of the page. */
	boxes: Float32Array
	lines: Int32Array
	blocks: Int32Array
	links: PageLink[]
}

/** What to look for on a page: marks of the reader, quotes an AI picked, words searched for. */
export interface OverlayAsk {
	page: number
	marks?: Mark[]
	quotes?: string[]
	find?: string
}
export interface Overlay {
	page: number
	/** boxes: left, top, right, bottom of each line, again and again. An ink mark has lines instead. */
	marks: { id: string, boxes: number[], ink?: { w: number, p: number[] }[] }[]
	quotes: { quote: number, boxes: number[] }[]
	find: number[][]
}

/** Words of the book, from one to another (both included): 0-based page, and index in {@link PageWordsOut.words}. */
export interface Range { from: { page: number, word: number }, to: { page: number, word: number } }

export interface Hit {
	page: number
	/** Which occurrence on that page, from 0. */
	nth: number
	before: string
	hit: string
	after: string
}

export interface SearchResult {
	hits: Hit[]
	/** Pages looked at so far, for a progress line. */
	page: number
	done: boolean
}

export interface BookOps {
	open(ask: { file: Blob, name: string, password?: string }): Opened
	layout(ask: Layout): LaidOut
	/** A page as a picture: an ImageBitmap for the screens (the taker closes it). */
	draw(ask: DrawAsk): Drawn<unknown>
	words(page: number): PageWordsOut
	overlay(ask: OverlayAsk): Overlay
	/** The next pages of a search: call again with `from` = result.page until done. */
	search(ask: { query: string, from: number, max: number }): SearchResult
	/** The 0-based page a place or bookmark stands for in this layout: by its words, near its share. */
	locate(place: Pick<Place | Bookmark, "p" | "pt">): number
	/** What a mark on these words keeps of them: the words, and where they stand. null when there is no text. */
	quote(range: Range): Pick<Mark, "q" | "pdf" | "txt"> | null
	/** 0-based page of each mark in this layout, -1 when it is not found. */
	markPages(marks: Mark[]): number[]
	/** What to store for a page: its share of the book and first words. */
	place(page: number): { p: number, pt: string }
	/** The text a note link leads to, and its page. */
	note(uri: string): { text: string, page: number }
	close(): void
}

/** Errors a screen may want to tell apart: error.message is one of these, else the engine's own words. */
export const PASSWORD = "password", BROKEN = "broken", MEMORY = "memory"
/** Whether the engine ran out of memory, which it says in several ways, or broke off: either way it must start anew. */
export const outOfMemory = (e: unknown) => e instanceof WebAssembly.RuntimeError || /memory|unreachable|abort|alloc|inflateInit/i.test(e instanceof Error ? e.message : String(e))

/** Whether the engine can open a file, by its name. */
export const opens = (name: string) => /\.(epub|pdf|fb2|mobi|prc|azw|txt|x?html?|cbz|xps|oxps)$/i.test(name)
