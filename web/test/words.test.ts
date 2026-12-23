// The rules of selecting by hand: which pointer counts, which click, and which words can be reached.
import { beforeEach, describe, expect, it, vi } from "vitest"
import type { Range } from "../src/engine/api"
import type { Session } from "../src/reader/session"

// the messages are of the kit, which asks the data side for covers
vi.mock("../src/sync", () => ({ createData: () => ({ subscribe: () => () => {}, get: () => ({}) }) }))
const { beside, stretch, wordAt } = await import("../src/reader/spot")
const { selecting } = await import("../src/reader/words")

const w = (page: number, word: number) => ({ page, word })

it("goes on over words that are cut off or in the same line, and stays where there is no other", () => {
	const count = (page: number) => [3, 4][page], end = (to: Range["to"], by: 1 | -1, skip: (w: Range["to"]) => boolean) => stretch({ from: w(0, 0), to }, by, count, skip).to
	expect([end(w(0, 1), 1, a => a.page === 0 || !a.word), end(w(1, 1), 1, a => a.word > 1), end(w(1, 1), -1, a => a.page === 1 || a.word > 1)]).toEqual([w(1, 1), w(1, 1), w(0, 1)])
})
it("finds no word on an edge of the page that was cut off", () => {
	const words = { boxes: Float32Array.of(.1, .02, .2, .04, .1, .2, .2, .22) }, at = { x: .1, y: .06, width: 600, height: 800 }
	expect([wordAt(words, at), wordAt(words, at, Infinity, [0, .05, 1, 1]), wordAt(words, at, 12, [0, .05, 1, 1])]).toEqual([0, 1, undefined])
})
it("a card stands beside all lines of a mark while it has room there", () => {
	vi.stubGlobal("DOMRect", class { constructor(public left: number, public top: number, public width: number, public height: number) {} })
	const line = (top: number, left: number) => ({ left, top, right: 500, bottom: top + 20 }), lines = [line(200, 300), line(230, 100)]
	expect(beside(lines, lines[0], 800)).toEqual({ left: 100, top: 200, width: 400, height: 50 })
	expect(beside(lines, lines[0], 500)).toEqual({ left: 300, top: 200, width: 200, height: 20 })
})

describe("hands on the page", () => {
	let on: Record<string, (e: object) => void>, state: { selection?: Range, view: { shown: number[], [k: string]: unknown }, opened: { flow: boolean } }, told: string[], under: string
	const rect = (left: number, top: number, right: number, bottom: number) => ({ left, top, right, bottom, width: right - left, height: bottom - top })
	const session = {
		get: () => state, select: (selection?: Range) => void (state = { ...state, selection }),
		mark: () => void told.push("mark " + JSON.stringify([state.selection!.from.word, state.selection!.to.word])), removeMark: (id: string) => void told.push("erase " + id),
	}
	beforeEach(() => {
		on = {}
		told = []
		under = ".paged"
		// one page of 600 x 800 with three words in a line, the first one marked
		const sheet = { dataset: { page: "0" }, closest: () => null, getBoundingClientRect: () => rect(0, 0, 600, 800) }
		const page = { clientWidth: 600, setPointerCapture() {}, dispatchEvent: (e: { type: string, pointerId: number }) => (told.push("let go " + e.pointerId), on[e.type](e)) }
		const stage = {
			addEventListener: (type: string, f: (e: object) => void) => void (on[type] = f), getBoundingClientRect: () => rect(0, 0, 600, 800), removeAttribute() {}, toggleAttribute() {},
			querySelectorAll: () => [sheet], querySelector: (s: string) => s === ".scroller" ? null : s.startsWith("[data-page") ? s.includes(`"0"`) ? sheet : null : page,
		}
		const words = { words: ["a", "b", "c"], boxes: Float32Array.of(.1, .1, .2, .12, .3, .1, .4, .12, .5, .1, .6, .12), lines: Int32Array.of(0, 0, 0), blocks: Int32Array.of(0, 0, 0) }
		const over = { marks: [{ id: "first", boxes: [.1, .1, .2, .12] }] }, leaf = { picture: { view: [0, 0, 1, 1] }, words, over }
		state = { view: { shown: [0], look: { scroll: false }, laid: {}, leaves: { get: () => leaf } }, opened: { flow: true }, ...{ marks: [{ mark: { id: "first" } }] } }
		vi.stubGlobal("document", { querySelector: (s: string) => ({ getBoundingClientRect: () => s === ".reader-head" ? rect(0, 0, 600, 0) : rect(0, 800, 600, 860) }) })
		vi.stubGlobal("visualViewport", { offsetLeft: 0, offsetTop: 0, width: 600, height: 860, scale: 1 })
		vi.stubGlobal("requestAnimationFrame", () => 0)
		vi.stubGlobal("cancelAnimationFrame", () => {})
		vi.stubGlobal("PointerEvent", class { constructor(public type: string, more: object) { Object.assign(this, more) } })
		selecting(stage as never, session as unknown as Session, ({ range }) => range && told.push("bar"))
		const target = { closest: (s: string) => s.split(", ").includes(under) ? page : null }
		send = (type, x, y, more = {}) => {
			let kept = false
			const stop = () => void (kept = true)
			on[type]({ type, target, clientX: x, clientY: y, pointerType: "mouse", pointerId: 1, isPrimary: true, button: 0, buttons: 1, timeStamp: 5000, detail: 1, isTrusted: true, cancelable: true, preventDefault: stop, stopPropagation: stop, ...more })
			return kept
		}
	})
	/** Whether the pages were kept from it. */
	let send: (type: string, x: number, y: number, more?: object) => boolean
	const drag = (points: [number, number][], more: object = {}) => {
		send("pointerdown", ...points[0], more)
		points.slice(1).forEach(p => send("pointermove", ...p, more))
		send("pointerup", ...points.at(-1)!, { ...more, buttons: 0 })
	}
	const chosen = () => state.selection && [state.selection.from.word, state.selection.to.word], pen = { pointerType: "pen", pointerId: 7 }, hand = { pointerType: "touch", pointerId: 3 }

	it("a mouse may begin far beside the words, and its drag is no click, also where there are none", () => {
		drag([[5, 300], [250, 90]])
		expect([chosen(), send("click", 250, 90), told, chosen()]).toEqual([[0, 1], true, ["bar"], [0, 1]])
		session.select()
		state.view.leaves = { get: () => ({ picture: { view: [0, 0, 1, 1] } }) }
		drag([[5, 300], [250, 90]])
		expect([chosen(), send("click", 250, 90), send("click", 250, 90)]).toEqual([undefined, true, false])
	})
	it("only a click beside the words lets go of them; those out of sight do not hold it up, and a third one keeps them", () => {
		drag([[70, 90], [250, 90]])
		send("click", 250, 90)
		under = ".pen-bar"
		expect([send("click", 10, 400), chosen()]).toEqual([false, [0, 1]])
		under = ".paged"
		expect([send("click", 10, 400, { detail: 3 }), chosen(), send("click", 10, 400), chosen()]).toEqual([true, [0, 1], true, undefined])
		session.select({ from: w(4, 0), to: w(4, 1) })
		expect([send("click", 10, 400), chosen()]).toEqual([false, undefined])
	})
	it("lets go when the page the drag began on was turned away", () => {
		send("pointerdown", 70, 90)
		send("pointermove", 90, 90)
		session.select()
		state.view.shown = [400]
		send("pointermove", 250, 90)
		send("pointerup", 250, 90)
		expect([chosen(), told, send("click", 250, 90)]).toEqual([undefined, [], true])
	})
	it("takes a touch near the pen for the hand, and makes the page let go of a finger that was there before", () => {
		send("pointerdown", 500, 500, hand)
		send("pointerdown", 70, 90, pen)
		send("pointermove", 90, 90, pen)
		expect([send("pointerdown", 500, 600, { ...hand, pointerId: 4 }), send("touchstart", 500, 600)]).toEqual([true, true])
		send("pointermove", 250, 90, pen)
		send("pointerup", 250, 90, pen)
		expect([told, send("click", 250, 90)]).toEqual([["let go 3", "mark [0,1]"], true])
		send("pointerup", 500, 500, hand)
		expect(send("click", 500, 500)).toBe(true)
		expect([5200, 5300].map(timeStamp => send("pointerdown", 500, 500, { ...hand, timeStamp }))).toEqual([true, false])
	})
	it("the button at the side of the pen marks, its other end erases, and on fixed pages it does neither", () => {
		drag([[190, 90], [250, 90], [320, 90]], { ...pen, button: 2, buttons: 2 })
		drag([[500, 500], [70, 90], [80, 300]], { ...pen, button: 5, buttons: 32 })
		state.opened = { flow: false }
		drag([[190, 90], [250, 90], [320, 90]], pen)
		expect(told).toEqual(["mark [1,2]", "erase first"])
	})
	it("a click the pen sends itself follows no drag heard here", () => {
		drag([[70, 90], [250, 90]])
		session.select()
		expect(send("click", 10, 400, { isTrusted: false })).toBe(false)
	})
})
