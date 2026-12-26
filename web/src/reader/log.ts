// What the phone's statistics count (stats/ReadingTracker.java): when a book was open, how long each
// page was on the screen, and jumps, marks, notes, bookmarks and searches.
import type { ReadEvent } from "../types"

/** A move of more pages at once is a jump and not a page turn. */
const TURN = 2

export interface Shown {
	/** What is on the screen, 1-based, of `pgs` such views in this layout. */
	pg: number
	pgs: number
	/** The words on the screen, -1 when they are not known yet. */
	words: number
	chapter?: string
	/** "sync": the reader followed another device. */
	via?: string
}
/** Counted as the phone does: a Chinese, Japanese or Korean sign is a word, and what has no letter is none. */
export function countWords(words: string[]) {
	const text = words.join(" "), signs = text.match(SIGN)?.length ?? 0
	return signs + text.replace(SIGN, "").split(" ").filter(w => /[\p{L}\p{Nd}]/u.test(w)).length
}
const SIGN = /[\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff\uac00-\ud7af\uf900-\ufaff]/g

export interface About { title?: string, author?: string, lang?: string, ext: string }

export class ReadingLog {
	#on?: Shown
	/** Time on the screen until `#since`; missing while the page is out of sight. */
	#raw = 0
	#since?: number
	#open = false

	constructor(private book: string, private about: About, private save: (events: ReadEvent[]) => void) {}

	#event = (e: ReadEvent["e"], more: Record<string, string | number | undefined> = {}) =>
		Object.fromEntries(Object.entries({ e, b: this.book, ...more }).filter(([, v]) => v !== undefined && v !== "")) as ReadEvent
	#tick() {
		const now = Date.now()
		if (this.#since != null)
			this.#raw += Math.max(0, now - this.#since)
		this.#since = this.#since == null ? undefined : now
	}
	/** The page left, with its time. */
	#left(): ReadEvent {
		this.#tick()
		const { pg, pgs, words, chapter } = this.#on!, raw = this.#raw
		this.#raw = 0
		return this.#event("page", { pg, pgs, w: words, raw, ch: chapter?.trim(), m: "read" })
	}
	get #share() {
		return this.#on ? Math.round(Math.min(1, this.#on.pg / this.#on.pgs) * 1e4) / 1e4 : undefined
	}
	#start() {
		this.#open = true
		this.#since = document.hidden ? undefined : Date.now()
		this.save([this.#event("open", { ...this.about, pgs: this.#on!.pgs, p: this.#share })])
	}

	/** These pages are on the screen now: the first call opens the book, and one for the same pages brings what was not known before. */
	show(next: Shown) {
		const was = this.#on
		// laid out anew it is another number for the same words, and no page was left
		if (!was || was.pg === next.pg || was.pgs !== next.pgs || !this.#open) {
			this.#on = next
			return was ? undefined : this.#start()
		}
		const left = this.#left()
		this.#on = next
		this.save(Math.abs(next.pg - was.pg) > TURN ? [left, this.#event("jump", { from: was.pg, to: next.pg, via: next.via })] : [left])
	}
	count(e: "hl" | "note" | "bm" | "search") {
		if (this.#open)
			this.save([this.#event(e, { pg: this.#on!.pg })])
	}
	/** The page went out of sight or came back. */
	seen(on: boolean) {
		if (!this.#on || this.#open && on === (this.#since != null))
			return
		if (!this.#open)
			return on ? this.#start() : undefined
		this.#tick()
		this.#since = on ? Date.now() : undefined
		this.save([this.#event(on ? "resume" : "pause", { pg: this.#on.pg })])
	}
	/** The book or the tab is closed. A tab that comes back opens it again with {@link seen}. */
	close() {
		if (!this.#open)
			return
		const left = this.#left()
		this.#open = false
		this.#since = undefined
		this.save([left, this.#event("close", { p: this.#share })])
	}
}
