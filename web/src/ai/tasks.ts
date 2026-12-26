// What an AI is asked for just now. One thing at a time, as on the phone. It goes on when its panel is
// closed, and once the pages are read also when the book is; it ends with the tab.
import type { Does, Input, Job, Next, Question, Result, Text, Why } from "../core/asking"
import type { Row } from "../core/tools"
import type { LaidOut } from "../engine/api"
import { DataError, type AppData } from "../state/contract"
import { settings, type Settings } from "../state/settings"
import type { Chapter } from "../types"
import { AiError, type Answer, type Ask, type Fault, type Service } from "./client"

/** The pages of a chapter, by its key or as it is found in the layout, or of the whole book, as an AI reads them: only the layout, the text, or also its words. */
export type Need = "layout" | "text" | "words"
export type Read = (chapter: string | undefined | ((laid: LaidOut) => Chapter | undefined), need: Need, at: (n: number, of: number) => void) => Promise<{ laid: LaidOut, chapter?: Chapter, text: Text[] }>
export interface Order {
	/** What it is called in the AI menu, and what is asked for, one after the other. */
	row: Row
	jobs: Job[]
	book: { key: string, title: string, author?: string }
	fixed: boolean
	chapter?: { key: string, title: string }
	read: Read
	/** What the reader said. */
	more?: Pick<Input, "said" | "expected" | "answers" | "marks" | "row">
}
/** faults of the service; why the job came to nothing; unkept: this browser could not keep the result. */
export type Failure = Fault | Why | "unkept" | "other"
export interface Task {
	order: Order
	/** Undefined when it has ended. */
	does?: "read" | Does
	/** The n-th of `of` pages or parts; `ideas` are looked for again. */
	n?: number
	of?: number
	ideas?: number
	/** It could not be asked, and will be again by itself. */
	waits?: "busy" | "broken" | "lost"
	/** The answer so far, when it is for the reader. */
	text: string
	failure?: Failure
	detail?: string
	/** What came of it. */
	result?: Result
}

/** Between two tries, ms, as on the phone and then longer. */
const WAITS = [5000, 15_000, 30_000, 60_000]
/** The text of these is not read. */
const NO_TEXT: Job[] = ["xray", "ladder", "back"]
/** These need no more than the text; the others look for the words of a quote. */
const NO_WORDS: Job[] = ["summary", "zoom", "skeleton", "preview"]

export const serviceOf = (key: (kind: string) => string | undefined, s: Settings = settings()): Service & { chars: number } =>
	({ kind: s.aiService, url: s[`${s.aiService}Url`], model: s[`${s.aiService}Model`].trim(), chars: s[`${s.aiService}Chars`], key: key(s.aiService) ?? "" })

export interface Tools {
	data: Pick<AppData, "subscribe" | "get" | "aiFiles" | "saveAi" | "aiKey" | "time">
	ask: Ask
	/** Whether the browser says it has a connection. */
	online?: () => boolean
	/** It ended, well or not, by itself. */
	ended?: (task: Task) => void
}

export class Tasks {
	#now?: Task
	#stop?: AbortController
	#hearers = new Set<() => void>()
	constructor(private tools: Tools) {}

	get = () => this.#now
	subscribe = (f: () => void) => {
		this.#hearers.add(f)
		return () => void this.#hearers.delete(f)
	}
	#set(task?: Task) {
		this.#now = task
		this.#hearers.forEach(f => f())
	}
	/** Unless it was stopped, and there may be another one by now. */
	#go = (signal: AbortSignal, change: Partial<Task>) => signal.aborted || this.#set({ ...this.#now!, ...change })

	/** Whether something is under way. */
	get busy() {
		return !!this.#now?.does
	}
	/** Starts it, unless something is under way. */
	start(order: Order) {
		if (!this.busy)
			void this.#run(order, signal => this.#make(order, signal))
	}
	/** The same once more; a result that could not be kept is not asked for again. */
	again() {
		const { order, failure, result } = this.#now ?? {}
		if (order && failure === "unkept" && result && !this.busy)
			void this.#run(order, signal => this.#keep(order, result, signal))
		else if (order)
			this.start(order)
	}
	/** Stops it, or forgets how it ended. */
	stop() {
		this.#stop?.abort()
		this.#set()
	}

	async #run(order: Order, work: (signal: AbortSignal) => Promise<Result>) {
		const { data } = this.tools, stop = this.#stop = new AbortController(), { signal } = stop
		// signed out, or in with another name: the key and the book are gone
		const { account, profile } = data.get(), who = JSON.stringify([account?.url, account?.user, profile])
		const unheard = data.subscribe(() => {
			const { account, profile, state } = data.get()
			if (state !== "ready" || JSON.stringify([account?.url, account?.user, profile]) !== who)
				this.stop()
		})
		// an answer takes a minute or more: the screen stays on, and the tab is not closed without a word
		const awake = globalThis.document?.hidden === false ? navigator.wakeLock?.request("screen").catch(() => undefined) : undefined
		const stay = (e: Event) => e.preventDefault()
		globalThis.addEventListener?.("beforeunload", stay)
		this.#set({ order, does: "read", text: "" })
		try {
			const result = await work(signal)
			this.#go(signal, { does: undefined, text: result.text ?? "", result })
		} catch (e) {
			if (e instanceof DOMException && e.name === "AbortError")
				this.stop() // the book was left before its pages were read
			this.#go(signal, { does: undefined, waits: undefined, ...failureOf(e) })
		} finally {
			unheard()
			globalThis.removeEventListener?.("beforeunload", stay)
			void awake?.then(lock => lock?.release())
		}
		if (!signal.aborted)
			this.tools.ended?.(this.#now!)
	}

	async #make(order: Order, signal: AbortSignal): Promise<Result> {
		const { data } = this.tools, { begin } = await import("../core/asking"), { profile } = data.get(), s = settings(), service = serviceOf(data.aiKey, s)
		const at = (n: number, of: number) => {
			signal.throwIfAborted()
			// a book of a thousand pages is not drawn a thousand times
			if (n === of || n % 10 === 0)
				this.#go(signal, { n, of })
		}
		const some = order.jobs.filter(j => !NO_TEXT.includes(j)), need = !some.length ? "layout" : some.every(j => NO_WORDS.includes(j)) ? "text" : "words", { key, title, author = "" } = order.book
		const { laid, chapter, text } = await order.read(order.chapter?.key, need, at)
		let last: Result = {}
		for (const job of order.jobs) {
			signal.throwIfAborted()
			const [files, all] = await Promise.all([data.aiFiles(key), data.aiFiles("@library")])
			const step = begin(job, {
				language: s.aiLanguage.trim(), model: service.model, master: s.aiMaster.trim(), maxChars: service.chars, now: data.time(), title, author, pages: laid.pages, fixed: order.fixed, toc: laid.toc,
				...chapter && { chapter: [chapter.from, chapter.to, chapter.title, chapter.key] }, text: NO_TEXT.includes(job) ? [] : text, ai: files.ai, study: files.study, items: { ...all.assist, ...files.assist }, ...order.more,
			})
			let next: Next = step()
			while (next.ask)
				next = step(await this.#answer(service, next.ask, signal))
			if (next.fail)
				throw new Nothing(next.fail)
			signal.throwIfAborted()
			last = await this.#keep(order, next.done!, signal, profile, job === "passages" ? laid.chapters.map(c => c.key) : undefined)
			if (job === "passages" && order.jobs.length > 1 && !last.marked)
				break // without key passages there is nothing to go on with
		}
		return last
	}

	/** Asks until there is an answer, or one more try makes no sense. */
	async #answer(service: Service, question: Question, signal: AbortSignal): Promise<Answer> {
		const { does, n, of, ideas, shown } = question, { ask, online = () => navigator.onLine !== false } = this.tools
		for (let tries = 0; ;) {
			let text = "", told = 0
			this.#go(signal, { does, n, of, ideas, waits: undefined, text })
			const hear = (piece: string) => {
				text += piece
				if (shown && !signal.aborted && Date.now() - told > 100) {
					told = Date.now()
					this.#go(signal, { text })
				}
			}
			try {
				return await ask(service, question, hear, signal)
			} catch (e) {
				signal.throwIfAborted()
				if (!(e instanceof AiError) || e.fault !== "busy" && e.fault !== "broken" && e.fault !== "lost")
					throw e
				// without a connection it waits for one, however long, and this is not counted
				const off = e.fault === "lost" && !online()
				if (!off && tries === WAITS.length)
					throw e
				this.#go(signal, { waits: e.fault, text: "" })
				await pause(off ? undefined : WAITS[tries++], signal)
			}
		}
	}

	async #keep(order: Order, result: Result, signal: AbortSignal, profile = this.tools.data.get().profile, chapters?: string[]) {
		const { data } = this.tools, { key } = order.book
		try {
			for (const [folder, name, made] of result.save ?? [])
				await data.saveAi(key, folder, name, made, profile)
			// the phone notes the chapters of the book when it marks one: its agent and its exports go by them
			if (chapters?.length && result.save?.length && JSON.stringify(chaptersIn((await data.aiFiles(key)).ai)) !== JSON.stringify(chapters))
				await data.saveAi(key, "ai", "chapters", { chapters }, profile)
		} catch (e) {
			this.#go(signal, { result })
			throw new Unkept(e)
		}
		return result
	}
}
const chaptersIn = (ai: string) => (ai ? JSON.parse(ai) as { chapterKeys?: string[] } : {}).chapterKeys

/** The job came to nothing. */
class Nothing extends Error {
	constructor(readonly why: Why) {
		super(why)
	}
}
class Unkept extends Error {
	constructor(cause: unknown) {
		super("unkept", { cause })
	}
}
function failureOf(e: unknown): Pick<Task, "failure" | "detail"> {
	if (e instanceof AiError)
		return { failure: e.fault, detail: e.detail }
	if (e instanceof Nothing)
		return { failure: e.why }
	if (e instanceof Unkept)
		return { failure: "unkept", detail: e.cause instanceof DataError ? e.cause.problem.kind : undefined }
	return { failure: "other", detail: e instanceof Error ? e.message : String(e) }
}

/** Waits so long, and no longer once the connection is back; without a time only for that. */
const pause = (ms: number | undefined, signal: AbortSignal) => new Promise<void>((resolve, reject) => {
	const timer = ms === undefined ? undefined : setTimeout(end, ms)
	function end() {
		clearTimeout(timer)
		globalThis.removeEventListener?.("online", end)
		signal.removeEventListener("abort", end)
		if (signal.aborted)
			reject(signal.reason)
		else
			resolve()
	}
	globalThis.addEventListener?.("online", end)
	signal.addEventListener("abort", end)
})
