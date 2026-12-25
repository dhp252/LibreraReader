// The chapters that a tool can be opened for: those of this copy, then those that only a result knows.
import { stored, type Row } from "../../core/tools"
import type { AiBook, AiFiles, Chapter } from "../../types"
import { chapterTitle } from "../panels/parts"

/** The whole book, in the summaries. */
export const BOOK = "@book"
export interface About { key: string, title: string, chapter?: Chapter }

const PREFIX = /^(?:zoom|xray|lens:bridge|picture|updated|recall):(.+)$/s

export function chaptersOf(ai: AiBook | null, files: AiFiles, chapters: Chapter[]): About[] {
	const list = new Map<string, About>(chapters.map(c => [c.key, { key: c.key, title: chapterTitle(c), chapter: c }]))
	const add = (key: string, title?: unknown) => list.has(key) || key === BOOK || list.set(key, { key, title: typeof title === "string" && title.trim() || key.replace(/#\d+$/, "") })
	ai?.summaries.forEach(s => s.text && add(s.key, s.title))
	ai?.highlights.forEach(h => h.quotes.length && add(h.key, h.title))
	for (const [name, item] of Object.entries(files.assist)) {
		const key = PREFIX.exec(name)?.[1]
		if (key)
			add(key, item.title)
	}
	const order = ai?.chapterKeys ?? [], at = ({ key }: About) => order.indexOf(key) + 1 || Infinity, own = [...list.values()].filter(c => c.chapter), others = [...list.values()].filter(c => !c.chapter)
	return [...own, ...others.sort((a, b) => at(a) === at(b) ? 0 : at(a) - at(b))]
}

/** Which of these a tool has a result for. */
export const madeFor = (files: AiFiles, row: Row, list: About[]) => stored(files, list.map(c => c.key))[row] ?? []
