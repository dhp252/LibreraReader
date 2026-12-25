// Which pages are shown, where they stand and what is got ready first: plain arithmetic, no browser.
import type { Box, DrawAsk, OverlayAsk, PageWordsOut } from "../engine/api"
import { luminance, usualStyle, type BookStyle } from "../engine/style"
import { runningText } from "../engine/words"
import { paperOf, type Settings } from "../state/settings"
import type { Chapter, Mark, Passage } from "../types"

/** Everything that decides how the pages look. The same values mean the same pictures. */
export interface Look {
	cols: 1 | 2
	scroll: boolean
	/** Room for one page, CSS pixels; a flowing book is laid out to it. */
	width: number
	height: number
	/** The widest a page could be here, whatever was chosen. */
	room: number
	/** From the left edge of the page area to the first page. Whole pixels, or the letters blur. */
	left: number
	top: number
	dpr: number
	style: BookStyle
	ask: Omit<DrawAsk, "page">
	/** Dark pages: marks are laid over them thinly instead of being multiplied in. */
	dark: boolean
	/** Fixed pages in the colours they were printed in, which may be another white than the paper around them. */
	printed: boolean
	quotes: boolean
}

export const GAP = 56
/** Below this many CSS pixels two columns are too narrow to read. */
export const TWO = 900

export const isDark = (s: Settings) => luminance(paperOf(s).paper) < 0.4

export function lookOf(width: number, height: number, s: Settings, flow: boolean, dpr: number): Look {
	const scroll = s.mode === "scroll", cols = s.mode === "two" && width >= TWO ? 2 : 1, narrow = width < 600, low = height < 400
	// beside fixed pages there is room for the bar of the pen
	const side = narrow ? 24 : flow ? 40 : 48, top = low ? 16 : narrow ? 20 : 36, below = low ? 32 : 44, { paper, ink, link } = paperOf(s), dark = isDark(s), printed = !flow && !s.tint && !dark
	// fixed pages take the room there is; one below the other they would grow without end on a wide screen
	const widest = flow ? s.width : scroll ? s.width * 1.5 : Infinity
	const room = Math.floor((width - 2 * side - (cols - 1) * GAP) / cols), w = Math.max(120, Math.floor(Math.min(widest, room)))
	const h = Math.max(160, Math.floor(height) - (scroll ? 160 : top + below))
	return {
		cols, scroll, width: w, height: h, room, top, dpr, dark, printed, quotes: s.quotes,
		left: Math.max(0, Math.floor((width - cols * w - (cols - 1) * GAP) / 2)),
		style: { ...usualStyle, size: s.size, line: s.line, align: s.align, font: s.font, publisher: s.publisher, paper, ink, link },
		ask: {
			width: Math.round(w * dpr), height: Math.round(h * dpr), fit: scroll && !flow ? "width" : "box",
			...(!flow && { crop: s.crop, dropHeaders: s.dropHeaders, ...(!printed && { paper, ink }) }),
		},
	}
}

/** Two looks with the same key need no new layout; a fixed book never needs one. */
export const layoutKey = (l: Look, flow: boolean) => flow ? JSON.stringify([l.width, l.height, l.style]) : "fixed"

/** The first page of the pair a page belongs to: 0, 2, 4... so pages never change sides. */
export const firstOf = (page: number, cols: number) => page - page % cols
export const spread = (page: number, cols: number, pages: number) =>
	Array.from({ length: cols }, (_, i) => firstOf(page, cols) + i).filter(p => p >= 0 && p < pages)

/** The pages to have ready, the most urgent first: those shown, where the reader is heading, the way back, one further. */
export const near = (page: number, cols: number, pages: number, way: 1 | -1 = 1) =>
	[0, way, -way, 2 * way].flatMap(by => {
		const first = firstOf(page, cols) + by * cols
		return first < 0 ? [] : spread(first, cols, pages)
	})

export type Step = "picture" | "words" | "over"
/** What to get next: first all of what is shown, then the pictures of the others, then what lies over those. */
export function nextStep(want: number[], shown: number, has: (page: number, step: Step) => boolean): { page: number, step: Step } | undefined {
	const on = want.slice(0, shown), off = want.slice(shown)
	const look = (pages: number[], steps: Step[]) => {
		for (const step of steps)
			for (const page of pages)
				if (!has(page, step))
					return { page, step }
		return undefined
	}
	return look(on, ["picture", "over", "words"]) ?? look(off, ["picture"]) ?? look(off, ["over"])
}

/** What a click or tap at x means: the outer quarters turn, the middle is for the bars. */
export const actionAt = (x: number, width: number): 1 | -1 | "bars" => x < width / 4 ? -1 : x > width * 3 / 4 ? 1 : "bars"

export interface Wheel { sum: number, last: number, at: number, turned?: number }
export const stillWheel: Wheel = { sum: 0, last: 0, at: -Infinity }
/**
 * One page a notch. A touchpad sends a long tail of ever smaller steps after the fingers left it;
 * those turn nothing, while the even steps of a wheel turn on, at most five pages a second.
 */
export function wheel(w: Wheel, delta: number, now: number): [Wheel, -1 | 0 | 1] {
	const fresh = now - w.at > 200 || delta * w.last < 0, sum = fresh ? delta : w.sum + delta, before = fresh ? undefined : w.turned
	const turn = before == null ? Math.abs(sum) >= 30 : now - before >= 200 && Math.abs(delta) >= Math.max(50, Math.abs(w.last))
	return [{ sum, last: delta, at: now, turned: turn ? now : before }, turn ? delta > 0 ? 1 : -1 : 0]
}

/** Pages one below the other: `usual` high each, apart from those known to be different. */
export function stack(pages: number, usual: number, known: ReadonlyMap<number, number>, gap: number) {
	const odd = [...known].filter(([, h]) => Math.abs(h - usual) > 0.5)
	const heightOf = (page: number) => known.get(page) ?? usual
	const top = (page: number) => page * (usual + gap) + odd.reduce((sum, [p, h]) => p < page ? sum + h - usual : sum, 0)
	return {
		top, heightOf, height: top(pages) - gap,
		/** The page at y, the nearest one when y is outside. */
		at(y: number) {
			let lo = 0, hi = pages - 1
			while (lo < hi) {
				const mid = (lo + hi + 1) >> 1
				if (top(mid) <= y)
					lo = mid
				else
					hi = mid - 1
			}
			return lo
		},
	}
}

/** Where a box of the page lies on the part of the page that is shown, as CSS; undefined if it was cut off. */
export function place([l, t, r, b]: Box, [x0, y0, x1, y1]: Box) {
	if (r <= x0 || l >= x1 || b <= y0 || t >= y1)
		return
	const share = (v: number, of: number) => (v / of * 100).toFixed(3) + "%", w = x1 - x0, h = y1 - y0
	return { left: share(l - x0, w), top: share(t - y0, h), width: share(r - l, w), height: share(b - t, h) }
}

/** A pen line as the points of a polyline. */
export const polyline = (p: number[], width: number, height: number, left = 0, top = 0) => p.map((v, i) => +(i % 2 ? top + v * height : left + v * width).toFixed(2)).join(" ")

/** Boxes (left, top, right, bottom, again and again) as one path, so that lines that touch are not coloured twice. */
export function path(boxes: number[], width: number, height: number, part: (t: number, b: number) => [number, number] = (t, b) => [t, b]) {
	let d = ""
	for (let i = 0; i + 3 < boxes.length; i += 4) {
		const [t, b] = part(boxes[i + 1] * height, boxes[i + 3] * height), n = (v: number) => +v.toFixed(2)
		d += `M${n(boxes[i] * width)} ${n(t)}H${n(boxes[i + 2] * width)}V${n(b)}H${n(boxes[i] * width)}Z`
	}
	return d
}
const thick = (t: number, b: number) => Math.max(1.5, (b - t) * 0.09)
export const underline = (t: number, b: number): [number, number] => [b - thick(t, b), b]
export const strike = (t: number, b: number): [number, number] => [(t + b - thick(t, b)) / 2, (t + b + thick(t, b)) / 2]

export const chapterAt = (chapters: Chapter[], page: number) => chapters.findLast(c => c.from <= page && page < c.to)

/** The phone's colours for why a passage was marked (AiCategory). Yellow is not among them: it is the reader's own. */
export const CATEGORIES = { main: "#FF6666", evidence: "#2EA8E5", concept: "#A28AE5", caveat: "#F19837", apply: "#5FB236", example: "#AAAAAA" }
/** Stands for the category of the words an AI result led to; they are coloured like the hit of a search. */
export const LED = "led"
export type Category = keyof typeof CATEGORIES
export const categoryOf = ({ category = "" }: Passage) => (Object.keys(CATEGORIES) as Category[]).find(k => k === category.trim().toLowerCase())

/**
 * The bars beside a paragraph, from the boxes of its lines: one a column, a new one where a line
 * goes up (AiHighlights.bars). They may stand left of the page, which has no margin of its own here.
 */
export function bars(lines: number[]): number[] {
	const out: Box[] = []
	for (let i = 0; i + 3 < lines.length; i += 4) {
		const [l, t, , b] = lines.slice(i, i + 4)
		if (!i || t < lines[i - 3])
			out.push([l, t, l, b])
		const bar = out.at(-1)!
		bar[0] = Math.min(bar[0], l)
		bar[3] = Math.max(bar[3], b)
	}
	return out.flatMap(([l, t, , b]) => [l - .02, t, l - .014, b])
}
/** Marks that can stand on a page: all of this copy, and those not looked for yet. The core skips those far away. */
export const marksOn = (marks: { mark: Mark, page?: number }[]) => marks.filter(m => m.page !== -1).map(m => m.mark)

export const nothing = (ask: OverlayAsk) => !ask.marks?.length && !ask.quotes?.length && !ask.find

/** The text of a page for a screen reader, one string a paragraph. */
export function paragraphs({ words, lines, blocks }: Pick<PageWordsOut, "words" | "lines" | "blocks">) {
	const out: string[] = []
	for (let i = 0, j = 0; i < words.length; i = j) {
		while (j < words.length && blocks[j] === blocks[i])
			j++
		out.push(runningText(words.slice(i, j), lines.subarray(i, j)))
	}
	return out
}

/** The address a link of a book may open, or undefined: a book may hold any kind of link. */
export const safeLink = (uri: string) => ["http:", "https:", "mailto:"].includes(URL.parse(uri)?.protocol ?? "") ? uri : undefined
/** What words are marked with here: the first four of the phone. */
export const MARKS = { yellow: "#ffd400", red: "#ff6666", green: "#5fb236", blue: "#2ea8e5" }
export const INKS = { blue: "#1c3faa", red: "#b3261e", black: "#1c211d", yellow: "#ffd400" }
/** The colour of a mark, if it is one. */
export const colour = (text: string) => /^#[0-9a-f]{6}$/i.test(text) ? text : "#FFD400"
/** The colour of a drawing: lighter on dark paper, where the pen's blue and black would not be seen. */
export const inkColour = (text: string, dark: boolean) => dark ? `color-mix(in srgb, ${colour(text)}, #ffffff 45%)` : colour(text)
