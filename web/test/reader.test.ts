import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { BROKEN, MEMORY, type Overlay, type OverlayAsk, type PageWordsOut, type Range } from "../src/engine/api"
import { actionAt, bars, categoryOf, firstOf, lookOf, near, nextStep, path, place, safeLink, spread, stack, stillWheel, wheel, type Look } from "../src/reader/pages"
import { Session, type Tools } from "../src/reader/session"
import { countWords } from "../src/reader/log"
import { linesOf, range, spotAt, standing, wordAt } from "../src/reader/spot"
import { usual } from "../src/state/settings"
import type { Book, Bookmark, Mark, Place, ReadEvent } from "../src/types"

describe("which pages", () => {
	it("keeps pairs together, whichever page is asked for", () => {
		expect([firstOf(212, 2), firstOf(213, 2), firstOf(213, 1)]).toEqual([212, 212, 213])
		expect(spread(8, 2, 9)).toEqual([8])
	})
	it("gets the shown pages first, then those ahead in the direction of reading", () => {
		expect(near(10, 2, 100)).toEqual([10, 11, 12, 13, 8, 9, 14, 15])
		expect(near(10, 1, 100, -1)).toEqual([10, 9, 11, 8])
		expect(near(0, 2, 3)).toEqual([0, 1, 2])
	})
	it("draws what is shown, then its marks and words, before anything else", () => {
		const done = new Set<string>(), order: string[] = []
		for (let s; (s = nextStep([4, 5, 3], 1, (p, what) => done.has(p + what)));) {
			done.add(s.page + s.step)
			order.push(s.page + s.step)
		}
		expect(order).toEqual(["4picture", "4over", "4words", "5picture", "3picture", "5over", "3over"])
	})
	it("shows two columns only where both have room, on whole pixels", () => {
		expect(lookOf(1280, 680, usual, true, 1)).toMatchObject({ cols: 2, width: 520, left: 92, height: 600 })
		expect(lookOf(1281, 680, usual, true, 1).left).toBe(92)
		expect(lookOf(900, 680, usual, true, 1)).toMatchObject({ cols: 2, width: 382 }) // beside a panel on a laptop
		expect(lookOf(899, 680, usual, true, 1)).toMatchObject({ cols: 1, width: 520 })
		expect(lookOf(360, 680, usual, true, 2)).toMatchObject({ width: 312, ask: { width: 624 } })
		expect(lookOf(1600, 680, usual, true, 1)).toMatchObject({ width: 520, room: 732 }) // it could be wider
	})
	it("recolours fixed pages only when asked to, or on dark paper", () => {
		expect(lookOf(1280, 680, usual, false, 1).ask.paper).toBeUndefined()
		expect(lookOf(1280, 680, { ...usual, paper: "night" }, false, 1)).toMatchObject({ dark: true, ask: { paper: "#14161C", crop: true } })
	})
	it("finds scrolled pages of different heights", () => {
		const s = stack(4, 100, new Map([[0, 100], [1, 300]]), 10)
		expect([s.top(1), s.top(2), s.height]).toEqual([110, 420, 630])
		expect([-5, 109, 110, 419, 420, 9999].map(s.at)).toEqual([0, 0, 1, 1, 2, 3])
	})
})

describe("hands", () => {
	const turns = (steps: number[], ms: number) => {
		let w = stillWheel, now = 1000, sum = 0
		for (const d of steps) {
			const [next, by] = wheel(w, d, now += ms)
			w = next
			sum += by
		}
		return sum
	}
	it("turns by the outer quarters", () => expect([80, 200, 320].map(x => actionAt(x, 400))).toEqual([-1, "bars", 1]))
	it("turns one page a notch, and does not race", () => {
		expect(turns([100, 100, -100], 300)).toBe(1)
		expect(turns(Array(50).fill(100), 20)).toBe(5)
	})
	it("takes a flick on a touchpad for one page", () => expect(turns([4, 15, 40, 90, 130, 120, 110, 95, 80, 70, 60, 52, 44, 36, 28, 20, 12, 6, 3, 1, 1], 16)).toBe(1))
})

describe("over the page", () => {
	it("moves boxes to the cropped part, and leaves out what was cut off", () => {
		expect(place([.5, .25, .75, .5], [.25, 0, .75, .5])).toEqual({ left: "50.000%", top: "50.000%", width: "50.000%", height: "50.000%" })
		expect(place([0, 0, .2, .1], [.25, .1, .75, .9])).toBeUndefined()
	})
	it("draws the lines of a mark as one shape", () => expect(path([0, 0, .5, .1, .5, .1, 1, .2], 100, 200)).toBe("M0 0H50V20H0ZM50 20H100V40H50Z"))
	it("opens only the links a browser should", () => {
		expect(["https://a.b/", "mailto:a@b.c"].map(safeLink)).toEqual(["https://a.b/", "mailto:a@b.c"])
		expect(["javascript:alert(1)", " JavaScript:alert(1)", "data:text/html,x", "file:///etc/passwd", "c2.xhtml"].map(safeLink)).toEqual(Array(5).fill(undefined))
	})
	it("puts one bar beside a paragraph, left of its lines, and one more in the next column", () => {
		const boxes = bars([.12, .8, .45, .82, .1, .82, .45, .84, .6, .1, .9, .12]).map(n => +n.toFixed(3))
		expect(boxes).toEqual([.08, .8, .086, .84, .58, .1, .586, .12])
	})
	it("knows the phone's categories in any letters", () => expect([" Main ", "caveat", "??", undefined].map(category => categoryOf({ text: "", category }))).toEqual(["main", "caveat", undefined, undefined]))
})

describe("a point on the screen", () => {
	const sheet = (page: number, left: number, inert = false) => ({ dataset: { page: String(page) }, closest: () => inert || null, getBoundingClientRect: () => ({ left, top: 0, right: left + 100, bottom: 200, width: 100, height: 200 }) })
	const stage = { querySelectorAll: () => [sheet(4, 0), sheet(5, 150), sheet(6, 0, true)] } as unknown as Element
	const leaves = { get: (page: number) => ({ picture: { view: page === 5 ? [.2, .1, .8, .9] : [0, 0, 1, 1] } }) } as never
	it("is on the nearest page, in shares of all of it", () => {
		expect(spotAt(stage, leaves, 50, 50)).toEqual({ page: 4, off: 0, x: .5, y: .25, width: 100, height: 200 })
		const cropped = spotAt(stage, leaves, 200, 100)!
		expect([cropped.page, cropped.x, cropped.y, cropped.width].map(n => +n.toFixed(3))).toEqual([5, .5, .5, 166.667])
		expect([spotAt(stage, leaves, 130, 50)!.page, spotAt(stage, leaves, 130, 50, 4)!.off]).toEqual([5, 30])
	})
	const text = { words: ["one", "two", "three", "four"], boxes: Float32Array.of(0, 0, .3, .1, .4, 0, .7, .1, 0, .2, .4, .3, .5, .2, .9, .3), lines: Int32Array.of(0, 0, 1, 1), blocks: new Int32Array(4) }
	it("finds the word there, or the nearest one", () => {
		const at = (x: number, y: number, most?: number) => wordAt(text, { x, y, width: 100, height: 200 }, most)
		expect([at(.1, .05), at(.9, .05), at(.45, .9), at(.45, .9, 50)]).toEqual([0, 1, 2, undefined])
	})
	it("draws the words selected line by line, whichever way they were selected", () => {
		const back = range({ page: 2, word: 2 }, { page: 1, word: 1 }), lines = (page: number) => linesOf(back, page, text).map(n => +n.toFixed(2))
		expect(back.from).toEqual({ page: 1, word: 1 })
		expect([lines(0), lines(1), lines(2)]).toEqual([[], [.4, 0, .7, .1, 0, .2, .9, .3], [0, 0, .7, .1, 0, .2, .4, .3]])
	})
	it("takes the place of a mark on a fixed page from the mark itself", () => {
		const mark = { id: "m1", t: 1, ct: 1, k: "underline", col: "#000000", pdf: [{ pg: 3, r: [0, 0, 1, .1] }] } satisfies Mark
		expect([standing(3, [{ mark }], undefined, false)[0].boxes, standing(4, [{ mark }], undefined, false), standing(3, [{ mark }], undefined, true)]).toEqual([[0, 0, 1, .1], [], []])
	})
	it("counts words as the phone does", () => expect(countWords(["Đây", "–", "là", "3", "吾輩は", "x猫"])).toBe(8))
})

describe("an open book", () => {
	beforeEach(() => {
		vi.useFakeTimers()
		vi.stubGlobal("document", { hidden: false })
	})
	afterEach(() => {
		vi.useRealTimers()
		vi.unstubAllGlobals()
	})
	const look = (width: number, more: Partial<Look> = {}) => ({ ...lookOf(width, 700, { ...usual, mode: "pages" }, true, 1), ...more })

	/** An engine whose books have more pages when they are narrow; words of a page are its share of the book. */
	function start(place?: Place, own?: Place) {
		let pages = 0, quits = 0, profile = "profile.Librera", changes = 0, books = [{ key: "a.epub", place }] as Book[], bookmarks: Bookmark[] = [{ t: 7, book: "a.epub", p: .9, text: "", floating: false }], marks: Mark[] = []
		const events: ReadEvent[] = [], change = () => {
			changes++
			heard.forEach(f => f())
		}
		const heard = new Set<() => void>(), saved: number[] = [], said: { text: string, run: () => void }[] = [], drawn: number[] = [], closed: number[] = []
		const tools = {
			engine: {
				open: async (_?: { file: File }) => ({ flow: true, title: "", author: "" }),
				layout: async ({ width }: { width: number }) => ({ pages: pages = Math.round(52000 / width), toc: [], chapters: [] }),
				draw: async ({ page }: { page: number }) => {
					drawn.push(page)
					return { page, width: 1, height: 1, view: [0, 0, 1, 1], picture: { close: () => closed.push(page) } }
				},
				words: async (page: number) => ({ page, words: ["Ten", "–", "words"], links: [] }) as unknown as PageWordsOut,
				quote: async ({ from }: Range): Promise<Pick<Mark, "q" | "txt"> | null> => ({ q: "words", txt: { pre: "", suf: "", pg: from.page, pc: pages } }),
				overlay: async ({ page }: OverlayAsk) => ({ page, marks: [], quotes: [], find: [] }) as Overlay,
				locate: async ({ p }: { p: number }) => Math.max(0, Math.round(p * pages) - 1),
				markPages: async (_: { id: string }[]): Promise<number[]> => [], place: async (page: number) => ({ p: (page + 1) / pages, pt: "" }), close: async () => {}, quit: () => void quits++,
			},
			data: {
				subscribe: (f: () => void) => {
					heard.add(f)
					return () => void heard.delete(f)
				},
				get: () => ({ profile, books, bookmarks, changes }),
				sync: async () => {}, open: async () => new File([], "a.epub"), marks: async () => marks,
				saveMark: async (_: string, mark: Mark) => {
					marks = [...marks.filter(m => m.id !== mark.id), mark]
					change()
				},
				removeMark: async (_: string, id: string) => {
					marks = marks.filter(m => m.id !== id)
					change()
				},
				saveBookmark: async (b: Bookmark) => {
					bookmarks = [...bookmarks.filter(x => x.t !== b.t), b]
					change()
				},
				removeBookmark: async (t: number) => {
					bookmarks = bookmarks.filter(b => b.t !== t)
					change()
				},
				saveEvents: async (all: ReadEvent[]) => void events.push(...all), ai: async () => null, aiFiles: async () => ({ ai: "", assist: {}, study: "", map: "" }), ownPlace: () => own,
				opened: async () => {},
				savePlace: async (_: string, { p }: { p: number }) => {
					saved.push(Math.round(p * pages))
					sync(own = { p, t: tools.data.time(), dv: "Web" })
				},
				time: () => Date.now(),
			},
			toast: (text: string, action?: { run: () => void }) => {
				said.push({ text, run: action?.run ?? (() => {}) })
				return () => {}
			},
		}
		const sync = (place: Place) => {
			books = [{ ...books[0], place }]
			heard.forEach(f => f())
		}
		const s = new Session("a.epub", tools as unknown as Tools), wait = (ms = 0) => vi.advanceTimersByTimeAsync(ms)
		return { s, tools, events, marks: () => marks, bookmarks: () => bookmarks, set: (all: Mark[]) => {
			marks = all
			change()
		}, quits: () => quits, saved, said, drawn, closed, sync, wait, choose: (name: string) => void (profile = name), page: () => s.get().view!.page + 1, async open(mark?: number, l = look(600)) {
			await s.open({ mark })
			await s.arrange(l)
			await wait(5000)
		} }
	}

	it("remembers nothing for opening, laying out anew and leaving", async () => {
		const b = start({ p: .42, t: 5, dv: "Pixel 8" })
		await b.open()
		expect(b.page()).toBe(42)
		await b.s.arrange(look(340))
		expect(b.page()).toBe(75)
		await b.s.arrange(look(600))
		expect(b.page()).toBe(42)
		await b.wait(5000)
		b.s.leave()
		await b.wait(5000)
		expect(b.saved).toEqual([])
	})
	it("remembers the pages turned to once a second, and the last one on leaving", async () => {
		const b = start()
		await b.open()
		for (let i = 0; i < 12; i++) {
			b.s.turn(1)
			await b.wait(250)
		}
		expect(b.saved).toEqual([5, 9, 13])
		b.s.turn(1)
		b.s.leave()
		await b.wait()
		expect(b.saved).toEqual([5, 9, 13, 14])
	})
	it("leaves the places of another profile alone when that is chosen meanwhile", async () => {
		const b = start()
		await b.open()
		b.s.turn(1)
		b.choose("profile.Demo")
		b.s.leave()
		await b.wait(1000)
		expect(b.saved).toEqual([])
	})
	it("holds the mark that was clicked until the reader turns the page", async () => {
		const b = start()
		await b.open()
		b.s.choose("m1")
		await b.s.arrange(look(340)) // the panel opens beside the page
		expect(b.s.get().chosen).toEqual({ id: "m1" })
		b.s.turn(1)
		expect(b.s.get().chosen).toBeUndefined()
	})
	it("goes to another device's newer place, and back to its own when asked", async () => {
		const b = start({ p: .6, t: 20, dv: "Pixel 8" }, { p: .3, t: 10 })
		await b.open()
		expect(b.page()).toBe(60)
		expect(b.said[0].text).toContain("p. 60, where Pixel 8 stopped")
		b.said[0].run()
		await b.wait(1000)
		expect([b.page(), b.saved]).toEqual([30, [30]])
	})
	it("tells of the page another device is on also where this clock runs ahead, and dates a bookmark by the right one", async () => {
		const b = start({ p: .1, t: 1 }), right = b.tools.data.time = () => Date.now() - 7 * 3_600_000
		await b.open()
		b.s.turn(1)
		await b.wait(2000)
		b.sync({ p: .5, t: right() + 1, dv: "Tab S9" })
		await b.s.bookmark()
		expect([b.said[0].text, b.bookmarks().at(-1)!.t, b.s.add({ k: "highlight", col: "#ffd400" })]).toMatchObject(["Tab S9 is now on p. 50", right(), { t: right(), ct: right() }])
	})
	it("tells when another device reads on, and stays", async () => {
		const b = start({ p: .1, t: 1 })
		await b.open()
		b.s.turn(1)
		await b.wait(2000)
		expect(b.said).toEqual([]) // its own place coming back is no news
		b.sync({ p: .5, t: Date.now() - 60000, dv: "Tab S9" })
		await b.wait()
		expect(b.said).toEqual([]) // older than the page turned to here
		b.sync({ p: .5, t: Date.now() + 1, dv: "Tab S9" })
		await b.wait()
		expect(b.said.map(s => s.text)).toEqual(["Tab S9 is now on p. 50"])
		expect(b.page()).toBe(11)
	})
	it("opens at a bookmark", async () => {
		const b = start({ p: .1, t: 1 })
		await b.open(7)
		expect([b.page(), b.saved]).toEqual([90, []])
	})
	it("goes to the words behind an AI result and colours them, until it is told to stop", async () => {
		const b = start({ p: .1, t: 1 }), coloured = () => b.s.get().view!.leaves.get(49).over?.quotes.length ?? 0
		b.tools.engine.overlay = async ({ page, quotes }) => ({ page, marks: [], quotes: quotes!.map((_, quote) => ({ quote, boxes: [] })), find: [] })
		await b.open()
		b.s.lead("Ten pins", 49)
		await b.wait()
		expect([b.page(), b.s.get().led, b.s.get().backTo, coloured()]).toEqual([50, { text: "Ten pins", page: 49 }, 9, 1])
		b.s.lead()
		await b.wait()
		expect([b.s.get().led, coloured()]).toEqual([undefined, 0])
	})
	it("reads a chapter for an AI, again when it was laid out anew meanwhile, and not when it is left", async () => {
		const b = start({ p: .1, t: 1 }), asked: number[] = [], of = (pages: number) => ({ key: "k", title: "I", from: pages / 10, to: pages / 10 + 3 })
		const { layout, words } = b.tools.engine
		b.tools.engine.layout = async l => layout(l).then(out => ({ ...out, chapters: [of(out.pages)] }) as never)
		b.tools.engine.words = async page => {
			asked.push(page)
			return { ...await words(page), boxes: new Float32Array(12), lines: new Int32Array([0, 0, 0]) }
		}
		await b.open()
		b.s.go(60)
		await b.wait(5000)
		asked.length = 0
		const at: [number, number][] = [], ended = (p: Promise<unknown>) => p.then(() => "read", e => e.name)
		const read = await b.s.read("k", "text", (n, of) => at.push([n, of]))
		expect([read.chapter!.from, read.text.map(p => p.page), at.at(-1)]).toEqual([10, [10, 11, 12], [3, 3]])
		expect(read.text[0].plain).toContain("Ten – words")

		asked.length = 0
		expect((await b.s.read(l => l.chapters[0], "layout", () => {})).text).toEqual([])
		expect(asked).toEqual([])
		expect(await ended(b.s.read("another", "text", () => {}))).toBe("AbortError")

		let laid: Promise<void> | undefined
		const again = b.s.read("k", "words", () => laid ??= b.s.arrange(look(340)))
		await b.wait(5000)
		expect([(await again).chapter!.from, (await again).laid.pages]).toEqual([17.8, 178])

		const left = ended(b.s.read(undefined, "text", n => n === 5 && b.s.leave()))
		await b.wait(5000)
		expect(await left).toBe("AbortError")
	})
	it("offers the way back after a jump only, also in a new layout", async () => {
		const b = start({ p: .1, t: 1 })
		await b.open()
		b.s.turn(1)
		expect(b.s.get().backTo).toBeUndefined()
		b.s.go(79)
		await b.wait()
		await b.s.arrange(look(340))
		await b.wait()
		expect([b.page(), b.s.get().backTo! + 1]).toEqual([142, 20])
		b.s.back()
		expect([b.page(), b.s.get().backTo]).toEqual([20, undefined])
	})
	it("remembers the last page when it stands on the right", async () => {
		const b = start()
		await b.open(undefined, look(600, { cols: 2 }))
		b.s.go(98)
		await b.wait(1000)
		expect([b.page(), b.saved]).toEqual([99, [100]])
	})
	it("does not draw pages nobody waits for any more, and lets go of old pictures", async () => {
		const b = start()
		await b.open()
		b.drawn.length = 0
		for (let i = 0; i < 40; i++)
			b.s.turn(1)
		expect([b.s.get().view!.on, b.closed]).toEqual([2, [0, 1]]) // the last page that was ready stays until the new one is drawn
		await b.wait()
		expect(b.drawn.length).toBeLessThan(7)
		expect(b.s.get().view!.on).toBe(40)
		b.s.turn(1)
		expect(b.closed).toEqual(expect.arrayContaining([0, 1, 2]))
	})
	it("turns on from the words the reader is at while the pages are laid out anew", async () => {
		const b = start({ p: .42, t: 5 })
		await b.open()
		const laying = b.s.arrange(look(340))
		b.s.turn(1)
		await laying
		expect([b.page(), b.s.get().backTo]).toEqual([76, undefined])
		const back = b.s.arrange(look(600))
		b.s.turn(-1)
		await back
		expect(b.page()).toBe(42)
	})
	it("counts every turn made while the pages are laid out anew, also after a page chosen", async () => {
		const b = start({ p: .42, t: 5 })
		await b.open()
		const laying = b.s.arrange(look(340))
		for (let i = 0; i < 3; i++)
			b.s.turn(1)
		await laying
		expect(b.page()).toBe(78)
		const again = b.s.arrange(look(600))
		b.s.go(9)
		b.s.turn(1)
		await again
		expect(b.page()).toBe(7) // page 10 of 153 is page 6 of 87
	})
	it("goes back to the very words while the pages are laid out anew", async () => {
		const b = start({ p: .1, t: 1 }), { locate, place } = b.tools.engine
		await b.open()
		b.tools.engine.place = async page => ({ ...await place(page), pt: "words" })
		b.tools.engine.locate = async at => "pt" in at && at.pt === "words" ? 21 : locate(at)
		b.s.go(79)
		await b.wait()
		const laying = b.s.arrange(look(340))
		b.s.back()
		await laying
		expect(b.page()).toBe(22)
	})
	it("keeps the lines in place when scrolled pages only change their looks or their room", async () => {
		const b = start({ p: .42, t: 5 }), scroll = look(600, { scroll: true }), jump = () => b.s.get().view!.jump
		await b.open(undefined, scroll)
		const before = jump()
		await b.s.arrange({ ...scroll, left: 0, style: { ...scroll.style, paper: "#000000" } })
		expect(jump()).toBe(before)
		await b.s.arrange({ ...scroll, width: 300 })
		expect(jump()).toBe(before + 1)
	})
	const word = (page: number, word: number) => ({ page, word })
	it("shows a mark at once, keeps it, and takes changes back one at a time", async () => {
		const b = start(), shown = () => b.s.get().marks.map(m => [m.mark.col, m.mark.note, m.page])
		await b.open()
		b.s.select({ from: word(0, 2), to: word(0, 4) })
		const made = (await b.s.mark("highlight", "#ffd400"))!
		expect(made.id).toMatch(/^m[0-9a-f]{16}$/)
		expect([shown(), b.s.get().selection!.made]).toEqual([[["#ffd400", undefined, 0]], made])
		await b.wait()
		expect([b.marks(), b.s.get().selection]).toEqual([[made], undefined]) // the engine has found it
		b.s.change(made.id, { note: "why" })
		b.s.erase(made.id)
		expect([shown(), b.s.get().steps]).toEqual([[], 3])
		await b.wait()
		expect(b.marks()).toEqual([])
		b.s.undo()
		expect(shown()).toEqual([["#ffd400", "why", undefined]]) // its page is looked for again
		b.s.undo()
		b.s.undo()
		b.s.undo()
		await b.wait()
		expect([shown(), b.marks(), b.s.get().steps]).toEqual([[], [], 0])
		expect(b.events.map(e => e.e)).toEqual(["open", "hl", "note"])
	})
	it("keeps what is shown when an older list of marks comes in between, and tells when a change could not be kept", async () => {
		const b = start(), save = b.tools.data.saveMark, mark = (id: string) => ({ id, t: 1, ct: 1, k: "ink", col: "#000000", ink: [{ pg: 0, w: .01, p: [0, 0, 1, 1] }] }) satisfies Mark
		await b.open()
		b.tools.data.saveMark = (book, m) => new Promise(done => setTimeout(() => save(book, m).then(done), 100))
		b.s.draw(mark("x").ink, "#ff0000")
		b.set([mark("phone")])
		await b.wait(50)
		expect(b.s.get().marks.map(m => m.mark.col).sort()).toEqual(["#000000", "#ff0000"])
		await b.wait(100)
		expect(b.marks()).toHaveLength(2)
		b.tools.data.removeMark = async () => Promise.reject(new Error("full"))
		b.s.erase("phone")
		await b.wait()
		expect([b.s.get().marks.length, b.said.at(-1)!.text]).toEqual([1, "This browser could not keep the change. Free some space, then try again."])
	})
	it("says so when there is no text to mark", async () => {
		const b = start()
		await b.open()
		b.tools.engine.quote = async () => null
		b.s.select({ from: word(0, 0), to: word(0, 0) })
		expect(await b.s.mark("strike", "#000000")).toBeUndefined()
		expect([b.said[0].text, b.s.get().selection, b.marks()]).toEqual(["There is no text here to mark.", undefined, []])
	})
	it("asks the engine only for the pages of marks it does not know yet", async () => {
		const b = start(), asked: string[] = [], text = (id: string) => ({ id, t: 1, ct: 1, k: "highlight", col: "#ffd400", txt: { pre: "", suf: "", pg: 3, pc: 9 } }) satisfies Mark
		b.tools.engine.markPages = async (all: { id: string }[]) => all.map(m => (asked.push(m.id), 3))
		b.set([text("a"), text("b")])
		await b.open()
		expect(asked).toEqual(["a", "b"])
		b.set([text("a"), text("b"), text("c")])
		await b.wait()
		expect([asked, b.s.get().marks.map(m => m.page)]).toEqual([["a", "b", "c"], [3, 3, 3]])
		await b.s.arrange(look(340))
		await b.wait()
		expect(asked.slice(3)).toEqual(["a", "b", "c"])
	})
	it("sets a bookmark at the page, and takes it away again", async () => {
		const b = start({ p: .42, t: 5 })
		await b.open()
		await b.s.bookmark()
		await b.wait()
		expect([b.bookmarks()[1], b.s.get().bookmarks.map(x => x.page)]).toMatchObject([{ book: "a.epub", p: .42, floating: false }, [41, 89]])
		await b.s.bookmark()
		await b.wait()
		expect([b.bookmarks().length, b.said.at(-1)!.text]).toEqual([1, "Bookmark deleted"])
		b.said.at(-1)!.run()
		expect(b.bookmarks()).toHaveLength(2)
	})
	const phone = (more: Partial<Mark> = {}): Mark => ({ id: "m1", t: 1, ct: 1, k: "highlight", col: "#ffd400", q: "words", txt: { pre: "", suf: "", pg: 0, pc: 100 }, ...more })
	it("takes back only its own change of a mark that another device wrote at since", async () => {
		const b = start(), now = () => b.s.get().marks.map(m => [m.mark.col, m.mark.note])
		b.set([phone()])
		await b.open()
		b.s.change("m1", { col: "#ff6666" })
		await b.wait()
		b.set([{ ...b.marks()[0], note: "from the phone" }])
		await b.wait()
		b.s.undo()
		await b.wait()
		expect([now(), b.marks()[0].note]).toEqual([[["#ffd400", "from the phone"]], "from the phone"])
		b.s.change("m1", { col: "#ff6666" })
		b.set([{ ...b.marks()[0], col: "#33a1fd" }])
		await b.wait()
		b.s.undo()
		expect([now(), b.s.get().steps]).toEqual([[["#33a1fd", "from the phone"]], 0]) // nothing of this browser is left there
	})
	it("does not take back a mark that got a note on another device", async () => {
		const b = start()
		await b.open()
		b.s.select({ from: word(0, 2), to: word(0, 4) })
		await b.s.mark("highlight", "#ffd400")
		await b.wait()
		b.set([{ ...b.marks()[0], note: "from the phone" }])
		await b.wait()
		b.s.undo()
		await b.wait()
		expect([b.marks()[0].note, b.said.at(-1)!.text, b.s.get().steps]).toEqual(["from the phone", "This stays: another device wrote a note there.", 0])
	})
	it("takes back a bookmark before the mark made earlier, and says what is not seen, with a way back", async () => {
		const b = start()
		await b.open()
		b.s.select({ from: word(0, 2), to: word(0, 4) })
		await b.s.mark("highlight", "#ffd400", "a long note")
		b.s.turn(1)
		await b.wait()
		await b.s.bookmark()
		await b.s.bookmark()
		await b.wait()
		b.said.length = 0
		const marks = () => b.bookmarks().filter(x => x.t !== 7).length
		b.s.undo()
		await b.wait()
		expect([marks(), b.marks().length, b.said]).toEqual([1, 1, []])
		b.s.undo()
		b.s.undo()
		await b.wait()
		expect([marks(), b.marks().length, b.said.map(s => s.text)]).toEqual([0, 0, ["Undone on p. 1"]])
		b.said[0].run()
		await b.wait()
		expect([b.marks()[0].note, b.s.get().steps]).toEqual(["a long note", 1])
	})
	it("asks for the words before their pages are laid out anew, and lets none be selected until the new ones are shown", async () => {
		const b = start(), { layout, quote } = b.tools.engine, done: string[] = []
		await b.open()
		b.tools.engine.layout = async look => (done.push("layout"), await new Promise(go => setTimeout(go, 100)), layout(look))
		b.tools.engine.quote = async range => (done.push("quote"), quote(range))
		const range = { from: word(4, 2), to: word(4, 4) }
		b.s.select(range)
		const laying = b.s.arrange(look(340)), made = b.s.mark("highlight", "#ffd400")
		b.s.select({ from: word(9, 0), to: word(9, 0) })
		expect(b.s.get().selection).toBe(range)
		await b.wait(100)
		await laying
		expect([done, (await made)!.txt!.pg]).toEqual([["quote", "layout"], 4])
	})
	it("leaves a change on the page that this browser could not keep, and tries it again", async () => {
		const b = start(), save = b.tools.data.saveMark, asked: unknown[] = []
		b.set([phone()])
		await b.open()
		b.tools.data.saveMark = async () => Promise.reject(new Error("full"))
		b.s.change("m1", { note: "typed" })
		await b.wait()
		b.set([...b.marks(), phone({ id: "m2" })])
		await b.wait()
		expect(b.s.get().marks.map(m => m.mark.note).sort()).toEqual(["typed", undefined])
		b.s.change("m1", { col: "#ff6666" })
		await b.wait()
		b.tools.data.saveMark = async (book, mark, was?: Mark) => (asked.push([mark.note, mark.col, was?.note, was?.col]), save(book, mark))
		b.said.at(-1)!.run()
		await b.wait()
		expect([asked, b.marks().find(m => m.id === "m1")?.note]).toEqual([[["typed", "#ff6666", undefined, "#ffd400"]], "typed"])
	})
	it("tells which note was written over, when another device changed it meanwhile", async () => {
		const b = start(), asked: unknown[] = []
		b.set([phone({ note: "from the phone" })])
		await b.open()
		b.tools.data.saveMark = async (_, mark, was?: Mark) => void asked.push([mark.note, was?.note])
		b.s.change("m1", { note: "typed over the first one" }, false, "first")
		b.s.change("m1", { note: "typed on" }, true)
		await b.wait()
		b.s.undo()
		expect([asked.slice(0, 2), b.s.get().marks[0].mark.note]).toEqual([[["typed over the first one", "first"], ["typed on", "typed over the first one"]], "from the phone"])
	})
	it("writes down how long each page was on the screen, as the phone does", async () => {
		const b = start(), told = () => b.events.splice(0).map(({ b: _, ...e }) => e)
		await b.open()
		expect(told()).toEqual([{ e: "open", ext: "epub", pgs: 100, p: .01 }])
		b.s.turn(1)
		await b.wait(3000)
		expect(told()).toEqual([{ e: "page", pg: 1, pgs: 100, w: 2, raw: 5000, m: "read" }])
		b.s.seen(false)
		await b.wait(60000)
		b.s.seen(true)
		await b.wait(1000)
		b.s.go(40)
		await b.wait()
		expect(told()).toEqual([{ e: "pause", pg: 2 }, { e: "resume", pg: 2 }, { e: "page", pg: 2, pgs: 100, w: 2, raw: 4000, m: "read" }, { e: "jump", from: 2, to: 41 }])
		await b.s.arrange(look(340)) // other numbers for the same words
		await b.wait(2000)
		expect(told()).toEqual([])
		b.s.closing()
		expect(told()).toMatchObject([{ e: "page", pg: 73, pgs: 178, raw: 2000 }, { e: "close", p: .4101 }])
		b.s.seen(true) // a tab that was only put aside
		b.s.leave()
		expect(told().map(e => e.e)).toEqual(["open", "page", "close"])
	})
	it("counts two pages side by side as one there, as the phone does", async () => {
		const b = start(), told = () => b.events.splice(0).map(({ b: _, ...e }) => e)
		await b.open(undefined, lookOf(1400, 700, { ...usual, mode: "two" }, true, 1))
		const { look: { cols }, laid: { pages } } = b.s.get().view!
		expect(cols).toBe(2)
		told()
		b.s.turn(1)
		await b.wait()
		b.s.turn(1)
		await b.wait()
		expect(told()).toMatchObject([{ e: "page", pg: 1, pgs: Math.ceil(pages / 2), w: 4 }, { e: "page", pg: 2, pgs: Math.ceil(pages / 2), w: 4 }])
		b.s.go(pages - 1)
		await b.wait()
		b.s.closing()
		expect(told().at(-1)).toEqual({ e: "close", p: 1 })
	})
	it("starts the engine again after it ran out of memory", async () => {
		const b = start()
		b.tools.engine.draw = () => Promise.reject(new Error(MEMORY))
		await b.open()
		expect([b.s.get().phase, b.s.get().fault?.kind, b.quits()]).toEqual(["failed", "memory", 1])
	})
	it("asks the server for a new copy of a damaged file before it is opened again", async () => {
		const b = start(), { open } = b.tools.engine
		let kept = "damaged", there = "damaged"
		b.tools.data.sync = async () => void (kept = there)
		b.tools.data.open = async () => new File([kept], "a.epub")
		b.tools.engine.open = async (ask?: { file: File }) => await ask!.file.text() === "damaged" ? Promise.reject(new Error(BROKEN)) : open()
		await b.open()
		expect([b.s.get().phase, b.s.get().fault?.kind]).toEqual(["failed", "broken"])
		there = "a good copy"
		await b.open()
		expect([b.s.get().phase, b.s.get().fault]).toEqual(["open", undefined])
	})
	it("looks on every page for the passages of every chapter, and for marks wherever they may stand", async () => {
		const b = start(), passage = (text: string) => ({ key: text, title: "", quotes: [{ text }] }), asked: OverlayAsk[] = []
		b.tools.data.ai = async () => ({ version: 2, summaries: [], highlights: [passage("one"), passage("two")] }) as never
		b.tools.data.marks = async () => [1, 2].map(n => ({ id: "m" + n, t: n, ct: n, k: "highlight", col: "#ffd400", txt: { pg: n, pc: 9 } })) as never
		b.tools.engine.markPages = async (marks: { id: string }[]) => marks.map(m => m.id === "m1" ? 0 : -1)
		b.tools.engine.overlay = async (ask: OverlayAsk) => (asked.push(ask), { page: ask.page, marks: [], quotes: [], find: [] })
		await b.open(7)
		const { page, quotes, marks } = asked.at(-1)!
		expect([page! > 80, quotes, marks!.map(m => m.id)]).toEqual([true, ["one", "two"], ["m1"]])
	})
})
