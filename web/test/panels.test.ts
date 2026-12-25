// The rules behind the panels of the open book; how they look is tried in a browser.
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it, vi } from "vitest"
import type { Hit, LaidOut } from "../src/engine/api"
import { isBook } from "../src/sync/may"
import type { AiBook, AiFiles, Chapter, TocRow } from "../src/types"

// the panels use the kit, which asks the data side for covers, and the shell, which listens to the browser
vi.stubGlobal("addEventListener", () => {})
vi.mock("../src/sync", () => ({ createData: () => ({ subscribe: () => () => {}, get: () => ({ books: [] }) }) }))
const { chaptersOf, madeFor } = await import("../src/reader/ai/chapters")
const { passages } = await import("../src/reader/ai/Passages")
const { branches, entryAt } = await import("../src/reader/panels/Contents")
const { Markdown } = await import("../src/reader/panels/Markdown")
const { inOrder } = await import("../src/reader/panels/Notes")
const { placed } = await import("../src/reader/panels/NotePopover")
const { byChapter, step } = await import("../src/reader/panels/Search")
const { KINDS, takenWords, whyNot } = await import("../src/screens/Adding")

const rows = (...r: [string, number, number][]): TocRow[] => r.map(([title, level, page]) => ({ title, level, page }))
const chapter = (key: string, from: number, to: number): Chapter => ({ key, title: key.toUpperCase(), from, to })

describe("adding books", () => {
	const inside = (folder: string, ...paths: string[]) => takenWords(paths.map(path => ({ file: new File([], "x"), name: path.split("/").pop()!, there: { path, tag: "1" } })), folder)
	const taken = (...paths: string[]) => inside("", ...paths)
	it("asks about the names that are taken, and says where they are", () => {
		expect(taken("Dune.epub")[0]).toBe("This name is already there.")
		expect(taken("Dune.epub")[1]).toMatch(/^“Dune.epub” is in Books\. Replace /)
		expect(taken("Poems/Old ones/Dune.epub")[1]).toMatch(/^“Dune.epub” is in Old ones\./)
		expect(taken("a.pdf", "b.pdf", "c.pdf", "d.pdf", "e.pdf")).toEqual(["5 of these names are already there:", expect.stringMatching(/^“a.pdf”, “b.pdf”, “c.pdf” and 2 more\. /)])
		// those in another folder than the one shown first, with its name: Replace would put the new file there
		expect(inside("Physics", "Physics/1.pdf", "Physics/2.pdf", "History/3.pdf", "Books of old/4.pdf")[1]).toMatch(/^“3.pdf” \(in History\), “4.pdf” \(in Books of old\), “1.pdf” and 1 more\. /)
		expect(inside("Physics", "1.pdf", "Physics/2.pdf")[1]).toMatch(/^“1.pdf” \(in Books\), “2.pdf”\. /)
	})
	it("promises nothing about files that did not get there", () => {
		for (const problem of [{ kind: "offline" }, { kind: "full", status: 507 }, { kind: "server", status: 403 }, { kind: "server", status: 500 }, { kind: "big" }, { kind: "taken" }, { kind: "door", status: 401 }, { kind: "file" }] as const)
			expect(whyNot(problem)).not.toMatch(/stays? here|stays? in this browser|goes on|listing|undefined/)
	})
	it("the file dialog shows what can go in", () => {
		expect(KINDS.split(",").filter(kind => !isBook("x" + kind))).toEqual([])
	})
})

describe("contents", () => {
	const toc = rows(["Preface", 0, 0], ["Book I", 0, -1], ["1", 1, 4], ["1a", 2, 4], ["2", 1, 9], ["Notes", 0, 30])
	it("nests by level and knows where each branch ends", () => {
		const top = branches(toc)
		expect(top.map(b => [b.row.title, b.end])).toEqual([["Preface", 0], ["Book I", 4], ["Notes", 5]])
		expect(top[1].below.map(b => [b.row.title, b.below.length])).toEqual([["1", 1], ["2", 0]])
	})
	it("takes a list that starts deep or skips levels", () => {
		expect(branches(rows(["a", 2, 1], ["b", 0, 2], ["c", 3, 3])).map(b => b.row.title)).toEqual(["a", "b"])
	})
	it("finds the entry of a page, whatever leads nowhere or stands out of order", () => {
		expect([0, 3, 4, 9, 99].map(p => entryAt(toc, p))).toEqual([0, 0, 3, 4, 5])
		expect(entryAt(rows(["late", 0, 20], ["early", 0, 5]), 25)).toBe(0)
		expect(entryAt(rows(["first", 0, 3]), 1)).toBe(-1)
	})
})

describe("search", () => {
	const hits = [3, 3, 8, 20].map((page, i): Hit => ({ page, nth: i % 2, before: "", hit: "x", after: "" }))
	const found = (done: boolean, page = 21) => ({ laid: {} as LaidOut, query: "x", hits, page, done })
	it("goes on from the chosen hit, or from the page, and round at the ends", () => {
		expect(step(found(true), 1, 5)).toBe(hits[2])
		expect(step(found(true), -1, 5)).toBe(hits[1])
		expect(step(found(true), 1, 3, hits[0])).toBe(hits[1])
		expect(step(found(true), 1, 20, hits[3])).toBe(hits[0])
		expect(step(found(true), -1, 3, hits[0])).toBe(hits[3])
		expect(step({ ...found(true), hits: [] }, 1, 0)).toBeUndefined()
	})
	it("waits while the search has not come that far", () => {
		expect(step(found(false), 1, 25)).toBeUndefined()
		expect(step(found(false), 1, 20, hits[3])).toBeUndefined()
		expect(step(found(false, 21), -1, 200)).toBeUndefined()
	})
	it("puts hits under their chapters and leaves out those without", () => {
		const groups = byChapter(hits, [chapter("a", 0, 5), chapter("b", 5, 8), chapter("c", 8, 40)])
		expect(groups.map(g => [g.chapter.key, g.hits.length])).toEqual([["a", 2], ["c", 2]])
	})
})

describe("notes", () => {
	it("keeps the order of the book and puts what is lost last", () => {
		const mark = (id: string, page?: number) => ({ mark: { id, t: 1, ct: 1, k: "highlight" as const, col: "#ffd400" }, page })
		const bookmark = (t: number, page: number) => ({ bookmark: { t, book: "b", text: "w", p: 0.1, floating: false }, page })
		const list = inOrder({ marks: [mark("lost", -1), mark("one", 0), mark("two", 7)], bookmarks: [bookmark(5, 3)] })
		expect(list.map(i => i.id)).toEqual(["one", "b5", "two", "lost"])
	})
})

describe("stored results", () => {
	const quote = { text: "words", category: "main" }
	it("joins by key in the order of the book; what fits no chapter comes last with its own title", () => {
		const ai: AiBook = {
			version: 2, summaries: [{ key: "@book", title: "", text: "all" }, { key: "gone#0", title: "Gone", text: "g" }, { key: "b#0", title: "old b", text: "b" }],
			highlights: [{ key: "a#0", title: "a", quotes: [quote] }, { key: "b#0", title: "b", quotes: [] }],
		}
		const files: AiFiles = { ai: JSON.stringify({ ...ai, highlights: [{ ...ai.highlights[0], ideas: [{ id: 1, text: "why", category: "main" }] }] }), assist: { "zoom:c#0": { title: "c" }, "recall:lost#0": {}, "recall:c#0": { state: "declined" }, "skeleton:book": {}, "topic:x": {} }, study: "", map: "" }
		const list = chaptersOf(ai, files, [chapter("a#0", 0, 3), chapter("b#0", 3, 9), chapter("c#0", 9, 12)])
		expect(list.map(s => [s.key, s.title, !!s.chapter])).toEqual([["a#0", "A#0", true], ["b#0", "B#0", true], ["c#0", "C#0", true], ["gone#0", "Gone", false], ["lost#0", "lost", false]])
		expect(madeFor(files, "IN_SHORT", list)).toEqual([false, true, true, true, false])
		expect(madeFor(files, "MARK_CHAPTER", list)).toEqual([true, false, false, false, false])
		expect(madeFor(files, "RECALL", list)).toEqual([false, false, false, false, false])
	})
	it("puts the passages of one idea together", () => {
		const list = passages(["one", "two", undefined, "one"].map((idea, i) => ({ text: String(i), idea })))
		expect(list.map(q => q.text)).toEqual(["2", "0", "3", "1"])
	})
})

describe("Markdown", () => {
	const html = (text: string) => renderToStaticMarkup(createElement(Markdown, { text })).replace(/^<div class="prose">|<\/div>$/g, "")
	it("knows paragraphs, headings, lists, bold and italic", () => {
		expect(html("## Head\nOne **two** *three*\nstill one\n\nNext")).toBe("<h4>Head</h4><p>One <strong>two</strong> <em>three</em>\nstill one</p><p>Next</p>")
		expect(html("- a\n- **b *c***\n\n3. x\n4) y")).toBe('<ul><li>a</li><li><strong>b <em>c</em></strong></li></ul><ol start="3"><li>x</li><li>y</li></ol>')
	})
	it("leaves everything else as text", () => {
		expect(html("<img src=x> [a](javascript:x)")).toBe("<p>&lt;img src=x&gt; [a](javascript:x)</p>")
		expect(html("2 * 3 * 4, snake_case_name, 5 ** 2")).toBe("<p>2 * 3 * 4, snake_case_name, 5 ** 2</p>")
	})
	it("is quick with a long text of loose stars", () => {
		const start = performance.now()
		html("*a **b ".repeat(4000))
		expect(performance.now() - start).toBeLessThan(1000)
	})
})

describe("the note", () => {
	const sign = (left: number, top: number) => ({ left, top, right: left + 10, bottom: top + 16 })
	it("stays inside the screen, on the side with room", () => {
		const under = placed(sign(5, 100), 1280, 800), over = placed(sign(1270, 700), 1280, 800)
		expect([under.left, under.top, under.bottom]).toEqual([12, 124, undefined])
		expect([over.left, over.top, over.bottom]).toEqual([888, undefined, 108])
		expect(placed(sign(100, 200), 380, 400).width).toBe(356)
		expect(over.height).toBeLessThanOrEqual(700)
	})
})
