// What the pen does with a fixed page: the lines a stroke leaves, and the marks the eraser meets.
// Plain arithmetic, no browser.
import { penWidths } from "../core"
import type { Mark } from "../types"
import type { Spot, Standing } from "./spot"

export type Tool = "pen" | "highlight" | "eraser" | "underline" | "strike" | "note"
export type Ink = NonNullable<Mark["ink"]>
/** A point of a stroke as shares of its page, and how hard it was pressed (0..1). Page -1: beside the pages. */
export interface Dot { page: number, x: number, y: number, press: number }

/** Thin, usual and thick lines in points of the page, 1/72 inch; the phone has the thick one. */
export const WIDTHS = [1.5, 3, 9]

/** The tool a pen touches the page with: its other end erases, the button at its side swaps pen and highlighter. */
export function inHand(tool: Tool, { button, buttons }: Pick<PointerEvent, "button" | "buttons">, swaps: boolean): Tool {
	if (button === 5 || buttons & 32)
		return "eraser"
	return !(swaps && buttons & 2) ? tool : tool === "pen" ? "highlight" : tool === "highlight" ? "pen" : tool
}

/** A stroke as the lines a mark keeps, each on one page and of one width. `size`: width and height of a page in points. */
export function inkOf(dots: Dot[], size: (page: number) => [number, number], width: number): Ink {
	const steps = penWidths(dots.map(d => d.press)), ink: Ink = []
	for (let i = 0, j = 0; i < dots.length; i = j) {
		const { page } = dots[i]
		while (j < dots.length && dots[j].page === page && steps[j] === steps[i])
			j++
		// a line ends where the next one starts, so that there is no gap
		const line = dots.slice(i, dots[j]?.page === page ? j + 1 : j)
		if (page >= 0 && line.length > 1)
			ink.push({ pg: page, w: width * steps[i] / size(page)[0], p: line.flatMap(d => [d.x, d.y]) })
	}
	return ink
}

/** Whether a tap belongs to the stroke just written, as the dot of an i or a full stop does: at most 60 CSS pixels beside the box around it. */
export const nearInk = (ink: Ink, { page, x, y, width, height }: Omit<Spot, "off">) => ink.some(({ pg, p }) => {
	const beside = (at: number, size: number, of: number[]) => Math.max(Math.min(...of) - at, at - Math.max(...of)) * size <= 60
	return pg === page && beside(x, width, p.filter((_, i) => i % 2 === 0)) && beside(y, height, p.filter((_, i) => i % 2))
})

/** How far a point is from the line between two others. */
function gap(x: number, y: number, ax: number, ay: number, bx: number, by: number) {
	const w = bx - ax, h = by - ay, along = w || h ? Math.max(0, Math.min(1, ((x - ax) * w + (y - ay) * h) / (w * w + h * h))) : 0
	return Math.hypot(ax + along * w - x, ay + along * h - y)
}

/** Leaves out the points a line runs through anyway, to within a fifth of a point of the page. */
export function thin(p: number[], [width, height]: [number, number]): number[] {
	const at = (i: number) => [p[i * 2] * width, p[i * 2 + 1] * height] as const
	const between = (a: number, b: number): number[] => {
		let far = .2, most = 0
		for (let i = a + 1; i < b; i++) {
			const d = gap(...at(i), ...at(a), ...at(b))
			if (d > far) {
				far = d
				most = i
			}
		}
		return most ? [...between(a, most), most, ...between(most, b)] : []
	}
	const end = p.length / 2 - 1
	return [0, ...between(0, end), end].flatMap(i => [p[i * 2], p[i * 2 + 1]])
}

/** The marks an eraser takes here: drawings whose line is near, and marks whose words it is on. */
export const met = (marks: Standing[], { x, y, width, height }: Pick<Spot, "x" | "y" | "width" | "height">) => marks.filter(({ boxes, ink = [] }) =>
	boxes.some((left, i) => i % 4 === 0 && x >= left && y >= boxes[i + 1] && x <= boxes[i + 2] && y <= boxes[i + 3])
	|| ink.some(({ w, p }) => p.some((_, i) => i % 2 === 0 && i + 3 < p.length
		&& gap(x * width, y * height, p[i] * width, p[i + 1] * height, p[i + 2] * width, p[i + 3] * height) <= 8 + w * width / 2)))
