// New books from this computer: which names they get, that no other device ever sees half of one, and what stays when it goes wrong.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { aboutOf, coverOf, describe as find, unzip } from "../src/engine/describe"
import type { AppData, NewBook } from "../src/state/contract"
import { clean, plan, targets } from "../src/sync/adding"
import { BIG } from "../src/sync/may"
import { ended, failure, fresh, happens, server, signedIn } from "./browser"
import { epub } from "./make"

const P = "profile.Librera/", library = {
	"Books/Dune.epub": "dune", "Books/Notes/Notes.pdf": "notes", "Books/.covers/Dune.epub.jpg": "cover", [P + "app-Progress.json"]: {}, [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0",
}
const file = (name: string, text = "text of " + name) => new File([text], name)
const book = (path: string, over?: string, text?: string): NewBook => ({ file: file(path.split("/").pop()!, text), path, over })

let data: AppData
const start = async (tree: Record<string, string | object> = library) => {
	data = await signedIn(tree)
	await vi.waitFor(() => expect(data.get().syncing).toBe(false))
	server.asked()
}
const here = (key: string) => data.get().books.find(b => b.key === key)
/** What was written to the server, the made up digits as "*". */
const writes = () => server.asked().filter(x => !/^(GET|PROPFIND) /.test(x)).map(x => x.replace(/[\da-f]{16}/, "*"))
const books = () => [...server.files.keys()].filter(p => p.startsWith("Books/") && !p.startsWith("Books/.covers/")).sort()
const quiet = () => vi.waitFor(() => expect([data.get().syncing, data.get().adding?.now]).toEqual([false, undefined]), 5000)

beforeEach(fresh)
afterEach(() => void ended())

const there = [["Dune.epub", "Books/Dune.epub"], ["Notes.pdf", "Books/Notes/Notes.pdf"]].map(([name, path]) => ({ name, path, dir: false, size: 1, modified: 1, tag: `"${name}"` }))
/** "Dune.epub Novels/New.pdf Notes/Notes.pdf!", "!" for a file that takes the place of one. */
const names = (picked: string[], answer: Parameters<typeof targets>[1], folder = "") =>
	targets(plan(picked.map(n => file(n)), there).picked, answer, folder, there.map(e => e.name)).map(b => b.path + (b.over ? "!" : "")).join(" ")

test("names go by the rules of the phone's Upload button", () => { // WebDavUploadPlanTest
	expect(names(["New.pdf"], "skip")).toBe("New.pdf")
	expect(names(["dune.EPUB", "New.pdf"], "skip", "Novels")).toBe("Novels/New.pdf")
	expect(names(["Dune.epub", "New.pdf"], "both", "Novels")).toBe("Novels/Dune (2).epub Novels/New.pdf")
	expect(names(["New.pdf", "New.pdf"], "replace")).toBe("New.pdf New (2).pdf")
	expect(names(["Dune.epub", "Dune.epub"], "replace")).toBe("Dune.epub! Dune (2).epub")
	expect(names(["Dune.epub", "Dune.epub", "Dune (2).epub"], "both")).toBe("Dune (2).epub Dune (3).epub Dune (2) (2).epub")
	// the place of the old one, wherever it is, and by its own name: the marks and places go by that
	expect(names(["NOTES.pdf"], "replace", "Novels")).toBe("Notes/Notes.pdf!")
	expect(plan([".hidden.pdf", "half.part", "draft.tmp", "  ", "photo.jpg", "ok.pdf"].map(n => file(n)).concat(file("empty.pdf", "")), there)).toMatchObject({
		picked: [{ name: "ok.pdf", there: undefined }], refused: [".hidden.pdf", "half.part", "draft.tmp", "  ", "photo.jpg", "empty.pdf"],
	})
	expect(["  Dune.epub ", "primary:Download/Dune.epub", "C:\\Books\\Dune.epub", 'What? A "book".pdf', "folder/", "Tiếng Việt.pdf".normalize("NFD")].map(clean)).toEqual(["Dune.epub", "Dune.epub", "Dune.epub", "What_ A _book_.pdf", "", "Tiếng Việt.pdf"])
})

test("a book goes up under a hidden name, gets its own when it is whole, and is here at once", async () => {
	await start()
	const { picked, refused, names } = await data.pick([file("Tôi & #1 100%.epub")])
	expect([picked[0].there, refused, names.sort()]).toEqual([undefined, [], ["Dune.epub", "Notes.pdf"]])
	const seen: unknown[] = [], stop = data.subscribe(() => {
		const { adding } = data.get()
		seen.push(adding && [adding.done, adding.now?.name, adding.now?.share])
	})
	server.asked()
	expect(await data.add(targets(picked, "skip", "Notes", names))).toBe(1)
	stop()
	expect(seen).toEqual(expect.arrayContaining([[0, "Tôi & #1 100%.epub", 0], [0, "Tôi & #1 100%.epub", 1], undefined]))
	expect(writes()).toEqual(["PUT Books/.web-*.part", "MOVE Books/.web-*.part", "PUT " + P + ".changed"])
	expect(books()).toEqual(["Books/Dune.epub", "Books/Notes/Notes.pdf", "Books/Notes/Tôi & #1 100%.epub"])
	expect(here("Tôi & #1 100%.epub")).toMatchObject({ path: "Notes/Tôi & #1 100%.epub", here: true })
	await quiet()
	server.asked()
	expect(await (await data.open("Tôi & #1 100%.epub")).text()).toBe("text of Tôi & #1 100%.epub")
	expect(server.asked()).toEqual([]) // it was not fetched
	expect(here("Tôi & #1 100%.epub")).toMatchObject({ here: true })
})

test("a taken name is asked about, and Replace takes the place of the file it was asked about only", async () => {
	await start()
	const { picked } = await data.pick([file("dune.epub", "a better edition")]), over = picked[0].there!
	expect(over).toMatchObject({ path: "Dune.epub" })
	expect(await data.add([book("Dune.epub", over.tag, "a better edition")])).toBe(1)
	expect([server.text("Books/Dune.epub"), await (await data.open("Dune.epub")).text()]).toEqual(["a better edition", "a better edition"])
	await quiet()
	// meanwhile another device changed that file, or put one there
	server.put("Books/Dune.epub", "from the phone")
	expect(await data.add([book("Dune.epub", over.tag, "too late"), book("New.pdf")])).toBe(1)
	expect(data.get().adding).toMatchObject({ total: 2, done: 1, now: undefined, problem: { kind: "taken" } })
	expect(data.get().adding!.left.map(f => f.name)).toEqual(["Dune.epub"])
	expect([server.text("Books/Dune.epub"), books()]).toEqual(["from the phone", ["Books/Dune.epub", "Books/New.pdf", "Books/Notes/Notes.pdf"]])
	data.stopAdding()
	expect(data.get().adding).toBeUndefined()
	await quiet()
	server.careful = false // the server does not mind "Overwrite: F"
	expect(await data.add([book("New.pdf", undefined, "another")])).toBe(0)
	expect(server.text("Books/New.pdf")).toBe("text of New.pdf")
})

test("what goes wrong leaves nothing behind, and only trouble of the one book lets the others go on", async () => {
	await start()
	const three = [book("A.pdf"), book("B.pdf"), book("C.pdf")], parts = () => books().filter(p => p.includes(".web-"))
	let ups = 0
	const second = (fault: number | "drop") => {
		ups = 0
		server.fault = (method, path) => method === "PUT" && path.endsWith(".part") && ++ups === 2 ? fault : undefined
	}
	second(413)
	expect(await data.add(three)).toBe(2)
	expect(data.get().adding).toMatchObject({ done: 2, problem: { kind: "big", status: 413 } })
	await quiet()
	second("drop")
	expect(await data.add([book("D.pdf"), book("E.pdf"), book("F.pdf")])).toBe(1)
	expect(data.get().adding).toMatchObject({ done: 1, problem: { kind: "offline" } })
	expect(data.get().adding!.left.map(f => f.name)).toEqual(["E.pdf", "F.pdf"])
	await quiet()
	// not all of it arrived, though the server said so
	server.fault = () => undefined
	const { put } = server
	server.put = (path, body) => put(path, path.endsWith(".part") ? "half" : body)
	expect(await data.add([book("G.pdf")])).toBe(0)
	expect(data.get().adding!.problem).toEqual({ kind: "server", detail: "4 of 13 bytes" })
	server.put = put
	await vi.waitFor(() => expect(parts()).toEqual([]))
	expect(books()).toEqual(["Books/A.pdf", "Books/C.pdf", "Books/D.pdf", "Books/Dune.epub", "Books/Notes/Notes.pdf"])
})

test("it can be stopped, holds up the closing of the tab, and does not outlive the sign-in", async () => {
	await start()
	server.fault = (method, path) => method === "PUT" && path.endsWith(".part") ? "silent" : undefined
	/** Until the first is on its way. */
	const onWay = () => vi.waitFor(() => expect(server.asked().some(x => x.startsWith("PUT"))).toBe(true))
	const first = data.add([book("A.pdf"), book("B.pdf")])
	await onWay()
	expect(happens("beforeunload")).toBe(false)
	expect(await data.add([book("C.pdf")])).toBe(0) // one at a time
	data.stopAdding()
	expect([await first, data.get().adding, happens("beforeunload")]).toEqual([0, undefined, true])
	const second = data.add([book("A.pdf"), book("B.pdf")])
	await onWay()
	await data.signOut(true)
	expect([await second, data.get().adding, data.get().state]).toEqual([0, undefined, "signed-out"])
})

test("the first book makes the folder, and an old half of one is taken away", async () => {
	await start({ [P + "app-Progress.json"]: {} })
	expect((await data.pick([file("A.pdf")])).names).toEqual([])
	server.asked()
	expect(await data.add([book("A.pdf")])).toBe(1)
	expect(writes()).toEqual(["MKCOL Books", "PUT Books/.web-*.part", "MOVE Books/.web-*.part", "PUT " + P + ".changed"])
	await quiet()
	const old = "Books/.web-0123456789abcdef.part", young = "Books/.web-0123456789abcdee.part"
	for (const path of [old, young, "Books/.other.part"])
		server.put(path, "half")
	server.files.get(old)!.modified = Date.now() - 25 * 3600e3
	server.files.get(young)!.modified = Date.now() - 23 * 3600e3
	server.files.get("Books/.other.part")!.modified = 1000
	expect(await data.add([book("B.pdf")])).toBe(1)
	expect(books()).toEqual([young, "Books/.other.part", "Books/A.pdf", "Books/B.pdf"].sort())
})

test("a big book goes past a relay that cannot take it", async () => {
	await start()
	const urls: string[] = [], plain = fetch
	vi.stubGlobal("fetch", async (url: string, init?: RequestInit) => {
		if (init?.method === "PUT")
			urls.push(url.slice(server.url.length).replace(/[\da-f]{16}/, "*"))
		const answer = await plain(url.replace("/wide/", "/"), init)
		return new Proxy(answer, { get: (a, name) => name === "headers" ? new Headers([...a.headers, ["x-wide", "/wide"]]) : typeof a[name as "body"] === "function" ? (a[name as "text"] as () => unknown).bind(a) : a[name as "body"] })
	})
	expect(await data.add([book("Big.pdf", undefined, "x".repeat(BIG + 1)), book("Small.pdf")])).toBe(2)
	expect(urls.slice(0, 2)).toEqual(["/wide/dav/Koofr/Yggdrasil/Books/.web-*.part", "/dav/Koofr/Yggdrasil/Books/.web-*.part"])
	vi.unstubAllGlobals()
})

test("title and cover come from the file until a phone has put its own there", async () => {
	const words = epub({ title: "Tales & Truths", author: "Ann Author", chapters: [{ title: "One", body: "<p>One.</p>" }], files: { "b/images/front.jpg": "jpg" } })
	await start()
	expect(await data.add([{ file: new File([words as BlobPart], "tales.epub"), path: "tales.epub" }])).toBe(1)
	await vi.waitFor(() => expect(here("tales.epub")).toMatchObject({ title: "Tales & Truths", author: "Ann Author", cover: false }))
	await quiet()
	await data.sync()
	expect(here("tales.epub")).toMatchObject({ title: "Tales & Truths" }) // a comparison does not take it for gone
	server.put("Books/.covers/tales.epub.json", { title: "Tales and Truths" })
	server.put("Books/.covers/tales.epub.jpg", "phone")
	await data.sync()
	expect(here("tales.epub")).toMatchObject({ title: "Tales and Truths", author: "", cover: true })
	expect(server.files.has("Books/.covers/Dune.epub.json")).toBe(false)
})

test("an EPUB tells its cover and what it is about", async () => {
	const opf = (items: string, more = "") => `<?xml version="1.0"?><opf:package xmlns:opf="x"><opf:metadata><dc:title id="t">A &amp; B</dc:title><dc:creator>X</dc:creator><dc:creator opf:role="aut">Y</dc:creator><dc:language>vi</dc:language><dc:description><![CDATA[<p>Hay</p>]]></dc:description>${more}</opf:metadata><opf:manifest>${items}</opf:manifest></opf:package>`
	expect(aboutOf(opf(""))).toEqual({ title: "A & B", author: "X, Y", lang: "vi", publisher: undefined, annotation: "<p>Hay</p>" })
	const names = ["OEBPS/a.jpg", "OEBPS/img/front page.png", "OEBPS/img/my-cover.jpg"], at = "OEBPS/content.opf"
	expect(coverOf(opf(`<opf:item id="i" href="img/front%20page.png" properties="cover-image" media-type="image/png"/>`), at, names)).toBe("OEBPS/img/front page.png")
	expect(coverOf(opf(`<opf:item href='a.jpg' id='i'/>`, `<opf:meta content="i" name="cover"/>`), at, names)).toBe("OEBPS/a.jpg")
	expect(coverOf(opf(`<opf:item id="i" href="c.svg" properties="cover-image"/>`), at, names)).toBe("OEBPS/img/my-cover.jpg")
	expect([coverOf("", "", names.slice(0, 2)), coverOf("", "", ["a.xhtml"])]).toEqual(["OEBPS/a.jpg", undefined])
	const zip = await unzip(new Blob([epub({ title: "T", chapters: [{ body: "<p>x</p>" }] }) as BlobPart]))
	expect(await (await zip.get("mimetype")).text()).toBe("application/epub+zip")
	expect(await failure(unzip(new Blob(["no archive at all, but long enough to look"])))).toBe("Error")
	expect(await find(new Blob(["x"]), "a.txt")).toEqual({ about: {} })
})
