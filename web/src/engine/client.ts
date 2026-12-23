// The page engine as the screens use it: every method of BookOps as a promise.
import type { BookOps, DrawAsk, Drawn, Range, SearchResult } from "./api"

type Ops = { [K in keyof BookOps]: (...ask: Parameters<BookOps[K]>) => Promise<ReturnType<BookOps[K]>> }
type Waiting = { resolve: (v: never) => void, reject: (e: Error) => void }

export class Engine implements Ops {
	#worker?: Worker
	#waiting = new Map<number, Waiting>()
	#id = 0
	/** 0 to 1 while the engine itself loads, once per visit. */
	onProgress?: (share: number) => void

	#ask<K extends keyof BookOps>(op: K, ask?: unknown): Promise<ReturnType<BookOps[K]>> {
		this.#worker ??= this.#start()
		return new Promise((resolve, reject) => {
			this.#waiting.set(++this.#id, { resolve: resolve as (v: never) => void, reject })
			this.#worker!.postMessage({ id: this.#id, op, ask })
		})
	}

	#start() {
		const worker = new Worker(new URL("./worker.ts", import.meta.url), { type: "module" })
		worker.onmessage = ({ data }) => {
			if (data.progress != null)
				return this.onProgress?.(data.progress)
			const w = this.#waiting.get(data.id)
			this.#waiting.delete(data.id)
			if (data.error != null)
				w?.reject(new Error(data.error))
			else
				w?.resolve(data.result as never)
		}
		worker.onerror = e => this.#stop(new Error(e.message || "The page engine stopped"))
		return worker
	}

	/** Out of memory, or gone: the worker is dropped and the next call starts a new one, without a book. */
	#stop(reason: Error) {
		this.#worker?.terminate()
		this.#worker = undefined
		for (const w of this.#waiting.values())
			w.reject(reason)
		this.#waiting.clear()
	}

	open = (ask: Parameters<BookOps["open"]>[0]) => this.#ask("open", ask)
	layout = (ask: Parameters<BookOps["layout"]>[0]) => this.#ask("layout", ask)
	draw = (ask: DrawAsk) => this.#ask("draw", ask) as Promise<Drawn<ImageBitmap>>
	words = (page: number) => this.#ask("words", page)
	overlay = (ask: Parameters<BookOps["overlay"]>[0]) => this.#ask("overlay", ask)
	search = (ask: Parameters<BookOps["search"]>[0]) => this.#ask("search", ask)
	locate = (place: Parameters<BookOps["locate"]>[0]) => this.#ask("locate", place)
	quote = (range: Range) => this.#ask("quote", range)
	markPages = (marks: Parameters<BookOps["markPages"]>[0]) => this.#ask("markPages", marks)
	place = (page: number) => this.#ask("place", page)
	note = (uri: string) => this.#ask("note", uri)
	close = () => this.#ask("close")

	/** Searches the whole book in small steps, so pages can be drawn in between. Stops with the signal. */
	async *find(query: string, signal: AbortSignal, most = 1000): AsyncGenerator<SearchResult> {
		let from = 0, found = 0
		for (;;) {
			const r: SearchResult = await this.search({ query, from, max: most - found })
			if (signal.aborted)
				return
			found += r.hits.length
			yield r
			if (r.done || found >= most)
				return
			from = r.page
		}
	}

	/** Frees everything; the object can be used again. */
	quit() {
		this.#stop(new Error("closed"))
	}
}

/** One engine for the app: one book is open at a time. */
export const engine = new Engine()
