// What the screens may ask of the data side (src/sync). They import `data` and `useData` from
// ./data and never touch the server, IndexedDB or the raw files themselves.
//
// This version only reads the WebDAV folder: PROPFIND and GET, nothing else, not even `.changed`.
import type { AiBook, Book, Bookmark, Mark, Place } from "../types"

export interface Snapshot {
	/** "loading" until the last known library is read from this browser. */
	state: "loading" | "signed-out" | "ready"
	account?: { url: string, user: string }
	/** The profile shown, "profile.Librera", and all there are. */
	profile: string
	profiles: string[]
	/** Every book of the server, without those left out on the phone, in no order. */
	books: Book[]
	bookmarks: Bookmark[]
	/** Books another device read lately that are not in the library folder; they cannot be opened here. */
	elsewhere: { key: string, recent: number }[]
	/** When the last full comparison with the server ended well, ms, 0 for never. */
	syncedAt: number
	syncing: boolean
	/** Why the last try failed; undefined after a good one. */
	problem?: Problem
	/** Downloads under way: book key to share 0..1 (or -1 when the size is unknown). */
	downloads: Record<string, number>
}

/**
 * offline: no connection. login: wrong name or password; nothing more is sent until the reader
 * signs in again, as Koofr locks an account after repeated wrong ones. locked: too many tries or
 * a full account. address: no such folder. host: the address is not one this site may pass on.
 * notWebdav: something else answered. server: any other failure. space: this browser is full.
 */
export type ProblemKind = "offline" | "login" | "locked" | "address" | "host" | "notWebdav" | "server" | "space"
export interface Problem { kind: ProblemKind, status?: number, detail?: string }

/** What every method here rejects with; an aborted download rejects with an AbortError instead. */
export class DataError extends Error {
	constructor(readonly problem: Problem, options?: ErrorOptions) {
		super(problem.detail ?? problem.kind, options)
		this.name = "DataError"
	}
}

export interface Login { url: string, user: string, password: string }

export interface AppData {
	/** For useSyncExternalStore: the snapshot is a new object whenever anything in it changed. */
	subscribe: (changed: () => void) => () => void
	get: () => Snapshot
	/** Once at start: shows what this browser holds, then compares with the server and keeps doing so. */
	start(): Promise<void>

	/** Tries an address without keeping anything. */
	test(login: Login): Promise<{ books: number, profiles: number }>
	/** Signs in. keep: the password stays in this browser; else it is gone when the tab closes. */
	connect(login: Login, keep: boolean): Promise<void>
	/** Forgets the password, and with `files` also all books and data kept here. */
	signOut(files: boolean): Promise<void>
	useProfile(profile: string): Promise<void>

	/** Compares now; joins a run that is under way. Its failure is in the snapshot, not thrown. */
	sync(): Promise<void>
	/** The book's file, downloaded if it is not here yet. Progress is in snapshot.downloads. `older`: an older copy will do when the download is stopped. */
	open(key: string, older?: boolean): Promise<File>
	/** Stops a download; its open() rejects with an AbortError. */
	stop(key: string): void
	/** Takes the book's file out of this browser. */
	remove(key: string): Promise<void>
	/** The cover picture, or null. Cached for good; many calls at once are fine. */
	cover(key: string): Promise<Blob | null>
	marks(key: string): Promise<Mark[]>
	/** What the phone's AI wrote about the book, without what was cleared since. */
	ai(key: string): Promise<AiBook | null>
	/** The place this browser itself last read at, however old. */
	ownPlace(key: string): Place | undefined
	/**
	 * Remembers a place. Only for a page the reader turned to: opening a book, or following another
	 * device, must not call it. Kept in this browser only, for now.
	 */
	savePlace(key: string, place: { p: number, pt: string }): Promise<void>
	/** What this browser holds, in bytes. */
	usage(): Promise<{ books: number, other: number, quota: number }>
}
