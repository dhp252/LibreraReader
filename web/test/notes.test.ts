// Notes and bookmarks that are changed in the open book; how it feels is tried in a browser.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { lookOf } from "../src/reader/pages"
import { Session, type Tools } from "../src/reader/session"
import { usual } from "../src/state/settings"
import type { Book, Bookmark, Mark, ReadEvent } from "../src/types"

// the panels use the kit, which asks the data side for covers
vi.mock("../src/sync", () => ({ createData: () => ({ subscribe: () => () => {}, get: () => ({}) }) }))
const { inOrder } = await import("../src/reader/panels/Notes"), { noteOf } = await import("../src/reader/session")

const at = (text: string, pt?: string): Bookmark => ({ t: 5, book: "a.epub", text, pt, p: .1, floating: false })

describe("what the reader wrote at a bookmark", () => {
	const page = "It is a truth universally acknowledged"
	it.each([
		["the words of the page", at(page, page), ""], ["their beginning, as a phone cuts them", at("It is a truth", page), ""], ["nothing", at("", page), ""],
		["the name of a quick one", at("Quick Bookmark", page), ""], ["the name of one on a page without words", at("p. 12"), ""],
		["words of the reader", at(" Read again\n", page), "Read again"], ["the same without words of the page", at("Read again"), "Read again"],
	])("%s", (_, bookmark, note) => expect(noteOf(bookmark)).toBe(note))
	it("stands below the words of the page", () => {
		const of = (bookmark: Bookmark) => inOrder({ marks: [], bookmarks: [{ bookmark, page: 0 }] }).map(({ words, note }) => [words, note])[0]
		expect([of(at("Read again", page)), of(at(page, page)), of(at("Read again")), of(at("p. 12"))]).toEqual([[page, "Read again"], [page, ""], ["", "Read again"], ["p. 12", ""]])
	})
})

describe("changes in the open book", () => {
	beforeEach(() => {
		vi.useFakeTimers()
		vi.stubGlobal("document", { hidden: false })
	})
	afterEach(() => {
		vi.useRealTimers()
		vi.unstubAllGlobals()
	})
	const mark = (id: string, note?: string): Mark => ({ id, t: 1, ct: 1, k: "ink", col: "#000000", note, ink: [{ pg: 0, w: .01, p: [0, 0, 1, 1] }] })

	async function start() {
		let marks = [mark("a"), mark("b", "old")], bookmarks: Bookmark[] = [], changes = 0, full = false, pages = 100
		const seen: unknown[] = [] // what the page says the reader saw at a mark
		const heard = new Set<() => void>(), said: { text: string, run?: () => void }[] = [], events: ReadEvent[] = []
		const keep = async (change: () => void) => {
			await new Promise(done => setTimeout(done, 5))
			if (full)
				throw new Error("full")
			change()
			changes++
			heard.forEach(f => f())
		}
		const later = <T>(what: () => T) => new Promise<T>(done => setTimeout(() => done(what()), 5))
		const s = new Session("a.epub", {
			engine: {
				open: async () => ({ flow: true, title: "", author: "" }), layout: async ({ style }: { style: { size: number } }) => (pages = style.size > 25 ? 200 : 100, later(() => ({ pages, toc: [], chapters: [] }))),
				draw: async ({ page }: { page: number }) => ({ page, width: 1, height: 1, view: [0, 0, 1, 1], picture: { close: () => {} } }),
				words: async (page: number) => ({ page, words: [], links: [] }), overlay: async ({ page }: { page: number }) => ({ page, marks: [], quotes: [], find: [] }),
				locate: ({ p }: { p: number }) => later(() => Math.round(p * pages) - 1), markPages: async (all: Mark[]) => all.map(() => 0),
				place: async (page: number) => ({ p: (page + 1) / pages, pt: "words" }), close: async () => {}, quit: () => {},
			},
			data: {
				subscribe: (f: () => void) => (heard.add(f), () => heard.delete(f)),
				get: () => ({ profile: "profile.Librera", books: [{ key: "a.epub" }] as Book[], bookmarks, changes }),
				open: async () => new File([], "a.epub"), marks: async () => marks, ai: async () => null, aiFiles: async () => ({ ai: "", assist: {}, study: "", map: "" }), ownPlace: () => undefined,
				saveMark: (_: string, m: Mark, was?: Mark) => (seen.push([m.note, was?.note]), keep(() => {
					const there = was && marks.find(x => x.id === m.id), set = Object.entries({ ...m, note: m.note || undefined }).filter(([n, v]) => JSON.stringify(v) !== JSON.stringify(was?.[n as keyof Mark])) // only what is different is written, and an empty note not at all
					marks = [...marks.filter(x => x.id !== m.id), there ? { ...there, ...Object.fromEntries(set) } : m]
				})), removeMark: (_: string, id: string, was?: Mark) => (seen.push(["erased", was?.note]), keep(() => marks = marks.filter(x => x.id !== id))),
				saveBookmark: (b: Bookmark, was?: Bookmark) => (seen.push([b.text, was?.text]), keep(() => bookmarks = [...bookmarks.filter(x => x.t !== b.t), b])), removeBookmark: (t: number, was?: Bookmark) => (seen.push(["erased", was?.text]), keep(() => bookmarks = bookmarks.filter(x => x.t !== t))),
				savePlace: async () => {}, opened: async () => {}, saveEvents: async (all: ReadEvent[]) => void events.push(...all), time: () => Date.now(),
			},
			toast: (text: string, action?: { run: () => void }) => (said.push({ text, run: action?.run }), () => {}),
		} as unknown as Tools)
		const wait = () => vi.advanceTimersByTimeAsync(50)
		const lay = (size: number) => s.arrange(lookOf(520, 700, { ...usual, mode: "pages", size }, true, 1))
		await s.open()
		void lay(19)
		await wait()
		/** The phone changes a mark, or erases it. */
		const phone = async (id: string, change?: Partial<Mark>) => {
			marks = marks.flatMap(m => m.id !== id ? m : change ? { ...m, ...change } : [])
			changes++
			heard.forEach(f => f())
			await wait()
		}
		return { s, lay, said, events, seen, wait, phone, marks: () => marks, bookmarks: () => bookmarks, fill: (is = true) => full = is, notes: () => Object.fromEntries(s.get().marks.map(m => [m.mark.id, m.mark.note])) }
	}

	it("puts back the mark the message is about, whatever was changed since, and only once", async () => {
		const b = await start()
		b.s.removeMark("b")
		b.s.change("a", { note: "new" })
		b.said[0].run!()
		expect([b.said[0].text, b.notes(), b.s.get().steps]).toEqual(["Mark deleted", { a: "new", b: "old" }, 1])
		b.s.change("b", { note: "newer" })
		b.said[0].run!()
		b.s.removeMark("gone")
		await b.wait()
		expect([b.notes(), b.marks().map(m => m.note).sort(), b.said.length]).toEqual([{ a: "new", b: "newer" }, ["new", "newer"], 1])
		b.s.removeMark("b")
		b.s.undo()
		b.s.change("b", { note: "last" })
		b.said[1].run!() // taken back already
		expect(b.notes()).toEqual({ a: "new", b: "last" })
	})
	it("keeps the last of quick changes, whatever became of the one before", async () => {
		const b = await start(), kept = () => b.marks().find(m => m.id === "b")!.col, white = () => b.s.change("b", { col: "#ffffff" })
		white()
		void b.s.undo() // while the first is on its way
		await b.wait()
		expect([b.s.get().marks[1].mark.col, kept()]).toEqual(["#000000", "#000000"])
		white()
		void b.s.undo()
		white()
		await b.wait()
		expect(kept()).toBe("#ffffff")
		void b.s.undo()
		await b.wait()
		b.fill()
		white()
		void b.s.undo()
		await b.wait()
		b.fill(false) // neither was kept
		white()
		await b.wait()
		expect(kept()).toBe("#ffffff")
	})
	it("says what the reader saw at a mark that is erased or put back, and leaves one alone that gets the colour it has", async () => {
		const b = await start()
		b.s.change("b", { note: "new" })
		b.s.removeMark("b")
		b.s.undo() // while both are on their way: any of them may not be kept
		await b.wait()
		expect(b.seen).toEqual([["new", "old"], ["erased", "new"], ["new", "old"]])
		b.s.removeMark("b")
		await b.wait()
		b.s.undo()
		await b.wait()
		expect([b.seen.slice(3), b.notes().b]).toEqual([[["erased", "new"], ["new", undefined]], "new"])
		b.s.change("b", { col: "#000000" })
		await b.wait()
		expect(b.seen).toHaveLength(5)
	})
	it("takes a note that was kept while it was written back as one", async () => {
		const b = await start()
		b.s.change("a", { note: "one" })
		await b.wait()
		b.s.change("a", { note: "one two" }, true)
		expect([b.notes().a, b.s.get().steps]).toEqual(["one two", 1])
		b.s.change("b", { col: "#ffffff" })
		b.s.change("a", { note: "one two three" }, true)
		expect(b.s.get().steps).toBe(3)
		b.s.undo()
		b.s.undo()
		expect(b.notes().a).toBe("one two")
		b.s.undo()
		await b.wait()
		expect([b.notes().a, b.marks().find(m => m.id === "a")!.note]).toEqual([undefined, undefined])
		expect(b.events.filter(e => e.e === "note")).toHaveLength(1)
	})
	it("shows a bookmark at once, one for a double press, and leaves it as the reader made it when it could not be kept", async () => {
		const b = await start(), shown = () => b.s.get().bookmarks.map(({ bookmark, page }) => [bookmark.text, page])
		await Promise.all([b.s.bookmark(), b.s.bookmark()])
		expect([shown(), b.bookmarks()]).toEqual([[["words", 0]], []])
		b.s.saveBookmark({ ...b.s.get().bookmarks[0].bookmark, text: "mine" })
		expect(shown()).toEqual([["mine", 0]])
		await b.wait()
		expect([shown(), b.bookmarks().map(x => x.text)]).toEqual([[["mine", 0]], ["mine"]])
		await b.s.bookmark()
		expect(shown()).toEqual([])
		await b.wait()
		b.said.at(-1)!.run!()
		await b.wait()
		expect(shown()).toEqual([["mine", 0]]) // on its page again
		b.fill()
		await b.s.bookmark()
		await b.wait()
		expect([shown(), b.said.at(-1)!.text]).toEqual([[], "This browser could not keep the change. Free some space, then try again."])
	})
	it("says what the reader saw at a bookmark, also when another device has changed it since", async () => {
		const b = await start(), save = (text: string, saw?: string) => (b.s.saveBookmark({ ...b.s.get().bookmarks[0].bookmark, text }, saw), b.wait())
		await b.s.bookmark()
		await b.wait()
		await save("mine")
		await save("mine too", "") // typed since before "mine" came from somewhere
		await b.s.bookmark()
		await b.wait()
		expect(b.seen).toEqual([["words", undefined], ["mine", "words"], ["mine too", ""], ["erased", "mine too"]])
	})
	it("takes back what the reader changed and nothing that another device did, before or after", async () => {
		const b = await start(), at = (id: string) => b.marks().filter(m => m.id === id).map(m => [m.col, m.note])[0], undo = () => (void b.s.undo(), b.wait())
		b.s.change("a", { note: "one" })
		await b.phone("a", { col: "#ff6666" })
		b.s.change("a", { note: "one two" }, true)
		await b.wait()
		await undo()
		expect([at("a"), b.s.get().steps]).toEqual([["#ff6666", undefined], 0])
		// and again only that
		b.s.go(20)
		b.s.change("a", { col: "#ffffff" })
		await b.wait()
		await undo()
		await b.phone("a", { note: "phone" })
		b.said.at(-1)!.run!()
		await b.wait()
		expect([at("a"), b.said.at(-1)!.text]).toEqual([["#ffffff", "phone"], "Undone on p. 1"])
		// a mark that was made comes back, one that the phone erased meanwhile does not
		const { id } = b.s.add({ k: "ink", col: "#000000", ink: [{ pg: 0, w: .01, p: [0, 0, 1, 1] }] })
		await b.wait()
		await undo()
		expect(at(id)).toBeUndefined()
		b.said.at(-1)!.run!()
		await b.wait()
		expect(at(id)).toEqual(["#000000", undefined])
		b.s.change("a", { col: "#000000" })
		await b.wait()
		await undo()
		await b.phone("a")
		b.said.at(-1)!.run!()
		await b.wait()
		expect([at("a"), b.s.get().marks.map(m => m.mark.id)]).toEqual([undefined, ["b", id]])
	})
	it("brings the old note back after it was cleared, kept so, and written anew", async () => {
		const b = await start()
		for (const notes of [[""], ["", "new"], ["old and", "", "new"]]) {
			for (const [n, note] of notes.entries()) {
				b.s.change("b", { note }, n > 0)
				await b.wait()
			}
			void b.s.undo()
			await b.wait()
			expect([b.notes().b, b.marks().find(m => m.id === "b")!.note, b.s.get().steps]).toEqual(["old", "old", 0])
		}
	})
	it("sets a bookmark at the words the reader sees while the book is laid out anew", async () => {
		const b = await start()
		b.s.go(10)
		void b.lay(30)
		void b.s.bookmark()
		await b.wait()
		expect([b.bookmarks().map(x => x.p), b.s.get().bookmarks.map(x => x.page), b.s.get().view!.shown]).toEqual([[.11], [21], [21]])
	})
	it("takes the bookmark away also when its page in a new layout is not known yet", async () => {
		const b = await start()
		b.s.go(10)
		await b.s.bookmark()
		await b.wait()
		void b.lay(30)
		while (b.s.get().view!.laid.pages !== 200)
			await vi.advanceTimersByTimeAsync(1)
		void b.s.bookmark()
		await b.wait()
		expect([b.said.map(x => x.text), b.bookmarks()]).toEqual([["Bookmark set on p. 11", "Bookmark deleted"], []])
	})
})
