// The words of a page with their boxes, cut as the phone cuts them: at blanks and at line ends.
import type { StructuredText } from "./lib/mupdf.js"

export interface PageText {
	words: string[]
	/** left, top, right, bottom of each word as shares of the page. */
	boxes: Float32Array
	/** Line number of each word. */
	lines: Int32Array
	/** Text block (paragraph) of each word. */
	blocks: Int32Array
}

export function pageText(st: StructuredText, [x0, y0, x1, y1]: [number, number, number, number]): PageText {
	const words: string[] = [], boxes: number[] = [], lines: number[] = [], blocks: number[] = []
	const w = x1 - x0 || 1, h = y1 - y0 || 1
	let line = -1, block = 0, word = "", l = 0, t = 0, r = 0, b = 0
	const end = () => {
		if (!word)
			return
		words.push(word)
		boxes.push(share((l - x0) / w), share((t - y0) / h), share((r - x0) / w), share((b - y0) / h))
		lines.push(line)
		blocks.push(block)
		word = ""
	}
	st.letters(n => {
		end()
		line++
		block = n
	}, (code, a0, b0, a1, b1) => {
		const c = String.fromCodePoint(code >= 0 && code <= 0x10ffff ? code : 0xfffd)
		if (/\s/.test(c))
			return end()
		if (!word) {
			l = a0
			t = b0
			r = a1
			b = b1
		} else {
			l = Math.min(l, a0)
			t = Math.min(t, b0)
			r = Math.max(r, a1)
			b = Math.max(b, b1)
		}
		word += c
	})
	end()
	return { words, boxes: Float32Array.from(boxes), lines: Int32Array.from(lines), blocks: Int32Array.from(blocks) }
}

/** The text inside each box, letter by letter: the sign of a note often hangs on a word ("mill12"). */
export function textIn(st: StructuredText, boxes: [number, number, number, number][]): string[] {
	const out = boxes.map(() => "")
	st.letters(() => out.forEach((s, i) => s && (out[i] = s + " ")), (code, x0, y0, x1, y1) => {
		const x = (x0 + x1) / 2, y = (y0 + y1) / 2
		boxes.forEach(([l, t, r, b], i) => {
			if (x >= l && x <= r && y >= t && y <= b)
				out[i] += String.fromCodePoint(code >= 0 && code <= 0x10ffff ? code : 0xfffd)
		})
	})
	return out.map(s => s.replace(/\s+/g, " ").trim())
}

const share = (v: number) => v < 0 ? 0 : v > 1 ? 1 : v

/**
 * One box a line around words first to last: left, top, right, bottom, again and again. Where the
 * blanks of a line are wide the engine takes it for several; those are put together again.
 */
export function lineBoxes(t: PageText, first: number, last: number): number[] {
	const out: number[] = []
	for (let i = first; i <= last && i < t.words.length; i++) {
		const [l, tp, r, b] = t.boxes.subarray(i * 4, i * 4 + 4), [l0, t0, r0, b0] = out.slice(-4)
		const on = i > first && (t.lines[i] === t.lines[i - 1]
			|| t.blocks[i] === t.blocks[i - 1] && l > l0 && Math.min(b, b0) - Math.max(tp, t0) > Math.min(b - tp, b0 - t0) / 2)
		if (on)
			out.splice(-4, 4, Math.min(l0, l), Math.min(t0, tp), Math.max(r0, r), Math.max(b0, b))
		else
			out.push(l, tp, r, b)
	}
	return out
}

/** The words as running text: a word cut at a line end is put together again. */
export function runningText(words: string[], lines: ArrayLike<number>): string {
	let out = ""
	words.forEach((w, i) => {
		const cut = i + 1 < words.length && lines[i + 1] !== lines[i] && /[\p{L}][-\u00AD\u2010]$/u.test(w) && /^\p{Ll}/u.test(words[i + 1])
		out += cut ? w.slice(0, -1) : w + (i + 1 < words.length ? " " : "")
	})
	return out.replaceAll("\u00AD", "")
}

/** For searching: lower case, no accents, no punctuation, single blanks; đ counts as d. */
export function fold(text: string): string {
	return text.normalize("NFKD").replace(/[^\p{L}\p{Nd}\s]+/gu, "").toLowerCase().replaceAll("đ", "d").replace(/\s+/g, " ").trim()
}
