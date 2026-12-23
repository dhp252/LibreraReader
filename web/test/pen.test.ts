import { beforeEach, describe, expect, it, vi } from "vitest"
import { usualStyle } from "../src/engine/style"
import { listen } from "../src/reader/PenBar"
import { lookOf } from "../src/reader/pages"
import { inHand, inkOf, met, nearInk, thin, type Dot, type Tool } from "../src/reader/pen"
import type { Session } from "../src/reader/session"
import type { Standing } from "../src/reader/spot"
import { setSettings, usual } from "../src/state/settings"
import type { Mark } from "../src/types"
import { openBook } from "./engine"

const size = (): [number, number] => [600, 800]

describe("a stroke", () => {
	const dots = (page: number, press: number, xs: number[]): Dot[] => xs.map(x => ({ page, x, y: .5, press }))
	it("is cut where the page or the pressure changes, without a gap on a page", () => {
		const ink = inkOf([...dots(3, .1, [0, .1, .2, .3]), ...dots(3, .5, [.4, .5, .6, .7]), ...dots(-1, .5, [0]), ...dots(4, .9, [.1, .2, .3, .4])], size, 9)
		expect(ink.map(l => [l.pg, +l.w.toFixed(4), l.p.filter((_, i) => i % 2 === 0)])).toEqual([[3, .009, [0, .1, .2, .3, .4]], [3, .015, [.4, .5, .6, .7]], [4, .024, [.1, .2, .3, .4]]])
	})
	it("leaves nothing on a page it only touched", () => expect(inkOf([...dots(1, .5, [.9, 1]), ...dots(2, .5, [0])], size, 3).map(l => l.pg)).toEqual([1]))
	it("keeps its shape with far fewer points", () => {
		const points = (n: number, at: (i: number) => [number, number]) => Array.from({ length: n }, (_, i) => at(i)).flat()
		expect(thin(points(200, i => [i / 200, i / 400]), size())).toHaveLength(4)
		const ring = points(721, i => [.5 + Math.cos(i * Math.PI / 360) / 6, .5 + Math.sin(i * Math.PI / 360) / 8]), kept = thin(ring, size()) // 100 points wide, back where it began
		expect(kept.length / 2).toBeLessThan(80)
		const mark = [{ mark: {} as Mark, boxes: [], ink: [{ pg: 0, w: 0, p: kept.map(v => v * 40) }] }] // 8 px are a fifth of a point then
		for (let i = 0; i < ring.length; i += 2)
			expect(met(mark, { x: ring[i] * 40, y: ring[i + 1] * 40, width: 600, height: 800 })).toHaveLength(1)
	})
})

it("a tap belongs to a stroke when it is near the box around it, on the same page", () => {
	const ink = [{ pg: 2, w: .01, p: [.5, .5, .6, .4] }], at = (x: number, y: number, page = 2) => nearInk(ink, { page, x: x / 600, y: y / 800, width: 600, height: 800 })
	expect([at(305, 325), at(242, 340), at(418, 458), at(238, 340), at(330, 462), at(305, 325, 1)]).toEqual([true, true, true, false, false, false])
})

it("beside a fixed page there is room for the bar of the pen, but for a narrow one", () =>
	expect([600, 768, 1280].map(width => lookOf(width, 900, { ...usual, mode: "scroll" }, false, 1).left >= 48).concat(lookOf(599, 900, usual, false, 1).left >= 48)).toEqual([true, true, true, false]))

it("the engine tells how large a page is in points, however it is drawn", async () => {
	const { book } = await openBook(new TextEncoder().encode("%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 300 400]>>endobj\ntrailer<</Root 1 0 R>>"), "a.pdf")
	book.layout({ width: 0, height: 0, style: usualStyle })
	expect(book.draw({ page: 0, width: 60, height: 90 }).points).toEqual([300, 400])
})

it("erases with the other end, and swaps pen and highlighter with the button at the side", () => {
	const by = (tool: Tool, button: number, buttons: number, swaps = true) => inHand(tool, { button, buttons }, swaps)
	expect([by("pen", 0, 1), by("strike", 5, 32), by("pen", 2, 2), by("highlight", 2, 2), by("underline", 2, 2), by("pen", 2, 2, false)]).toEqual(["pen", "eraser", "highlight", "pen", "underline", "pen"])
})

it("the eraser takes a drawing near its line and words it is on, not all inside a loop", () => {
	const marks: Standing[] = [{ mark: { id: "loop" } as Mark, boxes: [], ink: [{ w: .01, p: [.1, .1, .9, .1, .9, .9, .1, .9] }] }, { mark: { id: "words" } as Mark, boxes: [.2, .2, .4, .22, .2, .23, .3, .25] }]
	const at = (x: number, y: number) => met(marks, { x: x / 600, y: y / 800, width: 600, height: 800 }).map(m => m.mark.id)
	expect([at(300, 91), at(300, 93), at(300, 400), at(150, 190), at(230, 190), at(60, 400)]).toEqual([["loop"], [], [], ["words"], [], []])
})

describe("hands on the page", () => {
	let tool: Tool, open: boolean, told: string[], clicks: number, stage: EventTarget, selection: object | undefined, left: number
	class Pointer extends Event {
		constructor(type: string, more: object) {
			super(type, { bubbles: true, cancelable: true })
			for (const [k, value] of Object.entries({ button: 0, buttons: 1, pressure: .5, pointerId: 1, ...more }))
				Object.defineProperty(this, k, { value })
		}
	}
	beforeEach(() => {
		tool = "pen"
		open = false
		told = []
		clicks = left = 0
		selection = undefined
		setSettings({ fingers: true })
		vi.stubGlobal("MouseEvent", Pointer)
		vi.stubGlobal("PointerEvent", Pointer)
		vi.stubGlobal("document", { activeElement: { blur: () => left++ }, createElementNS: () => ({ setAttribute() {} }) })
		// one page of 600 x 800 at the corner of the window, with two words
		const sheet = { dataset: { page: "0" }, closest: () => null, getBoundingClientRect: () => ({ left: 0, top: 0, right: 600, bottom: 800, width: 600, height: 800 }) }
		stage = Object.assign(new EventTarget(), { clientWidth: 600, querySelectorAll: () => [sheet], closest: () => stage, setPointerCapture() {}, setAttribute() {}, removeAttribute() {} })
		const leaf = { picture: { view: [0, 0, 1, 1], points: [600, 800] }, words: { boxes: Float32Array.of(.1, .1, .2, .12, .3, .1, .4, .12) } }
		const say = (what: string) => (...more: unknown[]) => void told.push([what, ...more.map(m => JSON.stringify(m))].join(" "))
		const session = { get: () => ({ view: { leaves: { get: () => leaf }, look: { dark: false } }, marks: [], selection }), draw: (ink: Mark["ink"]) => say("draw")(ink![0].p.length / 2), select: say("select"), mark: say("mark") }
		stage.addEventListener("click", () => clicks++)
		stage.addEventListener("pointercancel", () => told.push("let go"))
		listen(stage as HTMLElement, { style: {}, replaceChildren() {} } as never, session as unknown as Session, () => ({ tool, open, setOpen: on => void (open = on), onNote: say("note") }))
	})
	/** Whether the pages were kept from it. */
	const send = (type: string, x: number, y: number, at: number, more: object = {}) => {
		const e = new Pointer(type, { pointerType: "pen", clientX: x, clientY: y, timeStamp: at, ...more })
		stage.dispatchEvent(e)
		return e.defaultPrevented
	}
	const stroke = (at: number, points: [number, number][], more: object = {}) => {
		const kept = send("pointerdown", ...points[0], at, more)
		points.forEach(p => send("pointermove", ...p, at, more))
		send("pointerup", ...points.at(-1)!, at, more)
		return kept
	}

	it("a pen draws and opens the bar, but its tap is a click; just after a stroke it is a dot", () => {
		stroke(5000, [[300, 300]])
		expect([told, clicks, open]).toEqual([[], 1, false])
		stroke(6000, [[300, 300], [310, 320], [330, 310]])
		stroke(6500, [[300, 290]])
		expect([told, clicks, open]).toEqual([["draw 3", "draw 2"], 1, true])
		stroke(8000, [[300, 290]])
		expect([told.length, clicks]).toEqual([2, 2])
	})
	it("takes a tap for a dot only near the stroke, and not one after the other", () => {
		stroke(6000, [[300, 300], [310, 320], [330, 310]])
		stroke(6300, [[500, 310]])
		expect([told, clicks]).toEqual([["draw 3"], 1])
		stroke(6900, [[340, 312]])
		stroke(7100, [[340, 312]])
		expect([told, clicks]).toEqual([["draw 3", "draw 2"], 2])
	})
	it("only lets go of words selected with a tap beside them, but not of those just marked", () => {
		selection = {}
		stroke(5000, [[300, 300]])
		selection = { made: {} }
		stroke(6000, [[300, 300]])
		expect([told, clicks]).toEqual([["select", "select"], 1])
	})
	it("takes the keys away from a field when it is laid on the page, and leaves the scroll bar alone", () => {
		open = true
		stroke(5000, [[300, 300], [320, 320]], { pointerType: "mouse" })
		expect([left, stroke(6000, [[605, 300], [605, 400]], { pointerType: "mouse", offsetX: 605 }), told]).toEqual([1, false, ["draw 2"]])
	})
	it("leaves the mouse and fingers to the pages while the bar is closed", () => {
		expect(["mouse", "touch"].map(pointerType => stroke(5000, [[300, 300], [320, 320]], { pointerType }))).toEqual([false, false])
		open = true
		expect(["mouse", "touch"].map(pointerType => stroke(6000, [[300, 300], [320, 320]], { pointerType }))).toEqual([true, false])
		setSettings({ fingers: false })
		expect(stroke(7000, [[300, 300], [320, 320]], { pointerType: "touch" })).toBe(true)
		expect(told).toEqual(["draw 2", "draw 2"])
	})
	it("takes a touch near the pen for the palm, holds the page still under both, and makes it let go of a finger", () => {
		const palm = (at: number) => [send("pointerdown", 500, 700, at, { pointerType: "touch", pointerId: 2 }), send("touchstart", 500, 700, at)]
		send("pointermove", 300, 300, 5000, { buttons: 0 }) // it only comes near
		expect([palm(5200), palm(5300)]).toEqual([[true, true], [false, false]])
		expect([send("pointerdown", 300, 300, 6000), send("touchstart", 300, 300, 6000), palm(9000)]).toEqual([true, true, [true, true]])
		expect(told).toEqual(["let go"])
	})
	it("marks the words under the highlighter, and says so where there are none", () => {
		tool = "highlight"
		stroke(5000, [[230, 88], [120, 88], [50, 88]])
		const both = JSON.stringify({ from: { page: 0, word: 0 }, to: { page: 0, word: 1 } })
		expect(told.splice(0)).toEqual([`select ${both}`, `select ${both}`, 'mark "highlight" "#ffd400"'])
		stroke(6000, [[300, 500], [400, 500]])
		expect(told.splice(0)).toEqual([expect.stringContaining('"word":-1'), 'mark "highlight" "#ffd400"'])
		tool = "note"
		stroke(7000, [[60, 88], [120, 88]])
		expect(told.at(-1)).toBe("note")
	})
})
