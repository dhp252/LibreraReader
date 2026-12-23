// The open book: everything the screens ask of the page engine, without the worker around it, so
// the tests run it in Node. One book at a time.
import { anchor, chapters, crop, expectedPage, letters, PageWords } from "../core"
import type { Mark, Place, TocRow } from "../types"
import { BROKEN, outOfMemory, PASSWORD } from "./api"
import type { BookOps, Box, DrawAsk, Drawn, Hit, Layout, LaidOut, Opened, OverlayAsk, PageLink, Range } from "./api"
import type * as MuPDF from "./lib/mupdf.js"
import { css, rgb } from "./style"
import { fold, lineBoxes, pageText, runningText, textIn, type PageText } from "./words"

export type Engine = typeof MuPDF
type Pixels = Uint8ClampedArray<ArrayBuffer>

declare const FileReaderSync: new () => { readAsArrayBuffer(b: Blob): ArrayBuffer } // workers only

/** Files larger than this are read in blocks, not copied into the engine's memory. */
const BIG = 48 << 20
/** The engine asks for 8 KB at a time, far too little for one read each. */
const BLOCK = 1 << 20
/** Pixels a side at most: beyond it browsers give no picture. */
const MAX_SIDE = 4096
/** A page is measured for its margins at this width, as on the phone. */
const MEASURE = 400
const FIXED = /\.(pdf|cbz|xps|oxps|png|jpe?g|gif|tiff?|bmp|svg)$/
/** Fewer letters than this do not tell a place. */
const FEW = 8
const NO_TEXT: PageText = { words: [], boxes: new Float32Array(), lines: new Int32Array(), blocks: new Int32Array() }

/** What went wrong with the file; a lack of memory is not the file's fault. */
const broken = (e?: unknown) => outOfMemory(e) ? e : new Error(BROKEN, { cause: e })

export class Book implements BookOps {
	readonly #m: Engine
	#doc: MuPDF.Document | null = null
	#flow = false
	#pages = 0
	/** The style the open book was given last. */
	#css = ""
	#toc: { title: string, level: number, uri: string }[] = []
	#texts = new Map<number, PageText>()
	/** Searchable text of each page, kept while the layout stands. */
	#folded: string[] = []
	#plans = new Map<boolean, number>()
	#measures = new Map<number, number>()

	constructor(engine: Engine) {
		this.#m = engine
	}

	get #open() {
		if (!this.#doc)
			throw new Error("No book is open")
		return this.#doc
	}

	open({ file, name, password }: { file: Blob, name: string, password?: string }, bytes?: Uint8Array): Opened {
		this.close()
		const magic = name.toLowerCase()
		let doc: MuPDF.Document
		try {
			doc = this.#m.Document.openDocument(bytes ?? this.#stream(file), magic)
		} catch (e) {
			throw broken(e)
		}
		if (doc.needsPassword() && !(password && doc.authenticatePassword(password))) {
			doc.destroy()
			throw new Error(PASSWORD)
		}
		this.#doc = doc
		this.#flow = !doc.isPDF() && !FIXED.test(magic)
		return { flow: this.#flow, title: doc.getMetaData("info:Title") ?? "", author: doc.getMetaData("info:Author") ?? "" }
	}

	/** A worker can read a file in pieces; below BIG the caller hands in all bytes. */
	#stream(file: Blob) {
		const reader = new FileReaderSync()
		let at = 0, block = new Uint8Array(0)
		return new this.#m.Stream({
			fileSize: () => file.size,
			read(memory, offset, size, position) {
				if (position < at || position >= at + block.length) {
					at = position - position % BLOCK
					block = new Uint8Array(reader.readAsArrayBuffer(file.slice(at, at + BLOCK)))
				}
				const part = block.subarray(position - at, position - at + size)
				memory.set(part, offset)
				return part.length
			},
			close() {},
		})
	}
	static fitsMemory = (file: Blob) => file.size <= BIG

	layout({ width, height, style }: Layout): LaidOut {
		const doc = this.#open
		if (this.#flow) {
			const text = css(style), key = style.publisher + text
			if (key !== this.#css)
				doc.style(style.publisher, text)
			this.#css = key
			doc.layout(Math.max(120, width), Math.max(160, height), style.size)
		}
		this.#texts.clear()
		this.#folded = []
		try {
			this.#pages = doc.countPages()
		} catch (e) {
			throw broken(e)
		}
		if (!this.#pages)
			throw broken()
		if (!this.#toc.length)
			this.#toc = outline(doc.loadOutline())
		const toc: TocRow[] = this.#toc.map(({ title, level, uri }) => ({ title, level, page: this.#resolve(uri) }))
		return { pages: this.#pages, toc, chapters: chapters(toc, this.#pages) }
	}

	#resolve(uri: string) {
		try {
			return uri ? this.#open.resolveLink(uri) : -1
		} catch {
			return -1
		}
	}

	#page<T>(n: number, use: (page: MuPDF.Page | MuPDF.PDFPage, bounds: Box) => T): T {
		if (n < 0 || n >= this.#pages)
			throw new Error("No page " + (n + 1))
		const page = this.#open.loadPage(n)
		try {
			return use(page, page.getBounds() as Box)
		} finally {
			page.destroy()
		}
	}

	/** The same, or `none` for a page the engine cannot read: one such page must not spoil the others. */
	#pageOr<T>(none: T, n: number, use: (page: MuPDF.Page, bounds: Box) => T): T {
		try {
			return this.#page(n, use)
		} catch (e) {
			if (outOfMemory(e))
				throw e
			return none
		}
	}

	draw(ask: DrawAsk): Drawn<Pixels> {
		const view: Box = !this.#flow && ask.crop && this.#cropBox(ask.page, ask.dropHeaders ?? false) || [0, 0, 1, 1]
		return this.#page(ask.page, (page, bounds) => {
			const pw = bounds[2] - bounds[0], ph = bounds[3] - bounds[1]
			const vw = pw * (view[2] - view[0]), vh = ph * (view[3] - view[1])
			const fit = ask.fit === "width" ? ask.width / vw : Math.min(ask.width / vw, ask.height / vh)
			const scale = Math.min(fit, MAX_SIDE / vw, MAX_SIDE / vh)
			const w = Math.max(1, Math.round(vw * scale)), h = Math.max(1, Math.round(vh * scale))
			const sx = w / vw, sy = h / vh
			const picture = this.#render(page, w, h, [sx, 0, 0, sy, -(bounds[0] + pw * view[0]) * sx, -(bounds[1] + ph * view[1]) * sy], pix => {
				if (!this.#flow && ask.paper && ask.ink)
					pix.tint(rgb(ask.ink), rgb(ask.paper))
			})
			return { page: ask.page, width: w, height: h, picture, view, points: [pw, ph] }
		})
	}

	#render(page: MuPDF.Page, w: number, h: number, m: MuPDF.Matrix, then?: (pix: MuPDF.Pixmap) => void): Pixels {
		const pix = new this.#m.Pixmap(this.#m.ColorSpace.DeviceRGB, [0, 0, w, h], true)
		let dev: MuPDF.DrawDevice | undefined
		try {
			pix.clear(255)
			dev = new this.#m.DrawDevice(m, pix)
			page.run(dev, this.#m.Matrix.identity)
			dev.close()
			then?.(pix)
			return new Uint8ClampedArray(pix.getPixels()) // a copy: the engine's memory moves
		} finally {
			dev?.destroy()
			pix.destroy()
		}
	}

	/** The phone's crop: margins of the whole book from some sample pages, each page checked against them. */
	#cropBox(n: number, dropHeaders: boolean): Box | null {
		let plan = this.#plans.get(dropHeaders)
		if (plan == null) {
			const samples = crop.samples(this.#pages).flatMap(p => [p, this.#measure(p)])
			this.#plans.set(dropHeaders, plan = crop.plan(samples, dropHeaders))
		}
		return plan ? crop.box(plan, n, this.#measure(n), dropHeaders) : null
	}

	#measure(n: number): number {
		let m = this.#measures.get(n)
		if (m == null) {
			m = this.#pageOr(0, n, (page, [x0, y0, x1, y1]) => { // 0 is a blank page
				const s = MEASURE / (x1 - x0), w = MEASURE, h = Math.max(1, Math.min(MAX_SIDE, Math.round((y1 - y0) * s)))
				const rgba = new Uint32Array(this.#render(page, w, h, [s, 0, 0, s, -x0 * s, -y0 * s]).buffer), argb = new Int32Array(w * h)
				for (let i = 0; i < argb.length; i++) { // bytes R G B A read as one number are ABGR
					const c = rgba[i]
					argb[i] = 0xff000000 | (c & 255) << 16 | c & 0xff00 | c >>> 16 & 255
				}
				return crop.measure(argb, w, h)
			})
			this.#measures.set(n, m)
		}
		return m
	}

	#text(n: number): PageText {
		let t = this.#texts.get(n)
		if (!t) {
			t = this.#pageOr(NO_TEXT, n, (page, bounds) => {
				const st = page.toStructuredText("preserve-whitespace")
				try {
					return pageText(st, bounds)
				} finally {
					st.destroy()
				}
			})
			this.#texts.set(n, t)
			if (this.#texts.size > 40)
				this.#texts.delete(this.#texts.keys().next().value!)
		}
		return t
	}

	words(n: number) {
		const t = this.#text(n)
		return { page: n, ...t, links: this.#links(n) }
	}

	#links(n: number): PageLink[] {
		return this.#page(n, (page, [x0, y0, x1, y1]) => {
			const found = page.getLinks().map(link => {
				const at = link.getBounds() as Box, uri = link.getURI(), out = link.isExternal()
				link.destroy()
				return { at, uri, out }
			}).sort((a, b) => a.at[1] - b.at[1] || a.at[0] - b.at[0]) // the engine hands them out backwards
			if (!found.length)
				return []
			const st = page.toStructuredText("preserve-whitespace"), texts = textIn(st, found.map(f => f.at))
			st.destroy()
			return found.map(({ at, uri, out }, i) => {
				const target = out ? -1 : this.#resolve(uri)
				return {
					box: [(at[0] - x0) / (x1 - x0), (at[1] - y0) / (y1 - y0), (at[2] - x0) / (x1 - x0), (at[3] - y0) / (y1 - y0)],
					uri, page: target, text: texts[i], note: target >= 0 && this.#flow && isNoteSign(texts[i]),
				}
			})
		})
	}

	overlay({ page, marks = [], quotes = [], find = "" }: OverlayAsk) {
		const out = { page, marks: [] as { id: string, boxes: number[], ink?: { w: number, p: number[] }[] }[], quotes: [] as { quote: number, boxes: number[] }[], find: [] as number[][] }
		const inText = marks.filter(m => m.txt && this.#flow)
		for (const m of marks) {
			if (m.pdf && !this.#flow) {
				const boxes = m.pdf.filter(p => p.pg === page).flatMap(p => p.r)
				if (boxes.length)
					out.marks.push({ id: m.id, boxes })
			} else if (m.ink && !this.#flow) {
				const ink = m.ink.filter(s => s.pg === page).map(({ w, p }) => ({ w, p }))
				if (ink.length)
					out.marks.push({ id: m.id, boxes: [], ink })
			}
		}
		if (inText.length || quotes.length) {
			const t = this.#text(page), words = new PageWords(t.words, page, this.#pages)
			try {
				for (const m of inText) {
					const at = words.findMark(m)
					if (at)
						out.marks.push({ id: m.id, boxes: lineBoxes(t, ...at) })
				}
				if (quotes.length)
					for (const q of words.findQuotes(quotes))
						out.quotes.push({ quote: q.quote, boxes: lineBoxes(t, q.first, q.last) })
			} finally {
				words.drop()
			}
		}
		if (fold(find))
			out.find = this.#findOn(page, fold(find)).map(([first, last]) => lineBoxes(this.#text(page), first, last))
		return out
	}

	/** The words of a page, and as many of the next page as a hit may run over. */
	#from(n: number, more: number) {
		const t = this.#text(n), next = n + 1 < this.#pages ? this.#text(n + 1) : null
		return next ? {
			words: t.words.concat(next.words.slice(0, more)),
			lines: [...t.lines, ...Array.from(next.lines.subarray(0, more), line => line + 1e6)],
		} : t
	}

	/** First and last word of each hit that starts on the page; the last may stand on the next page. */
	#findOn(n: number, query: string): [number, number][] {
		const { text, owner } = foldWords(this.#from(n, query.length)), hits: [number, number][] = [], own = this.#text(n).words.length
		for (let at = text.indexOf(query); at >= 0 && owner[at] < own; at = text.indexOf(query, at + query.length))
			hits.push([owner[at], owner[at + query.length - 1]])
		return hits
	}

	#fold(n: number) {
		return this.#folded[n] ??= foldWords(this.#text(n)).text
	}

	search({ query, from, max }: { query: string, from: number, max: number }) {
		const q = fold(query), hits: Hit[] = [], until = performance.now() + 60
		let n = from
		for (; q && n < this.#pages && hits.length < max && (performance.now() < until || n === from); n++) {
			const next = n + 1 < this.#pages ? this.#fold(n + 1).slice(0, q.length) : ""
			if (!(this.#fold(n) + (isCut(this.#text(n).words.at(-1)) ? "" : " ") + next).includes(q))
				continue
			const { words, lines } = this.#from(n, q.length + 12)
			const run = (from: number, to: number) => runningText(words.slice(Math.max(0, from), to), lines.slice(Math.max(0, from), to))
			this.#findOn(n, q).forEach(([first, last], nth) => hits.push({
				page: n, nth,
				before: run(first - 9, first),
				hit: run(first, last + 1),
				after: run(last + 1, last + 12),
			}))
		}
		return { hits, page: n, done: !q || n >= this.#pages }
	}

	locate({ p, pt }: Pick<Place, "p" | "pt">): number {
		const last = this.#pages - 1
		const guess = Math.max(0, Math.min(last, Math.round(this.#pages * (p > 0 && p <= 1 ? p : 0)) - 1))
		const key = fold(pt ?? "").replaceAll(" ", "").slice(0, 60)
		if (key.length < FEW)
			return guess
		// a flowing book: the share shifts between layouts, by up to a few pages in a hundred
		const range = this.#flow ? Math.max(20, Math.ceil(this.#pages * 0.1)) : 10
		// the whole start of the words first; a shorter piece where a page ends within them
		for (const piece of key.length > 24 ? [key, key.slice(0, 24)] : [key]) {
			for (let d = 0; d <= range; d++) {
				for (const n of d ? [guess + d, guess - d] : [guess]) {
					if (n < 0 || n > last)
						continue
					const here = this.#letters(n), at = here ? this.#lettersFrom(n, here.length + piece.length).indexOf(piece) : -1
					if (at >= 0 && at < here.length)
						return n
				}
			}
		}
		return guess
	}

	#letters(n: number) {
		return this.#fold(n).replaceAll(" ", "")
	}
	/** At least so many letters from the start of a page, over pages with only a picture too. */
	#lettersFrom(n: number, many: number) {
		let all = this.#letters(n)
		for (let next = n + 1; next < this.#pages && next <= n + 3 && all.length < many; next++)
			all += this.#letters(next)
		return all
	}

	quote({ from, to }: Range): Pick<Mark, "q" | "pdf" | "txt"> | null {
		const words = (page: number, first = 0, last = Infinity) => page < 0 || page >= this.#pages ? [] : this.#text(page).words.slice(first, last)
		const parts = Array.from({ length: to.page - from.page + 1 }, (_, i) => from.page + i).map(page => {
			const text = this.#text(page)
			return { page, text, first: page === from.page ? from.word : 0, last: page === to.page ? to.word : text.words.length - 1 }
		}).filter(p => p.last >= p.first)
		const all = parts.flatMap(({ page, text, first, last }) => text.words.slice(first, last + 1).map((word, i) => ({ word, line: page * 1e6 + text.lines[first + i] })))
		const q = runningText(all.map(w => w.word), all.map(w => w.line))
		if (!this.#flow)
			return parts.length ? { q, pdf: parts.map(({ page, text, first, last }) => ({ pg: page, r: lineBoxes(text, first, last) })) } : null
		if (!letters(q))
			return null
		// where the page itself has too few, those of the next one count
		return { q, txt: anchor([...words(from.page - 1), ...words(from.page, 0, from.word)], [...words(to.page, to.word + 1), ...words(to.page + 1)], from.page, this.#pages) }
	}

	markPages(marks: Mark[]): number[] {
		return marks.map(m => {
			if (m.pdf?.length || m.ink?.length)
				return this.#flow ? -1 : (m.pdf ?? m.ink)![0].pg
			if (!m.txt || !this.#flow)
				return -1
			const guess = Math.max(0, Math.min(this.#pages - 1, expectedPage(m.txt.pg, m.txt.pc, this.#pages)))
			const range = m.txt.pc > 0 ? Math.max(3, Math.ceil(this.#pages * 0.05)) : this.#pages
			let part = -1 // the first page with a part of it, should none have its start
			for (let d = 0; d <= range; d++)
				for (const n of d ? [guess - d, guess + d] : [guess]) {
					const here = n >= 0 && n < this.#pages && this.#covered(n, m)
					if (here && letters(m.q ?? "").startsWith(here))
						return n
					if (here && (part < 0 || n < part))
						part = n
				}
			return part
		})
	}

	/** The letters of a page that a mark covers. */
	#covered(n: number, m: Mark) {
		const { words } = this.#text(n), page = new PageWords(words, n, this.#pages)
		try {
			const at = page.findMark(m)
			return at && letters(words.slice(at[0], at[1] + 1).join(" "))
		} finally {
			page.drop()
		}
	}

	place(n: number) {
		const enc = new TextEncoder()
		let all = ""
		// a page with a word or two is told by the words after them
		// one without any, such as a picture, is told by its share alone
		for (let i = n; i < this.#pages && i <= n + 3 && (i === n || fold(all)) && fold(all).replaceAll(" ", "").length < FEW; i++) {
			const t = this.#text(i)
			all = (all + " " + runningText(t.words, t.lines)).trim()
		}
		let pt = ""
		for (const word of all.split(" ")) { // the phone keeps at most 127 bytes, cut at a word
			const more = pt ? pt + " " + word : word
			if (enc.encode(more).length > 127)
				break
			pt = more
		}
		return { p: (n + 1) / this.#pages, pt }
	}

	note(uri: string) {
		const to = this.#open.resolveLinkDestination(uri), page = this.#resolve(uri)
		if (page < 0)
			return { text: "", page }
		const y = this.#page(page, (_, [, y0, , y1]) => Number.isFinite(to.y) ? (to.y - y0) / (y1 - y0) : 0)
		const parts: string[] = []
		let marked = false
		// the note's own paragraph and what belongs to it, until the next note starts; it may run over a page
		for (let n = page; n <= page + 1 && n < this.#pages; n++) {
			const t = this.#text(n)
			for (let i = 0; i < t.words.length;) {
				let j = i
				while (j < t.words.length && t.blocks[j] === t.blocks[i])
					j++
				const below = n > page || t.boxes[i * 4 + 3] > y + 0.002
				if (below) {
					const text = runningText(t.words.slice(i, j), t.lines.subarray(i, j)).replace(/\s*[↩⏎↵]\uFE0E?\s*$/, ""), sign = isNoteSign(t.words[i])
					if (parts.length && (sign && marked || !marked && parts.join("").length > 40))
						return { text: parts.join("\n"), page }
					marked ||= sign
					parts.push(text)
					if (parts.join("\n").length > 1500)
						return { text: parts.join("\n").slice(0, 1500) + "…", page }
				}
				i = j
			}
		}
		return { text: parts.join("\n"), page }
	}

	close() {
		this.#doc?.destroy()
		this.#doc = null
		this.#pages = 0
		this.#css = ""
		this.#toc = []
		this.#texts.clear()
		this.#folded = []
		this.#plans.clear()
		this.#measures.clear()
		crop.forget()
	}
}

/** The nested contents list as rows. Titles are trimmed as Java does it: ASCII blanks only. */
function outline(items: ReturnType<MuPDF.Document["loadOutline"]>, level = 0, out: { title: string, level: number, uri: string }[] = []) {
	for (const item of items ?? []) {
		const title = (item.title ?? "").replace(/^[\0- ]+|[\0- ]+$/g, "")
		if (title)
			out.push({ title, level, uri: item.uri ?? "" })
		if (item.down)
			outline(item.down, level + 1, out)
	}
	return out
}

/** "12", "[3]", "*", "a": how books mark a note, and how the note itself starts. */
const isNoteSign = (text: string) => /^[[(]?(\d{1,4}|[*†‡§¶#]{1,3}|[a-z]|[ivxlc]{1,6})[\])]?[.:]?$/.test(text.trim())

/** A word that goes on in the next line. */
const isCut = (word = "") => /\p{L}[-\u00AD\u2010]$/u.test(word)

/** The searchable text of a page, and the word each of its characters belongs to. */
function foldWords(t: { words: string[], lines: ArrayLike<number> }) {
	let text = ""
	const owner: number[] = []
	for (let i = 0; i < t.words.length; i++) {
		const word = fold(t.words[i])
		if (!word)
			continue
		const cut = i > 0 && t.lines[i] !== t.lines[i - 1] && isCut(t.words[i - 1])
		if (text && !cut) {
			text += " "
			owner.push(i)
		}
		text += word
		for (let k = 0; k < word.length; k++)
			owner.push(i)
	}
	return { text, owner }
}
