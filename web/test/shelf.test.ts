// Favourites, tags and the books read last: the lists stay as the phones write them, and nothing of another device is lost.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import { apply, change, type Json } from "../src/sync/outbox"
import { closed, opened } from "../src/sync/shelf"
import { merge } from "../src/core"
import { ended, fresh, held, login, served, server, signedIn, store, tab } from "./browser"

const P = "profile.Librera/", BOOKS = "internal-storage:/Yggdrasil/Books/", CARD = "/storage/emulated/0/Yggdrasil/Books/"
const FAVOURITES = P + "app-Favorite.json", RECENT = P + "app-Recent.json", TAGS = P + "app-Tags2.json"
const row = (path: string, time: number, more = {}) => ({ path: BOOKS + path, time, ...more }), ours = (path: string, time: number) => row(path, time, { name: "" })
const last = [row("Novels/Flatland.epub", 5000), { path: "internal-storage:/Download/Paper.pdf", time: 7000 }, row("Emma.epub", 6000)]
const tags = { philosophy: [CARD + "Emma.epub", CARD + "Gone.epub"], "read/later": [], novels: [CARD + "Novels/Flatland.epub"] }
const library = {
	"Books/Emma.epub": "emma", "Books/Novels/Flatland.epub": "flatland", "Books/Walden.epub": "walden",
	[FAVOURITES]: [row("Emma.epub", 10, { name: "of a newer phone app" }), row("Folder", 20), 7],
	[RECENT]: last,
	[TAGS]: tags,
	[P + "app-Bookmarks.json"]: {}, [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0",
}

let data: AppData
const start = async (tree: Record<string, string | object> = library) => {
	data = await signedIn(tree)
	await data.setWriting(true)
	await vi.waitFor(() => expect([data.get().writing.sending, data.get().syncing]).toEqual([false, false]))
	server.asked()
}
const book = (key: string, of = data) => of.get().books.find(b => b.key === key)!
const phone = (path: string, json: object) => {
	server.put(path, json)
	server.put(P + ".changed", `Pixel 8 ${Date.now()} v1.4.0`)
}
const sent = () => server.asked().filter(x => x.startsWith("PUT") && !x.endsWith(".changed"))

beforeEach(fresh)
afterEach(() => void ended())

test("a list is opened by its books and closed with everything else as it was", () => {
	for (const path of [FAVOURITES, RECENT, TAGS]) {
		const file = library[path as typeof TAGS]
		expect(closed(path, opened(path, file), file)).toEqual(file)
		expect(opened(path, closed(path, opened(path, file)))).toEqual(opened(path, file))
	}
	expect([closed(FAVOURITES, {}), closed(TAGS, {}), closed(P + "marks/a.json", { a: 1 })]).toEqual([[], {}, { a: 1 }])
	// one book twice in a list, as an older phone app could write it: the later one is the book's, and one is left when it changes
	const twice = [row("Emma.epub", 30), row("Folder", 1), row("Old/Emma.epub", 20)]
	expect(opened(RECENT, twice)["Emma.epub"]).toEqual({ name: "", ...twice[0] })
	expect(closed(RECENT, { ...opened(RECENT, twice), "Emma.epub": row("Emma.epub", 40) }, twice)).toEqual([twice[1], row("Emma.epub", 40)])
	expect(closed(TAGS, { ...opened(TAGS, tags), "read/later/Emma.epub": { paths: ["a/Emma.epub"] }, "novels/Flatland.epub": undefined }, tags)).toEqual({ ...tags, "read/later": ["a/Emma.epub"], novels: [] })
})

test("two devices at one list: each keeps what it did, and of two times of a book the later one stays", () => {
	const joined = (path: string, base: unknown, name: string, value: Json | undefined, theirs: unknown) => {
		const now = opened(path, theirs), touched = change(undefined, opened(path, base), name, value, { since: 0 })!
		return closed(path, apply(path, touched, now), theirs)
	}
	const [a, b, c] = [ours("a.epub", 10), ours("b.epub", 20), ours("c.epub", 30)]
	expect(joined(RECENT, [a, b], "c.epub", c, [b])).toEqual([b, c]) // a was taken off there meanwhile
	expect(joined(RECENT, [a, b], "a.epub", undefined, [a, b, c])).toEqual([b, c])
	expect(joined(RECENT, [a, b], "a.epub", undefined, [{ ...a, time: 40 }, b])).toEqual([{ ...a, time: 40 }, b]) // opened there since: a change beats a deletion
	expect(joined(RECENT, [a], "a.epub", { ...a, time: 50 }, [{ ...a, time: 40 }])).toEqual([{ ...a, time: 50 }])
	expect(joined(RECENT, [a], "a.epub", { ...a, time: 50 }, [{ ...a, time: 60 }])).toEqual([{ ...a, time: 60 }])
	const tag = (...paths: string[]) => ({ paths })
	expect(joined(TAGS, { x: ["p/a"] }, "x/b", tag("p/b"), { x: [], y: ["p/c"] })).toEqual({ x: ["p/b"], y: ["p/c"] })
	expect(joined(TAGS, { x: ["p/a", "p/b"] }, "x/a", undefined, { x: ["p/b", "p/a", "p/c"] })).toEqual({ x: ["p/b", "p/c"] })
	expect(joined(TAGS, { x: ["p/a"] }, "x/a", undefined, {})).toEqual({}) // the tag was deleted there
	expect(joined(TAGS, {}, "new/a", tag("p/a"), { new: ["q/a"] })).toEqual({ new: expect.arrayContaining(["p/a", "q/a"]) })
})

test("favourites and tags chosen here go into the phone's own files, and only they", async () => {
	await start()
	expect([book("Emma.epub").favourite, book("Emma.epub").tags, data.get().tags]).toEqual([true, ["philosophy"], ["philosophy", "read/later", "novels"]])
	await data.setFavourite("Flatland.epub", true)
	await data.setFavourite("Emma.epub", true) // it is one
	await data.setFavourite("Walden.epub", true)
	await data.setFavourite("Walden.epub", false)
	await data.setTag("Flatland.epub", "read/later", true)
	await data.setTag("Emma.epub", "new one", true)
	await data.setTag("Emma.epub", "philosophy", false)
	expect([book("Flatland.epub").favourite, book("Walden.epub").favourite, book("Emma.epub").tags, book("Flatland.epub").tags]).toEqual([true, false, ["new one"], ["read/later", "novels"]])
	expect(data.get().waiting.map(({ kind, book, count }) => [kind, book, count])).toEqual([["favourites", undefined, 1], ["tags", undefined, 3]])
	await data.send()
	expect([data.get().waiting, data.get().writing.problem, sent()]).toEqual([[], undefined, ["PUT " + FAVOURITES, "PUT " + TAGS]])
	expect(server.json(FAVOURITES)).toEqual([...library[FAVOURITES] as object[], ours("Novels/Flatland.epub", expect.any(Number))])
	expect(server.json(TAGS)).toEqual({ philosophy: [CARD + "Gone.epub"], "read/later": [CARD + "Novels/Flatland.epub"], novels: [CARD + "Novels/Flatland.epub"], "new one": [CARD + "Emma.epub"] })
	await data.sync()
	expect([book("Flatland.epub").favourite, data.get().tags]).toEqual([true, ["philosophy", "read/later", "novels", "new one"]])
})

test("what a phone did to a list meanwhile stays, also when the list is not there yet", async () => {
	await start({ ...library, [P + "app-Progress.json"]: {} })
	await data.setFavourite("Emma.epub", false)
	await data.setTag("Walden.epub", "novels", true)
	phone(FAVOURITES, [row("Emma.epub", 10, { name: "of a newer phone app" }), row("Walden.epub", 90)])
	phone(TAGS, { novels: [], "from the phone": [CARD + "Emma.epub"] })
	await data.send()
	expect([server.json(FAVOURITES), server.json(TAGS)]).toEqual([[row("Walden.epub", 90)], { novels: [CARD + "Walden.epub"], "from the phone": [CARD + "Emma.epub"] }])
	expect([data.get().books.filter(b => b.favourite).map(b => b.key), book("Emma.epub").tags]).toEqual([["Walden.epub"], ["from the phone"]])

	const { [FAVOURITES]: _, [TAGS]: _1, [RECENT]: _2, ...bare } = library
	await fresh()
	await start(bare)
	await data.setFavourite("Emma.epub", true)
	await data.setTag("Emma.epub", "first", true)
	await data.opened("Emma.epub")
	await data.send()
	const time = expect.any(Number)
	expect([server.json(FAVOURITES), server.json(TAGS), server.json(RECENT)]).toEqual([[ours("Emma.epub", time)], { first: [CARD + "Emma.epub"] }, [ours("Emma.epub", time)]])
	// and taken off again: the file stays a list
	await data.setFavourite("Emma.epub", false)
	await data.send()
	expect(server.json(FAVOURITES)).toEqual([])
})

test("a row the phone only wrote again, with an empty name, is still the one taken off here, and ours have that name at once", async () => {
	// the book added last has no name until the phone writes the list the next time (AppData.readSimpleMeta1)
	await start({ ...library, [FAVOURITES]: [row("Walden.epub", 5, { name: "" }), row("Emma.epub", 10)] })
	await data.setFavourite("Emma.epub", false)
	await data.forget("Emma.epub")
	const again = (rows: object[]) => rows.map(r => ({ name: "", ...r })), flatland = row("Novels/Flatland.epub", 90)
	phone(FAVOURITES, [...again([row("Walden.epub", 5), row("Emma.epub", 10)]), flatland])
	phone(RECENT, [...again(last.slice(1)), { ...flatland, time: 9000 }])
	await data.send()
	expect([server.json(FAVOURITES), server.json(RECENT)]).toEqual([[row("Walden.epub", 5, { name: "" }), flatland], [{ name: "", ...last[1] }, { ...flatland, time: 9000 }]])

	await data.setFavourite("Emma.epub", true)
	await data.opened("Emma.epub")
	await data.send()
	// the star is taken off here while the phone, which had it already, stars another book
	for (const path of [FAVOURITES, RECENT]) {
		const had = server.json(path) as object[]
		expect(JSON.parse(merge(path.slice(P.length), JSON.stringify(had), JSON.stringify([...again(had), row("Other.epub", 1)]), JSON.stringify(had.slice(0, -1)))!)).toEqual([...again(had.slice(0, -1)), row("Other.epub", 1)].map(r => expect.objectContaining(r)))
	}
})

test("the path written for a book is where it is now, in the folder the phones have the library in", async () => {
	const elsewhere = "internal-storage:/Books/"
	await start({
		...library, [TAGS]: { old: [CARD + "Flatland.epub", "/storage/emulated/0/Download/Walden.epub", CARD + "Emma.epub"] }, [FAVOURITES]: [],
		[RECENT]: [row("Flatland.epub", 5000), ...["a.pdf", "b.pdf", "c.pdf"].map((name, i) => ({ path: elsewhere + name, time: i })), row("Emma.epub", 100)],
	})
	for (const key of ["Flatland.epub", "Walden.epub", "Emma.epub"])
		await data.setTag(key, "new", true)
	await data.setFavourite("Flatland.epub", true)
	await data.opened("Walden.epub")
	await data.opened("Flatland.epub")
	await data.send()
	expect(server.json(TAGS).new).toEqual(["Novels/Flatland.epub", "Walden.epub", "Emma.epub"].map(path => CARD + path))
	const paths = (path: string) => (server.json(path) as { path: string }[]).map(r => r.path)
	expect([paths(FAVOURITES), paths(RECENT).filter(path => !path.startsWith(elsewhere)).sort()]).toEqual([[BOOKS + "Novels/Flatland.epub"], ["Emma.epub", "Novels/Flatland.epub", "Walden.epub"].map(path => BOOKS + path)])
})

test("a list that is cut off is left alone", async () => {
	await start()
	server.put(FAVOURITES, "[{")
	await data.setFavourite("Walden.epub", true)
	await data.send()
	expect([server.text(FAVOURITES), data.get().writing.problem?.kind, data.get().waiting.length, book("Walden.epub").favourite]).toEqual(["[{", "damaged", 1, true])
})

test("a book opened here is the last one read on every device, and can be taken off that list", async () => {
	await start()
	const before = Date.now()
	expect(data.get().elsewhere).toEqual([{ key: "Paper.pdf", recent: 7000 }])
	await data.opened("Flatland.epub")
	expect(book("Flatland.epub").recent).toBeGreaterThanOrEqual(before)
	await data.send()
	expect(sent()).toEqual(["PUT " + RECENT])
	const [paper, emma, flatland] = server.json(RECENT)
	expect([paper, emma, flatland.path]).toEqual([last[1], last[2], BOOKS + "Novels/Flatland.epub"])
	await data.opened("Flatland.epub") // still the last one: nothing to say
	await data.opened("Nowhere.epub")
	expect(data.get().waiting).toEqual([])

	const undo = await data.forget("Flatland.epub")
	await data.forget("Paper.pdf")
	expect([book("Flatland.epub").recent, data.get().elsewhere]).toEqual([0, []])
	await undo()
	await data.send()
	expect(server.json(RECENT)).toEqual([emma, flatland])
	// a place alone does not bring it back, and stays for when it is opened again
	await data.forget("Flatland.epub")
	await data.savePlace("Emma.epub", { p: 0.5, pt: "words" })
	await data.sync()
	await data.send()
	expect([server.json(RECENT), book("Flatland.epub").recent, book("Emma.epub").recent]).toEqual([[emma], 0, book("Emma.epub").place!.t])

	// opened again later it is said again: a phone may have opened another one, which is not known here yet
	await data.opened("Emma.epub")
	phone(RECENT, [emma, row("Walden.epub", Date.now() + 1)])
	vi.setSystemTime(Date.now() + 10 * 60_000)
	await data.opened("Emma.epub")
	expect(data.get().waiting.map(w => w.kind)).toEqual(["recent"])
	await data.send()
	vi.useRealTimers()
	const [first] = (server.json(RECENT) as { path: string, time: number }[]).toSorted((a, b) => b.time - a.time)
	expect(first.path).toBe(BOOKS + "Emma.epub")
})

test("after a visit they wait for the next sign-in like marks, and the book read last alone does not", async () => {
	const visit = async (work: () => Promise<unknown>) => {
		await served(library)
		data = await tab()
		await data.start()
		await data.connect(login(), false)
		await data.sync()
		await work()
		for (const over of [held, store]) // its last tab is closed
			over.clear()
		const next = await tab()
		await next.start()
		return next
	}
	const next = await visit(async () => {
		await data.opened("Walden.epub")
		await data.setTag("Emma.epub", "novels", true)
		await data.setTag("Emma.epub", "philosophy", false)
	})
	expect([next.get().state, next.get().waiting.map(w => [w.kind, w.count])]).toEqual(["signed-out", [["recent", 1], ["tags", 2]]])
	await next.connect(login(), true)
	await next.setWriting(true)
	await vi.waitFor(() => expect([next.get().waiting, next.get().syncing]).toEqual([[], false]))
	expect([server.json(TAGS), server.json(RECENT).length]).toEqual([{ ...tags, philosophy: [CARD + "Gone.epub"], novels: [CARD + "Novels/Flatland.epub", CARD + "Emma.epub"] }, 4])
	await fresh()
	expect((await visit(() => data.opened("Walden.epub"))).get()).toMatchObject({ state: "signed-out", account: undefined, waiting: [] })
})
