// The reading logs on their way to the statistics: what is asked for, what is kept, and that this browser's own time counts once.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import { ended, failure, fresh, server, signedIn, tab } from "./browser"

const P = "profile.Librera/", S = P + "stats/", MINUTE = 60_000, line = (n: number) => `{"e":"page","ts":${n}}\n`
const library = {
	"Books/Emma.epub": "emma", [P + "app-Progress.json"]: {}, [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0", [P + ".shared/app-State.json"]: { readingGoalMinutes: 45, other: "secret" },
	[S + "aaaa1111/2026-09.jsonl"]: line(1) + line(2), [S + "aaaa1111/2026-10.jsonl"]: line(3), [S + "bbbb2222/2026-10.jsonl"]: line(4), [S + "bbbb2222/notes.txt"]: "no log", [S + "odd.jsonl"]: "no log either",
}
const all = { aaaa1111: line(1) + line(2) + line(3), bbbb2222: line(4) }
let data: AppData
const logs = async (of = data) => {
	const { devices, cleared, goal } = await of.logs()
	return { cleared, goal, devices: Object.fromEntries(devices) }
}
const got = async () => {
	server.asked()
	await data.getLogs()
	return server.asked().filter(x => !x.startsWith("PROPFIND")).map(x => x.replace(P, "").replace("stats/", "")).sort()
}
beforeEach(fresh)
afterEach(() => void ended())

test("only what changed is fetched, and a comparison leaves the logs alone", async () => {
	data = await signedIn(library)
	expect(await logs()).toEqual({ devices: {}, cleared: 0, goal: 0 })
	expect(server.asked().filter(x => x.includes("stats") || x.includes("State"))).toEqual([]) // not before they are wanted
	expect(await got()).toEqual(["GET .shared/app-State.json", "GET aaaa1111/2026-09.jsonl", "GET aaaa1111/2026-10.jsonl", "GET bbbb2222/2026-10.jsonl"])
	expect(await logs()).toEqual({ devices: all, cleared: 0, goal: 45 })
	expect(await got()).toEqual(["GET .shared/app-State.json"])

	server.put(S + "aaaa1111/2026-10.jsonl", line(3) + line(5) + `{"e":"pa`) // half a line counts when all of it is there
	server.files.delete(S + "bbbb2222/2026-10.jsonl")
	server.put(P + ".changed", "Pixel 8 1766400000001 v1.4.0")
	await data.sync()
	expect((await logs()).devices).toEqual(all)
	expect(await got()).toEqual(["GET .shared/app-State.json", "GET aaaa1111/2026-10.jsonl"])
	expect((await logs()).devices).toEqual({ aaaa1111: all.aaaa1111 + line(5) })
	const { entries } = await import("../src/sync/store")
	expect(JSON.stringify(await entries("kept"))).not.toContain("secret")
})

test("they stay for reading them offline, and in the next tab", async () => {
	data = await signedIn(library)
	await data.getLogs()
	server.fault = () => "drop"
	expect(await failure(data.getLogs())).toBe("offline")
	expect(await logs()).toEqual({ devices: all, cleared: 0, goal: 45 })
	const next = await tab()
	await next.start()
	expect(await logs(next)).toEqual({ devices: all, cleared: 0, goal: 45 })
})

test("one that does not come does not hold up the others, and is fetched the next time", async () => {
	data = await signedIn(library)
	server.fault = (method, path) => method === "GET" && path.endsWith("2026-09.jsonl") ? 500 : undefined
	expect(await failure(data.getLogs())).toBe("server")
	expect(await logs()).toEqual({ devices: { aaaa1111: line(3), bbbb2222: line(4) }, cleared: 0, goal: 45 })
	server.fault = () => undefined
	expect(await got()).toEqual(["GET .shared/app-State.json", "GET aaaa1111/2026-09.jsonl"])
	expect((await logs()).devices).toEqual(all)
})

test("one that came cut off, or as the page of something in between, is not kept", async () => {
	data = await signedIn({ ...library, [S + "cleared.txt"]: "1766400000000" })
	for (const fault of ["short", "page"] as const) {
		server.fault = (method, path) => method === "GET" && /2026-09|cleared/.test(path) ? fault : undefined
		expect(await failure(data.getLogs())).toBe("server")
		expect(await logs()).toEqual({ devices: { aaaa1111: line(3), bbbb2222: line(4) }, cleared: 0, goal: 45 })
	}
	server.fault = () => undefined
	expect(await got()).toEqual(["GET .shared/app-State.json", "GET aaaa1111/2026-09.jsonl", "GET cleared.txt"])
	expect(await logs()).toEqual({ devices: all, cleared: 1766400000000, goal: 45 })
})

test("a safety copy has the lists, and not the logs", async () => {
	data = await signedIn(library)
	await data.getLogs()
	await data.setWriting(true)
	const { entries } = await import("../src/sync/store"), copies = await entries<{ files: object }>("copies")
	expect(copies.map(([, c]) => Object.keys(c.files))).toEqual([[P + "app-Progress.json"]])
})

test("a folder without any, a phone without a goal, and statistics that were cleared", async () => {
	data = await signedIn({ "Books/Emma.epub": "emma", [P + "app-Progress.json"]: {} })
	await data.getLogs()
	expect(await logs()).toEqual({ devices: {}, cleared: 0, goal: 0 })
	server.put(S + "cleared.txt", "1766400000000\n")
	server.put(P + ".shared/app-State.json", "{ no JSON")
	await data.getLogs()
	expect(await logs()).toEqual({ devices: {}, cleared: 1766400000000, goal: 0 })
	server.put(P + ".shared/app-State.json", { readingGoalMinutes: 1e9 })
	await data.getLogs()
	expect((await logs()).goal).toBe(24 * 60)
})

test("each profile has its own", async () => {
	data = await signedIn({ ...library, "profile.Demo/app-Progress.json": {}, "profile.Demo/stats/cccc3333/2026-10.jsonl": line(9) })
	await data.getLogs()
	await data.useProfile("profile.Demo")
	expect(await logs()).toEqual({ devices: {}, cleared: 0, goal: 0 })
	await data.getLogs()
	expect(await logs()).toEqual({ devices: { cccc3333: line(9) }, cleared: 0, goal: 0 })
	await data.useProfile("profile.Librera")
	expect(await logs()).toEqual({ devices: all, cleared: 0, goal: 45 })
})

test("what was read here counts once: before it is sent, while it is, after, and without fetching it back", async () => {
	data = await signedIn(library)
	const read = (n: number) => data.saveEvents([{ e: "page", b: "Emma.epub", pg: n, raw: MINUTE }]), idle = () => vi.waitFor(() => expect([data.get().writing.sending, data.get().syncing]).toEqual([false, false]))
	const pages = async () => {
		const { mine, devices } = await data.logs()
		return (devices.get(mine) ?? "").trim().split("\n").map(l => JSON.parse(l).pg)
	}
	await read(1)
	await read(2)
	expect(await pages()).toEqual([1, 2])
	await data.setWriting(true)
	await idle()
	expect([data.get().waiting, await pages()]).toEqual([[], [undefined, 1, 2]]) // the first line says now whose log it is
	expect(await got()).toEqual(["GET .shared/app-State.json", "GET aaaa1111/2026-09.jsonl", "GET aaaa1111/2026-10.jsonl", "GET bbbb2222/2026-10.jsonl"])
	expect(await pages()).toEqual([undefined, 1, 2])

	server.fault = (method, path) => method === "PUT" && path.includes("/stats/") ? "lost" : undefined // it is there, and nobody said so
	await read(3)
	await data.send()
	expect([data.get().waiting.length, await pages()]).toEqual([1, [undefined, 1, 2, 3]])
	await data.getLogs()
	expect(await pages()).toEqual([undefined, 1, 2, 3])
	server.fault = () => undefined
	await data.send()
	expect([data.get().waiting, await pages()]).toEqual([[], [undefined, 1, 2, 3]])
	expect((await logs()).devices).toMatchObject(all)
})
