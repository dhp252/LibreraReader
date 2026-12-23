// What the open book offers its panels. Reader.tsx makes one of these and hands it to whatever
// panel is open; a panel never talks to the page engine about pages on its own, except through
// `engine` for searching and notes.
import type { Hit, LaidOut, Opened, PageLink } from "../engine/api"
import type { AiBook, Book, Bookmark, Chapter, Mark } from "../types"

export type PanelName = "contents" | "search" | "notes" | "ai" | "style" | "info"

export interface Reading {
	book: Book
	opened: Opened
	/** Pages and chapters of the current layout. A flowing book gets new ones with every change of size or style. */
	laid: LaidOut
	/** The first page on screen, 0-based, and all on screen. */
	page: number
	shown: number[]
	chapter?: Chapter
	/** The widest a page could be beside this panel, CSS pixels. */
	room: number
	/**
	 * Goes to a page. This is the reader moving, so the place is remembered; the page before is kept
	 * for {@link back}, except for the next and the previous page.
	 */
	go(page: number): void
	/** The page before the last jump, 0-based, or undefined. */
	backTo?: number
	back(): void

	/** Marks of the phone in the order of the book, with the page each stands on here (-1 not found, undefined while looking). */
	marks: { mark: Mark, page?: number }[]
	/** The mark clicked last on the page, until the reader turns to another; a new object each time. */
	chosen?: { id: string }
	/** Bookmarks of this book, in order, with their page here. */
	bookmarks: { bookmark: Bookmark, page?: number }[]
	ai: AiBook | null

	/** What the search panel looks for: its hits on the shown pages are coloured. "" for none. */
	find: string
	setFind(query: string): void
	/** The hit the reader chose; it is coloured stronger. */
	hit?: Hit
	/** Goes to a hit and marks it. */
	goHit(hit: Hit): void

	panel?: PanelName
	openPanel(name?: PanelName): void
}

/** A note asked for on the page, and where its sign stands on screen (CSS pixels). */
export interface NoteAsk { link: PageLink, at: DOMRect }
