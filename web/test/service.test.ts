import { readFileSync } from "node:fs"
import { afterEach, expect, test, vi } from "vitest"
import { AiError, ask, isReady, REACH, reaches, type Kind, type Service } from "../src/ai/client"
import { usual } from "../src/state/settings"
import { service, type Told } from "./service"

let server: Awaited<ReturnType<typeof service>>
afterEach(() => {
	server?.close()
	vi.unstubAllGlobals()
})
const question = { system: "Be brief.", user: "What is it about?" }, never = new AbortController().signal
let model = 0
/** Asks a server that answers so; the model is a new one each time, as what one refused is remembered. */
async function asks(kind: Kind, tell: Parameters<typeof service>[0], more: Partial<Service> = {}, signal = never) {
	server?.close()
	server = await service(tell)
	const pieces: string[] = []
	const answer = await ask({ kind, url: kind === "openai" ? server.url + "/v1/" : server.url, model: ` model-${++model} `, key: "a key", ...more }, question, piece => pieces.push(piece), signal)
		.catch((e: unknown) => e instanceof AiError ? [e.fault, e.detail] : (e as Error).name)
	return { answer, pieces }
}
const LONG = "The ship sails north and nobody on board knows why. ".repeat(5)

test("both services are asked as the phone asks them, and give the answer in pieces", async () => {
	for (const kind of ["claude", "openai"] as const) {
		const { answer, pieces } = await asks(kind, () => LONG)
		expect(answer).toEqual({ text: LONG, cut: false })
		expect(pieces.length).toBeGreaterThan(3)
		expect(pieces.join("")).toBe(LONG)
		const [{ path, headers, system, user, body }] = server.asked
		expect([system, user, body.model, body.stream]).toEqual([question.system, question.user, `model-${model}`, true])
		expect(headers.authorization).toBe("Bearer a key")
		if (kind === "claude") {
			expect(path).toMatch(/^\/v1\/messages/)
			expect(body).toMatchObject({ max_tokens: 64_000, system: [{ cache_control: { type: "ephemeral" } }] })
			expect(body).not.toHaveProperty("fallbacks") // only the makers' own server knows them
		} else
			expect(path).toBe("/v1/chat/completions")
	}
})

test("a server on this computer needs no key", async () => {
	expect((await asks("openai", () => "Yes.", { key: "" })).answer).toEqual({ text: "Yes.", cut: false })
	expect(server.asked[0].headers).not.toHaveProperty("authorization")
})

test("Claude's own server may ask another model when the first declines", async () => {
	server = await service(() => "Yes.")
	const real = fetch, hosts: string[] = []
	vi.stubGlobal("fetch", (url: string | URL, init: RequestInit) => {
		hosts.push(new URL(url).host)
		return real(server.url + new URL(url).pathname, init)
	})
	expect(await ask({ kind: "claude", url: usual.claudeUrl, model: "a-model", key: "a key" }, question, () => {}, never)).toEqual({ text: "Yes.", cut: false })
	expect(hosts).toEqual(["api.anthropic.com"])
	expect(server.asked[0].body.fallbacks).toBe("default")
	expect(server.asked[0].headers["anthropic-beta"]).toContain("server-side-fallback")
})

test("why there is no answer", async () => {
	const why = async (kind: Kind, told: Told) => (await asks(kind, () => told)).answer
	const says = { message: "in its words" }
	for (const kind of ["claude", "openai"] as const) {
		for (const [status, fault] of [[401, "key"], [403, "key"], [408, "busy"], [429, "busy"], [500, "busy"], [529, "busy"], [404, "refused"], [402, "refused"]] as const)
			expect([kind, status, await why(kind, { status, trouble: { type: "some_error", ...says } })]).toEqual([kind, status, [fault, says.message]])
		expect([kind, await why(kind, { text: LONG, ends: "early" })]).toEqual([kind, ["broken", ""]])
		expect([kind, await why(kind, { text: LONG, ends: "broken" })]).toEqual([kind, ["lost", ""]])
		expect([kind, await why(kind, { text: "Half an ans", stop: kind === "claude" ? "max_tokens" : "length" })]).toEqual([kind, { text: "Half an ans", cut: true }])
	}
	expect(await why("claude", { text: "Half", trouble: { type: "overloaded_error", ...says } })).toEqual(["busy", says.message])
	expect(await why("claude", { text: "Half", trouble: { type: "invalid_request_error", ...says } })).toEqual(["refused", says.message])
	// a passage of a book word for word can be held back, before the answer or within it
	const held = { type: "invalid_request_error", message: "Output blocked by content filtering policy" }
	expect(await why("claude", { status: 400, trouble: held })).toEqual(["declined", ""])
	expect(await why("claude", { text: "Half", trouble: held })).toEqual(["declined", ""])
	for (const [more, fault] of [[{}, "refused"], [{ code: 502 }, "busy"], [{ code: 429 }, "busy"], [{ code: 400 }, "refused"], [{ code: "server_error" }, "busy"], [{ code: null, type: "overloaded_error" }, "busy"], [{ code: "invalid_prompt" }, "refused"]] as const)
		expect([more, await why("openai", { text: "Half", trouble: { ...says, ...more } })]).toEqual([more, [fault, says.message]])
	expect(await why("claude", { stop: "refusal", category: "bio" })).toEqual(["declined", "bio"])
	expect(await why("openai", { stop: "content_filter" })).toEqual(["declined", ""])
	const { url } = server
	server.close()
	for (const kind of ["claude", "openai"] as const)
		await expect(ask({ kind, url, model: "a-model", key: "k" }, question, () => {}, never)).rejects.toMatchObject({ fault: "lost" })
})

test("a model that may not write as much is asked again with less, and from then on at once", async () => {
	const caps = async (says: string, times = 1) => {
		const { answer } = await asks("claude", ({ body }) => (body.max_tokens as number) > 8192 ? { status: 400, trouble: { type: "invalid_request_error", message: says } } : "Yes.")
		for (; times > 1; times--)
			await ask({ kind: "claude", url: server.url, model: `model-${model}`, key: "k" }, question, () => {}, never)
		return [answer, server.asked.map(x => x.body.max_tokens)]
	}
	expect(await caps("max_tokens: 64000 > 8000, which is the maximum", 2)).toEqual([{ text: "Yes.", cut: false }, [64_000, 8000, 8000]])
	expect(await caps("max_tokens is too large")).toEqual([{ text: "Yes.", cut: false }, [64_000, 8192]])
	expect(await caps("something else")).toEqual([["refused", "something else"], [64_000]])
})

test("stops when the reader says so", async () => {
	for (const kind of ["claude", "openai"] as const) {
		const stop = new AbortController()
		setTimeout(() => stop.abort(), 50)
		expect((await asks(kind, () => new Promise(() => {}), {}, stop.signal)).answer).toBe("AbortError")
	}
})

test("only the services on the list can be reached, and both hosts of the app say so to the browser", () => {
	for (const url of [usual.claudeUrl, usual.openaiUrl, " https://openrouter.ai/api/v1 ", "http://localhost:1234/v1", "http://127.0.0.1:11434"])
		expect([url, reaches(url)]).toEqual([url, true])
	for (const url of ["", "localhost:1234", "http://api.openai.com/v1", "https://api.openai.com.example/v1", "https://localhost:1234", "http://192.168.1.5:1234", "https://example.com"])
		expect([url, reaches(url)]).toEqual([url, false])
	for (const file of ["vercel.json", "public/_headers"])
		expect([file, /connect-src ([^;]+);/.exec(readFileSync(file, "utf8"))![1].split(" ")]).toEqual([file, ["'self'", ...REACH]])
	const claude: Service = { kind: "claude", url: usual.claudeUrl, model: usual.claudeModel, key: "k" }
	expect([claude, { ...claude, key: "" }, { ...claude, model: " " }, { ...claude, url: "https://example.com" }, { ...claude, kind: "openai", key: "" } as Service].map(isReady)).toEqual([true, false, false, false, true])
	expect(usual.claudeModel).toMatch(/^claude-/)
})

test("an answer that falls silent for five minutes has broken off; whatever comes, a ping too, is a sign of life", async () => {
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] })
	try {
		for (const kind of ["claude", "openai"] as const) {
			let stream!: ReadableStreamDefaultController<Uint8Array>
			vi.stubGlobal("fetch", async (_: string, { signal }: RequestInit) => new Response(new ReadableStream<Uint8Array>({
				start(on) {
					stream = on
					signal!.addEventListener("abort", () => on.error(signal!.reason))
				},
			}), { headers: { "content-type": "text/event-stream" } }))
			const send = (text: string) => stream.enqueue(new TextEncoder().encode(text)), ends = vi.fn()
			const answer = ask({ kind, url: kind === "claude" ? usual.claudeUrl : usual.openaiUrl, model: "a-model", key: "a key" }, question, () => {}, never).then(ends, ends)
			await vi.waitFor(() => expect(stream).toBeTruthy())
			await vi.advanceTimersByTimeAsync(200_000)
			send(kind === "claude" ? 'event: ping\ndata: {"type": "ping"}\n\n' : ": still here\n\n")
			await vi.advanceTimersByTimeAsync(299_000)
			expect(ends).not.toHaveBeenCalled()
			await vi.advanceTimersByTimeAsync(2000)
			await answer
			expect([kind, ends.mock.calls[0][0]]).toMatchObject([kind, { fault: "broken" }])
		}
	} finally {
		vi.useRealTimers()
	}
})
