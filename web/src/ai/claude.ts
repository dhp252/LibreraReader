// Claude, through the SDK of its makers. Asks as the phone's AiClient does.
import Anthropic, { AnthropicError, APIConnectionError, APIError } from "@anthropic-ai/sdk"
import { AiError, faultOf, type Ask } from "./client"

/** Between two pieces, of which the service sends some also while it thinks. */
const SILENT = 300_000
/** Caps only an answer that runs away; the lower one is for a model that refuses the first without saying its own. */
const MOST = 64_000, LESS = 8192
/** The caps of models that refused one, by address and name. */
const caps = new Map<string, number>()
/** Faults told inside an answer that had begun. */
const PASSING = ["overloaded_error", "rate_limit_error", "api_error", "timeout_error"]

export const ask: Ask = async (service, { system, user }, on, signal) => {
	const url = service.url.trim(), model = service.model.trim(), name = url + "|" + model
	const quiet = new AbortController()
	let timer: ReturnType<typeof setTimeout> | undefined
	const heard = () => {
		clearTimeout(timer)
		timer = setTimeout(() => quiet.abort(), SILENT)
	}
	const watched: typeof fetch = async (at, init) => {
		const answer = await fetch(at, init)
		return new Response(answer.body?.pipeThrough(new TransformStream({
			transform(piece, on) {
				heard()
				on.enqueue(piece)
			},
		})), answer)
	}
	const client = new Anthropic({ apiKey: service.key, authToken: null, baseURL: url, maxRetries: 0, dangerouslyAllowBrowser: true, fetch: watched })
	const asked = {
		model, max_tokens: caps.get(name) ?? MOST, messages: [{ role: "user" as const, content: user }],
		// the same for every part of a task: read from the cache it costs a tenth. The text of the book differs each time.
		...system && { system: [{ type: "text" as const, text: system, cache_control: { type: "ephemeral" as const } }] },
	}
	try {
		heard()
		// what the first model declines is asked of the one its makers recommend instead: only their own server does that
		const own = new URL(url).hostname === "api.anthropic.com"
		const stream = client.beta.messages.stream({ ...asked, ...own && { betas: ["server-side-fallback-2026-07-01"], fallbacks: "default" as const } }, { signal: AbortSignal.any([signal, quiet.signal]) })
		stream.on("text", on)
		const { content, stop_reason, stop_details } = await stream.finalMessage()
		if (stop_reason === "refusal")
			throw new AiError("declined", stop_details?.type === "refusal" && stop_details.category || "")
		if (!stop_reason)
			throw new AiError("broken")
		return { text: content.map(b => b.type === "text" ? b.text : "").join(""), cut: stop_reason === "max_tokens" || stop_reason === "model_context_window_exceeded" }
	} catch (e) {
		signal.throwIfAborted()
		if (quiet.signal.aborted)
			throw new AiError("broken", "", { cause: e })
		if (e instanceof APIError && e.status === 400) {
			const lower = lowerCap(e.message, asked.max_tokens)
			if (lower) {
				caps.set(name, lower)
				return ask(service, { system, user }, on, signal)
			}
		}
		throw meant(e)
	} finally {
		clearTimeout(timer)
	}
}

/** The cap to ask with after a no to this one, or 0 when the no is about something else. */
function lowerCap(message: string, now: number) {
	if (!message.includes("max_tokens"))
		return 0
	const own = +(/max_tokens\D{0,20}?\d+\s*>\s*(\d+)/.exec(message)?.[1] ?? LESS)
	return own > 0 && own < now ? own : now > LESS ? LESS : 0
}

function meant(e: unknown) {
	if (e instanceof AiError)
		return e
	// what it was about to write is not let through, as with a passage of a book word for word: a no of its own kind, whatever its status
	if (e instanceof APIError && /content filtering/i.test(e.message))
		return new AiError("declined", "", { cause: e })
	if (e instanceof APIConnectionError)
		return new AiError("lost", "", { cause: e })
	if (e instanceof APIError)
		return new AiError(e.status ? faultOf(e.status) : PASSING.includes(e.type ?? "") ? "busy" : "refused", e.apiMessage ?? e.message, { cause: e })
	// a connection that ends within the answer: the browser throws a TypeError, which the SDK wraps
	if (e instanceof TypeError || e instanceof AnthropicError && e.cause instanceof TypeError)
		return new AiError("lost", "", { cause: e })
	return new AiError("broken", "", { cause: e })
}
