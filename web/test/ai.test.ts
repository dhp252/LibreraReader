// The AI menu and its screens, with the results that the phone stores. How they look is tried in a browser.
import { createElement, type ComponentType } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { beforeEach, describe, expect, it, vi } from "vitest"
import { chapters as chaptersIn } from "../src/core"
import * as tools from "../src/core/tools"
import { setSettings, usual } from "../src/state/settings"
import { aiOf } from "../src/sync/shape"
import type { AiFiles, Mark, TocRow } from "../src/types"
import type { Reading, ToolName } from "../src/reader/contract"
import { filesOf, made, T, told } from "./made"

// what is there of the data side and of a browser
const side = vi.hoisted(() => ({ on: true, keys: {} as Record<string, string> }))
vi.mock("../src/sync", () => ({ createData: () => ({ subscribe: () => () => {}, get: () => ({ writing: side, profile: "profile.X" }), aiKey: (kind: string) => side.keys[kind] }) }))
vi.stubGlobal("addEventListener", () => {})
const { default: AiPanel } = await import("../src/reader/ai")
const { groups } = await import("../src/reader/ai/Menu")
const { nameOf, OPENS } = await import("../src/reader/ai/rows")
const { marksIn } = await import("../src/reader/ai/Study")
const { laneOrder, mapRows } = await import("../src/reader/ai/BookMap")
const { newest } = await import("../src/reader/ai/Stored")
const { LeftOut, place: label } = await import("../src/reader/ai/whole")
const { exported, fileName } = await import("../src/reader/ai/exported")

const PAGES = 60, toc: TocRow[] = ["I", "II", "III", "IV", "V", "VI"].map((n, i) => ({ title: "Chapter " + n, level: 0, page: i * 10 })), chapters = chaptersIn(toc, PAGES)
const words = (chapter: number, n: number) => `words ${n} of chapter ${chapter + 1}`
const all = made(chapters, words), files = filesOf(all), none = filesOf({}), story = filesOf({ assist: told(chapters, PAGES, words) }), book = all.assist["skeleton:book"].line
const [one, two, three, , , six] = chapters.map(c => c.key)
const place = (page = 3, flow = true): tools.Place => ({ toc, pages: PAGES, page, chapter: chapters.find(c => page >= c.from && page < c.to), title: "A book", flow })

const SHORT = "Splitting work into steps makes the same people produce far more."

describe("the menu", () => {
	const ready = (files: AiFiles, chapter?: string) => tools.menu(files, chapter).filter(([, is]) => is).map(([row]) => row)
	it("has the groups of the phone, in its order", () => {
		const all = groups(tools.menu(none))
		expect(all.map(g => [g.head, g.rows.length])).toEqual([["HEAD_BOOK", 6], ["HEAD_CHAPTER", 7], ["HEAD_REMEMBER", 5], ["HEAD_EXPLORE", 3], ["HEAD_MORE", 3], ["HEAD_DANGER", 2]])
		expect(all[1].rows.map(([row]) => row)).toEqual(["IN_SHORT", "MARK_CHAPTER", "XRAY", "LENS", "PICTURE", "UPDATED", "ANOTHER_WAY"])
	})
	it("says what is ready for the book and for the reader's chapter", () => {
		expect(ready(none, one)).toEqual([])
		expect(ready(files, one)).toEqual(["SKELETON", "BOOK_MAP", "STUDY", "IN_SHORT", "MARK_CHAPTER", "XRAY", "LENS", "PICTURE", "UPDATED"])
		expect(ready(files, two)).toEqual(["SKELETON", "BOOK_MAP", "STUDY", "MARK_CHAPTER"]) // its X-ray was removed
		expect(ready(files)).toEqual(["SKELETON", "BOOK_MAP", "STUDY"])
		expect(ready(story)).toEqual(["WHOS_WHO"])
	})
	it("calls the whole book marked when every chapter is", () => {
		const highlights = all.ai.chapterKeys.map(key => ({ ...all.ai.highlights[1], key })), some = { ...all.ai, highlights: highlights.slice(1) }
		expect(ready(filesOf({ ai: { ...all.ai, highlights } }))).toEqual(["MARK_BOOK"])
		expect(ready(filesOf({ ai: some }))).toEqual([])
		expect(ready(filesOf({ ai: { ...some, emptyKeys: [one] } }))).toEqual(["MARK_BOOK"]) // one had nothing to mark
	})
	it("a file that cannot be read has nothing, and one that some device cleared neither", () => {
		expect(ready({ ai: "{", assist: {}, study: "[", map: "" }, one)).toEqual([])
		expect(ready(filesOf(all, { "A book.epub.json": { t: T + 1 } }), one)).toEqual([])
		expect(ready(filesOf(all, { "*": { t: T } }), one)).toHaveLength(9)
	})
	it("knows the chapters that have a result; a recall that was only offered is none", () => {
		const has = tools.stored(files, [one, two, three])
		expect([has.IN_SHORT, has.MARK_CHAPTER, has.XRAY, has.RECALL]).toEqual([[true, false, false], [true, true, false], [true, false, false], [true, false, false]])
	})
})

describe("the results", () => {
	it("skeleton: the parts of this copy with their lines", () => {
		const s = tools.skeleton(files, place(13))!
		expect(s.parts.map(p => [p.title, p.line, p.here, p.conclusion, p.optional])).toEqual(chapters.map((c, i) => [c.title, `What chapter ${i + 1} says in one line.`, i === 1, i === 5, i === 1]))
		expect([s.line, s.conclusion, s.fromStudy, s.time]).toEqual([book, 5, false, T])
		const study = tools.skeleton(filesOf({ study: all.study }), place())!
		expect([study.fromStudy, study.line, study.parts[2].line]).toEqual([true, "Work, not gold, makes nations rich.", "Chapter 3 in a line."])
		expect(tools.skeleton(none, place())).toBeUndefined()
	})
	it("study: the preview with the answers and what the AI said to them", () => {
		const s = tools.study(files)!
		expect([s.on, s.read, s.skim, s.skip, s.minutes < s.fullMinutes]).toEqual([true, 1, 1, 1, true])
		expect(s.chapters[0]).toMatchObject({ key: one, a: ["The amount people make.", ""], fb: { items: [{ q: 0, v: "right" }, { q: 1, v: "missed" }] }, branch: [{ kids: [{ text: "Pins" }] }] })
		expect(tools.study(none)).toBeUndefined()
		const file: Record<string, any> = all.study, told = (more: object) => tools.study(filesOf({ study: { ...file, [one]: { ...file[one], fb: { ...file[one].fb, ...more } } } }))!.chapters[0].fb!
		expect(told({ recall: "## Recall\nThe pins." })).toMatchObject({ recall: "The pins.", text: "" }) // each answer has its own line already
		expect(told({ items: [] }).text).toBe("A good start.")
	})
	it("book map: up to the reader's chapter, and no arc without its ends", () => {
		const map = { ...all.map, "@book": { ...all.map["@book"], arcs: [...all.map["@book"].arcs, { from: "1.1", to: "9.9", type: "needs", why: "" }] } }
		expect(tools.bookMap(files, place(13))!.whole).toBe(true) // for a studied book
		const m = tools.bookMap(filesOf({ map }), place(13))!
		expect([m.reader, m.whole, m.chapters.map(c => c.key), m.moments.length, m.arcs.length, m.key.length > 0]).toEqual([2, false, chapters.slice(0, 5).map(c => c.key), 15, 2, true])
		expect(tools.bookMap(filesOf({ map }), place(13), true)!.whole).toBe(true)
		expect(tools.bookMap(none, place())).toBeUndefined()
		expect(tools.bookMap(filesOf({ map: {} as never }), place())).toBeUndefined()
	})
	it("who's who: nothing of a later page", () => {
		const at = tools.cast(story, place(39))!, names = (c: tools.Cast) => [...c.groups.flatMap(g => g.people), ...c.also].map(p => p.name)
		expect([at.state, names(at), at.groups[0].people[0].now, at.ties.length]).toEqual(["at", ["Elizabeth Bennet", "Jane Bennet", "Mr. Collins", "Mr. Darcy", "Mrs. Hill"], "Walks home", 3])
		const back = tools.cast(story, place(9))!
		expect([back.state, names(back), back.groups[0].people[0].now, back.ties.length]).toEqual(["before", ["Elizabeth Bennet", "Jane Bennet"], "", 1])
		expect(tools.cast(story, place(55))!.state).toBe("past")
		const then = tools.timeline(story, place(9))!
		expect([then.moments.map(m => m.line), then.here, then.plan, then.hidden > 0]).toEqual([["A rich man takes the house nearby."], "", undefined, true])
		expect(tools.timeline(story, place(39))).toMatchObject({ here: "Longbourn", next: "A visit is due.", plan: { what: "Miles to London" } })
	})
	it("chapter in short, X-ray, lens, pictures, updates, recall", () => {
		expect(tools.zoom(files, one)).toMatchObject({ line: SHORT, sections: [{ blocks: [{ sentences: [{}, {}] }, { fold: true, percent: 12 }] }, {}], claims: [{ kind: "claim" }, { kind: "evidence" }, { kind: "caveat" }] })
		expect(tools.xray(files, one)).toMatchObject({ rated: true, stale: false, weakest: { title: "Three reasons, no measure" }, nodes: [{ id: 1, depth: 0, support: 2, caveats: 1, strength: "strong", bars: 3 }, { id: 2, depth: 1 }, { id: 3 }, { id: 4, role: "CAVEAT" }, { id: 5, weak: true, bars: 1 }] })
		expect(tools.xray(files, two)).toMatchObject({ rated: false, nodes: [{ text: "Trade divides the work", bars: 0 }] })
		expect(tools.xray(files, three)).toBeUndefined()
		expect(tools.lens(files, one)).toMatchObject({ lensName: "Software", rows: [{ ladder: { principle: "Do one thing" } }, {}] })
		expect(tools.pictures(files, one)).toMatchObject({ pictures: [{ kind: "process" }, { kind: "table" }, { kind: "loop" }], sim: { inputs: [{ id: "men" }, { id: "split" }] } })
		expect(tools.updated(files, one)).toMatchObject({ first_published: 1776, notes: [{ kind: "source" }, { kind: "newer" }], objection: { strength: "strong", pushed: { who: "Karl Marx" } } })
		expect(tools.recall(files, one)).toMatchObject({ got: 50, ideas: [{ state: "remembered" }, { state: "missed" }] })
		expect(tools.recall(files, three)).toBeUndefined()
		for (const read of [tools.zoom, tools.xray, tools.lens, tools.pictures, tools.updated, tools.recall])
			expect(read(none, one)).toBeUndefined()
	})
	it("a simulation follows its inputs, within what they allow", () => {
		expect(tools.simulate(files, one, {}, 5)).toMatchObject({ values: { men: 10, split: 1 }, outputs: ["48,000"], preset: 1, inputs: ["10", "Yes"], curve: [0, 0.25, 0.5, 0.75, 1] })
		expect(tools.simulate(files, one, { men: 1, split: 0 })).toMatchObject({ outputs: ["20"], preset: 0, inputs: ["1", "No"] })
		expect(tools.simulate(files, one, { men: 99.4 }).values.men).toBe(20)
	})
})

describe("export", () => {
	const reading = (files: AiFiles): Parameters<typeof exported>[0] => ({
		book: { key: "A book.epub", title: "A book", author: "Someone" }, opened: {}, laid: { toc, pages: PAGES, chapters }, aiFiles: files,
		marks: [{ page: 12, mark: { id: "a", t: 1, k: "highlight", col: "#ffd400", q: "marked words", note: "my note" } }, { mark: { id: "b", t: 1, k: "highlight", col: "#ffd400", q: "lost words" } }, { page: 3, mark: { id: "c", t: 1, k: "ink", col: "#ffd400" } }],
		bookmarks: [{ page: 20, bookmark: { t: 1, book: "A book.epub", path: "", text: "come back" } }],
	}) as unknown as Parameters<typeof exported>[0]
	it("has the reader's notes and what the AI made", () => {
		const text = exported(reading(files), place(), new Date(2026, 11, 5))!
		for (const part of ["# A book", "Someone", "2026-12-05", "marked words", "my note", "come back", book, "Most of the gain comes from dividing the work.", "How work, markets and prices make a nation rich."])
			expect(text).toContain(part)
		expect(text).not.toContain("lost words")
	})
	it("makes no file of nothing, and a name that every system takes", () => {
		expect(exported({ ...reading(none), marks: [], bookmarks: [] }, place())).toBeUndefined()
		expect(["A: b/c?", "  ", "x".repeat(200)].map(fileName)).toEqual(["A_ b_c_.md", "notes.md", "x".repeat(120) + ".md"])
	})
})

describe("the book map", () => {
	it("puts lanes that meet next to each other", () => {
		const at = laneOrder(["a", "b", "c"], [{ lanes: ["a", "c"] }, { lanes: ["a", "c"] }, { lanes: ["b"] }])
		expect(Math.abs(at.a - at.c)).toBe(1)
		expect(laneOrder(["a", "b"], [])).toEqual({ a: 0, b: 1 })
	})
	it("ends at the reader, with the key moments or all of them", () => {
		const m = { ...tools.bookMap(filesOf({ map: all.map }), place(13))!, key: ["1.1", "2.2"] }, shape = (rows: ReturnType<typeof mapRows>) => rows.map(r => r === "here" ? r : "chapter" in r ? r.chapter.n : r.moment.id)
		expect(shape(mapRows(m, false, []))).toEqual([1, "1.1", 2, "2.2", "here"])
		expect(shape(mapRows(m, false, [2]))).toEqual([1, "1.1", 2, "2.1", "2.2", "2.3", "here"])
		expect(shape(mapRows({ ...m, whole: true }, true, []))).toHaveLength(20)
	})
})

describe("the screens", () => {
	const reading = (panel: ToolName | "ai", files: AiFiles, page = 3, about?: string) => {
		const at = place(page)
		return { panel, about, page, shown: [page], chapter: at.chapter, aiFiles: files, ai: aiOf("A book.epub", files.ai && JSON.parse(files.ai), undefined), book: { key: "A book.epub", title: "A book", author: "" }, opened: { flow: true }, laid: { toc, pages: PAGES, chapters }, marks: [], bookmarks: [] } as unknown as Reading
	}
	const html = (...of: Parameters<typeof reading>) => renderToStaticMarkup(createElement(AiPanel as ComponentType<{ r: Reading, onClose: () => void }>, { r: reading(...of), onClose() {} }))
	beforeEach(() => {
		setSettings({ ...usual, lang: "en" })
		Object.assign(side, { on: true, keys: {} })
	})

	it("the menu marks what is ready, and says what is only on the phone", () => {
		const text = html("ai", files), row = (name: string) => text.slice(text.lastIndexOf("<button", text.indexOf(`<span>${name}</span>`))).split("</button>")[0]
		expect(row("Argument X-ray")).toContain(">Ready<")
		expect(row("Who&#x27;s who")).not.toContain(">Ready<")
		expect(row("Study panel")).toContain(">Ready<") // the book is being studied
		expect(row("Today&#x27;s review")).toMatch(/aria-disabled="true".*Phone only for now/)
		expect(html("ai", none)).not.toContain(">Ready<")
		setSettings({ lang: "vi" })
		expect(html("ai", files)).toMatch(/Cuốn sách này.*Khung sườn trước.*Sẵn sàng.*Chương này.*Ghi nhớ.*Khám phá.*Vùng nguy hiểm/s)
	})
	const shows: [ToolName, string[]][] = [
		["skeleton", ["What chapter 3 says in one line.", "The conclusion is in the last chapter."]], ["map", ["Labour", "Work is divided (1)"]], ["study", ["Work, not gold, makes nations rich.", "What does dividing work change?"]],
		["short", ["Most of the gain comes from dividing the work.", "<li>Machines</li>"]], ["passages", ["Dividing work makes it productive", words(0, 2)]], ["marked", ["2 of 6 chapters", words(1, 0)]], ["xray", ["Three reasons, no measure", "The workshop was poor"]],
		["lens", ["Like a hot code path.", "A pin cannot".toLowerCase()]], ["picture", ["Straighten it", "Alone or together", "Bigger market", "Pins in a day"]], ["updated", ["Learning by doing", "Dull work dulls people.", "Karl Marx"]], ["recall", ["Many people, one task each.", "Three reasons why"]], ["stored", ["Book map", "2 of 6", "Argument X-ray"]],
	]
	it.each(shows)("%s shows what is stored, and says so when nothing is", (panel, parts) => {
		const text = html(panel, files)
		for (const part of parts)
			expect(text).toContain(part)
		expect(html(panel, none)).toMatch(/Nothing (is )?stored for this (book|chapter)|6 chapters, none (marked|read) yet/)
	})
	it("who's who hides what comes later", () => {
		expect(html("people", story, 39)).toContain("Mr. Darcy")
		expect(html("people", story, 9)).not.toContain("Darcy")
	})
	it("opens the chapter it is asked for, and leads to those that have a result", () => {
		expect(html("passages", files, 3, two)).toContain(words(1, 0))
		expect(html("lens", files, 25)).toContain("1 other chapter has it")
		expect(html("passages", filesOf({ ai: { ...all.ai, emptyKeys: [three] } }), 25)).toContain("nothing to mark")
		expect(html("short", files, 3, "@book")).toContain("<strong>short</strong>")
	})
	it("text of a result is never markup", () => {
		const evil = "<img src=x onerror=alert(1)>", item = { ...all.assist["lens:bridge:" + one], rows: [{ idea: evil, yours: evil, quote: evil }], breaks: evil }
		expect(html("lens", filesOf({ assist: { ["lens:bridge:" + one]: item } }))).not.toContain("<img")
	})
	it("has a screen for every row that opens one", () => {
		for (const panel of new Set(Object.values(OPENS)))
			expect(html(panel, none), panel).toContain("<h2")
	})
	// and "lens", once the lens is read from the library
	const HERE: ToolName[] = ["skeleton", "study", "map", "people", "marked", "short", "passages", "xray", "picture", "updated", "recall"]
	it("each tool that can be made here asks for a service first, and then has its button", () => {
		for (const panel of HERE)
			expect(html(panel, none), panel).toContain(">Set up AI here<")
		side.keys.claude = "a-key"
		expect(html("recall", none)).toContain("Write what you remember first.")
		for (const panel of HERE.filter(p => p !== "recall"))
			expect(html(panel, none), panel).toMatch(/Sends .* to Claude with your key[.,].* The result goes to your other devices\./)
		side.on = false
		expect(html("passages", none)).toContain("The result stays in this browser")
		setSettings({ aiService: "openai", openaiUrl: "http://localhost:1234/v1", openaiModel: "a-model" })
		expect(html("passages", none)).toContain("to localhost with your key")
		expect(html("passages", none)).not.toContain("Set up AI here")
	})
	it("a result there is can be made again, by a quiet button that asks first", () => {
		expect(html("xray", files)).not.toMatch(/Set up AI|Sends the/)
		side.keys.claude = "a-key"
		const text = html("xray", files)
		expect(text).toMatch(/btn btn-ghost[^>]*>(?:(?!<\/button>).)*(again|Rate)/)
		expect(text).not.toContain("Sends the")
	})
	it("long work says how much is left, and what an earlier run left out", () => {
		side.keys.claude = "a-key"
		expect(html("marked", none)).toMatch(/Mark the whole book<.*Sends the text of these 6 chapters to Claude/s)
		expect(html("marked", files)).toMatch(/2 of 6 chapters are marked\..*6 ideas so far\. 4 chapters are left\..*Go on with the 4 left/s)
		setSettings({ runs: { ["marks profile.X/A book.epub"]: { row: "MARK_BOOK", n: 3, of: 6, stopped: true, left: [{ key: three, title: "Chapter III", why: "declined" }, { key: one, title: "Chapter I", why: "cut" }] } } })
		const text = html("marked", files)
		expect(text).toContain("1 chapter was left out.") // the other one was made meanwhile
		expect(text).toContain("“Chapter III”: the model declined it.")
		// every chapter made, by this copy's list, and asked for again: what was made before does not count
		const done = filesOf({ ai: { ...all.ai, emptyKeys: chapters.slice(2).map(c => c.key) } })
		expect(html("marked", done)).toMatch(/All 6 chapters are marked\..*btn btn-ghost[^>]*>(?:(?!<\/button>).)*Mark all chapters again/s)
		setSettings({ runs: { ["marks profile.X/A book.epub"]: { row: "MARK_BOOK", since: T + 1, none: [three], n: 1, of: 6, stopped: true, left: [] } } })
		expect(html("marked", done)).toMatch(/1 of 6 chapters are marked again\.<\/b> The others still have their older passages\..*Go on with the 5 left.*Keep the older ones/s)
		setSettings({ runs: { ["marks profile.X/A book.epub"]: { row: "MARK_BOOK", since: T + 1, n: 0, of: 6, stopped: false, left: [] } } })
		expect(html("marked", done)).toMatch(/0 of 6 chapters are marked again\..*Go on with the 6 left/s)
	})
	it("the menu counts what is done by now, whoever did it", () => {
		const row = (files: AiFiles) => {
			const text = html("ai", files)
			return text.slice(text.lastIndexOf("<button", text.indexOf("<span>Mark the whole book</span>"))).split("</button>")[0]
		}
		setSettings({ runs: { ["marks profile.X/A book.epub"]: { row: "MARK_BOOK", n: 1, of: 6, stopped: true, left: [] } } })
		expect(row(files)).toContain(">2 of 6<")
		const done = row(filesOf({ ai: { ...all.ai, emptyKeys: chapters.slice(2).map(c => c.key) } }))
		expect(done).not.toContain("of 6")
		expect(done).toContain(">Ready<")
	})
	it("a chapter that was left out is named as in the list, also without a title", () => {
		const parts = [{ key: "@front", title: "", from: 0, to: 20 }, { key: "@pages:20", title: "", from: 20, to: 40 }]
		setSettings({ runs: { ["map profile.X/A book.epub"]: { row: "BOOK_MAP", n: 0, of: 2, stopped: true, left: parts.map(({ key }) => ({ key, title: "", why: "declined" })) } } })
		const text = renderToStaticMarkup(createElement(LeftOut, { what: "map", book: "A book.epub", todo: parts }))
		expect(text).toMatch(/2 chapters were left out\..*“Pages 21 to 40”: the model declined it\./)
		expect(text).not.toContain("@")
	})
	it("places that the phone's code writes are in the language of the reader", () => {
		setSettings({ lang: "vi" })
		expect(["the opening pages", "the opening pages – Ch. 12", "p. 3", "p. 1–40", "Ch. 2 – p. 7", "Ch. 12"].map(label)).toEqual(["những trang đầu", "những trang đầu – Ch. 12", "tr. 3", "tr. 1–40", "Ch. 2 – tr. 7", "Ch. 12"])
	})
	it("the map is drawn from chapters that are kept, and what comes after it is said", () => {
		side.keys.claude = "a-key"
		const { "@book": drawn, ...some } = all.map as Record<string, object>, read = { ...some, [six]: { ...some[one] } }
		expect(html("map", filesOf({ map: read }))).toMatch(/All 6 chapters are read\..*Draw the map<.*It takes one request/s)
		expect(html("map", filesOf({ map: { ...read, "@book": drawn } }))).toMatch(/Chapters have come since the map was drawn\..*Update the map</s)
		expect(html("map", filesOf({ map: { ...read, "@book": { ...drawn, chapters: chapters.map(c => c.key) } } }))).toMatch(/btn btn-ghost[^>]*>(?:(?!<\/button>).)*Build it again/s)
		expect(html("map", files)).toMatch(/1 chapter is not on the map yet\..*Go on: 1 chapter missing/s)
		expect(html("map", none)).not.toContain("Use the ideas already marked")
		expect(html("map", filesOf({ ai: all.ai }))).toMatch(/Use the ideas already marked.*Draw the book map/s)
	})
	it("who's who reads no further than the page", () => {
		side.keys.claude = "a-key"
		expect(html("people", none, 3)).toMatch(/Find the people<.*Sends pages 1 to 4 to Claude with your key, and never anything after your page\./s)
		expect(html("people", none, 0)).toMatch(/Sends page 1 to Claude/)
		// scrolled, the page the reader is at can be the second one on the screen
		const at = { ...reading("people", none, 3), shown: [2, 3] }
		expect(renderToStaticMarkup(createElement(AiPanel as ComponentType<{ r: Reading, onClose: () => void }>, { r: at, onClose() {} }))).toMatch(/Sends pages 1 to 3 to Claude/)
	})
	it("a chapter this copy lacks has nothing to ask about", () => {
		side.keys.claude = "a-key"
		const text = html("passages", filesOf({ ai: { ...all.ai, highlights: [...all.ai.highlights, { ...all.ai.highlights[0], key: "0|A lost chapter" }] } }), 3, "0|A lost chapter")
		expect(text).toContain(words(0, 2))
		expect(text).not.toMatch(/again|Sends/)
	})
	it("the menu can clear what an AI made", () => {
		const text = html("ai", files)
		for (const name of ["CLEAR_ALL", "CLEAR_EVERY_BOOK"] as const)
			expect(text.slice(text.lastIndexOf("<button", text.indexOf(`<span>${nameOf(name)}</span>`))).split("</button>")[0]).not.toContain("aria-disabled")
	})
	it("the marks of a chapter go along with its answers", () => {
		const mark = (page: number | undefined, more: Partial<Mark>) => ({ page, mark: { id: "m", t: 1, ct: 1, k: "highlight", col: "#ffd400", ...more } satisfies Mark })
		expect(marksIn([mark(3, { q: "ten pins " }), mark(4, { q: "a day", note: "why?" }), mark(5, { k: "ink" }), mark(10, { q: "later" }), mark(undefined, { q: "lost" }), mark(6, { note: "only a note" })], chapters[0])).toEqual(['"ten pins"', '"a day" (note: why?)', "(note: only a note)"])
	})
	it("takes the newest of a tool's results", () => {
		const ai = aiOf("A book.epub", all.ai, undefined)
		expect(newest("XRAY", ai, files)).toEqual({ model: "a-model", time: T })
		expect(newest("UPDATED", ai, none)).toEqual({})
	})
})
