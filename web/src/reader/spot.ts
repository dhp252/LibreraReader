// From a point of the screen to a page and a word of the book, and back to what is drawn there.
import type { Overlay, PageWordsOut, Range } from "../engine/api"
import { lineBoxes, type PageText } from "../engine/words"
import type { Mark } from "../types"
import type { Leaves } from "./leaves"

export type Word = Range["from"]
/** A point of a page, as shares of the whole page, also of what was cut off. */
export interface Spot {
	page: number
	x: number
	y: number
	/** How far beside the page the point lies, CSS pixels; 0 on it. */
	off: number
	/** The whole page as it stands on the screen, CSS pixels. */
	width: number
	height: number
}

/** Where a card is to stand: beside all lines of a mark, so that they can be read; beside the one meant when all leave it no room. */
export function beside(lines: Rect[], one: Rect, height: number): DOMRect {
	const all = { left: Math.min(...lines.map(l => l.left)), top: Math.min(...lines.map(l => l.top)), right: Math.max(...lines.map(l => l.right)), bottom: Math.max(...lines.map(l => l.bottom)) }
	const { left, top, right, bottom } = Math.max(all.top, height - all.bottom) < 300 ? one : all
	return new DOMRect(left, top, right - left, bottom - top)
}

const beyond = (v: number, from: number, to: number) => Math.max(from - v, 0, v - to)

/** The nearest page on the screen that is drawn, or `only` that one. */
export function spotAt(stage: Element, leaves: Pick<Leaves, "get">, x: number, y: number, only?: number): Spot | undefined {
	let best: Spot | undefined
	for (const el of stage.querySelectorAll<HTMLElement>("[data-page]")) {
		const page = Number(el.dataset.page), view = leaves.get(page).picture?.view
		if (!view || only != null && page !== only || el.closest("[inert]"))
			continue
		const r = el.getBoundingClientRect(), off = Math.hypot(beyond(x, r.left, r.right), beyond(y, r.top, r.bottom)), [x0, y0, x1, y1] = view
		if (!best || off < best.off)
			best = { page, off, x: x0 + (x - r.left) / r.width * (x1 - x0), y: y0 + (y - r.top) / r.height * (y1 - y0), width: r.width / (x1 - x0), height: r.height / (y1 - y0) }
	}
	return best
}

export type Rect = Pick<DOMRect, "left" | "top" | "right" | "bottom">
/** Where a box of a page stands on the screen, CSS pixels; undefined when the page is not there. */
export function boxAt(stage: Element, leaves: Pick<Leaves, "get">, page: number, [l, t, r, b]: number[]): Rect | undefined {
	const el = stage.querySelector(`[data-page="${page}"]`), view = leaves.get(page).picture?.view
	if (!el || !view || b == null)
		return
	const at = el.getBoundingClientRect(), [x0, y0, x1, y1] = view, w = at.width / (x1 - x0), h = at.height / (y1 - y0)
	return { left: at.left + (l - x0) * w, top: at.top + (t - y0) * h, right: at.left + (r - x0) * w, bottom: at.top + (b - y0) * h }
}

/** Whether a word stands on `view`, the part of its page that was not cut off. */
export const isOn = ({ boxes }: Pick<PageWordsOut, "boxes">, i: number, [x0, y0, x1, y1]: number[]) => boxes[i * 4 + 2] > x0 && boxes[i * 4 + 3] > y0 && boxes[i * 4] < x1 && boxes[i * 4 + 1] < y1

/** The word at a point, or the nearest one at most `most` CSS pixels away; with `view` only one that stands there. */
export function wordAt({ boxes }: Pick<PageWordsOut, "boxes">, { x, y, width, height }: Omit<Spot, "page" | "off">, most = Infinity, view?: number[]): number | undefined {
	let best: number | undefined, least = most
	for (let i = 0; i * 4 < boxes.length; i++) {
		const [l, t, r, b] = boxes.subarray(i * 4), far = Math.hypot(beyond(x, l, r) * width, beyond(y, t, b) * height)
		if ((far < least || far === least && best == null) && (!view || isOn({ boxes }, i, view))) {
			best = i
			least = far
		}
	}
	return best
}

const before = (a: Word, b: Word) => a.page - b.page || a.word - b.word
/** From one word to another, whichever comes first in the book. */
export const range = (a: Word, b: Word): Range => before(a, b) <= 0 ? { from: a, to: b } : { from: b, to: a }

/** Moves the end of a range by a word, and on over those to `skip`, never before its start; `count`: the words of a page that is shown. */
export function stretch({ from, to }: Range, by: 1 | -1, count: (page: number) => number | undefined, skip?: (word: Word) => boolean): Range {
	let { page, word } = to, n = count(page)
	do
		for (word += by; n != null && (word < 0 || word >= n); word = by > 0 ? 0 : (n ?? 0) - 1)
			n = count(page += by)
	while (n != null && skip?.({ page, word }))
	return n == null || before({ page, word }, from) < 0 ? { from, to } : { from, to: { page, word } }
}

/** The lines of a range on a page: left, top, right, bottom, again and again. */
export const linesOf = ({ from, to }: Range, page: number, text: PageText) =>
	page < from.page || page > to.page ? [] : lineBoxes(text, page === from.page ? from.word : 0, page === to.page ? to.word : text.words.length - 1)

/** Of marks that lie on top of each other the smallest one is meant. */
export const smallest = <T extends { boxes: number[] }>(marks: T[]): T | undefined => {
	const area = ({ boxes }: T) => boxes.reduce((sum, _, i) => i % 4 ? sum : sum + (boxes[i + 2] - boxes[i]) * (boxes[i + 3] - boxes[i + 1]), 0)
	return marks.toSorted((a, b) => area(a) - area(b))[0]
}

export interface Standing { mark: Mark, boxes: number[], ink?: { w: number, p: number[] }[] }
/**
 * The marks on a page. The engine has to find those of flowing text; on fixed pages a mark says itself
 * where it is, so one just made shows before the engine was asked.
 */
export function standing(page: number, marks: { mark: Mark }[], over: Pick<Overlay, "marks"> | undefined, flow: boolean): Standing[] {
	const found = new Map(over?.marks.map(o => [o.id, o]))
	return marks.flatMap(({ mark }) => {
		const o = found.get(mark.id)
		if (flow)
			return o ? [{ mark, boxes: o.boxes }] : []
		const boxes = mark.pdf?.filter(p => p.pg === page).flatMap(p => p.r) ?? [], ink = mark.ink?.filter(s => s.pg === page)
		return boxes.length || ink?.length ? [{ mark, boxes, ink }] : []
	})
}
