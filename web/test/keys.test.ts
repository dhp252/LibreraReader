// The keys to AI services: they live and go with the password, and nothing but this browser ever has them.
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { AppData } from "../src/state/contract"
import { ended, fresh, login, server, signedIn, store, tab, text } from "./browser"

const P = "profile.Librera/", KEY = "sk-something-secret"
let data: AppData
beforeEach(fresh)
afterEach(ended)
const start = async (more: Record<string, string | object> = {}) => {
	data = await signedIn({ "Books/Emma.epub": "emma", [P + "app-Recent.json"]: [], [P + ".changed"]: "Pixel 8 1766400000000 v1.4.0", ...more })
}
const keys = (of = data) => [of.aiKey("claude"), of.aiKey("openai"), of.get().account?.keys]
const inDatabase = async () => {
	const { entries } = await import("../src/sync/store")
	return JSON.stringify(await Promise.all((["kv", "kept", "outbox", "copies"] as const).map(name => entries(name))))
}

test("a key stays with one who stays signed in, in every tab, and goes with the password", async () => {
	await start()
	const other = await tab()
	await other.start()
	await data.setKey("claude", ` ${KEY}\n`)
	expect(keys()).toEqual([KEY, undefined, ["claude"]])
	await vi.waitFor(() => expect(keys(other)).toEqual([KEY, undefined, ["claude"]]))
	await other.setKey("openai", "another")
	await vi.waitFor(() => expect(keys()).toEqual([KEY, "another", ["claude", "openai"]]))
	await data.setKey("openai", " ")
	expect(keys()).toEqual([KEY, undefined, ["claude"]])
	const later = await tab()
	await later.start()
	expect(keys(later)).toEqual([KEY, undefined, ["claude"]])

	// the password typed anew, as after it was changed
	await later.connect(login(), true)
	expect(keys(later)).toEqual([KEY, undefined, ["claude"]])
	expect(await inDatabase()).toContain(KEY)
	await later.signOut(false)
	expect(keys(later)).toEqual([undefined, undefined, []])
	expect(await inDatabase()).not.toContain(KEY)
	await later.connect(login(), true)
	expect(keys(later)).toEqual([undefined, undefined, []])
}, 10_000)

test("in a visit it is only in the tabs of the visit, and is not taken along to another name", async () => {
	await start()
	await data.connect(login(), false)
	await data.setKey("claude", KEY)
	expect(keys()).toEqual([KEY, undefined, ["claude"]])
	expect(await inDatabase()).not.toContain(KEY)
	expect(store.get("ygg.visit")).toContain(KEY)
	const other = await tab()
	await other.start()
	expect(keys(other)).toEqual([KEY, undefined, ["claude"]])
	await other.setKey("claude", "newer")
	await vi.waitFor(() => expect(data.aiKey("claude")).toBe("newer"))

	server.user = "someone@example.com"
	await data.connect(login(), true)
	expect(keys()).toEqual([undefined, undefined, []])
	expect(await inDatabase()).not.toContain("newer")
})

test("no request to the folder and no safety copy has it, and what the phone shares is only read", async () => {
	const shared = { provider: "openai", "openai.url": "http://localhost:1234/v1", "claude.key": "sealed", answerLanguage: "Vietnamese" }
	await start({ [P + ".shared/app-AI.json"]: shared })
	expect(await data.phoneAi()).toEqual(shared)
	await data.setKey("claude", KEY)
	await data.setWriting(true)
	await data.saveAi("Emma.epub", "ai/assist", "xray:one#0", { claim: "mine" })
	await data.send()
	await vi.waitFor(() => expect(data.get().waiting).toEqual([]))
	const copies = await data.copies()
	expect(copies).not.toEqual([])
	for (const file of [await data.copy(copies[0].at), await data.copy()])
		expect(await text(file)).not.toContain(KEY)
	expect(JSON.stringify([server.log, [...server.files.keys()].map(server.text)])).not.toContain(KEY)
	expect(server.asked().filter(x => x.includes(".shared") && !/^(GET|PROPFIND)/.test(x))).toEqual([])

	server.fault = () => 500
	expect(await data.phoneAi()).toEqual({})
})
