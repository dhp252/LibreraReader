// What an AI made here for a book joins what the phone has in the same files, whole and by its time.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import { ended, fresh, login, server, signedIn } from "./browser"

const P = "profile.Librera/", AI = P + "ai/Emma.epub.json", ASSIST = P + "ai/assist/Emma.epub.json", STUDY = P + "ai/study/Emma.epub.json", MAP = P + "ai/map/Emma.epub.json", ALL = P + "ai/assist/@library.json", CLEARED = P + "ai-cleared.json"
const HOUR = 3_600_000, long = Date.now() - 24 * HOUR
const quote = { text: "handsome, clever, and rich", page: 0, category: "main", idea: 1 }, idea = { id: 1, text: "Emma has it all", category: "main", parent: -1, marked: true, page: 0 }
const passages = (key: string, time = long) => ({ key, title: key, model: "m", time, quotes: [quote], ideas: [idea] })
const summary = (key: string, words: string, time = long) => ({ key, title: key, text: words, model: "m", time })
const book = { version: 2, updated: long, goal: "to write", summaries: [summary("one#0", "of the phone"), summary("two#0", "also")], highlights: [passages("one#0")], chapterKeys: ["one#0", "two#0"], emptyKeys: ["two#0", "three#0"], newer: { of: "a newer app" } }
const library = {
	"Books/Emma.epub": "emma", [P + "app-Recent.json"]: [], [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0",
	[AI]: book, [ASSIST]: { "xray:one#0": { t: long, claim: "old" }, "zoom:one#0": { t: long } }, [STUDY]: { "@book": { t: long }, "one#0": { t: long, answers: [1] } },
	[ALL]: { "lens:profile": { t: 5 }, "review:index:Emma.epub": { t: long }, "use:index:1": { t: long, book: "Emma.epub" }, "use:index:2": { t: long, book: "Other.epub" } },
}

let data: AppData
const idle = () => vi.waitFor(() => expect([data.get().writing.sending, data.get().syncing]).toEqual([false, false]))
const writing = async (tree: Record<string, string | object> = library) => {
	data = await signedIn(tree)
	await data.setWriting(true)
	await idle()
	server.asked()
}
const send = async () => {
	await data.send()
	await idle()
}
const puts = () => server.asked().filter(x => x.startsWith("PUT") && !x.includes(".changed"))

beforeEach(fresh)
afterEach(() => {
	expect(ended().filter(m => !["PROPFIND", "GET", "PUT", "MKCOL"].includes(m))).toEqual([])
})

test("a result shows at once, waits, and joins the file of the phone", async () => {
	data = await signedIn(library)
	const before = data.get().changes
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "of the web", model: "x" })
	await data.saveAi("Emma.epub", "ai", "passages two#0", { title: "Two", model: "x", quotes: [quote], ideas: [idea] })
	await data.saveAi("Emma.epub", "ai", "passages one#0", { none: true })
	await data.saveAi("Emma.epub", "ai", "chapters", { chapters: ["one#0", "two#0", "three#0"] })
	await data.saveAi("Emma.epub", "ai", "goal", { goal: "to learn" })
	await data.saveAi("Emma.epub", "ai/assist", "xray:one#0", { claim: "new" })
	await data.saveAi("Emma.epub", "ai/assist", "zoom:one#0")
	const shown = await data.ai("Emma.epub"), files = await data.aiFiles("Emma.epub")
	expect(data.get().changes).toBeGreaterThan(before)
	expect(shown!.summaries.map(s => [s.key, s.text])).toEqual([["two#0", "also"], ["one#0", "of the web"]])
	expect(shown!.highlights.map(h => h.key)).toEqual(["two#0"])
	expect([shown!.goal, shown!.chapterKeys]).toEqual(["to learn", ["one#0", "two#0", "three#0"]])
	expect(Object.keys(files.assist)).toEqual(["xray:one#0"])
	expect(data.get().waiting.map(({ kind, book, count }) => [kind, book, count])).toEqual([["ai", "Emma.epub", 4], ["ai", "Emma.epub", 2]])
	expect(puts()).toEqual([])

	await data.setWriting(true)
	await idle()
	const { updated, summaries, highlights, ...rest } = server.json(AI)
	expect(rest).toEqual({ version: 2, goal: "to learn", chapterKeys: ["one#0", "two#0", "three#0"], emptyKeys: ["three#0", "one#0"], newer: { of: "a newer app" } })
	expect(summaries).toEqual([summary("two#0", "also"), { key: "one#0", title: "One", text: "of the web", model: "x", time: expect.any(Number) }])
	expect(highlights).toEqual([{ ...passages("two#0"), title: "Two", model: "x", time: expect.any(Number) }])
	expect(updated).toBeGreaterThanOrEqual(summaries[1].time)
	expect(server.json(ASSIST)).toEqual({ "xray:one#0": { t: expect.any(Number), claim: "new" }, "zoom:one#0": { del: true, t: expect.any(Number) } })
	expect(server.text(P + ".changed")).toMatch(/^Web \d+ web$/)
	expect(data.get().waiting).toEqual([])
	// what the server had is in the safety copy, as these files were not in it
	const copy = JSON.parse(await (await data.copy((await data.copies())[0].at)).text())
	expect([copy.files[AI], copy.files[ASSIST]]).toEqual([book, library[ASSIST]])
	await data.sync()
	expect((await data.ai("Emma.epub"))!.goal).toBe("to learn")
})

test("folders and files that are missing are made, and taking away what is not there writes nothing", async () => {
	await writing({ "Books/Emma.epub": "emma", [P + "app-Recent.json"]: [], [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0" })
	await data.saveAi("Emma.epub", "ai/study", "one#0")
	await data.saveAi("Emma.epub", "ai", "passages one#0")
	await send()
	expect(puts()).toEqual([])
	await data.saveAi("Emma.epub", "ai/study", "one#0", { level: 1 })
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "words", model: "x" })
	await send()
	expect(server.json(STUDY)).toEqual({ "one#0": { level: 1, t: expect.any(Number) } })
	expect(server.json(AI)).toEqual({ version: 2, updated: expect.any(Number), summaries: [{ key: "one#0", title: "One", text: "words", model: "x", time: expect.any(Number) }], highlights: [] })
	await data.saveAi("Emma.epub", "ai/study", "one#0")
	await send()
	expect(server.json(STUDY)).toEqual({})
})

test("the chapters of a book map join those of the phone, and the map that is drawn from them", async () => {
	const phone = { "one#0": { t: long, beats: ["of the phone"] }, "two#0": { t: long, beats: ["also"] }, "@book": { t: long, built: long, lanes: ["old"] } }
	await writing({ ...library, [MAP]: phone })
	await data.saveAi("Emma.epub", "ai/map", "two#0", { beats: ["of the web"] })
	await data.saveAi("Emma.epub", "ai/map", "three#0", { beats: ["new"] })
	expect(JSON.parse((await data.aiFiles("Emma.epub")).map)).toMatchObject({ "one#0": phone["one#0"], "two#0": { beats: ["of the web"] }, "three#0": { beats: ["new"] }, "@book": phone["@book"] })
	// the phone draws its own meanwhile
	const later = Date.now() + HOUR, drawn = { t: later, built: later, lanes: ["later"] }
	server.put(MAP, { ...phone, "@book": drawn })
	await data.saveAi("Emma.epub", "ai/map", "@book", { built: 1, lanes: ["of the web"] })
	await send()
	expect(server.json(MAP)).toEqual({ "one#0": phone["one#0"], "two#0": { beats: ["of the web"], t: expect.any(Number) }, "three#0": { beats: ["new"], t: expect.any(Number) }, "@book": drawn })
	await data.clearAi("Emma.epub")
	expect(JSON.parse((await data.aiFiles("Emma.epub")).map)).toEqual({ "@book": drawn }) // it is of a later time
})

test("a later result of another device stays, and what it added meanwhile", async () => {
	await writing()
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "of the web", model: "x" })
	await data.saveAi("Emma.epub", "ai/assist", "xray:one#0", { claim: "web" })
	const later = Date.now() + HOUR
	server.put(AI, { ...book, updated: later, summaries: [summary("one#0", "later", later), summary("four#0", "more")] })
	server.put(ASSIST, { "xray:one#0": { t: later, claim: "later" }, "lens:one#0": { t: long } })
	await send()
	expect(server.json(AI).summaries).toEqual([summary("one#0", "later", later), summary("four#0", "more")])
	expect(server.json(ASSIST)).toEqual({ "xray:one#0": { t: later, claim: "later" }, "lens:one#0": { t: long } })
	expect([puts(), data.get().waiting]).toEqual([[], []])
	expect((await data.ai("Emma.epub"))!.summaries[0].text).toBe("later")
	// one made after that is later, whatever the clock of the other says
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "again", model: "x" })
	await send()
	expect(server.json(AI).summaries).toEqual([summary("four#0", "more"), expect.objectContaining({ text: "again", time: later + 1 })])
	expect(server.json(AI).updated).toBe(later + 1)
})

test("a lost answer repeats nothing, and what is made again on its way goes too", async () => {
	await writing()
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "first", model: "x" })
	server.fault = (method, path) => {
		if (method !== "PUT" || path !== AI)
			return
		server.fault = () => undefined
		return "lost"
	}
	await data.send()
	await idle()
	expect([server.json(AI).summaries.at(-1).text, data.get().waiting.length, data.get().writing.problem?.kind]).toEqual(["first", 1, "offline"])
	const { updated } = server.json(AI)
	await data.saveAi("Emma.epub", "ai", "summary two#0", { title: "Two", text: "second", model: "x" })
	await send()
	expect(server.json(AI).summaries.map((s: { text: string }) => s.text)).toEqual(["first", "second"])
	expect(server.json(AI).updated).toBeGreaterThan(updated)
	expect(data.get().waiting).toEqual([])
	server.asked()
	await send()
	expect(puts()).toEqual([])
})

test("a clear reaches every device, and what is made after it stays", async () => {
	await writing()
	await data.clearAi("Emma.epub")
	expect([await data.ai("Emma.epub"), (await data.aiFiles("Emma.epub")).assist]).toEqual([null, {}])
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "new", model: "x" })
	await data.saveAi("Emma.epub", "ai/assist", "xray:one#0", { claim: "new" })
	expect((await data.ai("Emma.epub"))!.summaries.map(s => s.text)).toEqual(["new"])
	await send()
	expect(server.json(CLEARED)).toEqual({ "Emma.epub.json": { t: expect.any(Number) } })
	// the goal and the chapters without passages were from before the clear too, and would come back with the new date of the file
	expect(server.json(AI)).toEqual({ version: 2, updated: expect.any(Number), summaries: [expect.objectContaining({ text: "new" })], highlights: [] })
	expect(server.json(ASSIST)).toEqual({ "xray:one#0": { claim: "new", t: expect.any(Number) } })
	expect(server.json(STUDY)).toEqual(library[STUDY]) // the next phone deletes it
	expect(server.json(ALL)).toEqual({ "lens:profile": { t: 5 }, "review:index:Emma.epub": { del: true, t: expect.any(Number) }, "use:index:1": { del: true, t: expect.any(Number) }, "use:index:2": { t: long, book: "Other.epub" } })
})

test("what waits here goes nowhere when another device clears it meanwhile", async () => {
	await writing()
	await data.saveAi("Emma.epub", "ai/assist", "xray:one#0", { claim: "web" })
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "web", model: "x" })
	server.put(CLEARED, { "*": { t: Date.now() + 1000 } })
	server.put(P + ".changed", `Pixel 8 ${Date.now()} v1.4.0`)
	server.asked()
	await data.sync()
	await send()
	expect([await data.ai("Emma.epub"), (await data.aiFiles("Emma.epub")).assist]).toEqual([null, {}])
	expect([puts(), data.get().waiting]).toEqual([[], []])
	expect(server.json(AI)).toEqual(book)
	await data.clearAi()
	await send()
	expect(server.json(CLEARED)["*"].t).toBeGreaterThan(Date.now() + 500)
})

test("results wait for the next login when a visit is over", async () => {
	await writing()
	server.fault = () => 503
	await data.saveAi("Emma.epub", "ai", "summary one#0", { title: "One", text: "web", model: "x" })
	await data.signOut(false)
	server.fault = () => undefined
	expect(data.get().waiting.map(w => w.kind)).toEqual(["ai"])
	await data.connect(login(), true)
	await idle()
	await send()
	expect(server.json(AI).summaries.at(-1).text).toBe("web")
})
