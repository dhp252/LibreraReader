// What an AI is asked for just now. One thing at a time, as on the phone. It goes on when its panel is
// closed, and once the pages are read also when the book is; it ends with the tab. Long work on a whole
// book keeps each chapter as soon as it is made, so that it can go on later with what is left.
import type { Does, Input, Job, Next, Question, Result, Stage, Text, Why } from "../core/asking"
import type { Row } from "../core/tools"
import type { LaidOut } from "../engine/api"
import { DataError, type AppData } from "../state/contract"
import { settings, type Settings } from "../state/settings"
import type { AiFiles, Chapter } from "../types"
import { isLocal } from "./choices"
import { AiError, type Answer, type Ask, type Fault, type Service } from "./client"

/** The pages of a chapter, by its key or as it is found in the layout, or of the whole book, as an AI reads them: only the layout, the text, or also its words. */
export type Need = "layout" | "text" | "words"
export type Read = (chapter: string | undefined | ((laid: LaidOut) => Chapter | undefined), need: Need, at: (n: number, of: number) => void) => Promise<{ laid: LaidOut, chapter?: Chapter, text: Text[] }>
/** Long work on a whole book: the key passages of each chapter, its map, who is who in it, or what has happened. */
export interface Whole {
	what: "marks" | "map" | "cast" | "timeline"
	/** What was made before this time is made again. `none`: the chapters without passages that were asked about since then, as nothing else tells it of these. */
	since?: number
	none?: string[]
	/** Those an earlier run could not do: it was not stopped by them, so this one is not either. */
	left?: Left[]
	/** The map: its last step alone, from the chapters there are. Or the chapters from the ideas of their key passages, where they have them. */
	last?: boolean
	fromIdeas?: boolean
	/** Who's who: the first page the reader shows, from 0, of so many. Nothing after it is read. */
	upTo?: [page: number, of: number]
}
export interface Order {
	/** What it is called in the AI menu, and what is asked for, one after the other: nothing by name for long work. */
	row: Row
	jobs: Job[]
	whole?: Whole
	book: { key: string, title: string, author?: string }
	fixed: boolean
	chapter?: { key: string, title: string }
	read: Read
	/** What the reader said. */
	more?: Pick<Input, "said" | "expected" | "answers" | "marks" | "row">
}
/** faults of the service; why the job came to nothing; unkept: this browser could not keep the result; elsewhere: another tab is at long work. */
export type Failure = Fault | Why | "unkept" | "elsewhere" | "other"
/** A chapter that long work could not do. */
export interface Left { key: string, title: string, why: Failure }
/** How far long work is with the chapters of the book. */
export interface Far {
	/** The chapter it is at; none in the last step. */
	key?: string
	title?: string
	/** It is the n-th of `of`, those from an earlier run counted. */
	n: number
	of: number
	/** In this run: chapters made, ideas or moments found in the book and not found, chapters whose answer was cut off, and without text. */
	made: number
	marked: number
	lost: number
	cut: number
	empty: number
	left: Left[]
	/** As in Whole. */
	none?: string[]
}
export interface Task {
	order: Order
	/** Undefined when it has ended. */
	does?: "read" | Does
	/** The n-th of `of` pages or parts; `ideas` are looked for again. */
	n?: number
	of?: number
	ideas?: number
	/** The chapters this part is about. */
	where?: string
	far?: Far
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
/** Long work has more patience: it is paid for by then, and nobody waits at the screen. */
const MORE = [...WAITS, 120_000, 300_000]
/** What can be wrong with one chapter alone; anything else would stop at the next one too. */
const ONE: Failure[] = ["declined", "cut", "unreadable"]
/** So many of these in a row are not about the chapters. */
const ENOUGH = 3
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
	/** Where long work is, to go on with it later: at work, stopped by the reader, or done as far as it could be. The profile is the one it began in. */
	noted?: (order: Order, how: "runs" | "stopped" | "over", far: Far, profile: string) => void
	/** Runs long work, unless another tab is at some: then undefined. */
	alone?: (work: () => Promise<Result>) => Promise<Result | undefined>
}

export class Tasks {
	#now?: Task
	#stop?: AbortController
	/** The end of the latest one, also when it was stopped. */
	#over?: Promise<void>
	#hearers = new Set<() => void>()
	/** The answers for a step of long work that is not kept yet: stopped and begun again, they are not paid for twice. */
	#heard = new Map<string, Answer>()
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
		if (this.busy)
			return
		const { whole } = order, { alone = work => work() } = this.tools, before = this.#over
		this.#over = this.#run(order, !whole ? signal => this.#make(order, signal) : async signal => {
			await before // one that was stopped just now lets go first
			const { what } = whole, result = await alone(() => what === "marks" || what === "map" ? this.#chapters(order, { ...whole, what }, signal) : this.#story(order, whole, signal))
			if (!result)
				throw new Nothing("elsewhere")
			return result
		})
	}
	/** The same once more; a result that could not be kept is not asked for again. */
	again() {
		const { order, failure, result } = this.#now ?? {}
		if (order && failure === "unkept" && result && !order.whole && !this.busy)
			this.#over = this.#run(order, signal => this.#keep(order, result, signal))
		else if (order)
			this.start(order)
	}
	/** Stops it, or forgets how it ended. */
	stop() {
		const { order, does, far } = this.#now ?? {}
		this.#end()
		if (order?.whole && does && far)
			this.tools.noted?.(order, "stopped", far, this.tools.data.get().profile)
	}
	#end() {
		this.#stop?.abort()
		this.#set()
	}

	async #run(order: Order, work: (signal: AbortSignal) => Promise<Result>) {
		const { data } = this.tools, stop = this.#stop = new AbortController(), { signal } = stop
		// signed out, or in with another name: the key and the book are gone
		const { account, profile } = data.get(), who = JSON.stringify([account?.url, account?.user, profile])
		const unheard = data.subscribe(() => {
			const { account, profile, state } = data.get()
			if (state !== "ready" || JSON.stringify([account?.url, account?.user, profile]) !== who) {
				this.#heard.clear()
				this.#end()
			}
		})
		// an answer takes a minute or more: the screen stays on, and the tab is not closed without a word
		const sleep = stayAwake(), stay = (e: Event) => e.preventDefault()
		globalThis.addEventListener?.("beforeunload", stay)
		this.#set({ order, does: "read", text: "" })
		try {
			const result = await work(signal)
			this.#go(signal, { does: undefined, text: result.text ?? "", result })
		} catch (e) {
			// the book was left before its pages were read; after a stop there may be another one by now, which goes on
			if (!signal.aborted && e instanceof DOMException && e.name === "AbortError")
				this.#end()
			this.#go(signal, { does: undefined, waits: undefined, ...failureOf(e) })
		} finally {
			unheard()
			globalThis.removeEventListener?.("beforeunload", stay)
			sleep()
		}
		if (!signal.aborted)
			this.tools.ended?.(this.#now!)
	}

	/** Tells how many pages are read. */
	#at = (signal: AbortSignal) => (n: number, of: number) => {
		signal.throwIfAborted()
		// a book of a thousand pages is not drawn a thousand times
		if (n === of || n % 10 === 0)
			this.#go(signal, { n, of })
	}
	/** What each question of an order needs. */
	async #given({ book: { key, title, author = "" }, fixed, more }: Order, service: ReturnType<typeof serviceOf>, laid: LaidOut, chapter?: Chapter) {
		const { data } = this.tools, s = settings(), [files, all] = await Promise.all([data.aiFiles(key), data.aiFiles("@library")])
		return {
			language: s.aiLanguage.trim(), model: service.model, master: s.aiMaster.trim(), maxChars: service.chars, now: data.time(), title, author, pages: laid.pages, fixed, toc: laid.toc,
			...chapter && { chapter: [chapter.from, chapter.to, chapter.title, chapter.key] }, ai: files.ai, study: files.study, map: files.map, items: { ...all.assist, ...files.assist }, ...more,
		} satisfies Omit<Input, "text">
	}
	/** Asks what a job wants to know, until it is done. */
	async #ask(step: (answer?: Answer) => Next, service: Service, signal: AbortSignal, waits?: number[]) {
		let next = step()
		while (next.ask)
			next = step(await this.#answer(service, next.ask, signal, waits))
		if (next.fail) {
			this.#heard.clear() // or the same would come of them
			throw new Nothing(next.fail)
		}
		signal.throwIfAborted()
		return next.done!
	}

	async #make(order: Order, signal: AbortSignal): Promise<Result> {
		const { data } = this.tools, { begin } = await import("../core/asking"), { profile } = data.get(), service = serviceOf(data.aiKey)
		const some = order.jobs.filter(j => !NO_TEXT.includes(j)), need = !some.length ? "layout" : some.every(j => NO_WORDS.includes(j)) ? "text" : "words"
		const { laid, chapter, text } = await order.read(order.chapter?.key, need, this.#at(signal))
		let last: Result = {}
		for (const job of order.jobs) {
			signal.throwIfAborted()
			const step = begin(job, { ...await this.#given(order, service, laid, chapter), text: NO_TEXT.includes(job) ? [] : text })
			last = await this.#keep(order, await this.#ask(step, service, signal), signal, profile, job === "passages" ? laid.chapters.map(c => c.key) : undefined)
			if (job === "passages" && order.jobs.length > 1 && !last.marked)
				break // without key passages there is nothing to go on with
		}
		return last
	}

	/** The key passages or the map: one chapter after the other, those that are done left out. */
	async #chapters(order: Order, { what, since, none = [], left: before = [], last, fromIdeas }: Whole & { what: "marks" | "map" }, signal: AbortSignal): Promise<Result> {
		const { data, noted } = this.tools, { begin, marks, mapped, stagesOf } = await import("../core/asking"), { profile } = data.get(), service = serviceOf(data.aiKey), { key } = order.book
		const stages = (files: AiFiles, chapters: Chapter[]) => stagesOf(what, files, chapters, since, none)
		const files = await data.aiFiles(key), far: Far = { n: 0, of: 0, made: 0, marked: 0, lost: 0, cut: 0, empty: 0, left: [], ...since && { none } }
		const tell = (change: Partial<Far>) => {
			signal.throwIfAborted()
			this.#go(signal, { far: { ...Object.assign(far, change) } })
			noted?.(order, "runs", far, profile)
		}
		let todo: Chapter[] = [], all: Stage[] = []
		// where chapters are done, only the pages from the first to the last of the others
		const { laid, text } = await order.read(({ chapters }) => {
			all = stages(files, chapters)
			todo = last ? [] : chapters.filter((_, i) => all[i] === "todo")
			const of = all.filter(s => s !== "side").length
			tell({ n: of - todo.length, of })
			return { key: "", title: "", from: todo[0]?.from ?? 0, to: todo.at(-1)?.to ?? 0 }
		}, "words", this.#at(signal)), from = todo[0]?.from ?? 0
		const make = async (job: Job, more: Partial<Input>, chapter?: Chapter) => {
			const step = begin(job, { ...await this.#given(order, service, laid, chapter), text: chapter ? text.slice(chapter.from - from, chapter.to - from) : [], ...more })
			const done = await this.#ask(step, service, signal, MORE)
			if (!done.save)
				throw new Nothing("cut")
			await this.#keep(order, done, signal, profile, job === "passages" ? laid.chapters.map(c => c.key) : undefined)
			this.#heard.clear()
			return done
		}
		if (what === "marks") {
			// the phone notes the contents and the index as chapters without passages, and what they got before goes: no AI is asked for that
			const known = marks(files.ai, laid.chapters)
			for (const [i, c] of laid.chapters.entries())
				if (all[i] === "side" && (!known[i][2] || known[i][1]))
					await make("passages", { text: [] }, c)
		}
		let row = 0
		for (const c of todo) {
			tell({ n: far.n + 1, key: c.key, title: c.title })
			if (stages(await data.aiFiles(key), [c])[0] !== "todo")
				continue // another device or tab made it meanwhile
			try {
				const { marked = 0, lost = 0, cut, empty } = what === "marks" ? await make("passages", {}, c) : await make("mapChapter", { n: laid.chapters.indexOf(c) + 1, fromIdeas }, c)
				Object.assign(far, { made: far.made + 1, marked: far.marked + marked, lost: far.lost + lost, cut: far.cut + +!!cut, empty: far.empty + +!!empty })
				if (since && what === "marks" && !marked && !lost)
					far.none = none = [...none, c.key]
				row = 0
			} catch (e) {
				const { failure } = failureOf(e)
				if (signal.aborted || !failure || !ONE.includes(failure))
					throw e
				this.#heard.clear()
				tell({ key: undefined, title: undefined, left: [...far.left, { key: c.key, title: c.title, why: failure }] })
				if (!before.some(l => l.key === c.key) && ++row === ENOUGH)
					throw e
			}
		}
		tell({ key: undefined, title: undefined })
		if (what === "map") {
			// another device may have drawn it meanwhile
			const { book, update } = mapped((await data.aiFiles(key)).map, laid.chapters)
			if (last || !book || update)
				await make("mapBook", {})
		}
		// a phone that had not seen all of it yet may have sent its own file over the last chapters
		const gone = stages(await data.aiFiles(key), laid.chapters).filter((s, i) => s === "todo" && !far.left.some(l => l.key === laid.chapters[i].key)).length
		signal.throwIfAborted()
		this.#go(signal, { far: { ...Object.assign(far, { n: far.of - gone }) } })
		noted?.(order, gone ? "stopped" : "over", far, profile)
		return {}
	}

	/** Who's who or the story so far: what the reader has read since it was made, in as many parts as that takes. */
	async #story(order: Order, { what, since, upTo = [0, 0] }: Whole, signal: AbortSignal): Promise<Result> {
		const { data } = this.tools, { begin, unread } = await import("../core/asking"), { profile } = data.get(), service = serviceOf(data.aiKey), job = what as "cast" | "timeline", { key } = order.book
		const item = (await data.aiFiles(key)).assist["fiction:" + what]
		const { laid, text } = await order.read(({ pages }) => {
			// the reader's page is one of the layout it was asked in: in another one it cannot be told
			if (pages !== upTo[1])
				throw new Nothing("page")
			const [from, to] = unread(item, pages, upTo, since)
			return { key: "", title: "", from, to }
		}, "text", this.#at(signal))
		for (let done = 0; ; done++) {
			const step = begin(job, { ...await this.#given(order, service, laid), text, page: upTo[0], of: upTo[1], since: done ? undefined : since, done })
			const made = await this.#keep(order, await this.#ask(step, service, signal, MORE), signal, profile)
			this.#heard.clear()
			if (!made.more)
				return made
		}
	}

	/** Asks until there is an answer, or one more try makes no sense. */
	async #answer(service: Service, question: Question, signal: AbortSignal, waits = WAITS): Promise<Answer> {
		const { does, n, of, ideas, where, shown, system, user } = question, { ask, online = () => navigator.onLine !== false } = this.tools
		const long = waits === MORE, name = long ? JSON.stringify([service.url, service.model, system, user]) : "", had = this.#heard.get(name)
		if (had)
			return had
		for (let tries = 0; ;) {
			let text = "", told = 0
			this.#go(signal, { does, n, of, ideas, where, waits: undefined, text })
			const hear = (piece: string) => {
				text += piece
				if (shown && !signal.aborted && Date.now() - told > 100) {
					told = Date.now()
					this.#go(signal, { text })
				}
			}
			try {
				const answer = await ask(service, question, hear, signal)
				if (long)
					this.#heard.set(name, answer)
				return answer
			} catch (e) {
				signal.throwIfAborted()
				if (!(e instanceof AiError) || e.fault !== "busy" && e.fault !== "broken" && e.fault !== "lost")
					throw e
				// without a connection it waits for one, however long, and this is not counted; this computer needs none
				const off = e.fault === "lost" && !online() && !isLocal(service.url)
				if (!off && tries === waits.length)
					throw e
				this.#go(signal, { waits: e.fault, text: "" })
				await pause(off ? undefined : waits[tries++], signal)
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
	constructor(readonly why: Why | "elsewhere") {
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

/** Keeps the screen on until the function it returns is called. A browser lets go of it whenever the tab is put away. */
function stayAwake() {
	const { document } = globalThis, on = () => document?.hidden === false ? navigator.wakeLock?.request("screen").catch(() => undefined) : undefined
	let awake = on()
	const again = () => {
		if (!document.hidden)
			awake = on()
	}
	document?.addEventListener("visibilitychange", again)
	return () => {
		document?.removeEventListener("visibilitychange", again)
		void awake?.then(lock => lock?.release())
	}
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
