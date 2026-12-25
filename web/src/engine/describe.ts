// The cover and the title of a book, out of its file, for one that was just added here. It goes by the phone's rules
// (EpubExtractor.java, WebDavCovers.java): an EPUB names its cover picture, of fixed pages it is the first one.
import { Engine } from "./client"
import type { BookStyle } from "./style"

/** As wide as the phone's covers are. */
const WIDTH = 240
const FIXED = /\.(pdf|cbz|xps|oxps)$/i

export interface Described { cover?: Blob, about: { title?: string, author?: string, lang?: string, publisher?: string, annotation?: string } }

export async function describe(file: Blob, name: string): Promise<Described> {
	if (/\.epub$/i.test(name))
		return epub(file)
	if (!FIXED.test(name))
		return { about: {} } // the engine would lay out the whole text first
	const engine = new Engine()
	try {
		const { title, author } = await engine.open({ file, name })
		await engine.layout({ width: WIDTH, height: WIDTH, style: {} as BookStyle }) // which only text that flows has
		const { picture } = await engine.draw({ page: 0, width: WIDTH, height: 4 * WIDTH, fit: "width" })
		return { cover: await small(picture), about: { title: title.trim(), author: author.trim() } }
	} finally {
		engine.quit()
	}
}

async function epub(file: Blob): Promise<Described> {
	const zip = await unzip(file), opf = zip.names.find(n => /\.opf$/i.test(n)), xml = opf ? await (await zip.get(opf)).text() : ""
	const picture = coverOf(xml, opf ?? "", zip.names)
	return { cover: picture ? await zip.get(picture).then(small).catch(() => undefined) : undefined, about: aboutOf(xml) }
}

const NAMED: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'" }
const words = (s: string) => s.replace(/<!\[CDATA\[([^]*?)\]\]>/g, "$1").replace(/&(?:#x([\da-f]+)|#(\d+)|(\w+));/gi, (all, hex?: string, dec?: string, name?: string) =>
	name ? NAMED[name] ?? all : String.fromCodePoint(Math.min(hex ? parseInt(hex, 16) : Number(dec), 0x10ffff))).replace(/\s+/g, " ").trim()

/** What the package file (OPF) of an EPUB says of the book. */
export function aboutOf(opf: string): Described["about"] {
	const all = (name: string) => [...opf.matchAll(new RegExp(`<(?:\\w+:)?${name}(?:\\s[^>]*)?>([^]*?)</(?:\\w+:)?${name}\\s*>`, "gi"))].map(m => words(m[1])).filter(Boolean)
	return { title: all("title")[0], author: all("creator").join(", ") || undefined, lang: all("language")[0], publisher: all("publisher")[0], annotation: all("description")[0] }
}

/** The name of the cover picture among the files of an EPUB: the one it names, else one with "cover" in its name, else the first there is. */
export function coverOf(opf: string, at: string, names: string[]): string | undefined {
	const tags = (name: string) => [...opf.matchAll(new RegExp(`<(?:\\w+:)?${name}\\s[^>]*>`, "gi"))].map(([tag]) =>
		Object.fromEntries([...tag.matchAll(/([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)].map(m => [m[1], words(m[2] ?? m[3])] as const)) as Record<string, string | undefined>)
	const items = tags("item"), id = tags("meta").find(m => m.name === "cover")?.content
	const item = items.find(i => i.properties?.split(" ").includes("cover-image")) ?? (id ? items.find(i => i.id === id) : undefined), pictures = names.filter(n => /\.(jpe?g|png)$/i.test(n))
	let href = item?.href ?? ""
	try {
		href = decodeURIComponent(href)
	} catch {} // a "%" that means itself
	const path = new URL(href.replaceAll("%", "%25").replaceAll("#", "%23"), "http://x/" + at.split("/").map(encodeURIComponent).join("/")).pathname.slice(1)
	const named = href && [decodeURIComponent(path), href].map(p => pictures.find(n => n === p) ?? pictures.find(n => n.endsWith("/" + p))).find(Boolean)
	return named || (pictures.find(n => /cover/i.test(n)) ?? pictures[0])
}

/** The files in a ZIP archive, by the list at its end. Only what is asked for is read. */
export async function unzip(file: Blob) {
	const read = async (from: number, size: number) => new DataView(await file.slice(from, from + size).arrayBuffer())
	const tail = await read(Math.max(0, file.size - 65_557), 65_557)
	let end = tail.byteLength - 22
	while (end >= 0 && tail.getUint32(end, true) !== 0x06054b50)
		end--
	if (end < 0)
		throw new Error("no ZIP archive")
	const list = await read(tail.getUint32(end + 16, true), tail.getUint32(end + 12, true)), files = new Map<string, { packed: boolean, size: number, at: number }>()
	for (let p = 0; p + 46 <= list.byteLength && list.getUint32(p, true) === 0x02014b50;) {
		const long = list.getUint16(p + 28, true), name = new TextDecoder().decode(new Uint8Array(list.buffer, p + 46, long))
		files.set(name, { packed: list.getUint16(p + 10, true) !== 0, size: list.getUint32(p + 20, true), at: list.getUint32(p + 42, true) })
		p += 46 + long + list.getUint16(p + 30, true) + list.getUint16(p + 32, true)
	}
	return {
		names: [...files.keys()],
		async get(name: string): Promise<Blob> {
			const { packed, size, at } = files.get(name)!, head = await read(at, 30), from = at + 30 + head.getUint16(26, true) + head.getUint16(28, true)
			const data = file.slice(from, from + size)
			return packed ? new Response(data.stream().pipeThrough(new DecompressionStream("deflate-raw"))).blob() : data
		},
	}
}

/** A picture as the phone keeps covers: small, on white, as JPEG. */
async function small(picture: Blob | ImageBitmap): Promise<Blob> {
	const from = picture instanceof Blob ? await createImageBitmap(picture) : picture
	const canvas = new OffscreenCanvas(WIDTH, Math.max(1, Math.round(WIDTH * from.height / from.width))), on = canvas.getContext("2d")!
	on.fillStyle = "#fff"
	on.fillRect(0, 0, canvas.width, canvas.height)
	on.imageSmoothingQuality = "high"
	on.drawImage(from, 0, 0, canvas.width, canvas.height)
	from.close()
	return canvas.convertToBlob({ type: "image/jpeg", quality: 0.8 })
}
