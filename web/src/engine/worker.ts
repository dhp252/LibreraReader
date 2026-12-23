// The page engine in its own thread, so a slow page never blocks the screen.
// {id, op, ask} in; {id, result} or {id, error} out; {progress} while the engine loads.
import { MEMORY, outOfMemory, type BookOps, type Drawn } from "./api"
import { Book, type Engine } from "./book"
import fallbackUrl from "./fonts/NotoSerif-Regular.ttf?url"
import signsUrl from "./fonts/NotoSerif-Signs.ttf?url"
import wasmUrl from "./lib/mupdf-wasm.wasm?url"
import { FONTS } from "./style"

const files = import.meta.glob("./fonts/*.ttf", { query: "?url", import: "default", eager: true }) as Record<string, string>
const STYLES = ["Regular", "Bold", "Italic", "BoldItalic"]
const post = (message: unknown, move: Transferable[] = []) => (self as unknown as Worker).postMessage(message, move)

async function bytes(url: string, onPart?: (n: number, of: number) => void): Promise<Uint8Array<ArrayBuffer>> {
	const res = await fetch(url)
	if (!res.ok || !res.body)
		throw new Error(`${url} did not load (${res.status})`)
	const of = Number(res.headers.get("content-length")) || 0, parts: Uint8Array[] = []
	let n = 0
	// not `for await`: Safari can walk through a stream that way only since 27
	const from = res.body.getReader()
	for (let next = await from.read(); !next.done; next = await from.read()) {
		parts.push(next.value)
		n += next.value.length
		onPart?.(n, of)
	}
	const all = new Uint8Array(n)
	let at = 0
	for (const part of parts) {
		all.set(part, at)
		at += part.length
	}
	return all
}

const fonts = new Map<string, InstanceType<Engine["Font"]>>()
let started: Promise<Book> | undefined, engine: Engine

/** Loads the engine once, about 9 MB; later visits have it in the browser's store. */
function start() {
	return started ??= (async () => {
		const [wasmBinary, fallback, signs] = await Promise.all([bytes(wasmUrl, (n, of) => post({ progress: of ? Math.min(1, n / of) : 0 })), bytes(fallbackUrl), bytes(signsUrl)])
		;(globalThis as Record<string, unknown>).$libmupdf_wasm_Module = { wasmBinary }
		engine = await import("./lib/mupdf.js")
		engine.setLog(null as never)
		// Fonts asked for by name come with script "undefined". For letters a font lacks (the engine's
		// own has few Vietnamese ones) it asks by script and keeps the first answer, so it is always
		// the regular one, as in the phone app. Signs have no script of their own: "Common".
		engine.installLoadFontFunction(((name: string, script: string, bold: boolean, italic: boolean) => {
			if (script === "undefined")
				return fonts.get(name + (bold ? 1 : 0) + (italic ? 1 : 0)) ?? null
			if (!["Common", "Latin", "Greek", "Cyrillic"].includes(script))
				return null
			const file = script === "Common" ? signs : fallback, key = file === signs ? "signs" : "letters"
			return fonts.get(key) ?? fonts.set(key, new engine.Font("Noto Serif", file)).get(key)!
		}) as never)
		post({ progress: 1 })
		return new Book(engine)
	})().catch(e => {
		started = undefined // no connection: the next try may have one
		throw e
	})
}

/** The engine takes fonts while it lays out and cannot wait for them: they are fetched before. */
async function loadFont(family: string) {
	if (!FONTS[family] || fonts.has(family + "00"))
		return
	const got = await Promise.all(STYLES.map(s => bytes(files[`./fonts/${FONTS[family]}-${s}.ttf`])))
	got.forEach((b, i) => fonts.set(family + (i & 1) + (i >> 1), new engine.Font(family, b)))
}

type Message = { [K in keyof BookOps]: { id: number, op: K, ask: Parameters<BookOps[K]>[0] } }[keyof BookOps]

// One after the other: an answer that waits (a font, a file) must not let the next one overtake it.
let queue: Promise<unknown> = Promise.resolve()
self.onmessage = (e: MessageEvent<Message>) => {
	queue = queue.then(() => answer(e.data))
}

async function answer({ id, op, ask }: Message) {
	try {
		const book = await start()
		if (op === "open") {
			const { file } = ask
			post({ id, result: book.open(ask, Book.fitsMemory(file) ? new Uint8Array(await file.arrayBuffer()) : undefined) })
		} else if (op === "layout") {
			await loadFont(ask.style.font)
			post({ id, result: book.layout(ask) })
		} else if (op === "draw") {
			const { picture, ...rest } = book.draw(ask)
			const bitmap = await createImageBitmap(new ImageData(picture, rest.width, rest.height))
			post({ id, result: { ...rest, picture: bitmap } satisfies Drawn<ImageBitmap> }, [bitmap])
		} else {
			post({ id, result: (book[op] as (ask: unknown) => unknown)(ask) })
		}
	} catch (e) {
		post({ id, error: outOfMemory(e) ? MEMORY : e instanceof Error ? e.message : String(e) })
	}
}
