// What to ask an AI for a book, and what its answers come to: the phone app's own requests (Java, see
// web/core), typed. Nothing here reaches the network. It is as large as ./tools.ts, so load it when it is needed.
import type { PageWordsOut } from "../engine/api"
import type { AiFolder, TocRow } from "../types"
import * as java from "./ai.js"

/** What can be made: "summary" to "ladder", "recall" and "check" of a chapter, "skeleton" and "preview" of the whole book. "back" checks what the reader remembers of a studied book. */
export type Job = "summary" | "passages" | "zoom" | "xray" | "picture" | "updated" | "lens" | "ladder" | "recall" | "check" | "skeleton" | "preview" | "back"

/** A page as an AI reads it, and its words, among which quotes are looked for. */
export interface Text { page: number, plain: string, words?: string[] }
export type Range = [from: number, to: number, title: string, key: string]
export interface Input {
	/** Of the answers; "" for the language of the book. */
	language: string
	model: string
	/** What the reader wants said with every request. */
	master: string
	/** Characters of book text in one request. */
	maxChars: number
	now: number
	title: string
	author: string
	pages: number
	/** Its pages are the same everywhere (PDF). */
	fixed: boolean
	toc: TocRow[]
	chapter?: Range
	/** The pages the job needs. */
	text: Text[]
	/** The files of the book, "" for none. */
	ai: string
	study: string
	/** The entries of its AI tools, and the lens, which is the same for all books. */
	items: Record<string, unknown>
	/** What the reader said: from memory, and to the questions of a studied chapter. */
	said?: string
	/** How much they expected to remember, percent. */
	expected?: number
	answers?: string[]
	/** The reader's marks in a studied chapter. */
	marks?: string[]
	/** The row of a lens to go deeper into. */
	row?: number
}
export type Does = "write" | "part" | "join" | "ideas" | "again" | "skim" | "check"
/** One question. does: what the AI does now, n of `of`. shown: its answer is for the reader to see as it comes. */
export interface Question { system: string, user: string, does: Does, n?: number, of?: number, shown?: boolean, ideas?: number }
export interface Answer { text: string, cut: boolean }
/** What came of it. text: only to show. cut: the answer was longer than the model may write. marked, lost: ideas found in the book, and not. side: a page of thanks or an index has none; empty: no text on its pages. */
export interface Result { save?: [AiFolder, name: string, made: object][], text?: string, cut?: boolean, marked?: number, lost?: number, side?: boolean, empty?: boolean }
/** empty: no text on the pages. short: too little. cut: ended too early to be read. passages, lens: these come first. */
export type Why = "empty" | "short" | "cut" | "unreadable" | "passages" | "lens"
export type Next = { ask: Question, done?: undefined, fail?: undefined } | { done: Result, ask?: undefined, fail?: undefined } | { fail: Why, ask?: undefined, done?: undefined }

const rows = (toc: TocRow[]) => toc.map(r => [r.title, r.level, r.page])
/** The job as far as the answers go: the next question, or what came of it. */
export function begin(job: Job, input: Input) {
	const text = JSON.stringify({ ...input, toc: rows(input.toc) }), answers: Answer[] = []
	return (answer?: Answer): Next => {
		if (answer)
			answers.push(answer)
		return JSON.parse(java.ask(job, text, JSON.stringify(answers))) as Next
	}
}
/** What there is to show while the answers of a studied chapter are checked. */
export const visible = java.visible
/** The chapters of a studied book in this layout: long parts are studied by their chapters. */
export const studied = (study: string, toc: TocRow[], pages: number) => JSON.parse(java.studied(study, JSON.stringify(rows(toc)), pages)) as Range[]

/** The words as the phone's code takes them. Where the engine breaks the lines it cuts words by a soft hyphen: they become whole again, as the first of the two, and a hyphen of the book stays. Fixed pages have but one kind, and the phone's rule for it. */
function uncut(words: string[], lines: ArrayLike<number>, fixed: boolean) {
	const out = words.map(w => w.replaceAll("\n", " "))
	for (let i = out.length - 2; i >= 0; i--)
		if (lines[i] !== lines[i + 1] && /\p{L}[-\u00AD\u2010]$/u.test(out[i]) && /^\p{L}/u.test(out[i + 1])) {
			out[i] = fixed ? out[i].slice(0, -1) + "-" : out[i].replace(/\u00AD$/, "") + out[i + 1]
			if (!fixed)
				out[i + 1] = ""
		}
	return out.map(w => w.replaceAll("\u00AD", ""))
}
/** The running heads of a page are known by those of so many pages before and after it. */
const NEAR = 6
/** The text of pages `from` to `to`. `words`: with the words. `at` is told how many were read. */
export async function readText(page: (n: number) => Promise<Pick<PageWordsOut, "words" | "boxes" | "lines">>, { pages, fixed, from, to, words }: { pages: number, fixed: boolean, from: number, to: number, words: boolean }, at?: (n: number) => void): Promise<Text[]> {
	const text = java.read(pages, fixed), out: Text[] = [], near = fixed ? NEAR : 0
	try {
		for (let p = Math.max(0, from - near); p < Math.min(pages, to + near); p++) {
			const w = await page(p)
			java.page(text, p, uncut(w.words, w.lines, fixed).join("\n"), w.boxes, w.lines)
			at?.(Math.max(0, Math.min(p + 1, to) - from))
		}
		for (let p = from; p < to; p++) {
			const body = JSON.parse(java.body(text, p)) as Required<Text>
			out.push(words ? body : { page: p, plain: body.plain })
		}
	} finally {
		java.forget(text)
	}
	return out
}
