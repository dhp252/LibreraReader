// Small books made on the spot, so the tests need no files.
import { crc32 } from "node:zlib"

/** A ZIP file without compression; enough for an EPUB or a CBZ. */
export function zip(files: Record<string, string | Uint8Array>): Uint8Array<ArrayBuffer> {
	const parts: Buffer[] = [], index: Buffer[] = []
	let at = 0
	for (const [name, content] of Object.entries(files)) {
		const data = Buffer.from(content as string), file = Buffer.from(name), head = Buffer.alloc(26)
		head.writeUInt16LE(20, 0) // version
		head.writeUInt16LE(0x800, 2) // names are UTF-8
		head.writeUInt16LE(0x21, 8) // 1 January 1980
		head.writeUInt32LE(crc32(data), 10)
		head.writeUInt32LE(data.length, 14)
		head.writeUInt32LE(data.length, 18)
		head.writeUInt16LE(file.length, 22)
		const place = Buffer.alloc(14)
		place.writeUInt32LE(at, 10)
		index.push(Buffer.from("PK\x01\x02\x14\0", "latin1"), head, place, file)
		const local = [Buffer.from("PK\x03\x04", "latin1"), head, file, data]
		parts.push(...local)
		at += local.reduce((n, b) => n + b.length, 0)
	}
	const dir = Buffer.concat(index), end = Buffer.alloc(18), n = Object.keys(files).length
	end.writeUInt16LE(n, 4)
	end.writeUInt16LE(n, 6)
	end.writeUInt32LE(dir.length, 8)
	end.writeUInt32LE(at, 12)
	return new Uint8Array(Buffer.concat([...parts, dir, Buffer.from("PK\x05\x06", "latin1"), end]))
}

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;")

/** An EPUB 3; each chapter becomes one file, its body is XHTML. Chapters without a title are left out of the contents. */
export function epub({ title, author = "", lang = "en", chapters, files = {} }: { title: string, author?: string, lang?: string, chapters: { title?: string, body: string }[], files?: Record<string, string | Uint8Array> }) {
	const page = (name: string, body: string, head = "") => `<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="${lang}"><head><title>${esc(name)}</title>${head}</head><body>${body}</body></html>`
	return zip({
		mimetype: "application/epub+zip",
		"META-INF/container.xml": '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="b/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>',
		"b/book.opf": `<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">${esc(title)}</dc:identifier><dc:title>${esc(title)}</dc:title><dc:creator>${esc(author)}</dc:creator><dc:language>${lang}</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>${chapters.map((_, i) => `<item id="c${i}" href="c${i}.xhtml" media-type="application/xhtml+xml"/>`).join("")}</manifest><spine toc="ncx">${chapters.map((_, i) => `<itemref idref="c${i}"/>`).join("")}</spine></package>`,
		"b/nav.xhtml": page("Contents", `<nav epub:type="toc"><ol>${chapters.map((c, i) => c.title ? `<li><a href="c${i}.xhtml">${esc(c.title)}</a></li>` : "").join("")}</ol></nav>`),
		"b/toc.ncx": `<?xml version="1.0" encoding="utf-8"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>${chapters.map((c, i) => c.title ? `<navPoint id="n${i}" playOrder="${i + 1}"><navLabel><text>${esc(c.title)}</text></navLabel><content src="c${i}.xhtml"/></navPoint>` : "").join("")}</navMap></ncx>`,
		...Object.fromEntries(chapters.map((c, i) => [`b/c${i}.xhtml`, page(c.title ?? title, c.body)])),
		...Object.fromEntries(Object.entries(files).map(([k, v]) => ["b/" + k, v])),
	})
}

/** Plain paragraphs of made-up but readable words; the same for the same seed. */
export function prose(words: number, seed = 1): string {
	const list = "the river ran past an old mill where people came to grind their corn and talk about the weather while children played near a bridge of stone under tall trees until evening brought cool wind from distant hills".split(" ")
	let out = "", s = seed, n = 0
	while (n < words) {
		const len = 8 + (s = s * 48271 % 0x7fffffff) % 12
		const sentence = Array.from({ length: len }, () => list[(s = s * 48271 % 0x7fffffff) % list.length]).join(" ")
		out += (n % 60 < 20 ? (out ? "</p>" : "") + "<p>" : " ") + sentence[0].toUpperCase() + sentence.slice(1) + "."
		n += len
	}
	return out + "</p>"
}
