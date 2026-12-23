// The phone app's own rules (Java, see web/core), typed for the rest of the web app. Whatever joins
// data of both apps goes through here: file names, chapter keys, marks, AI quotes, clears, crop.
import type { Chapter, Mark, TocRow } from "../types"
import * as core from "./core.js"

/** The name of a book's file in marks/, ai/, ai/assist/, ai/study/ and ai/map/. */
export const fileName = (book: string) => core.fileName(book)

/** The letters and digits of a text, lower case, without accents, spaces and punctuation. */
export const letters = (text: string) => core.letters(text)

export function chapters(toc: TocRow[], pages: number): Chapter[] {
	const list = JSON.parse(core.chapters(JSON.stringify(toc.map(r => [r.title, r.level, r.page])), pages)) as [number, number, string, string][]
	return list.map(([from, to, title, key]) => ({ from, to, title, key }))
}

/** The words of one page, prepared for {@link findMark} and {@link findQuotes}. */
export class PageWords {
	readonly #page: number
	readonly #n: number
	readonly #of: number

	/** @param n 0-based page of `of` pages in the current layout */
	constructor(words: string[], n: number, of: number) {
		this.#page = core.page(oneALine(words))
		this.#n = n
		this.#of = of
	}

	/** First and last word (inclusive) a mark of a reflowing book covers here, or null. */
	findMark(mark: Mark): [number, number] | null {
		const { id: _, ...json } = mark
		const r = core.findMark(this.#page, JSON.stringify(json), this.#n, this.#of)
		return r.length ? [r[0], r[1]] : null
	}

	/** Where quotes stand on this page: index into `quotes`, first and last word. */
	findQuotes(quotes: string[]): { quote: number, first: number, last: number }[] {
		const r = core.findQuotes(this.#page, oneALine(quotes)), out = []
		for (let i = 0; i + 2 < r.length; i += 3)
			out.push({ quote: r[i], first: r[i + 1], last: r[i + 2] })
		return out
	}

	/** Must be called when done: the prepared words are held outside JavaScript's reach. */
	drop() {
		core.drop(this.#page)
	}
}

const oneALine = (words: string[]) => words.map(w => w.replaceAll("\n", " ")).join("\n")
/** What finds marked words again in another layout: the words before and after them, and the page they start on. */
export const anchor = (before: string[], after: string[], page: number, pages: number): NonNullable<Mark["txt"]> => JSON.parse(core.anchor(oneALine(before), oneALine(after), page, pages))
/** Words as the running text a mark keeps. */
export const joined = (words: string[]) => core.join(oneALine(words))

/** Whether a finger is the palm of the hand that writes; times in ms, 0 for never. */
export const isPalm = (penNear: boolean, lastSeen: number, now: number) => core.isPalm(penNear, lastSeen, now)
/** The width of a pen line at each point, as a share of the pen's own, by its pressure (0..1). */
export const penWidths = (pressure: number[]) => [...core.penWidths(Float32Array.from(pressure))]

/** The 0-based page a mark made on page pg of pc should be on in a layout of `pages` pages. */
export const expectedPage = (pg: number, pc: number, pages: number) => core.expectedPage(pg, pc, pages)

/**
 * An AI file without what was cleared on some device since; "" when nothing stays.
 * @param path in the profile, such as "ai/study/Book.epub.json"
 * @param cleared the text of ai-cleared.json, or ""
 */
export const afterClears = (path: string, text: string, cleared: string) => core.afterClears(path, text, cleared)

/**
 * The phone's three-way merge of a profile file, item by item: positions, bookmarks, marks, lists, tags.
 * @param base the file as both sides had it last, or null: then both are joined and nothing is deleted
 * @returns null for a file that is not merged by item. Throws when a text is not {@link valid}.
 */
export function merge(path: string, base: string | null, mine: string, theirs: string): string | null {
	for (const text of base == null ? [mine, theirs] : [base, mine, theirs])
		if (!valid(path, text)) // merged, a cut-off file would delete every item on every device
			throw new Error(path + " is damaged")
	return core.merge(path, base ?? "", mine, theirs) || null
}
/** Whether a text is a whole file of its kind: a list for the book lists, an object for the others. */
export const valid = (path: string, text: string) => core.valid(path, text)

export const crop = {
	samples: (pages: number) => [...core.cropSamples(pages)],
	/** 0 for a blank page. */
	measure: (argb: Int32Array, w: number, h: number) => core.cropMeasure(argb, w, h),
	/** @param samples page and its measure, by turns. 0 when too little was found. */
	plan: (samples: number[], dropHeaders: boolean) => core.cropPlan(Int32Array.from(samples), dropHeaders),
	/** left, top, right, bottom as shares of the page, or null for all of it. */
	box(plan: number, page: number, measure: number, dropHeaders: boolean) {
		const b = core.cropBox(plan, page, measure, dropHeaders)
		return b.length ? [...b] as [number, number, number, number] : null
	},
	forget: () => core.cropForget(),
}
