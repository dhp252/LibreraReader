// One open book: opening it, laying it out, which page is shown and which places are remembered.
// It lives outside React, as its steps wait for each other and not for what is drawn.
import { BROKEN, MEMORY, PASSWORD, type Hit, type LaidOut, type Opened, type Range } from "../engine/api"
import type { Engine } from "../engine/client"
import { clock, strings, when } from "../i18n"
import { DataError, type AppData, type ProblemKind } from "../state/contract"
import type { AiBook, AiFiles, Bookmark, Mark, Passage, Place } from "../types"
import type { Read } from "../ai/tasks"
import { Leaves, onlyPage, type Over } from "./leaves"
import { ReadingLog } from "./log"
import { same } from "../sync/shape"
import { chapterAt, firstOf, layoutKey, LED, marksOn, near, spread, type Look } from "./pages"

const t = strings({
	moved: "Moved to p. {page}, where {device} stopped at {at}", movedDay: "Moved to p. {page}, where {device} stopped ({at})",
	undo: "Undo", reads: "{device} is now on p. {page}", there: "Go there", device: "another device", Device: "Another device",
	noText: "There is no text here to mark.", gone: "Bookmark deleted", erased: "Mark deleted", set: "Bookmark set on p. {page}",
	undone: "Undone", undoneOn: "Undone on p. {page}", redo: "Redo", stays: "This stays: another device wrote a note there.",
	unkept: "This browser could not keep the change. Free some space, then try again.", again: "Try again", signedOut: "You are signed out, so the last change was not kept.",
}, {
	moved: "Đã chuyển đến tr. {page}, nơi {device} dừng lúc {at}", movedDay: "Đã chuyển đến tr. {page}, nơi {device} dừng ({at})",
	undo: "Hoàn tác", reads: "{device} đang ở tr. {page}", there: "Đến đó", device: "thiết bị khác", Device: "Thiết bị khác",
	noText: "Chỗ này không có chữ để đánh dấu.", gone: "Đã xóa dấu trang", erased: "Đã xóa đánh dấu", set: "Đã đặt dấu trang ở tr. {page}",
	undone: "Đã hoàn tác", undoneOn: "Đã hoàn tác ở tr. {page}", redo: "Làm lại", stays: "Giữ nguyên: thiết bị khác đã viết ghi chú ở đây.",
	unkept: "Trình duyệt không lưu được thay đổi. Hãy giải phóng dung lượng rồi thử lại.", again: "Thử lại", signedOut: "Bạn đã đăng xuất nên thay đổi cuối cùng không được lưu.",
})

type Words = Pick<Place, "p" | "pt">
/** Before and after a change; without the one it was made, without the other taken away. */
interface Step { before?: Mark | Bookmark, after?: Mark | Bookmark }
/** A change on its way into this browser's store: how it is `now` (undefined: taken away), and what it may be in there, as those before it may be on their way too. */
interface Going { now?: Mark | Bookmark, was: (Mark | Bookmark | undefined)[], save: () => Promise<void> }
export interface Fault { kind: "broken" | "memory" | "other" | ProblemKind, detail?: string, status?: number }

export interface View {
	look: Look
	laid: LaidOut
	leaves: Leaves
	/** The first page of those the reader is at. */
	page: number
	/** The first page of those on the screen: the one before stays until the new one is drawn. */
	on: number
	/** All pages on the screen. */
	shown: number[]
	/** Counts the moves that did not come from scrolling, so that scrolling follows them. */
	jump: number
}

export interface State {
	phase: "opening" | "password" | "failed" | "open"
	/** The password given did not fit. */
	wrong?: boolean
	fault?: Fault
	/** 0 to 1 while the page engine itself loads, on the first visit. */
	loading?: number
	opened?: Opened
	view?: View
	/** The pages are being laid out anew; those on the screen are the old ones. */
	laying?: boolean
	marks: { mark: Mark, page?: number }[]
	/** The mark clicked last on the page the reader is at; a new object each time. */
	chosen?: { id: string }
	bookmarks: { bookmark: Bookmark, page?: number }[]
	ai: AiBook | null
	/** What the AI tools made for this book, as its files hold it. */
	aiFiles: AiFiles
	/** Words an AI result led to: they are coloured on their page until the reader goes on. */
	led?: { text: string, page: number }
	find: string
	hit?: Hit
	/** Another object with every hit chosen, also when it is the same one again. */
	sought?: object
	backTo?: number
	/** Words the reader selected. `made`: this mark was just put on them, and stands here until the engine found it. */
	selection?: Range & { made?: Mark }
	/** How many changes {@link Session.undo} can take back. */
	steps: number
}
const start: State = { phase: "opening", marks: [], bookmarks: [], ai: null, aiFiles: { ai: "", assist: {}, study: "", map: "" }, find: "", steps: 0 }

/** A mark to be made, or a whole one to put back. */
export type NewMark = Pick<Mark, "k" | "col"> & Partial<Mark>
/** A name as the phone makes them. */
const newId = () => "m" + crypto.randomUUID().replaceAll("-", "").slice(0, 16)

export interface Tools {
	engine: Pick<Engine, "open" | "layout" | "draw" | "words" | "overlay" | "locate" | "markPages" | "place" | "quote" | "close" | "quit" | "onProgress">
	data: Pick<AppData, "subscribe" | "get" | "sync" | "open" | "marks" | "saveMark" | "removeMark" | "saveBookmark" | "removeBookmark" | "ai" | "aiFiles" | "time" | "ownPlace" | "savePlace" | "saveEvents" | "opened">
	toast: (text: string, action?: { label: string, run: () => void }, about?: string) => () => void
}

const last = (page = -1) => page < 0 ? Infinity : page, share = ({ txt }: Mark) => txt ? txt.pg / (txt.pc || 1) : 0
/** By page, those not found at the end; on a page by the place they were made at. */
const inOrder = (marks: State["marks"]) => marks.sort((a, b) => last(a.page) - last(b.page) || share(a.mark) - share(b.mark) || a.mark.ct - b.mark.ct)
const nameOf = (x: Mark | Bookmark) => "k" in x ? x.id : x.t
/** What the reader wrote at a bookmark: a new one has the first words of its page there, or the name the phone gives it. */
export const noteOf = ({ text, pt = "" }: Bookmark) => pt.startsWith(text.trim()) || /^(p\. \d+|Quick Bookmark|Bookmark nhanh)$/.test(text) ? "" : text.trim()
const said = (x?: Mark | Bookmark) => !x ? "" : "k" in x ? x.note?.trim() ?? "" : noteOf(x)
/** What is there `now` without a change: what other devices wrote since stays. */
function undone({ before, after }: Step, now?: Mark | Bookmark): Mark | Bookmark | undefined {
	if (!before)
		return said(now) && said(now) !== said(after) ? now : undefined
	if (!after)
		return now ?? before
	const [was, made, is] = [before, after, now].map(x => ({ ...x }) as Record<string, unknown>)
	const mine = Object.keys({ ...was, ...made }).filter(n => n !== "t" && same(is[n], made[n]) && !same(was[n], made[n]))
	return now && mine.length ? { ...now, ...Object.fromEntries(mine.map(n => [n, was[n]])) } : now
}
/** What it was, with each thing otherwise than `now` that may be the one that is kept: that is written then. Nothing when it was never there. */
function differing(was: Going["was"], now: object = {}) {
	const [first, ...others] = was.flatMap(x => x ?? [])
	return first && others.reduce<object>((all, x) => ({ ...all, ...Object.fromEntries(Object.entries(x).filter(([n, v]) => !same(v, now[n as keyof object]))) }), first) as Mark & Bookmark
}
const byPage = (bookmarks: State["bookmarks"]) => bookmarks.sort((a, b) => last(a.page) - last(b.page) || a.bookmark.p - b.bookmark.p)

export class Session {
	#state = start
	#hearers = new Set<() => void>()
	/** Goes up with every opening and leaving: whoever waited for something sees that it came too late. */
	#run = 0
	#wish?: Look
	#laying = 0
	/** What the engine holds, which may be ahead of what is shown. */
	#laid?: { key: string, out: LaidOut }
	/** The page the reader is at, exactly, and its words: they lead back to it in another layout. */
	#at = 0
	#words?: Promise<Words>
	#begun = false
	#profile?: string
	#mark?: number
	/** The place of another device that the book was opened at, until the reader is told. */
	#moved?: Place
	/** A page asked for while the book was laid out anew. */
	#later?: (now: LaidOut) => number | Promise<number>
	#way: 1 | -1 = 1
	/** Why the reader moved last, for the reading log. */
	#via?: string
	#back?: Promise<Words>
	/** Set while the page turned to last is not remembered yet. */
	#timer?: ReturnType<typeof setTimeout>
	/** Time of the newest place known here. */
	#seen = Infinity
	#changes = 0
	#log?: ReadingLog
	/** The last change of each mark and bookmark that is not in this browser's store yet, by their names, and those it did not take. */
	#going = new Map<string | number, Going>()
	#failed = new Map<Going, string | number>()
	/** The words selected, as asked of the engine that still had their page. */
	#asked?: { range: Range, words: Promise<Pick<Mark, "q" | "pdf" | "txt"> | null> }
	/** What was changed, the last one last. */
	#steps: Step[] = []
	#stopHearing?: () => void
	#toasts: (() => void)[] = []

	constructor(readonly key: string, private tools: Tools) {}

	subscribe = (f: () => void) => {
		this.#hearers.add(f)
		return () => void this.#hearers.delete(f)
	}
	get = () => this.#state
	#set(change: Partial<State>) {
		this.#state = { ...this.#state, ...change }
		this.#hearers.forEach(f => f())
	}
	#view(change: Partial<View>) {
		if (this.#state.view)
			this.#set({ view: { ...this.#state.view, ...change } })
	}

	/** Opens the book; also after a wrong password or a failure. `mark`: the time of a bookmark to open at. */
	async open({ password, mark }: { password?: string, mark?: number } = {}) {
		const run = ++this.#run, { engine, data } = this.tools, damaged = this.#state.fault?.kind === BROKEN
		this.#set({ phase: "opening", fault: undefined, loading: undefined })
		engine.onProgress = loading => this.#set({ loading })
		try {
			if (damaged) // the reader was asked to copy it to the server again
				await data.sync()
			const file = await data.open(this.key, true)
			if (run !== this.#run)
				return
			const opened = await engine.open({ file, name: this.key, password })
			if (run !== this.#run)
				return
			this.#mark = mark
			this.#profile = data.get().profile
			this.#laid = undefined
			this.#stopHearing ??= data.subscribe(this.#heard)
			this.#set({ phase: "open", opened, wrong: false })
			data.opened(this.key).catch(() => {})
			void this.#extras()
		} catch (e) {
			if (run !== this.#run)
				return
			if (e instanceof Error && e.message === PASSWORD)
				this.#set({ phase: "password", wrong: password != null })
			else
				this.#fail(e)
		}
	}

	/** Leaves the book, for good or until it is opened again. */
	leave() {
		this.save()
		this.#log?.close()
		this.#run++
		this.#stopHearing?.()
		this.#stopHearing = undefined
		this.#toasts.forEach(drop => drop())
		this.#state.view?.leaves.close()
		this.tools.engine.onProgress = undefined
		this.tools.engine.close().catch(() => {})
		this.#state = start
		this.#laid = this.#words = this.#wish = this.#held = this.#found = this.#later = this.#moved = this.#log = undefined
		this.#steps = []
		this.#going.clear()
		this.#asked = undefined
		this.#begun = false
		this.#seen = Infinity
	}

	#fail = (e: unknown) => {
		this.#run++
		this.#state.view?.leaves.close()
		const text = e instanceof Error ? e.message : String(e)
		const fault: Fault = e instanceof DataError ? e.problem : { kind: text === BROKEN || text === MEMORY ? text : "other", detail: text }
		if (fault.kind === "memory")
			this.tools.engine.quit() // the next try, and the next book, start with all of it
		// an opening the reader stopped is no fault: there is just nothing to show
		this.#set({ phase: "failed", view: undefined, laying: false, fault: e instanceof DOMException && e.name === "AbortError" ? undefined : fault })
	}

	/** The text of a chapter, or of the whole book, as an AI reads it. Begins anew when the book is laid out otherwise meanwhile; rejects with an AbortError when it is left. */
	read: Read = async (which, need, at) => {
		const find = typeof which === "string" ? ({ chapters }: LaidOut) => chapters.find(c => c.key === which) : which
		const run = this.#run, { engine } = this.tools, { readText } = await import("../core/asking"), fixed = !this.#state.opened?.flow
		for (;;) {
			const laid = this.#laid?.out, chapter = laid && find?.(laid)
			if (run !== this.#run || !laid || find && !chapter)
				throw new DOMException("The book was left", "AbortError")
			const { from, to } = need === "layout" ? { from: 0, to: 0 } : chapter ?? { from: 0, to: laid.pages }
			const text = await readText(engine.words, { pages: laid.pages, fixed, from, to, words: need === "words" }, n => at(n, to - from)).catch(e => {
				if (laid === this.#laid?.out)
					throw e
			})
			if (text && laid === this.#laid?.out)
				return { laid, chapter, text }
		}
	}

	/** Lays the book out as asked; the old pages stay until the new ones are drawn. Of several wishes only the last counts. */
	async arrange(look: Look) {
		this.#wish = look
		const run = this.#run
		if (this.#laying === run || this.#state.phase !== "open")
			return
		this.#laying = run
		try {
			for (let next; run === this.#run && (next = this.#wish);) {
				this.#wish = undefined
				await this.#lay(next, run)
			}
		} catch (e) {
			if (run === this.#run)
				this.#fail(e)
		}
		if (this.#laying !== run)
			return
		this.#laying = 0
		const later = this.#later, { view } = this.#state
		this.#later = undefined
		const to = later && view && await Promise.resolve(later(view.laid)).catch(() => undefined)
		if (to != null && run === this.#run)
			this.go(to)
	}

	async #lay(look: Look, run: number) {
		const { engine } = this.tools, { view: old, laying } = this.#state, key = layoutKey(look, this.#state.opened!.flow), late = () => run !== this.#run || !!this.#wish
		if (old && !laying && JSON.stringify({ ...look, quotes: 0 }) === JSON.stringify({ ...old.look, quotes: 0 })) {
			this.#view({ look })
			return old.leaves.renew()
		}
		old?.leaves.pause()
		this.#set({ laying: true })
		if (this.#laid?.key !== key) {
			const { width, height, style } = look, { selection } = this.#state
			if (selection && !selection.made)
				void this.#ask(selection)
			// a font that cannot be fetched now must not keep the book closed: the engine has one of its own
			const out = await engine.layout({ width, height, style }).catch(e => {
				if (!onlyPage(e))
					throw e
				return engine.layout({ width, height, style: { ...style, font: "" } })
			})
			if (run !== this.#run)
				return
			this.#laid = { key, out }
			if (this.#begun) {
				const words = await this.#words?.catch(() => undefined)
				this.#at = words ? await engine.locate(words) : Math.min(this.#at, out.pages - 1)
			} else {
				await this.#begin()
			}
		}
		const { out } = this.#laid, page = firstOf(this.#at, look.cols), shown = spread(page, look.cols, out.pages)
		const leaves = new Leaves(look, { engine, over: this.#over, changed: this.#drawn, failed: this.#fail })
		for (const p of shown)
			if (!late())
				await leaves.draw(p)
		if (late())
			return leaves.close()
		// scrolled pages that stay the same pages stay where they are: Scrolled keeps their lines in place
		const stays = look.scroll && old?.look.scroll && old.page === page && old.laid.pages === out.pages
		const same = old?.laid === out
		this.#set({ view: { look, laid: out, leaves, page, on: page, shown, jump: (old?.jump ?? 0) + (stays ? 0 : 1) }, laying: false, ...(!same && { selection: undefined }) })
		old?.leaves.close()
		leaves.want(near(page, look.cols, out.pages), shown.length)
		this.#logPages()
		void this.#tellMoved().catch(() => {})
		if (!same)
			void this.#findPages(true)
	}

	/** Where reading goes on: at a bookmark asked for, else at the newest place of any device. Nothing of this is remembered. */
	async #begin() {
		const { engine, data } = this.tools, s = data.get(), place = this.#place, own = data.ownPlace(this.key), mark = s.bookmarks.find(b => b.book === this.key && b.t === this.#mark)
		const words = mark ? { p: mark.p, pt: mark.pt || mark.text } : place
		this.#begun = true
		this.#seen = place?.t ?? 0
		this.#words = words && Promise.resolve(words)
		this.#at = words ? await engine.locate(words) : 0
		if (!mark && place && own && place.t > own.t)
			this.#moved = place
	}
	async #tellMoved() {
		const place = this.#moved, own = this.tools.data.ownPlace(this.key), page = this.#at + 1
		this.#moved = undefined
		if (!place || !own || this.#state.view?.shown.includes(await this.tools.engine.locate(own)))
			return
		const today = new Date(place.t).toDateString() === new Date().toDateString()
		this.#say(t(today ? "moved" : "movedDay", { page, device: place.dv || t("device"), at: today ? clock(place.t) : when(place.t) }), t("undo"), own)
	}
	get #place() {
		return this.tools.data.get().books.find(b => b.key === this.key)?.place
	}
	#say(text: string, label: string, to: Words, via?: string) {
		this.#toasts.push(this.tools.toast(text, { label, run: () => void this.tools.engine.locate(to).then(page => this.go(page, via), () => {}) }))
	}

	/** The library changed. Never moves the reader, only tells. */
	#heard = () => {
		const s = this.tools.data.get(), place = this.#place
		if (s.changes !== this.#changes)
			void this.#extras()
		if (!place || place.t <= this.#seen)
			return
		this.#seen = place.t
		if (place.t !== this.tools.data.ownPlace(this.key)?.t)
			void this.#elsewhere(place).catch(() => {})
	}
	async #elsewhere(place: Place) {
		const page = await this.tools.engine.locate(place), v = this.#state.view
		if (!v || v.shown.includes(page))
			return
		this.#say(t("reads", { page: page + 1, device: place.dv || t("Device") }), t("there"), place, "sync")
	}

	/** Marks, bookmarks and AI results of the book: the pages do not wait for them. */
	async #extras() {
		const run = this.#run, { data } = this.tools, { profile, changes } = data.get()
		this.#changes = changes
		if (profile !== this.#profile)
			return // the reader opens the book anew in the other one
		const [kept, ai, aiFiles] = await Promise.all([data.marks(this.key).catch(() => []), data.ai(this.key).catch(() => null), data.aiFiles(this.key).catch(() => start.aiFiles)])
		// one that is still being kept may be missing in what was read
		const going = [...this.#going.values()].flatMap(g => g.now ?? []), marks = [...kept.filter(m => !this.#going.has(m.id)), ...going.filter((x): x is Mark => "k" in x)]
		const bookmarks = [...data.get().bookmarks.filter(b => b.book === this.key && !this.#going.has(b.t)), ...going.filter((x): x is Bookmark => !("k" in x))], was = this.#state, held = JSON.stringify([marks, bookmarks, aiFiles])
		if (run !== this.#run || held === this.#held)
			return
		this.#held = held
		const pages = new Map<string | number, number | undefined>([...was.marks.map(m => [m.mark.id, m.page] as const), ...was.bookmarks.map(b => [b.bookmark.t, b.page] as const)])
		this.#set({ ai, aiFiles, marks: inOrder(marks.map(mark => ({ mark, page: pages.get(mark.id) }))), bookmarks: byPage(bookmarks.map(bookmark => ({ bookmark, page: pages.get(bookmark.t) }))) })
		this.#state.view?.leaves.renew()
		if (this.#state.view)
			void this.#findPages()
	}
	#held?: string
	/** The layout in which the pages of the bookmarks are known. */
	#found?: LaidOut

	#pageOf = async (x: Mark | Bookmark) => "k" in x ? (await this.tools.engine.markPages([x]))[0] : this.tools.engine.locate({ p: x.p, pt: x.pt || x.text })
	/** Finds the pages of marks and bookmarks in this layout, one by one so that pages are drawn in between. `anew`: also of those known in the last one. */
	async #findPages(anew = false) {
		const { engine } = this.tools, { view, marks, bookmarks, backTo } = this.#state, held = this.#held, late = () => this.#state.view?.laid !== view?.laid || this.#held !== held
		const pages = new Map<string | number, number>(), missing = (page?: number) => anew || page == null
		try {
			if (anew && backTo != null && this.#back) {
				const now = await engine.locate(await this.#back)
				if (this.#state.backTo === backTo)
					this.#set({ backTo: now })
			}
			// the few bookmarks first: the ribbon waits for them
			for (const { bookmark: b, page } of bookmarks)
				if (missing(page) && !late())
					pages.set(b.t, await this.#pageOf(b))
			if (!late()) {
				if (anew)
					this.#found = view?.laid
				this.#set({ bookmarks: byPage(this.#state.bookmarks.map(({ bookmark, page }) => ({ bookmark, page: pages.get(bookmark.t) ?? page }))) })
			}
			for (const { mark, page } of marks)
				if (missing(page) && !late())
					pages.set(mark.id, await this.#pageOf(mark))
		} catch {
			return // the engine is gone; whoever draws the pages tells the reader
		}
		if (late())
			return void (anew && this.#state.view?.laid === view?.laid && this.#findPages(true)) // changed meanwhile: the old pages are still those of the last layout
		if (!pages.size)
			return
		// a mark made or changed meanwhile keeps what it has
		this.#set({ marks: inOrder(this.#state.marks.map(({ mark, page }) => ({ mark, page: pages.get(mark.id) ?? page }))) })
		view?.leaves.renew()
	}

	// --- marks and bookmarks
	/** While the book is laid out anew the pages shown are not those of the engine any more: words can only be let go. */
	select = (selection?: Range) => {
		if (!selection || !this.#state.laying)
			this.#set({ selection })
	}
	/** Asked once for a selection, and before its pages are laid out anew: the engine knows the words by page and number. */
	#ask(range: Range) {
		if (this.#asked?.range !== range)
			this.#asked = { range, words: this.tools.engine.quote(range).catch(() => null) }
		return this.#asked.words
	}
	/** What a mark on the words selected keeps of them; says so when there is no text in them. */
	quote = async () => {
		const range = this.#state.selection, run = this.#run, words = range && !range.made && await this.#ask(range)
		if (!range || range.made || run !== this.#run)
			return
		if (!words) {
			if (this.#state.selection === range)
				this.#set({ selection: undefined })
			this.tools.toast(t("noText"))
		}
		return words || undefined
	}
	/** Puts a mark on the words selected; undefined when there is no text in them. */
	mark = async (k: "highlight" | "underline" | "strike", col: string, note?: string): Promise<Mark | undefined> => {
		const range = this.#state.selection, laid = this.#state.view?.laid, words = await this.quote()
		if (!range || !words)
			return
		const made = this.#fresh(k, col, { ...words, ...(note && { note }) })
		if (this.#state.selection === range) // the pen may select the next words already
			this.#set({ selection: words.txt ? { ...range, made } : undefined })
		this.#step({ after: made }, laid === this.#state.view?.laid ? range.from.page : undefined)
		return made
	}
	/** Adds a mark on words quoted before, or puts back one that was erased. */
	add = ({ k, col, ...more }: NewMark) => {
		const made = this.#fresh(k, col, more)
		this.#step({ after: made })
		return made
	}
	/** Keeps a pen stroke. */
	draw = (ink: NonNullable<Mark["ink"]>, col: string) => {
		const made = this.#fresh("ink", col, { ink })
		this.#step({ after: made }, ink[0].pg)
		return made
	}
	#fresh = (k: Mark["k"], col: string, more: Partial<Mark>): Mark => {
		if (k !== "ink")
			this.#log?.count("hl")
		if (more.note?.trim())
			this.#log?.count("note")
		const now = this.tools.data.time()
		return { id: newId(), t: now, ct: now, k, col, ...more }
	}
	change = (id: string, change: Partial<Pick<Mark, "col" | "note" | "k">>, goesOn = false, saw?: string) => {
		const was = this.#state.marks.find(m => m.mark.id === id)
		if (!was)
			return false
		if (change.note?.trim() && !was.mark.note?.trim())
			this.#log?.count("note")
		// a note that is cleared is kept as none: undo compares the two
		this.#step({ before: was.mark, after: { ...was.mark, ...change, note: (change.note ?? was.mark.note) || undefined } }, was.page, goesOn, saw)
		return true
	}
	erase = (id: string) => {
		const was = this.#state.marks.find(m => m.mark.id === id)
		return was && this.#step({ before: was.mark }, was.page)
	}
	removeMark = (id: string) => this.#gone(this.erase(id), "erased", "mark")
	#gone(step: Step | undefined, text: "erased" | "gone", about: string) {
		if (step)
			this.#toasts.push(this.tools.toast(t(text), { label: t("undo"), run: () => this.#takeBack(step) }, about))
	}

	/** Takes back the last change of a mark or bookmark, one at a time, and says so when it is not seen. */
	undo = async () => {
		for (let step; step = this.#steps.at(-1);) {
			const back = this.#takeBack(step)
			if (!back)
				continue // another device was there since: nothing of it is left to take back
			const { now, next } = back, page = back.page ?? await this.#pageOf((next ?? now)!).catch(() => undefined)
			if (now === next)
				this.tools.toast(t("stays"), undefined, "undo")
			else if (page == null || !this.#state.view?.shown.includes(page) || said(now) && !said(next))
				this.#toasts.push(this.tools.toast(page == null || page < 0 ? t("undone") : t("undoneOn", { page: page + 1 }), { label: t("redo"), run: () => this.#redo({ before: now, after: next }, page) }, "undo"))
			return
		}
	}
	/** Does again what `undid` took back, and no more: another device may have been there since. */
	#redo(undid: Step, page?: number) {
		const before = this.#there((undid.after ?? undid.before)!).now, after = undone(undid, before)
		if (before !== after)
			this.#step({ before, after }, page)
	}
	/** One change, also when others followed it. Gives what was there and what is now, or nothing when that is the same. */
	#takeBack(step: Step) {
		if (!this.#steps.includes(step))
			return
		this.#steps = this.#steps.filter(s => s !== step)
		this.#set({ steps: this.#steps.length })
		const about = step.after ?? step.before!, { now, page } = this.#there(about), next = undone(step, now)
		if (next !== now)
			this.#put(about, next, page)
		return next !== now || now && !step.before ? { now, next, page } : undefined
	}
	/** A step that `goesOn` is one with the last, when that was about the same thing. */
	#step(step: Step, page?: number, goesOn = false, saw?: string) {
		const { before, after } = step, last = this.#steps.at(-1)
		if (goesOn && last?.after && after && nameOf(last.after) === nameOf(after)) {
			last.before &&= differing([last.before, before], last.after) // what another device did in between is not taken back with it
			last.after = after
		} else
			this.#steps = [...this.#steps.slice(-99), step]
		this.#set({ steps: this.#steps.length })
		this.#put(after ?? before!, after, page, saw)
		return step
	}
	#there(about: Mark | Bookmark) {
		const { marks, bookmarks } = this.#state, mark = marks.find(m => m.mark.id === nameOf(about)), bookmark = bookmarks.find(b => b.bookmark.t === nameOf(about))
		return { now: mark?.mark ?? bookmark?.bookmark, page: (mark ?? bookmark)?.page }
	}
	/** Shows a mark or a bookmark as it is `now`, or takes it off the page, and keeps that in this browser. */
	#put(about: Mark | Bookmark, now?: Mark | Bookmark, page?: number, saw?: string) {
		const { data } = this.tools, { key } = this, profile = this.#profile, of = nameOf(about), { marks, bookmarks, view } = this.#state, there = this.#there(about), at = page ?? there.page
		const before = this.#going.get(of), was = !before ? [saw === undefined ? there.now : { ...there.now!, ["k" in about ? "note" : "text"]: saw }] : this.#failed.has(before) ? before.was : [...before.was, before.now]
		if ("k" in about) {
			this.#set({ marks: inOrder([...marks.filter(m => m.mark.id !== of), ...now ? [{ mark: now as Mark, page: at }] : []]) })
			view?.leaves.renew()
		} else
			this.#set({ bookmarks: byPage([...bookmarks.filter(b => b.bookmark.t !== of), ...now ? [{ bookmark: now as Bookmark, page: at }] : []]) })
		if (now && at == null && view)
			void this.#findPages()
		const save = "k" in about
			? () => now ? data.saveMark(key, now as Mark, differing(was, now), profile) : data.removeMark(key, about.id, differing(was), profile)
			: () => now ? data.saveBookmark(now as Bookmark, differing(was, now), profile) : data.removeBookmark(about.t, differing(was), profile)
		// the colour it has, chosen again, is no change, and must not bring back one that was erased in another tab
		const as = (x?: Mark | Bookmark) => ({ ...x, note: said(x) }), going: Going = { now, was, save: was.every(x => same(as(x), as(now))) ? async () => {} : save }
		if (before)
			this.#failed.delete(before) // what it wanted is in this one
		this.#going.set(of, going)
		this.#save(of, going)
	}
	/** What cannot be kept stays on the page as the reader made it, and is tried again when they say so, or when something else could be kept. */
	#save = (of: string | number, going: Going) => void going.save().then(() => {
		if (this.#going.get(of) === going)
			this.#going.delete(of)
		this.#again()
	}, e => {
		if (this.#going.has(of) && this.#going.get(of) !== going)
			return // changed since, and kept with that
		if (e instanceof DataError && e.problem.kind === "login")
			return void this.tools.toast(t("signedOut"), undefined, "unkept")
		this.#failed.set(going, of)
		this.tools.toast(t("unkept"), { label: t("again"), run: this.#again }, "unkept")
	})
	#again = () => {
		const all = [...this.#failed]
		this.#failed.clear()
		all.forEach(([going, of]) => this.#save(of, going))
	}

	/** Waits until the pages lie and it is known which bookmarks stand on them: while the book is laid out anew, page numbers mean other words. */
	#steady = () => new Promise<void>(done => {
		const look = () => {
			const { view, laying, bookmarks } = this.#state
			if (view && !laying && this.#found === view.laid && bookmarks.every(b => b.page != null)) {
				stop()
				done()
			}
		}
		const stop = this.subscribe(look)
		look()
	})
	/** The bookmarks on the pages shown. */
	get #here() {
		const { bookmarks, view } = this.#state
		return bookmarks.filter(b => view?.shown.includes(b.page!)).map(b => b.bookmark)
	}
	/** Sets a bookmark at the page the reader is at, or takes away the newest of those shown. */
	bookmark = async () => {
		const run = this.#run
		await this.#steady()
		const there = this.#here.sort((a, b) => b.t - a.t)[0], page = this.#at
		if (run !== this.#run)
			return
		if (there)
			return this.removeBookmark(there)
		const { p, pt } = await this.tools.engine.place(page).catch(() => ({ p: 0, pt: "" }))
		if (run !== this.#run || !p || this.#here.length) // set by a second press meanwhile
			return
		this.#step({ after: { t: this.tools.data.time(), book: this.key, text: pt || "p. " + (page + 1), pt, p, floating: false } }, page)
		this.#log?.count("bm")
		this.tools.toast(t("set", { page: page + 1 }), undefined, "bookmark")
	}
	/** Its text, as it is written on. */
	saveBookmark = (bookmark: Bookmark, saw?: string) => {
		const { now: before } = this.#there(bookmark) as { now?: Bookmark }
		this.#step({ before, after: bookmark }, undefined, !!this.#steps.at(-1)?.before, saw)
	}
	removeBookmark = (bookmark: Bookmark) => this.#gone(this.#step({ before: bookmark }), "gone", "bookmark")
	/** The page went out of sight, or came back. */
	seen = (on: boolean) => this.#log?.seen(on)
	/** The tab may be closed any moment. */
	closing = () => {
		this.save()
		this.#log?.close()
	}
	/** Tells the reading log which pages are on the screen, and how many words they have as soon as that is known. */
	#logPages(via?: string) {
		const { view: v, laying } = this.#state, { profile, books } = this.tools.data.get()
		if (!v || laying || profile !== this.#profile)
			return
		const { title, author, meta } = books.find(b => b.key === this.key) ?? {}, counts = spread(v.on, v.look.cols, v.laid.pages).map(p => v.leaves.get(p).count)
		this.#log ??= new ReadingLog(this.key, { title, author, lang: meta?.lang, ext: this.key.split(".").at(-1)!.toLowerCase() }, events => {
			if (this.tools.data.get().profile === this.#profile)
				this.tools.data.saveEvents(events).catch(() => {})
		})
		const words = counts.every(n => n != null) ? counts.reduce((sum, n) => sum + n, 0) : -1
		// two pages side by side are one, as on the phone: the words are those of both
		this.#log.show({ pg: Math.floor(v.on / v.look.cols) + 1, pgs: Math.ceil(v.laid.pages / v.look.cols), words, chapter: chapterAt(v.laid.chapters, v.on)?.title, via })
	}

	#over = (page: number): Over => {
		const { marks, ai, view, find, led } = this.#state, passages: Passage[] = [...view?.look.quotes && ai ? ai.highlights.flatMap(h => h.quotes) : [], ...led ? [{ text: led.text, category: LED }] : []]
		return { page, find, marks: marksOn(marks), quotes: passages.map(q => q.text), passages }
	}
	choose = (id: string) => this.#set({ chosen: { id } })
	setFind = (find: string) => {
		if (find === this.#state.find)
			return
		if (find && !this.#state.find)
			this.#log?.count("search")
		this.#set({ find, hit: undefined })
		this.#state.view?.leaves.renew()
	}
	/** To words an AI result came from, which are coloured there. Without a page they are shown no more. */
	lead = (text = "", page = -1) => {
		if (!text && !this.#state.led)
			return
		this.#set({ led: text ? { text, page } : undefined })
		this.#state.view?.leaves.renew()
		if (text)
			this.go(page)
	}
	goHit = (hit: Hit) => {
		this.#set({ hit, sought: {} })
		this.go(hit.page)
	}

	/** A page was drawn, or its marks came. */
	#drawn = () => {
		const v = this.#state.view, { selection } = this.#state, made = selection?.made
		if (v && !v.look.scroll && v.on !== v.page && v.leaves.has(spread(v.page, v.look.cols, v.laid.pages)))
			this.#set({ view: { ...v, on: v.page, shown: spread(v.page, v.look.cols, v.laid.pages) }, selection: undefined })
		else
			this.#set(made && v?.leaves.fresh(v.shown) ? { selection: undefined } : {})
		this.#logPages(this.#via)
	}

	/** To a page of the reader's choice. */
	go = (to: number, via?: string) => {
		const v = this.#state.view
		if (!v)
			return
		if (this.#laying === this.#run) {
			// the number belongs to the old layout: the same line of the contents, or the same share of the book
			const row = v.laid.toc.findIndex(r => r.page === to)
			this.#later = now => now === v.laid ? to : now.toc[row]?.page ?? Math.round(to / v.laid.pages * now.pages)
			return
		}
		const at = Math.max(0, Math.min(v.laid.pages - 1, to)), page = firstOf(at, v.look.cols)
		if (page === v.page)
			return v.look.scroll ? this.#view({ jump: v.jump + 1 }) : undefined
		if (Math.abs(page - v.page) > v.look.cols) {
			this.#back = this.tools.engine.place(this.#at)
			this.#back.catch(() => {})
			this.#set({ backTo: this.#at })
		}
		this.#via = via
		this.#moveTo(at, { jump: v.jump + 1 })
		// those on the screen stay until the new ones are drawn
		v.leaves.want([...near(page, v.look.cols, v.laid.pages, this.#way), ...v.shown], v.look.cols)
		this.#drawn()
	}
	turn = (by: 1 | -1) => {
		const v = this.#state.view, to = v ? v.page + by * v.look.cols : -1
		if (v && this.#laying === this.#run) { // one on from where the reader is then, or from the page asked for before
			const before = this.#later
			this.#later = async now => (before ? await before(now) : this.#state.view!.page) + by * this.#state.view!.look.cols
			return
		}
		if (v && to >= 0 && to < v.laid.pages)
			this.go(to)
	}
	/** False while the page turned to is not on the screen yet: a key held down waits for it. */
	get settled() {
		const v = this.#state.view
		return !!v && v.on === v.page
	}
	back = () => {
		const { backTo } = this.#state, words = this.#back
		if (backTo != null)
			this.go(backTo)
		if (backTo != null && words && this.#laying === this.#run)
			this.#later = async () => this.tools.engine.locate(await words) // exact in the new layout too
		this.forgetBack()
	}
	forgetBack = () => this.#set({ backTo: undefined })

	/** Scrolling: the pages on the screen, and the one the reader is at when it was the reader who scrolled. */
	scrolled(shown: number[], page?: number) {
		const v = this.#state.view
		if (!v || this.#laying === this.#run)
			return
		const last = shown.at(-1)!
		v.leaves.want([...shown, last + 1, last + 2, shown[0] - 1].filter(p => p >= 0 && p < v.laid.pages), shown.length)
		if (page != null && page !== v.page) {
			this.#via = undefined
			this.#moveTo(page, { shown })
		}
		else if (shown.join() !== v.shown.join())
			this.#view({ shown })
	}

	#moveTo(at: number, change: Partial<View>) {
		const v = this.#state.view!, page = firstOf(at, v.look.cols)
		this.#way = page < v.page ? -1 : 1
		// the last page alone tells that the book was read to its end
		this.#at = page + v.look.cols >= v.laid.pages ? v.laid.pages - 1 : at
		this.#set({ chosen: undefined })
		this.#view({ page, ...(v.look.scroll && { on: page }), ...change })
		this.#logPages(this.#via)
		this.#turned()
	}

	/** The reader moved. Nothing else may lead here: only pages turned to are remembered, at most one a second. */
	#turned() {
		this.#seen = Math.max(this.#seen, this.tools.data.time())
		this.#words = this.tools.engine.place(this.#at) // asked for at once, so that it is at hand when the tab closes
		this.#words.catch(() => {})
		this.#timer ??= setTimeout(this.save, 1000)
	}
	save = () => {
		if (this.#timer == null)
			return
		clearTimeout(this.#timer)
		this.#timer = undefined
		const { data } = this.tools, of = this.#profile
		// another profile was chosen, here or in another tab: the page belongs to the one it was read in
		this.#words?.then(({ p, pt = "" }) => data.get().profile === of ? data.savePlace(this.key, { p, pt }) : undefined).catch(() => {})
	}
}
