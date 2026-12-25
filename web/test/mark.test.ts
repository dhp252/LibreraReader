// The rules of marking words; how it feels under a mouse, a finger and a pen is tried in a browser.
import { describe, expect, it, vi } from "vitest"
import type { Mark } from "../src/types"

// the card uses the kit, which asks the data side for covers
vi.mock("../src/sync", () => ({ createData: () => ({ subscribe: () => () => {}, get: () => ({}) }) }))
const { placed } = await import("../src/reader/panels/NotePopover")
const { keepNote } = await import("../src/reader/panels/Notes")
const { Session } = await import("../src/reader/session")
const { smallest, stretch } = await import("../src/reader/spot")
const { barAt } = await import("../src/reader/words")

const w = (page: number, word: number) => ({ page, word })
const mark = (id: string, more: Partial<Mark> = {}): Mark => ({ id, t: 1, ct: 1, k: "highlight", col: "#ffd400", ...more })

describe("words selected", () => {
	it("moves the end by a word, over empty pages and never before the start or to a page not shown", () => {
		const count = (page: number) => [undefined, 3, 0, 2][page], from = w(1, 1)
		const to = (word: { page: number, word: number }, by: 1 | -1) => stretch({ from, to: word }, by, count).to
		expect([to(w(1, 1), 1), to(w(1, 2), 1), to(w(3, 0), -1)]).toEqual([w(1, 2), w(3, 0), w(1, 2)])
		expect([to(w(3, 1), 1), to(w(1, 1), -1)]).toEqual([w(3, 1), w(1, 1)])
	})
	it("puts the bar above them, else below them and the handles, else between, and always inside", () => {
		const room = { left: 0, top: 60, right: 360, bottom: 700 }, line = (top: number, left = 100, right = 200) => ({ left, right, top, bottom: top + 20 })
		const at = (first: number, last = first, under = 0) => barAt(line(first), line(last), 184, 96, room, under)
		expect([at(300), at(100, 200), at(100, 200, 40)]).toEqual([{ left: 58, top: 196 }, { left: 58, top: 228 }, { left: 58, top: 268 }])
		expect(at(-500, 5000)).toEqual({ left: 88, top: 332 })
		expect([at(-500, 30), at(700)]).toEqual([undefined, undefined])
		expect(barAt(line(300, 340, 355), line(300, 340, 355), 184, 96, room)!.left).toBe(168)
	})
	it("means the smallest of the marks at a point", () => {
		const long = { id: "long", boxes: [0, 0, 1, .1, 0, .1, 1, .2] }, short = { id: "short", boxes: [.2, 0, .4, .1] }
		expect([smallest([long, short]), smallest([short, long]), smallest([])]).toEqual([short, short, undefined])
	})
})

describe("a note being written", () => {
	function start(...all: Mark[]) {
		const marks = new Map(all.map(m => [m.id, m])), log: unknown[] = []
		const session = {
			change: (id: string, change: Partial<Mark>, goesOn?: boolean) => {
				log.push([id, change.note, goesOn])
				return !!marks.get(id) && !!marks.set(id, { ...marks.get(id)!, ...change })
			},
			add: (made: Partial<Mark> & Pick<Mark, "k" | "col">) => {
				const now = { ...mark("new"), ...made, id: "new" + marks.size }
				marks.set(now.id, now)
				return now
			},
		}
		return { session, marks, log }
	}
	it("is kept with its mark, also when nothing of it is left", () => {
		const b = start(mark("a", { note: "old" }))
		expect([keepNote(b.session, mark("a"), "now", false), keepNote(b.session, mark("a"), "", true)]).toEqual([undefined, undefined])
		expect([b.log, b.marks.size, b.marks.get("a")!.note]).toEqual([[["a", "now", false], ["a", "", true]], 1, ""])
	})
	it("brings back a mark that another device erased meanwhile, but not for nothing", () => {
		const b = start(), gone = mark("a", { q: "words", col: "#ff6666", note: "old" })
		expect(keepNote(b.session, gone, "", true)).toBeUndefined()
		expect(b.marks.size).toBe(0)
		expect(keepNote(b.session, gone, "typed", true)).toMatchObject({ id: "new0", q: "words", col: "#ff6666", note: "typed" })
	})
	it("makes the mark of words selected as soon as there is a note", () => {
		const b = start(), words = { k: "highlight" as const, col: "#ffd400", q: "words" }
		expect(keepNote(b.session, words, "", false)).toBeUndefined()
		expect([keepNote(b.session, words, "half", false)?.note, b.log]).toEqual(["half", []])
	})
	it("has a card that fits on the screen, also next to a mark as long as that", () => {
		// the box of an element has none of these as its own
		const at = (top: number, bottom: number) => placed(Object.create({ left: 100, right: 500, top, bottom }), 1280, 800, 340)
		expect([at(100, 300).top, at(500, 700).bottom, at(-900, 90).top]).toEqual([308, 308, 98])
		expect(at(100, 750)).toMatchObject({ top: 468, bottom: undefined, height: 320 })
		expect(at(3000, 3020)).toMatchObject({ top: undefined, bottom: 68, height: 400 }) // of a window that was higher
	})
})

describe("an open book", () => {
	/** Only what marks need; `kept` is the database. */
	function start(kept: Mark[] = []) {
		const quote = vi.fn(async ({ from }: { from: { word: number } }) => ({ q: "word " + from.word, txt: { pre: "", suf: "", pg: 0, pc: 1 } }))
		const saveMark = vi.fn(async (_: string, m: Mark) => void (kept = [...kept.filter(k => k.id !== m.id), m]))
		const s = new Session("a.epub", {
			engine: { open: async () => ({ flow: true }), close: async () => {}, markPages: async () => [0], quote },
			data: { subscribe: () => () => {}, get: () => ({ profile: "p", bookmarks: [], changes: 0 }), open: async () => null, marks: async () => kept, ai: async () => null, aiFiles: async () => ({ ai: "", assist: {}, study: "", map: "" }), time: () => 1, saveMark },
			toast: () => () => {},
		} as never)
		return { s, saveMark, kept: () => kept, notes: () => s.get().marks.map(m => [m.mark.id, m.mark.note]) }
	}
	it("marks the words the pen left while the next ones are selected already", async () => {
		const b = start(), next = { from: w(0, 5), to: w(0, 6) }
		await b.s.open()
		b.s.select({ from: w(0, 1), to: w(0, 2) })
		const made = b.s.mark("highlight", "#ffd400")
		b.s.select(next)
		expect((await made)?.q).toBe("word 1")
		expect(b.s.get().selection).toBe(next)
	})
})
