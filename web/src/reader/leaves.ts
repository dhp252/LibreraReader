// The pages near the reader in one look: pictures, words and what lies over them. They are asked for
// one at a time and only as long as someone wants them, as the engine cannot drop what it was asked.
import type { Drawn, Overlay, OverlayAsk, PageWordsOut } from "../engine/api"
import type { Engine } from "../engine/client"
import type { Passage } from "../types"
import { countWords } from "./log"
import { nextStep, nothing, type Look } from "./pages"

export interface Leaf {
	picture?: Drawn<ImageBitmap>
	words?: PageWordsOut
	/** How many the statistics count. */
	count?: number
	/** Stays while newer marks or hits are looked for. */
	over?: Overlay & { passages: Passage[] }
	overAt?: number
	/** This page cannot be drawn. */
	broken?: boolean
}
/** What to look for on a page, and the passages whose words `quotes` are. */
export type Over = OverlayAsk & { passages: Passage[] }
interface Needs {
	engine: Pick<Engine, "draw" | "words" | "overlay">
	/** What to look for on a page now. */
	over: (page: number) => Over
	changed: () => void
	/** The engine is gone or out of memory. */
	failed: (e: unknown) => void
}
/** Whether only what was asked for failed, and the engine still has the book. */
export const onlyPage = (e: unknown) => !/^(memory|closed|No book is open)$|engine stopped/.test(e instanceof Error ? e.message : "")

export class Leaves {
	/** Height by width of every page drawn so far, also of those dropped again. */
	readonly shapes = new Map<number, number>()
	#leaves = new Map<number, Leaf>()
	#want: number[] = []
	#shown = 0
	#version = 0
	#busy = false
	#paused = false
	#closed = false

	constructor(readonly look: Look, private needs: Needs) {}

	get = (page: number): Leaf => this.#leaves.get(page) ?? {}
	has = (pages: number[]) => pages.every(p => this.get(p).picture || this.get(p).broken)

	/** These pages and no others, the most urgent first; the first `shown` are on the screen. */
	want(pages: number[], shown: number) {
		this.#want = pages
		this.#shown = shown
		for (const [page, leaf] of this.#leaves)
			if (!pages.includes(page)) {
				leaf.picture?.picture.close()
				this.#leaves.delete(page)
			}
		this.#paused = false
		void this.#run()
	}
	/** Whether what lies over these pages is what was asked for last. */
	fresh = (pages: number[]) => pages.every(p => this.#has(p, "over"))
	/** Marks, quotes or the search changed: looks for them again. */
	renew() {
		this.#version++
		void this.#run()
	}
	/** Asks for nothing more until pages are wanted again: the engine is about to lay the book out anew. */
	pause() {
		this.#paused = true
	}
	close() {
		this.#closed = true
		this.#leaves.forEach(l => l.picture?.picture.close())
		this.#leaves.clear()
	}

	async draw(page: number) {
		if (this.has([page]))
			return
		const leaf = this.#hold(page)
		try {
			const picture = await this.needs.engine.draw({ ...this.look.ask, page })
			if (this.#leaves.get(page) !== leaf)
				return picture.picture.close()
			this.shapes.set(page, picture.height / picture.width)
			leaf.picture = picture
		} catch (e) {
			if (!onlyPage(e))
				throw e
			leaf.broken = true
		}
	}

	#hold(page: number) {
		const leaf = this.#leaves.get(page) ?? {}
		if (!this.#closed)
			this.#leaves.set(page, leaf)
		return leaf
	}

	#has = (page: number, step: "picture" | "words" | "over") => {
		const leaf = this.get(page)
		return !!leaf.broken || (step === "over" ? leaf.overAt === this.#version : !!leaf[step])
	}

	async #run() {
		if (this.#busy)
			return
		this.#busy = true
		try {
			for (let next; !this.#paused && !this.#closed && (next = nextStep(this.#want, this.#shown, this.#has));) {
				await this.#take(next.page, next.step)
				if (!this.#closed)
					this.needs.changed()
			}
		} catch (e) {
			if (!this.#closed)
				this.needs.failed(e)
		}
		this.#busy = false
	}

	async #take(page: number, step: "picture" | "words" | "over") {
		if (step === "picture")
			return this.draw(page)
		const leaf = this.#hold(page), version = this.#version, { passages, ...ask } = this.needs.over(page)
		try {
			if (step === "words") {
				leaf.words = await this.needs.engine.words(page)
				leaf.count = countWords(leaf.words.words)
			} else
				leaf.over = nothing(ask) ? undefined : { ...await this.needs.engine.overlay(ask), passages }
		} catch (e) {
			if (!onlyPage(e))
				throw e
			if (step === "words")
				leaf.words = { page, words: [], boxes: new Float32Array(), lines: new Int32Array(), blocks: new Int32Array(), links: [] }
		}
		if (step === "over")
			leaf.overAt = version
	}
}
