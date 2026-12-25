// The phone app's ✦ menu and the results of its AI tools (Java, see web/core), typed. It is large, so only
// what draws them may import it, and that is loaded when the menu is opened. What asks an AI is in asking.ts.
import type { AiFiles, Chapter, TocRow } from "../types"
import * as java from "./ai.js"

/** The rows of the phone's menu, in its order; those that begin with HEAD are the names of its groups. */
export type Row = "HEAD_BOOK" | "SKELETON" | "BOOK_MAP" | "STUDY" | "WHOS_WHO" | "MARK_BOOK" | "EXPORT_MD"
	| "HEAD_CHAPTER" | "IN_SHORT" | "MARK_CHAPTER" | "XRAY" | "LENS" | "PICTURE" | "UPDATED" | "ANOTHER_WAY"
	| "HEAD_REMEMBER" | "RECALL" | "REVIEW_CHAPTER" | "REVIEW_TODAY" | "USE_IT" | "EDITION"
	| "HEAD_EXPLORE" | "PATH" | "TOPIC" | "CONNECTIONS" | "HEAD_MORE" | "KEY_PASSAGE_TOOLS" | "HOW_YOU_READ" | "STORED"
	| "HEAD_DANGER" | "CLEAR_ALL" | "CLEAR_EVERY_BOOK"

/** What was made, by whom (the model) and when. */
interface Made { model: string, time?: number }

export interface Skeleton extends Made {
	line: string
	paragraph: string
	/** Where the conclusion is, in the AI's words. */
	note: string
	/** The part with the conclusion, -1 for none. */
	conclusion: number
	totals: string[]
	/** Whether parts hold chapters of their own. */
	grouped: boolean
	/** Taken from a study preview, as there is no skeleton. */
	fromStudy: boolean
	parts: { key: string, title: string, label: string, line: string, count: number, here: boolean, conclusion: boolean, optional: boolean, from: number, to: number, chapters: { key: string, title: string, line: string, from: number, to: number, here: boolean }[] }[]
}

export interface Branch { text: string, cat: string, quote: string, p?: number, kids?: Branch[] }
export interface Study extends Made {
	on: boolean
	thesis: string
	goal: string
	minutes: number
	fullMinutes: number
	read: number
	skim: number
	skip: number
	chapters: {
		key: string, title: string, line: string, label: "read" | "skim" | "skip", reason: string, minutes: number, from: number, to: number
		q: string[], a: string[], recall: string, checked: number, branch?: Branch[]
		fb?: { items: { q: number, v: string, note: string, quote: string, p: number }[], text: string, recall: string }
	}[]
}

export interface BookMap extends Made {
	title: string
	premise: string
	/** The number of the reader's chapter, and whether the chapters after it are shown. */
	reader: number
	whole: boolean
	needsUpdate: boolean
	lanes: { id: string, name: string, what: string }[]
	chapters: { n: number, key: string, title: string, words: number }[]
	moments: { id: string, ch: number, kind: "introduce" | "develop" | "turn" | "resolve", label: string, quote: string, page: number, at: number, lanes: string[], others: string[] }[]
	arcs: { from: string, to: string, type: string, why: string }[]
	key: string[]
}

/** Up to where a result was made, and whether the reader is there ("at"), read on ("past") or went back ("before"). */
interface Guarded extends Made { state: "at" | "past" | "before", built: string, reader: string, hidden: number }
export interface Person { name: string, initials: string, line: string, met: string, aliases: string[], asOf: string, now: string, moments: [chapter: string, line: string][] }
export interface Cast extends Guarded { groups: { name: string, people: Person[] }[], also: Person[], ties: [a: string, label: string, b: string][], ahead: number }
export interface Timeline extends Guarded {
	moments: { chapter: string, time: string, place: string, line: string, quote: string, page: number }[]
	places: { name: string, quote: string, page: number }[]
	here: string
	hereTime: string
	next: string
	plan?: { what: string, count: string, total: string, status: string, note: string, done: number, legs: { from: string, to: string, state: "done" | "here" | "ahead", note: string, text: string, plan: number, actual: number }[] }
}

export interface Zoom extends Made {
	title: string
	line: string
	chars: number
	fullChars: number
	goal?: string
	sections: { title: string, line: string, question: string, start: string, para: number, page: number, blocks: ({ label: string, fold?: undefined, sentences: { text: string, quote: string, page: number }[] } | { label: string, fold: true, quote: string, page: number, percent: number })[] }[]
	claims: { kind: "claim" | "evidence" | "why" | "caveat" | "so_what", text: string, example: string, quote: string, page: number }[]
}

export type Role = "MAIN_CLAIM" | "CLAIM" | "WHY" | "EVIDENCE" | "EXAMPLE" | "CAVEAT" | "CONCEPT" | "APPLY"
export interface Xray extends Made {
	nodes: { id: number, text: string, depth: number, role: Role, category: string, support: number, caveats: number, quote: string, page: number, strength: "" | "strong" | "fair" | "observation" | "questioned" | "weak", bars: number, label: string, why: string, weak: boolean }[]
	rated: boolean
	/** The key passages were made anew since the support was rated. */
	stale: boolean
	weakest?: { title: string, why: string }
}

export interface Lens extends Made { title: string, lensName: string, breaks: string, rows: { idea: string, yours: string, quote: string, page: number, ladder?: { principle: string, mechanism: string, example: string, world: string } }[] }

interface PictureBase { title: string, quote: string, page: number, why?: { title: string, line: string }[], why_title?: string }
export type Picture = PictureBase & (
	{ kind: "process", steps: { label: string, note: string }[], caption: string }
	| { kind: "table", corner: string, columns: string[], rows: { label: string, cells: string[], best: number[] }[], best_means: string, point: string }
	| { kind: "loop", nodes: string[], loop_type: number, label: string, holds_back: { what: string, basis: string, note: string, compare: { label: string, value: string, number: number }[] } })
export interface Sim {
	title: string
	statement: string
	quote: string
	page: number
	note: string
	/** Its numbers are not those of the book. */
	illustration: boolean
	inputs: { id: string, label: string, unit: string, start: number, kind?: "switch", off?: string, on?: string, min?: number, max?: number, step?: number }[]
	outputs: { label: string, unit: string }[]
	presets: { label: string, values: Record<string, number> }[]
	curve?: { x: string, label: string }
}
export interface Pictures extends Made { title: string, pictures: Picture[], sim?: Sim, at: number }
/** The simulation for some values: each input and output as text, and the curve from 0 to 1 with the reader's place on it. */
export interface SimNow { values: Record<string, number>, inputs: string[], outputs: string[], preset: number, curve: (number | null)[], at?: number | null, y?: number | null, low?: string, high?: string }

export interface Updated extends Made {
	title: string
	at: number
	first_published: number
	author: string
	notes: { kind: "source" | "missed" | "doubtful" | "newer", quote: string, title: string, body: string, settled: "well established" | "debated" | "speculative" | "", settled_note: string, source?: { work: string, author: string, year: string }, terms?: string, page: number }[]
	objection?: {
		claim: string, objection: string, strength: "strong" | "moderate" | "weak" | ""
		twist?: { head: string, quote: string, note: string, in_chapter: boolean, page: number }
		pushed?: { who: string, work: string, year: string, text: string }
		disagree?: { author: string, other: string, text: string }
	}
}

export interface Recall { state: string, title: string, date: number, expected: number, got: number, words: string, spoken: boolean, ideas: { id: number, idea: string, state: "remembered" | "unsure" | "missed", quote: string, page: number }[], question: string, history: { date: number, expected: number, got: number }[] }

/** What a view needs to know of the open book. */
export interface Place { toc: TocRow[], pages: number, page: number, chapter?: Chapter, title: string, flow: boolean }

const read = <T>(json: string) => json ? JSON.parse(json) as T : undefined
/** The entry of a tool as Java reads it, with when it was made. */
const entry = <T>(files: AiFiles, key: string, java: (item: string) => string) => {
	const found = read<T>(java(item(files, key))), time = files.assist[key]?.t
	return found && { ...found, ...(typeof time === "number" && { time }) }
}
/** The entry of a tool, as text. */
const item = ({ assist }: AiFiles, key: string) => assist[key] ? JSON.stringify(assist[key]) : ""
const tocOf = ({ toc }: Place) => JSON.stringify(toc.map(r => [r.title, r.level, r.page]))
/** A phone does not count a map file that holds nothing. */
const hasMap = ({ map }: AiFiles) => map.length > 2

/** The rows of the phone's menu with whether their result is stored; null for one that never says so. */
export const menu = (files: AiFiles, chapter = "") =>
	JSON.parse(java.menu(files.ai, JSON.stringify(Object.keys(files.assist)), files.study, hasMap(files), chapter)) as [Row, boolean | null][]
/** For each tool of a chapter, which of these chapters have its result. A recall that was only offered or prepared is none. */
export const stored = (files: AiFiles, chapters: string[]) =>
	JSON.parse(java.stored(files.ai, JSON.stringify(Object.keys(files.assist).filter(k => !k.startsWith("recall:") || files.assist[k].state === "done")), JSON.stringify(chapters))) as Partial<Record<Row, boolean[]>>

export const skeleton = (files: AiFiles, at: Place) => read<Skeleton>(java.skeleton(tocOf(at), at.pages, item(files, "skeleton:book"), files.study, at.page, 0))
export function study(files: AiFiles) {
	const s = read<Study>(java.study(files.study, 0))
	for (const { fb } of s?.chapters ?? [])
		if (fb) {
			fb.recall = fb.recall.replace(/^#{1,3}\s*recall\s+/i, "") // older versions of the phone app kept the heading with it
			fb.text = fb.items.length ? "" : fb.text // the same words before they were read, for an answer in another layout
		}
	return s
}
export const bookMap = (files: AiFiles, at: Place, whole?: boolean) => read<BookMap>(java.map(files.map, files.study, at.title, at.chapter?.key ?? "", at.flow ? -1 : at.page, whole === undefined ? "" : String(whole)))
export const cast = (files: AiFiles, at: Place) => entry<Cast>(files, "fiction:cast", item => java.cast(tocOf(at), at.pages, at.page, item))
export const timeline = (files: AiFiles, at: Place) => entry<Timeline>(files, "fiction:timeline", item => java.timeline(tocOf(at), at.pages, at.page, item))

export const zoom = (files: AiFiles, chapter: string) => entry<Zoom>(files, "zoom:" + chapter, java.zoom)
export const xray = (files: AiFiles, chapter: string) => read<Xray>(java.xray(files.ai, chapter, item(files, "xray:" + chapter)))
export const lens = (files: AiFiles, chapter: string) => entry<Lens>(files, "lens:bridge:" + chapter, java.lens)
export const pictures = (files: AiFiles, chapter: string) => entry<Pictures>(files, "picture:" + chapter, java.pictures)
export const simulate = (files: AiFiles, chapter: string, values: Record<string, number>, points = 61) => JSON.parse(java.simulate(item(files, "picture:" + chapter), JSON.stringify(values), points)) as SimNow
export const updated = (files: AiFiles, chapter: string) => entry<Updated>(files, "updated:" + chapter, java.updated)
export const recall = (files: AiFiles, chapter: string) => files.assist["recall:" + chapter]?.state !== "done" ? undefined : entry<Recall>(files, "recall:" + chapter, java.recall)

export interface Export {
	title: string
	author: string
	file: string
	/** yyyy-MM-dd */
	date: string
	/** The chapters with the names the screens give them. */
	chapters: [key: string, title: string][]
	/** The names of the kinds of passages. */
	names: Record<string, string>
	/** Pages count from 1 here; order is the place on the page, 0 to 1. */
	marks: { page: number, order: number, quote: string, note: string, color: string, kind: string }[]
	bookmarks: [page: number, text: string][]
}
/** The book's notes and AI results as one Markdown file, as the phone writes it; undefined when there is nothing. */
export const markdown = (files: AiFiles, at: Place, book: Export) =>
	java.markdown(JSON.stringify({ ...book, pages: at.pages, page: at.page, toc: JSON.parse(tocOf(at)) }), files.ai, item(files, "skeleton:book"), files.study, hasMap(files) ? files.map : "") || undefined
