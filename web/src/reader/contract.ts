// What the open book offers its panels. Reader.tsx makes one of these and hands it to whatever
// panel is open; a panel never talks to the page engine about pages on its own, except through
// `engine` for searching and notes.
import type { Hit, LaidOut, Opened, PageLink } from "../engine/api"
import type { AiBook, AiFiles, Book, Bookmark, Chapter, Mark } from "../types"
import type { Read } from "../ai/tasks"
import type { NewMark } from "./session"

/** What the AI menu, which is "ai", opens. */
export const TOOLS = ["skeleton", "map", "study", "people", "marked", "short", "passages", "xray", "lens", "picture", "updated", "recall", "stored"] as const
export type ToolName = typeof TOOLS[number]
/** Those that need the whole width: they lie over the pages. */
export const COVERS: readonly PanelName[] = ["skeleton", "map", "stored"]
export type PanelName = "contents" | "search" | "notes" | "ai" | "style" | "info" | ToolName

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

	/** The marks of all devices in the order of the book, with the page each stands on here (-1 not found, undefined while looking). */
	marks: { mark: Mark, page?: number }[]
	/**
	 * Changes a mark. This, erasing and taking back show at once, and are kept in this browser. `goesOn`: it is
	 * still the last change, as with a note that is being written, and is taken back together with it.
	 * saw: the note that a new one was written over, when that is not the one there is now, as another device
	 * changed it meanwhile: both are kept then. False when the mark is gone, as another device erased it: nothing is kept then.
	 */
	change(id: string, change: Partial<Pick<Mark, "col" | "note" | "k">>, goesOn?: boolean, saw?: string): boolean
	/** Adds a mark, as one that was erased elsewhere while its note was being written. Gives it with its new id. */
	add(mark: NewMark): Mark
	erase(id: string): void
	/** Erases a mark and says so in a message, which offers to put back this one, whatever was changed since. */
	removeMark(id: string): void
	/** Takes back the last mark made, changed or erased; `steps` says how many there are. */
	undo(): void
	steps: number
	/** The mark clicked last on the page, until the reader turns to another; a new object each time. */
	chosen?: { id: string }
	/** Bookmarks of this book, in order, with their page here. */
	bookmarks: { bookmark: Bookmark, page?: number }[]
	/** Sets a bookmark at this page, or takes away the newest of those on the pages shown. */
	bookmark(): void
	saveBookmark(bookmark: Bookmark, saw?: string): void
	/** Says so in a message, which offers to put it back. */
	removeBookmark(bookmark: Bookmark): void
	ai: AiBook | null
	/** What all AI tools made for the book, as its files hold it: for the screens of the AI menu. */
	aiFiles: AiFiles
	/** The text of a chapter, or of the whole book, for an AI. */
	read: Read
	/** Goes to words of the book that an AI result came from, and colours them until the reader goes on. */
	lead(text: string, page: number): void

	/** What the search panel looks for: its hits on the shown pages are coloured. "" for none. */
	find: string
	setFind(query: string): void
	/** The hit the reader chose; it is coloured stronger. */
	hit?: Hit
	/** Goes to a hit and marks it. */
	goHit(hit: Hit): void

	panel?: PanelName
	/** The key of the chapter that the panel was opened for, when it is not the reader's own. */
	about?: string
	openPanel(name?: PanelName, about?: string): void
}

/** A note asked for on the page, and where its sign stands on screen (CSS pixels). */
export interface NoteAsk { link: PageLink, at: DOMRect }
/** A mark that was clicked, and where on the screen. */
export interface MarkAsk { id: string, at: DOMRect }
