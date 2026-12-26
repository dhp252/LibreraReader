// What the screens may ask of the data side (src/sync). They import `data` and `useData` from
// ./data and never touch the server, IndexedDB or the raw files themselves.
//
// Every change is kept in this browser first and shown at once; it is sent afterwards, and only while
// the reader allows this browser to write to the folder (Snapshot.writing.on).
import type { AiBook, AiFiles, AiFolder, Book, Bookmark, Double, Mark, Place, ReadEvent } from "../types"

export interface Snapshot {
	/** "loading" until the last known library is read from this browser. */
	state: "loading" | "signed-out" | "ready"
	/** `kept`: stays signed in when the last tab is closed. `keys`: the AI services with a key here. */
	account?: { url: string, user: string, kept: boolean, keys: string[] }
	/**
	 * The profile shown, "profile.Librera", and all there are. In a folder without any, `profile` is what a
	 * new phone will name its own: changes wait for the profile that is shown once a phone was there.
	 */
	profile: string
	profiles: string[]
	/** Every book of the server, without those left out on the phone, in no order. Of files with one name it is the newest. */
	books: Book[]
	/** The others. */
	doubles: Double[]
	bookmarks: Bookmark[]
	/** Every tag there is, also one that no book has. */
	tags: string[]
	/** Books another device read lately that are not in the library folder; they cannot be opened here. */
	elsewhere: { key: string, recent: number }[]
	/** When the last full comparison with the server ended well, ms, 0 for never. */
	syncedAt: number
	syncing: boolean
	/** Why the last try failed; undefined after a good one. */
	problem?: Problem
	/** Downloads under way: book key to share 0..1 (or -1 when the size is unknown). */
	downloads: Record<string, number>
	/** New books on their way from this computer to the folder, or, when that is over, those that did not get there. */
	adding?: Adding
	/** Goes up whenever a mark, a bookmark or something an AI made changed, here, in another tab or on the server: ask for them again. */
	changes: number
	/** What was changed here and is not on the server yet, the oldest first. Signed out: what is kept for the next sign-in of `account`, and goes when another signs in. */
	waiting: Waiting[]
	writing: Writing
	/** Notes changed here and on another device since they last agreed, the newest first, for 30 days. Signed out as `waiting`. */
	clashes: Clash[]
	/** The last times something was sent or fetched, the newest first, at most 20. */
	log: { at: number, sent: number, got: number }[]
}

/** A file picked for the library, with a name every device can have. there: the book that has this name already, its path below Books and its tag. */
export interface Picked { file: File, name: string, there?: { path: string, tag: string } }
/** A file to add: where to, below Books. over: the tag of the file there, whose place it takes. */
export interface NewBook { file: File, path: string, over?: string }
/** Of `total` books `done` are in the folder. now: the one going up, and how much of it has gone, 0..1. left: those that did not get there, and `problem` is what was in the way of the last of them. */
export interface Adding { total: number, done: number, now?: { name: string, share: number }, left: File[], problem?: Problem }

export interface Waiting {
	kind: "place" | "marks" | "bookmarks" | "favourites" | "tags" | "recent" | "ai" | "time"
	/** The book it is in; none for "time", for those that share one file with other books, and for "ai" that is about all books. */
	book?: string
	/** Entries added, changed or removed. For "time": minutes read. */
	count: number
	/** When the oldest of them was made, ms. */
	since: number
	/** The last answer of the server when it did not take them. */
	status?: number
}

/**
 * Whether the reader wants this browser to write to the folder, and how it goes. trying: the server did not
 * pass the trial yet, and before that nothing is written; `on` stays all the same. problem: why nothing is
 * sent now; what waits is kept, and tried again at `next` unless that is missing.
 */
export interface Writing { on: boolean, trying?: boolean, sending: boolean, problem?: Problem, next?: number }

/** One note, or text of a bookmark, that was two. The later one won; `other` is only here. */
export interface Clash {
	/** When it was found, ms; also its name. */
	at: number
	profile: string
	book: string
	/** The mark the note belongs to, or the time of the bookmark. */
	id: string
	/** The words marked, or the first ones of the page. */
	q?: string
	/** Whether the text that won was written here. */
	mine: boolean
	/** The text that won then, and the one there is now, which may be a third; none when the mark is gone. */
	shown: string
	now?: string
	other: string
}

/**
 * offline: no connection. login: wrong name or password; nothing more is sent until the reader
 * signs in again, as Koofr locks an account after repeated wrong ones. locked: too many tries.
 * full: the server has no room left. address: no such folder. host: the address is not one this site may pass on.
 * notWebdav: something else answered. server: any other failure. space: this browser is full.
 * Only when writing: unsafe: the server writes over a file that changed meanwhile, so two devices could
 * undo each other. clock: this computer's time is wrong by more than two minutes. old: a newer version of
 * this app is open in another tab. damaged: the file on the server (detail) is cut off; a phone mends it.
 * noProfile: no phone has synced to this folder yet. phone: the device that wrote last (detail) has a version
 * of the phone app without the fixes this needs. gone: the mark of a note with two texts was deleted.
 * Only when adding a book: big: more than fits through this site, or slower than it waits for. taken: there is one of that name by now.
 */
/** "door": the login that the owner of the app put in front of the relay (Vercel's, Cloudflare Access) lets nobody by just now; the folder was not asked. */
export type ProblemKind = "offline" | "door" | "login" | "locked" | "address" | "host" | "notWebdav" | "server" | "space" | "unsafe" | "clock" | "old" | "damaged" | "full" | "noProfile" | "phone" | "gone" | "big" | "taken" | "file"
export interface Problem { kind: ProblemKind, status?: number, detail?: string }

/** What every method here rejects with; an aborted download rejects with an AbortError instead. */
export class DataError extends Error {
	constructor(readonly problem: Problem, options?: ErrorOptions) {
		super(problem.detail ?? problem.kind, options)
		this.name = "DataError"
	}
}

export interface Login { url: string, user: string, password: string }

/** The reading logs of all devices, and what belongs to them. */
export interface Logs {
	/** By device, as the logs name it: its months one after the other, each a line of JSON per event. */
	devices: Map<string, string>
	/** The device this browser is. */
	mine: string
	/** When a phone cleared the statistics of all devices, ms: what was logged before that does not count. 0: never. */
	cleared: number
	/** The goal the phone has, in minutes a day; 0 for none. */
	goal: number
}

export interface AppData {
	/** For useSyncExternalStore: the snapshot is a new object whenever anything in it changed. */
	subscribe: (changed: () => void) => () => void
	get: () => Snapshot
	/** Once at start: shows what this browser holds, then compares with the server and keeps doing so. */
	start(): Promise<void>

	/** Tries an address without keeping anything. */
	test(login: Login): Promise<{ books: number, profiles: number }>
	/** Signs in. keep: the password stays in this browser; else it and the books are deleted at the first start after the last tab was closed, not before. Marks and bookmarks not sent yet, and notes that had two texts, wait then, and with them only places and reading time. */
	connect(login: Login, keep: boolean): Promise<void>
	/** Forgets the password and the keys to AI services, and with `files` also all books and data kept here. */
	signOut(files: boolean): Promise<void>
	/** The page is about to go to the login in front of the app and to come back: nothing is asked, and the visit is not over. */
	leaving(): void
	useProfile(profile: string): Promise<void>

	/** Compares now; joins a run that is under way. Its failure is in the snapshot, not thrown. */
	sync(): Promise<void>
	/** The book's file, downloaded if it is not here yet. Progress is in snapshot.downloads. `older`: an older copy will do when the download is stopped. */
	open(key: string, older?: boolean): Promise<File>
	/** Stops a download; its open() rejects with an AbortError. */
	stop(key: string): void
	/** Takes the book's file out of this browser. */
	remove(key: string): Promise<void>
	/** Looks on the server which of these files can go into the library, and which names are taken; `names` are all there are. `folder`: the one shown, below Books. */
	pick(files: File[], folder: string): Promise<{ picked: Picked[], refused: string[], names: string[] }>
	/**
	 * Puts books into the folder, for every device, one after the other, and keeps them here. How it goes is in
	 * snapshot.adding. Resolves when it is over: the names of those that are there. One at a time: asked meanwhile it does nothing.
	 */
	add(books: NewBook[]): Promise<string[]>
	/** Whether a book is in the folder, but in no list, because a phone removed its name from the library. */
	hides(key: string): boolean
	/** Stops that: what is there stays. Afterwards it forgets those that did not get there. */
	stopAdding(): void
	/** The cover picture, or null. Cached for good; many calls at once are fine. */
	cover(key: string): Promise<Blob | null>
	/** The marks of all devices, with what was changed here. */
	marks(key: string): Promise<Mark[]>
	/**
	 * Adds a mark, or changes the one with its id. With `was`, the mark as the reader saw it, only what is
	 * different now is written, over what other devices wrote since; one that is gone comes back whole.
	 * Without, the reader saw none: a note that is there all the same is told of. The time is set here.
	 * `profile`, here and below: the one it belongs to, should another have been chosen meanwhile.
	 */
	saveMark(key: string, mark: Mark, was?: Mark, profile?: string): Promise<void>
	/** With `was`, the mark as the reader saw it, one that another device wrote a note at since stays. */
	removeMark(key: string, id: string, was?: Mark, profile?: string): Promise<void>
	/** Adds a bookmark, or changes the one of that time; both go by `was` as with marks. */
	saveBookmark(bookmark: Bookmark, was?: Bookmark, profile?: string): Promise<void>
	removeBookmark(t: number, was?: Bookmark, profile?: string): Promise<void>
	/** Makes a book a favourite, or no longer one. */
	setFavourite(key: string, on: boolean, profile?: string): Promise<void>
	/** Gives a book a tag, a new one too, or takes it off. No "," in it: the phone parts them so. */
	setTag(key: string, tag: string, on: boolean, profile?: string): Promise<void>
	/** The book was opened: on every device it is the one read last. */
	opened(key: string, profile?: string): Promise<void>
	/** Takes a book off the list of those read last, on every device; its place stays. Gives the way to undo that. */
	forget(key: string, profile?: string): Promise<() => Promise<void>>
	/** What an AI wrote about the book, without what was cleared since. */
	ai(key: string): Promise<AiBook | null>
	/** The same and what all other AI tools made for the book, as the files hold it. */
	aiFiles(key: string): Promise<AiFiles>
	/** Keeps what an AI made for a book, for every device, over an older one of that name; without `made` it is taken away. The time is set here. */
	saveAi(key: string, folder: AiFolder, name: string, made?: object, profile?: string): Promise<void>
	/** Clears all that an AI ever made for a book, on every device; without a book, for all of them. */
	clearAi(key?: string, profile?: string): Promise<void>
	/** The key to an AI service. It is kept in this browser like the password, and goes with it: no file, no safety copy and no request to the folder ever holds it. */
	aiKey(service: string): string | undefined
	/** Keeps it for every tab; "" takes it away. */
	setKey(service: string, key: string): Promise<void>
	/** The settings of the phone's AI tools as it shares them, by the phone's names, without its keys: {} when there are none or they cannot be had. */
	phoneAi(): Promise<Record<string, unknown>>
	/** Now, by the server's clock where this one is known to be wrong: what is made here is dated by it. */
	time(): number
	/** The place this browser itself last read at, however old. */
	ownPlace(key: string): Place | undefined
	/**
	 * Remembers a place. Only for a page the reader turned to: opening a book, or following another
	 * device, must not call it, as it would win over the page read last on that device.
	 */
	savePlace(key: string, place: { p: number, pt: string }): Promise<void>
	/** Adds lines to this browser's own reading log, which the phone's statistics count too. */
	saveEvents(events: ReadEvent[]): Promise<void>
	/** The reading logs as this browser holds them, with what it did not send yet. */
	logs(): Promise<Logs>
	/** Gets from the server what is new in them. They are large, and only the statistics need them: no comparison does this. */
	getLogs(): Promise<void>

	/**
	 * Lets this browser write, or ends that. What waits stays. Before the first change goes, it tries on a file of
	 * its own whether the server refuses to write over a file that changed, looks at the clock and at the phone
	 * that wrote last, and makes a safety copy. This resolves after the first try. What was in its way is
	 * in the snapshot, not thrown, and is tried again like all that is sent. `sure`: also with the problem "phone".
	 */
	setWriting(on: boolean, sure?: boolean): Promise<void>
	/** Sends what waits now, or after the first whole comparison. Its failure is in the snapshot, not thrown. */
	send(): Promise<void>
	/**
	 * Forgets the pair. With `use` writes the text that lost into the note first, as a new change; a third
	 * text it had by now is then in a new pair. Rejects with "gone", and keeps the pair, when the mark is.
	 */
	settle(clash: Clash, use: boolean): Promise<void>
	/** The safety copies of the profile, the newest first: taken before the first write and then weekly. */
	copies(): Promise<{ at: number, size: number }[]>
	/** One of them as a file to keep; without `at` what waits to be sent, in the same form, and the texts of notes that lost. Signed out too. */
	copy(at?: number): Promise<File>
	/** What this browser holds, in bytes. */
	usage(): Promise<{ books: number, other: number, quota: number }>
}
