import { expect, test } from "vitest"
import { afterClears, anchor, chapters, expectedPage, fileName, isPalm, joined, letters, merge, penWidths, valid } from "../src/core"

test("names of files made from a book's name", () => {
	expect(fileName("Flatland.epub")).toBe("Flatland.epub.json")
	expect(fileName('a/b:c*"d".pdf')).toBe("a_b_c__d_.pdf.json")
	const long = "Ă".repeat(150) + ".epub"
	expect(fileName(long)).toMatch(/^Ă{100}-[0-9a-f]+\.json$/)
	expect(fileName(long)).not.toBe(fileName("Ă".repeat(151) + ".epub"))
})

test("letters leave out accents, case and signs", () => {
	expect(letters("Trăm năm, trong CÕI người-ta!")).toBe("tramnamtrongcoinguoita")
})

test("chapter keys: same titles are counted, the pages before the first chapter have a key too", () => {
	const row = (title: string, page: number, level = 0) => ({ title, level, page })
	expect(chapters([row("Notes", 3), row("Notes", 9)], 12).map(c => [c.key, c.from, c.to])).toEqual([["@front", 0, 3], ["notes#0", 3, 9], ["notes#1", 9, 12]])
	expect(chapters([], 45).every(c => c.key.startsWith("@pages:"))).toBe(true)
})

test("AI results older than a clear are gone", () => {
	const ai = JSON.stringify({ version: 2, updated: 200, summaries: [{ key: "a#0", title: "A", text: "old", time: 50 }, { key: "b#0", title: "B", text: "new", time: 150 }], highlights: [] })
	const left = (cleared: object | string) => afterClears("ai/Book.epub.json", ai, typeof cleared === "string" ? cleared : JSON.stringify(cleared))
	expect(JSON.parse(left("")).summaries.length).toBe(2)
	expect(JSON.parse(left({ "Other.epub.json": { t: 900 } })).summaries.length).toBe(2)
	expect(JSON.parse(left({ "Book.epub.json": { t: 100 } })).summaries.map((s: { key: string }) => s.key)).toEqual(["b#0"])
	const none = left({ "*": { t: 900 } })
	expect(none === "" || JSON.parse(none).summaries.length === 0).toBe(true)
})

test("a page of another layout is scaled to this one", () => {
	expect(expectedPage(50, 100, 200)).toBeGreaterThanOrEqual(99)
	expect(expectedPage(50, 100, 200)).toBeLessThanOrEqual(101)
})

// the cases of the phone's ProfileMergeTest.java
const merged = (path: string, base: unknown, mine: unknown, theirs: unknown) => {
	const text = merge(path, base == null ? null : JSON.stringify(base), JSON.stringify(mine), JSON.stringify(theirs))
	return text == null ? null : JSON.parse(text)
}
const at = (p: number, t: number) => ({ p, t }), inBooks = (path: string, time: number) => ({ path, time })
const paths = (list: { path: string }[]) => list.map(x => x.path).sort()

test("an empty, cut-off or wrong kind of file is never merged", () => {
	for (const bad of ["", "  \n", '{"a.pdf":{"p":0.'])
		expect(valid("app-Progress.json", bad)).toBe(false)
	expect(valid("app-Recent.json", "{}")).toBe(false)
	expect(valid("app-Recent.json", "[]")).toBe(true)
	expect(() => merge("app-Progress.json", "{}", "{}", "")).toThrow("damaged")
	expect(merged("ai/a.json", {}, {}, {})).toBe(null)
})

test("places: each book on its own, the later read of one book wins", () => {
	expect(merged("app-Progress.json", { a: at(0.1, 100), b: at(0.1, 100) }, { a: at(0.5, 200), b: at(0.1, 100) }, { a: at(0.1, 100), b: at(0.7, 300) })).toEqual({ a: at(0.5, 200), b: at(0.7, 300) })
	expect(merged("app-Progress.json", { a: at(0.5, 100) }, { a: at(0.8, 200) }, { a: at(0.3, 300) })).toEqual({ a: at(0.3, 300) })
})

test("a deletion reaches the other side, unless the item changed there", () => {
	expect(Object.keys(merged("app-Bookmarks.json", { 100: { t: 100 }, 200: { t: 200 } }, { 200: { t: 200 } }, { 100: { t: 100 }, 200: { t: 200 }, 300: { t: 300 } }))).toEqual(["200", "300"])
	expect(merged("app-Progress.json", { a: at(0.1, 100) }, {}, { a: at(0.4, 200) })).toEqual({ a: at(0.4, 200) })
})

test("lists are joined by the book's name, tags as sets", () => {
	expect(paths(merged("app-Recent.json", null, [inBooks("/phone/a.pdf", 100), inBooks("/phone/b.pdf", 100)], [inBooks("/tablet/b.pdf", 300), inBooks("/tablet/c.pdf", 200)]))).toEqual(["/phone/a.pdf", "/tablet/b.pdf", "/tablet/c.pdf"])
	expect(paths(merged("app-Favorite.json", [inBooks("/b/a.pdf", 1), inBooks("/b/b.pdf", 1)], [inBooks("/b/b.pdf", 1)], [inBooks("/b/a.pdf", 1), inBooks("/b/b.pdf", 1), inBooks("/b/c.pdf", 2)]))).toEqual(["/b/b.pdf", "/b/c.pdf"])
	const tags = merged("app-Tags2.json", { novel: ["a", "b"], old: ["x"] }, { novel: ["a", "b", "c"] }, { novel: ["b"], old: ["x"], new: ["z"] })
	expect([tags.novel.sort(), "old" in tags, tags.new]).toEqual([["b", "c"], false, ["z"]])
})

test("marks: one made here, one made there, one erased, one changed on both", () => {
	const m = merged("marks/Book.epub.json", { a: { t: 1 }, b: { t: 1 }, e: { t: 1 } }, { a: { t: 1 }, c: { t: 2 }, e: { t: 7, col: "#5fb236" } }, { a: { t: 3, note: "x" }, b: { t: 1 }, d: { t: 2 }, e: { t: 5, col: "#ff6666" } })
	expect(m).toEqual({ a: { t: 3, note: "x" }, c: { t: 2 }, d: { t: 2 }, e: { t: 7, col: "#5fb236" } })
})

test("what a new mark keeps is what the phone keeps", () => {
	const words = "Mr. and Mrs. Dursley, of number four, Privet Drive, were proud to say that they were perfectly nor- mal, thank you very much.".split(" ")
	expect(anchor(words.slice(0, 7), words.slice(9), 4, 90)).toEqual({ pre: "mrandmrsdursleyofnumberfour".slice(-32), suf: letters(words.slice(9).join(" ")).slice(0, 32), pg: 4, pc: 90 })
	expect(anchor([], [], 0, 1)).toEqual({ pre: "", suf: "", pg: 0, pc: 1 })
	expect(joined(["perfectly", "nor-", "mal,", "thank\nyou"])).toBe("perfectly normal, thank you")
})

test("a pen line is as wide as it is pressed, without flicker, and a palm does not count", () => {
	expect(penWidths([0.1, 0.1, 0.1, 0.1, 0.5, 0.5, 0.5, 0.5]).map(w => +w.toFixed(1))).toEqual([0.6, 0.6, 0.6, 0.6, 1, 1, 1, 1])
	expect(penWidths([0.5, 0.5, 0.5, 0.5, 0.9, 0.5, 0.5, 0.5]).map(w => +w.toFixed(1))).toEqual(Array(8).fill(1))
	expect(penWidths([])).toEqual([])
	expect([isPalm(true, 0, 1), isPalm(false, 1000, 1299), isPalm(false, 1000, 1300), isPalm(false, 0, 5)]).toEqual([true, true, false, false])
})
