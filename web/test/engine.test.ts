import { afterEach, expect, test, vi } from "vitest"
import { letters } from "../src/core"
import { BROKEN, outOfMemory, PASSWORD } from "../src/engine/api"
import type { Book } from "../src/engine/book"
import { usualStyle } from "../src/engine/style"
import type { Mark } from "../src/types"
import { mupdf, openBook } from "./engine"
import { epub, prose, zip } from "./make"

const phone = { width: 340, height: 600, style: { ...usualStyle, size: 17 } }, desk = { width: 520, height: 760, style: usualStyle }
let book: Book | undefined
afterEach(() => book?.close())
async function open(bytes: Uint8Array, name = "x.epub", password?: string) {
	const o = await openBook(bytes, name, password)
	book = o.book
	return o
}
const novel = () => epub({
	title: "Tên sách", author: "Ai Đó",
	chapters: [1, 2, 3].map(n => ({ title: `Chapter ${n}`, body: `<h2>Chapter ${n}</h2>${prose(3000, n)}<p>Người ta đứng ở bến đò số ${n}, chờ một chuyến phà.</p>${prose(1500, n + 50)}` })),
})
const wordsOn = (b: Book, page: number, from: number, n: number) => b.words(page).words.slice(from, from + n)
const textMark = (b: Book, pages: number, page: number, from: number, n: number): Mark => {
	const w = b.words(page).words
	return { id: "m1", t: 1, ct: 1, k: "highlight", col: "#ffd400", q: w.slice(from, from + n).join(" "), txt: { pre: letters(w.slice(0, from).join(" ")).slice(-32), suf: letters(w.slice(from + n).join(" ")).slice(0, 32), pg: page, pc: pages } }
}

test("a book tells its title, chapters and their keys", async () => {
	const { opened, book } = await open(novel())
	expect(opened).toEqual({ flow: true, title: "Tên sách", author: "Ai Đó" })
	const l = book.layout(desk)
	expect(l.toc.map(r => r.title)).toEqual(["Chapter 1", "Chapter 2", "Chapter 3"])
	expect(l.chapters.map(c => c.key)).toEqual(["chapter 1#0", "chapter 2#0", "chapter 3#0"])
	expect(l.chapters.at(-1)!.to).toBe(l.pages)
})

test("a place read on the phone is found in this layout", async () => {
	const { book } = await open(novel())
	const { pages } = book.layout(phone), places = [0, 7, Math.floor(pages / 2), pages - 1].map(n => book.place(n))
	book.layout(desk)
	const { pages: now } = book.layout(desk), text = (n: number) => n < now ? letters(book.words(n).words.join(" ")) : ""
	for (const at of places) {
		const page = book.locate(at), here = text(page), from = (here + text(page + 1)).indexOf(letters(at.pt).slice(0, 24))
		expect(from).toBeGreaterThanOrEqual(0)
		expect(from).toBeLessThan(here.length)
	}
	expect(new TextEncoder().encode(places[1].pt).length).toBeLessThanOrEqual(127)
})

test("without its words, or with others, a place is its share of the book", async () => {
	const { book } = await open(novel()), { pages } = book.layout(desk)
	expect(book.locate({ p: 1 })).toBe(pages - 1)
	expect(book.locate({ p: 0 })).toBe(0)
	expect(book.locate({ p: Number.NaN, pt: "" })).toBe(0)
	expect(book.locate({ p: 0.5, pt: "words that are not in this book at all" })).toBe(Math.round(pages / 2) - 1)
})

test("a mark made on the phone covers the same words here", async () => {
	const { book } = await open(novel()), { pages } = book.layout(phone), mark = textMark(book, pages, 9, 20, 12)
	book.layout(desk)
	const [page] = book.markPages([mark])
	expect(page).toBeGreaterThanOrEqual(0)
	const [found] = book.overlay({ page, marks: [mark] }).marks
	expect(found.id).toBe("m1")
	expect(found.boxes.length % 4).toBe(0)
	// the words under the boxes are the marked ones
	const w = book.words(page), under = w.words.filter((_, i) => {
		const x = (w.boxes[i * 4] + w.boxes[i * 4 + 2]) / 2, y = (w.boxes[i * 4 + 1] + w.boxes[i * 4 + 3]) / 2
		return Array.from({ length: found.boxes.length / 4 }, (_, b) => found.boxes.slice(b * 4, b * 4 + 4)).some(([l, t, r, b]) => x >= l && x <= r && y >= t && y <= b)
	})
	expect(letters(under.join(" "))).toBe(letters(mark.q!))
	expect(book.markPages([{ ...mark, q: "nothing like this is written here", txt: { ...mark.txt!, pre: "", suf: "" } }])).toEqual([-1])
})

test("a page with a word or two is found again by the words after it", async () => {
	const m = await mupdf(), picture = new m.Pixmap(m.ColorSpace.DeviceRGB, [0, 0, 30, 40], false)
	picture.clear(200)
	// each file starts on a new page
	const { book } = await open(epub({
		title: "Parts", files: { "p.png": picture.asPNG() },
		chapters: [1, 2, 3].flatMap(n => [{ title: `Part ${n}`, body: "<p>I.</p>" }, { body: '<p><img src="p.png" alt=""/></p>' }, { body: prose(4000 * n * n, n) }]),
	}))
	const starts = book.layout(phone).toc.map(r => r.page), places = starts.map(book.place, book)
	expect(book.words(starts[2]).words).toEqual(["I."])
	const shown = book.place(starts[1] + 1) // only a picture: the words after it would lead past it
	expect([shown.pt, book.locate(shown)]).toEqual(["", starts[1] + 1])
	const there = book.layout(desk).toc.map(r => r.page)
	expect(places.map(p => book.locate(p))).toEqual(there)
})

test("a mark that runs over a picture is listed where it starts", async () => {
	const m = await mupdf(), picture = new m.Pixmap(m.ColorSpace.DeviceRGB, [0, 0, 30, 40], false)
	picture.clear(200)
	const { book } = await open(epub({ title: "Over", files: { "p.png": picture.asPNG() }, chapters: [{ title: "One", body: prose(3000, 1) }, { body: '<p><img src="p.png" alt=""/></p>' }, { title: "Two", body: prose(3000, 2) }] }))
	const { pages, toc } = book.layout(phone), after = toc[1].page, q = [...book.words(after - 2).words.slice(-12), ...book.words(after).words.slice(0, 12)].join(" ")
	expect(book.words(after - 1).words).toEqual([])
	expect(book.markPages([{ id: "m1", t: 1, ct: 1, k: "highlight", col: "#ffd400", q, txt: { pre: "", suf: "", pg: after, pc: pages } }])).toEqual([after - 2])
})

test("a long mark is listed where it starts, and coloured on every page it covers", async () => {
	const { book } = await open(novel()), { pages } = book.layout(phone)
	const marks = Array.from({ length: 12 }, (_, i) => textMark(book, pages, 2 + i * 6, 3, 140)), small = book.layout({ ...phone, width: 300 }).pages
	const on = marks.map(mark => Array.from({ length: small }, (_, n) => n).filter(n => book.overlay({ page: n, marks: [mark] }).marks.length))
	expect(on.every(all => all.length === 2 || all.length === 3)).toBe(true)
	expect(book.markPages(marks)).toEqual(on.map(all => all[0]))
})

test("the book's own styles can be switched off and on again", async () => {
	const { book } = await open(epub({ title: "Styled", chapters: [{ title: "One", body: `<p style="margin-left: 120px">Moved to the right.</p>` }] }))
	const left = (publisher: boolean) => (book.layout({ ...desk, style: { ...usualStyle, publisher } }), book.words(0).boxes[0])
	const own = left(true), plain = left(false)
	expect(own - plain).toBeGreaterThan(0.1)
	expect(left(true)).toBe(own)
})

test("a line with wide blanks is one box of a mark", async () => {
	const { book } = await open(novel()), { pages } = book.layout({ ...phone, width: 190 })
	const [{ boxes }] = book.overlay({ page: 3, marks: [textMark(book, pages, 3, 0, 60)] }).marks, lines = Array.from({ length: boxes.length / 4 }, (_, i) => boxes.slice(i * 4, i * 4 + 4))
	expect(lines.length).toBeGreaterThan(10)
	for (const [i, [, top]] of lines.entries())
		expect(top).toBeGreaterThan(i ? (lines[i - 1][1] + lines[i - 1][3]) / 2 : -1)
})

test("AI quotes are found though case, quotes and breaks differ", async () => {
	const { book } = await open(novel())
	book.layout(desk)
	const quote = wordsOn(book, 4, 15, 14).join("\n ").toUpperCase()
	const { quotes } = book.overlay({ page: 4, quotes: ["not in here, surely not in here", quote] })
	expect(quotes.map(q => q.quote)).toEqual([1])
	expect(quotes[0].boxes.length).toBeGreaterThanOrEqual(4)
})

test("search ignores case, accents and đ, and looks across a page break", async () => {
	const { book } = await open(novel()), { pages } = book.layout(desk)
	const all = (query: string) => {
		const hits = []
		for (let from = 0, done = false; !done;) {
			const r = book.search({ query, from, max: 1000 })
			hits.push(...r.hits)
			from = r.page
			done = r.done
		}
		return hits
	}
	const hits = all("nguoi ta dung o BEN DO so")
	expect(hits.length).toBe(3)
	expect(hits[0].hit).toBe("Người ta đứng ở bến đò số")
	expect(hits[0].after).toMatch(/^1, chờ/)
	expect(book.overlay({ page: hits[1].page, find: "ben do" }).find.length).toBe(1)
	expect(all("")).toEqual([])
	// the last words of a page with the first of the next
	const page = Array.from({ length: pages - 1 }, (_, i) => i).find(n => !/[.]$/.test(book.words(n).words.at(-1) ?? "."))!
	const over = [...book.words(page).words.slice(-3), ...wordsOn(book, page + 1, 0, 3)].join(" ")
	expect(all(over).map(h => h.page)).toContain(page)
})

test("a long word is cut at a line end by the rules of its language, and stays one word", async () => {
	const cuts = async (lang: string, body: string) => {
		const { book } = await open(epub({ title: "Cut", lang, chapters: [{ body }] })), l = book.layout({ ...phone, width: 210 })
		const words = Array.from({ length: l.pages }, (_, n) => book.words(n).words).flat()
		return { book, words, cut: words.flatMap((w, i) => w.endsWith("\u00AD") ? [w.slice(0, -1) + "|" + words[i + 1]] : []) }
	}
	const many = (words: string) => `<p>${Array(30).fill(words).join(" ")}</p>`
	const en = await cuts("en-GB", many("extraordinary acquaintance entertained family"))
	expect(en.cut.length).toBeGreaterThan(5)
	expect(new Set(en.cut.map(w => w.replace("|", "")))).not.toContain("family") // too short a rest: fami-ly
	expect(en.cut.every(w => w.split("|").every(half => half.length > 2))).toBe(true)
	const at = en.words.findIndex((w, i) => w.endsWith("\u00AD") && en.words[i + 1]), whole = en.words[at].slice(0, -1) + en.words[at + 1]
	expect(["extraordinary", "acquaintance", "entertained"]).toContain(whole)
	const { hits } = en.book.search({ query: whole, from: 0, max: 1000 })
	expect(hits.length).toBe(30)
	expect(hits.every(h => h.hit === whole && !/\u00AD/.test(h.before + h.after))).toBe(true)
	expect(en.book.place(0).pt).toMatch(/^extraordinary acquaintance entertained family /)
	// the language may stand on a part of the page only; Vietnamese and unknown languages are never cut
	expect((await cuts("vi", many("nghiêng nghiêng khuynh hướng"))).cut).toEqual([])
	expect((await cuts("tlh", many("extraordinary acquaintance"))).cut).toEqual([])
	expect((await cuts("tlh", `<div lang="en">${many("extraordinary acquaintance")}</div>`)).cut.length).toBeGreaterThan(2)
	expect((await cuts("en", `<h2>${Array(8).fill("extraordinary acquaintance").join(" ")}</h2>`)).cut).toEqual([])
}, 30_000)

test("links go to their page, and a note shows its own text only", async () => {
	const { book } = await open(epub({
		title: "Notes", chapters: [
			{ title: "Text", body: `<p>A claim<a href="c1.xhtml#n2">2</a> and <a href="c1.xhtml">the notes</a>, or <a href="https://example.org/a">a site</a>.</p>${prose(900)}` },
			{ title: "Notes", body: `<ol><li id="n1"><p>1. The first note, about the mill.</p></li><li id="n2"><p>2. The second note, about the bridge. ↩</p></li><li id="n3"><p>3. The third note.</p></li></ol>` },
		],
	}))
	const l = book.layout(desk), links = book.words(0).links
	expect(links.map(k => [k.text, k.note])).toEqual([["2", true], ["the notes", false], ["a site", false]])
	expect(links[1].page).toBe(l.toc[1].page)
	expect(links[2]).toMatchObject({ page: -1, uri: "https://example.org/a" })
	const note = book.note(links[0].uri)
	expect(note.page).toBe(l.toc[1].page)
	expect(note.text).toMatch(/^[\d. ]*The second note, about the bridge\.$/)
})

/** `gone`: a page that is listed but not there. */
async function pdf(pages: number, password = "", gone?: number) {
	const m = await mupdf(), out = new m.Buffer(), w = new m.DocumentWriter(out, "pdf", ""), font = new m.Font("Times-Roman")
	for (let n = 0; n < pages; n++) {
		const dev = w.beginPage([0, 0, 600, 800]), line = (s: string, x: number, y: number) => {
			const t = new m.Text()
			t.showString(font, [12, 0, 0, -12, x, y], s)
			dev.fillText(t, m.Matrix.identity, m.ColorSpace.DeviceGray, [0], 1)
		}
		line("A RUNNING HEAD", 250, 40)
		for (let i = 0; i < 40; i++)
			line(`Line ${i} of page ${n + 1} says the same thing over and over again, my dear`, 100, 100 + i * 15)
		line(String(n + 1), 295, 770)
		w.endPage()
	}
	w.close()
	const doc = new m.PDFDocument(out.asUint8Array())
	if (gone != null)
		doc.getTrailer().get("Root", "Pages", "Kids").put(gone, null)
	return new Uint8Array(doc.saveToBuffer(password ? `encrypt=aes-256,user-password=${password},owner-password=o` : "").asUint8Array())
}

test("a PDF keeps its pages, and its marks stand where they were made", async () => {
	const { opened, book } = await open(await pdf(12), "a.PDF")
	expect(opened.flow).toBe(false)
	expect(book.layout(desk).pages).toBe(12)
	const pdfMark: Mark = { id: "a", t: 1, ct: 1, k: "underline", col: "#ff0000", pdf: [{ pg: 3, r: [0.1, 0.2, 0.5, 0.22] }, { pg: 4, r: [0.1, 0.1, 0.2, 0.12] }] }
	const ink: Mark = { id: "b", t: 1, ct: 1, k: "ink", col: "#0000ff", ink: [{ pg: 3, w: 0.004, p: [0.1, 0.1, 0.2, 0.2] }] }
	expect(book.markPages([pdfMark, ink])).toEqual([3, 3])
	expect(book.overlay({ page: 3, marks: [pdfMark, ink] }).marks).toEqual([{ id: "a", boxes: [0.1, 0.2, 0.5, 0.22] }, { id: "b", boxes: [], ink: [{ w: 0.004, p: [0.1, 0.1, 0.2, 0.2] }] }])
	expect(book.overlay({ page: 5, marks: [pdfMark, ink] }).marks).toEqual([])
	expect(book.locate({ p: 4 / 12 })).toBe(3)
})

test("crop cuts the margins, and running heads and page numbers when asked", async () => {
	const { book } = await open(await pdf(12), "a.pdf")
	book.layout(desk)
	const ask = { page: 5, width: 600, height: 800 }
	expect(book.draw(ask).view).toEqual([0, 0, 1, 1])
	const [l, t, r, b] = book.draw({ ...ask, crop: true }).view
	expect(l).toBeGreaterThan(0.1)
	expect(r).toBeLessThan(0.95)
	expect(t).toBeLessThan(40 / 800)
	const [, t2, , b2] = book.draw({ ...ask, crop: true, dropHeaders: true }).view
	expect(t2).toBeGreaterThan(50 / 800)
	expect(b2).toBeLessThan(755 / 800)
	expect(b).toBeGreaterThan(b2)
})

test("a page that cannot be read does not spoil the others", async () => {
	const { book } = await open(await pdf(12, "", 5), "a.pdf"), ask = { width: 60, height: 80, crop: true }
	expect(book.layout(desk).pages).toBe(12)
	expect(() => book.draw({ ...ask, page: 5 })).toThrow()
	expect(book.draw({ ...ask, page: 6 }).view[0]).toBeGreaterThan(0.1)
	expect(book.locate({ p: 0.5, pt: "Words that stand on none of its pages" })).toBe(5)
	expect(book.search({ query: "of page 12", from: 0, max: 9 }).hits.map(h => h.page)).toContain(11)
})

test("a picture fits its box and takes the paper's colours", async () => {
	const { book } = await open(await pdf(2), "a.pdf")
	book.layout(desk)
	const box = book.draw({ page: 0, width: 500, height: 500 })
	expect([box.width, box.height]).toEqual([375, 500])
	const wide = book.draw({ page: 0, width: 300, height: 1, fit: "width", paper: "#14161C", ink: "#D9D6CC" })
	expect([wide.width, wide.height]).toEqual([300, 400])
	expect([...wide.picture.slice(0, 4)]).toEqual([0x14, 0x16, 0x1c, 255])
	const { book: flow } = await open(novel())
	flow.layout({ ...desk, style: { ...usualStyle, paper: "#14161C", ink: "#D9D6CC" } })
	expect([...flow.draw({ page: 1, width: 260, height: 380 }).picture.slice(0, 3)]).toEqual([0x14, 0x16, 0x1c])
})

test("a locked PDF asks for its password, a broken file says so", async () => {
	const locked = await pdf(1, "sesame")
	await expect(open(locked, "a.pdf")).rejects.toThrow(PASSWORD)
	await expect(open(locked, "a.pdf", "wrong")).rejects.toThrow(PASSWORD)
	expect((await open(locked, "a.pdf", "sesame")).book.layout(desk).pages).toBe(1)
	await expect(open(new TextEncoder().encode("no book"), "a.epub")).rejects.toThrow(BROKEN)
	await expect(open(new Uint8Array(0), "a.pdf")).rejects.toThrow(BROKEN)
	// these open, and only then turn out to have no pages
	for (const [bytes, name] of [[(await pdf(12)).slice(0, 9000), "half.pdf"], [epub({ title: "Empty", chapters: [] }), "a.epub"], [zip({ "a.txt": "no picture" }), "a.cbz"]] as const)
		await expect(open(bytes, name).then(o => o.book.layout(desk)), name).rejects.toThrow(BROKEN)
})

test("a lack of memory is not taken for a broken file", async () => {
	const { Document } = await mupdf(), book = await open(novel()).then(o => o.book)
	vi.spyOn(Document, "openDocument").mockImplementation(() => {
		throw new Error("malloc (1600 bytes) failed")
	})
	expect(() => book.open({ file: new Blob([]), name: "a.epub" }, new Uint8Array(1))).toThrow("malloc")
	vi.restoreAllMocks()
	expect(["malloc (1600 bytes) failed", "zlib inflateInit2 error: (null)", "out of memory", "unreachable", new WebAssembly.RuntimeError("index out of bounds")].map(outOfMemory)).toEqual([true, true, true, true, true])
	expect(["cycle in page tree", "Invalid number of pages", BROKEN].map(outOfMemory)).toEqual([false, false, false])
})

test("other file types open too", async () => {
	const m = await mupdf(), text = (s: string) => new TextEncoder().encode(s)
	const png = new m.Pixmap(m.ColorSpace.DeviceRGB, [0, 0, 30, 40], false)
	png.clear(200)
	const fb2 = `<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info><author><first-name>A</first-name><last-name>B</last-name></author><book-title>Story</book-title></title-info></description><body><section><title><p>One</p></title><p>Some text of the story.</p></section></body></FictionBook>`
	for (const [name, bytes, words] of [
		["a.fb2", text(fb2), "Some text of the story."],
		["a.txt", text("Plain words\nin two lines"), "Plain words"],
		["a.html", text("<html><body><h1>Head</h1><p>Words on a page.</p></body></html>"), "Words on a page."],
	] as const) {
		const { opened, book } = await open(bytes, name)
		expect(opened.flow, name).toBe(true)
		expect(book.layout(desk).pages, name).toBeGreaterThan(0)
		expect(Array.from({ length: book.layout(desk).pages }, (_, n) => book.words(n).words.join(" ")).join(" "), name).toContain(words)
	}
	const { opened, book } = await open(zip({ "1.png": png.asPNG(), "2.png": png.asPNG() }), "a.cbz")
	expect([opened.flow, book.layout(desk).pages]).toEqual([false, 2])
	const rel = (type: string, to: string) => `<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r" Type="http://schemas.microsoft.com/xps/2005/06/${type}" Target="${to}"/></Relationships>`
	const xps = await open(zip({
		"_rels/.rels": rel("fixedrepresentation", "/s.fdseq"),
		"s.fdseq": '<FixedDocumentSequence xmlns="http://schemas.microsoft.com/xps/2005/06"><DocumentReference Source="/d.fdoc"/></FixedDocumentSequence>',
		"d.fdoc": '<FixedDocument xmlns="http://schemas.microsoft.com/xps/2005/06"><PageContent Source="/1.fpage" Width="300" Height="400"/></FixedDocument>',
		"1.fpage": '<FixedPage xmlns="http://schemas.microsoft.com/xps/2005/06" Width="300" Height="400" xml:lang="en"/>',
	}), "a.xps")
	expect([xps.opened.flow, xps.book.layout(desk).pages]).toEqual([false, 1])
})

test("signs and emoji have a shape, not an empty box", async () => {
	const signs = [..."✓✗★☆①②⑩→↗⇒≈≡∈∴∀₀₁₃¹⸺⸻※⁂❦☞♠♯𝄞☺😀🎉⏰"], m = await mupdf(), doc = m.Document.openDocument(epub({ title: "", chapters: [{ body: `<p>${signs.join("")}</p>` }] }), "x.epub"), seen: boolean[] = []
	doc.layout(500, 500, 18)
	doc.loadPage(0).toStructuredText("").walk({ onChar: (_c, _at, font) => void seen.push(font.encodeCharacter(signs[seen.length].codePointAt(0)!) > 0) })
	expect(signs.filter((_, i) => !seen[i])).toEqual([])
})

test("deeply nested parts do not use up the engine's stack", async () => {
	// lists move in with every step: at 60 the words stand beside the page
	for (const [n, from, to, words] of [[90, "<div>", "</div>", "Words at the"], [20, "<table><tr><td>", "</td></tr></table>", "Words at the"], [60, "<ul><li>", "</li></ul>", "•"]] as const) {
		const { book } = await open(epub({ title: "Deep", chapters: [{ body: `${from.repeat(n)}<p>Words at the bottom.</p>${to.repeat(n)}` }] }))
		expect([from, book.layout(phone).pages, book.words(0).words.join(" ")]).toEqual([from, 1, expect.stringContaining(words)])
	}
})

test("a mark made here covers its words in every layout, over a page's edge too", async () => {
	const { book } = await open(novel()), { pages } = book.layout(desk), n = book.words(5).words.length
	const kept = [book.quote({ from: { page: 4, word: 10 }, to: { page: 4, word: 22 } })!, book.quote({ from: { page: 5, word: n - 12 }, to: { page: 6, word: 9 } })!]
	expect(kept[0]).toEqual({ q: textMark(book, pages, 4, 10, 13).q, txt: textMark(book, pages, 4, 10, 13).txt })
	expect(kept[1].txt).toMatchObject({ pg: 5, pc: pages })
	const marks = kept.map((k, i): Mark => ({ id: "m" + i, t: 1, ct: 1, k: "highlight", col: "#ffd400", ...k }))
	expect(book.markPages(marks)).toEqual([4, 5])
	expect([5, 6].map(page => book.overlay({ page, marks }).marks.map(m => m.id))).toEqual([["m1"], ["m1"]])
	const small = book.layout(phone).pages, on = marks.map(mark => Array.from({ length: small }, (_, page) => page).filter(page => book.overlay({ page, marks: [mark] }).marks.length))
	expect(on.map(p => p.length >= 1 && p.length <= 2)).toEqual([true, true])
	// no letters, no mark; the first and the last word of the book have nothing on one side
	expect(book.quote({ from: { page: 0, word: 0 }, to: { page: 0, word: 1 } })!.txt!.pre).toBe("")
	expect(book.quote({ from: { page: 3, word: 5 }, to: { page: 3, word: 4 } })).toBeNull()
})

test("a mark on a PDF keeps the lines it covers", async () => {
	const { book } = await open(await pdf(5), "a.pdf")
	book.layout(desk)
	const t = book.words(3), got = book.quote({ from: { page: 3, word: 0 }, to: { page: 3, word: 3 } })!
	expect([got.q, got.txt, got.pdf!.map(p => p.pg), got.pdf![0].r.length % 4]).toEqual(["A RUNNING HEAD Line", undefined, [3], 0])
	expect(got.pdf![0].r.slice(0, 2).map(x => +x.toFixed(4))).toEqual([...t.boxes.slice(0, 2)].map(x => +x.toFixed(4)))
	expect(book.overlay({ page: 3, marks: [{ id: "a", t: 1, ct: 1, k: "underline", col: "#ffd400", ...got }] }).marks[0].boxes).toEqual(got.pdf![0].r)
})
