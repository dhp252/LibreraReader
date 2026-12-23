// The page engine in Node, for tests: the same code the worker runs.
import { readFileSync } from "node:fs"
import { Book } from "../src/engine/book"
import type * as MuPDF from "../src/engine/lib/mupdf.js"

const at = (p: string) => new URL("../src/engine/" + p, import.meta.url)

let made: Promise<typeof MuPDF> | undefined
export const mupdf = () => made ??= (async () => {
	;(globalThis as Record<string, unknown>).$libmupdf_wasm_Module = { wasmBinary: readFileSync(at("lib/mupdf-wasm.wasm")) }
	const m = await import("../src/engine/lib/mupdf.js")
	m.setLog(null as never)
	const fonts = new Map<string, MuPDF.Font>()
	const font = (key: string, file: string) => fonts.get(key) ?? fonts.set(key, new m.Font(key, readFileSync(at("fonts/" + file)))).get(key)!
	m.installLoadFontFunction(((name: string, script: string, bold: boolean, italic: boolean) => {
		if (script !== "undefined")
			return script === "Common" ? font("signs", "NotoSerif-Signs.ttf") : ["Latin", "Greek", "Cyrillic"].includes(script) ? font("fallback", "NotoSerif-Regular.ttf") : null
		return name === "Literata" ? font(name + +bold + +italic, `Literata-${bold ? italic ? "BoldItalic" : "Bold" : italic ? "Italic" : "Regular"}.ttf`) : null
	}) as never)
	return m
})()

export async function openBook(bytes: Uint8Array, name: string, password?: string) {
	const book = new Book(await mupdf())
	const opened = book.open({ file: new Blob([]), name, password }, bytes)
	return { book, opened }
}
