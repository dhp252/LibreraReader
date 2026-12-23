// One open book: opening it, laying it out, which page is shown and which places are remembered.
// It lives outside React, as its steps wait for each other and not for what is drawn.
import { BROKEN, MEMORY, PASSWORD, type Hit, type LaidOut, type Opened } from "../engine/api"
import type { Engine } from "../engine/client"
import { clock, strings, when } from "../i18n"
import { DataError, type AppData, type ProblemKind } from "../state/contract"
import type { AiBook, Bookmark, Mark, Place } from "../types"
import { Leaves, onlyPage, type Over } from "./leaves"
import { firstOf, layoutKey, marksOn, near, spread, type Look } from "./pages"

const t = strings({
	moved: "Moved to p. {page}, where {device} stopped at {at}", movedDay: "Moved to p. {page}, where {device} stopped ({at})",
	undo: "Undo", reads: "{device} is now on p. {page}", there: "Go there", device: "another device", Device: "Another device",
}, {
	moved: "Đã chuyển đến tr. {page}, nơi {device} dừng lúc {at}", movedDay: "Đã chuyển đến tr. {page}, nơi {device} dừng ({at})",
	undo: "Hoàn tác", reads: "{device} đang ở tr. {page}", there: "Đến đó", device: "thiết bị khác", Device: "Thiết bị khác",
})

type Words = Pick<Place, "p" | "pt">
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
	find: string
	hit?: Hit
	/** Another object with every hit chosen, also when it is the same one again. */
	sought?: object
	backTo?: number
}
const start: State = { phase: "opening", marks: [], bookmarks: [], ai: null, find: "" }

export interface Tools {
	engine: Pick<Engine, "open" | "layout" | "draw" | "words" | "overlay" | "locate" | "markPages" | "place" | "close" | "quit" | "onProgress">
	data: Pick<AppData, "subscribe" | "get" | "open" | "marks" | "ai" | "ownPlace" | "savePlace">
	toast: (text: string, action?: { label: string, run: () => void }) => () => void
}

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
	#back?: Promise<Words>
	/** Set while the page turned to last is not remembered yet. */
	#timer?: ReturnType<typeof setTimeout>
	/** Time of the newest place known here. */
	#seen = Infinity
	#synced = 0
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
		const run = ++this.#run, { engine, data } = this.tools
		this.#set({ phase: "opening", fault: undefined, loading: undefined })
		engine.onProgress = loading => this.#set({ loading })
		try {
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
		this.#run++
		this.#stopHearing?.()
		this.#stopHearing = undefined
		this.#toasts.forEach(drop => drop())
		this.#state.view?.leaves.close()
		this.tools.engine.onProgress = undefined
		this.tools.engine.close().catch(() => {})
		this.#state = start
		this.#laid = this.#words = this.#wish = this.#held = this.#later = this.#moved = undefined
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
			const { width, height, style } = look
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
		this.#set({ view: { look, laid: out, leaves, page, on: page, shown, jump: (old?.jump ?? 0) + (stays ? 0 : 1) }, laying: false })
		old?.leaves.close()
		leaves.want(near(page, look.cols, out.pages), shown.length)
		void this.#tellMoved().catch(() => {})
		if (old?.laid !== out)
			void this.#findPages()
	}

	/** Where reading goes on: at a bookmark asked for, else at the newest place of any device. Nothing of this is remembered. */
	async #begin() {
		const { engine, data } = this.tools, s = data.get(), place = this.#place, own = data.ownPlace(this.key), mark = s.bookmarks.find(b => b.book === this.key && b.t === this.#mark)
		const words = mark ? { p: mark.p, pt: mark.pt || mark.text } : place
		this.#begun = true
		this.#seen = place?.t ?? 0
		this.#synced = s.syncedAt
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
	#say(text: string, label: string, to: Words) {
		this.#toasts.push(this.tools.toast(text, { label, run: () => void this.tools.engine.locate(to).then(this.go, () => {}) }))
	}

	/** The library changed. Never moves the reader, only tells. */
	#heard = () => {
		const s = this.tools.data.get(), place = this.#place
		if (s.syncedAt !== this.#synced) {
			this.#synced = s.syncedAt
			void this.#extras()
		}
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
		this.#say(t("reads", { page: page + 1, device: place.dv || t("Device") }), t("there"), place)
	}

	/** Marks, bookmarks and AI results of the book: the pages do not wait for them. */
	async #extras() {
		const run = this.#run, { data } = this.tools
		const [marks, ai] = await Promise.all([data.marks(this.key).catch(() => []), data.ai(this.key).catch(() => null)])
		const bookmarks = data.get().bookmarks.filter(b => b.book === this.key), was = this.#state
		if (run !== this.#run || JSON.stringify([marks, bookmarks, ai]) === this.#held)
			return
		this.#held = JSON.stringify([marks, bookmarks, ai])
		this.#set({ ai, marks: marks.map(mark => ({ mark, page: was.marks.find(m => m.mark.id === mark.id)?.page })), bookmarks: bookmarks.map(bookmark => ({ bookmark })) })
		this.#state.view?.leaves.renew()
		if (this.#state.view)
			void this.#findPages()
	}
	#held?: string

	/** Finds the pages of marks and bookmarks in this layout, one by one so that pages are drawn in between. */
	async #findPages() {
		const { engine } = this.tools, { view, marks, bookmarks, backTo } = this.#state, held = this.#held, late = () => this.#state.view?.laid !== view?.laid || this.#held !== held
		const pages: number[] = [], places: number[] = []
		try {
			if (backTo != null && this.#back) {
				const now = await engine.locate(await this.#back)
				if (this.#state.backTo === backTo)
					this.#set({ backTo: now })
			}
			for (const { mark } of marks)
				if (!late())
					pages.push(...await engine.markPages([mark]))
			for (const { bookmark: b } of bookmarks)
				if (!late())
					places.push(await engine.locate({ p: b.p, pt: b.pt || b.text }))
		} catch {
			return // the engine is gone; whoever draws the pages tells the reader
		}
		if (late())
			return
		const last = (page: number) => page < 0 ? Infinity : page, share = ({ mark: { txt } }: { mark: Mark }) => txt ? txt.pg / (txt.pc || 1) : 0
		this.#set({
			marks: marks.map(({ mark }, i) => ({ mark, page: pages[i] })).sort((a, b) => last(a.page) - last(b.page) || share(a) - share(b) || a.mark.ct - b.mark.ct),
			bookmarks: bookmarks.map(({ bookmark }, i) => ({ bookmark, page: places[i] })).sort((a, b) => a.page - b.page || a.bookmark.p - b.bookmark.p),
		})
		view?.leaves.renew()
	}

	#over = (page: number): Over => {
		const { marks, ai, view, find } = this.#state, passages = view?.look.quotes && ai ? ai.highlights.flatMap(h => h.quotes) : []
		return { page, find, marks: marksOn(marks), quotes: passages.map(q => q.text), passages }
	}
	choose = (id: string) => this.#set({ chosen: { id } })
	setFind = (find: string) => {
		if (find === this.#state.find)
			return
		this.#set({ find, hit: undefined })
		this.#state.view?.leaves.renew()
	}
	goHit = (hit: Hit) => {
		this.#set({ hit, sought: {} })
		this.go(hit.page)
	}

	/** A page was drawn, or its marks came. */
	#drawn = () => {
		const v = this.#state.view
		if (v && !v.look.scroll && v.on !== v.page && v.leaves.has(spread(v.page, v.look.cols, v.laid.pages)))
			this.#view({ on: v.page, shown: spread(v.page, v.look.cols, v.laid.pages) })
		else
			this.#set({})
	}

	/** To a page of the reader's choice. */
	go = (to: number) => {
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
		if (page != null && page !== v.page)
			this.#moveTo(page, { shown })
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
		this.#turned()
	}

	/** The reader moved. Nothing else may lead here: only pages turned to are remembered, at most one a second. */
	#turned() {
		this.#seen = Math.max(this.#seen, Date.now())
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
