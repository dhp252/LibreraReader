// Anything that speaks as OpenAI's chat completions do. Asks as the phone's AiClient does.
import { AiError, faultOf, type Ask } from "./client"

/** Between two pieces: a model on this computer can take long over a big question. */
const SILENT = 300_000

interface Piece { error?: { message?: string, code?: string | number | null, type?: string | null }, choices?: { delta?: { content?: string | null }, finish_reason?: string | null }[] }

export const ask: Ask = async (service, { system, user }, on, signal) => {
	const quiet = new AbortController(), key = service.key.trim()
	let timer: ReturnType<typeof setTimeout> | undefined, text = "", ended: string | undefined
	const heard = () => {
		clearTimeout(timer)
		timer = setTimeout(() => quiet.abort(), SILENT)
	}
	/** One line of the stream; true at its end. */
	const line = (line: string) => {
		const data = /^data:\s*(.+?)\s*$/.exec(line)?.[1]
		if (!data || data === "[DONE]") {
			ended ??= data && "stop"
			return !!data
		}
		const { error, choices } = JSON.parse(data) as Piece, piece = choices?.[0]?.delta?.content
		if (error)
			throw new AiError(within(error), error.message ?? data)
		if (piece) {
			text += piece
			on(piece)
		}
		ended = choices?.[0]?.finish_reason ?? ended
		return false
	}
	try {
		heard()
		const answer = await fetch(service.url.trim().replace(/\/+$/, "") + "/chat/completions", {
			method: "POST", signal: AbortSignal.any([signal, quiet.signal]), credentials: "omit",
			headers: { "content-type": "application/json", ...key && { authorization: "Bearer " + key } },
			body: JSON.stringify({ model: service.model.trim(), stream: true, messages: [{ role: "system", content: system }, { role: "user", content: user }] }),
		})
		if (!answer.ok)
			throw new AiError(faultOf(answer.status), wordsOf(await answer.text()) || String(answer.status))
		const from = answer.body!.pipeThrough(new TextDecoderStream()).getReader()
		let rest = "", done = false
		while (!done) {
			const part = await from.read(), lines = (rest + (part.value ?? "")).split("\n")
			heard()
			rest = part.done ? "" : lines.pop()!
			done = lines.some(line) || part.done
		}
		void from.cancel().catch(() => {})
	} catch (e) {
		signal.throwIfAborted()
		// a TypeError is all a browser says of a connection that failed; JSON that cannot be read was cut off
		throw e instanceof AiError ? e : new AiError(e instanceof SyntaxError || quiet.signal.aborted ? "broken" : "lost", "", { cause: e })
	} finally {
		clearTimeout(timer)
	}
	if (!ended)
		throw new AiError("broken")
	if (ended === "content_filter")
		throw new AiError("declined")
	return { text, cut: ended === "length" || ended === "max_tokens" }
}

/** The fault behind trouble within an answer: a status, or a word for it. */
const within = ({ code, type }: NonNullable<Piece["error"]>) => typeof code === "number" ? faultOf(code) : /server|overload|rate.?limit|timeout|unavailable/i.test(`${code} ${type}`) ? "busy" : "refused"

/** What an answer that is no says. */
function wordsOf(body: string): string {
	try {
		const { error, message } = JSON.parse(body) as { error?: { message?: string } | string, message?: string }
		return (typeof error === "string" ? error : error?.message) ?? message ?? ""
	} catch {
		return body.length > 300 || body.includes("<") ? "" : body.trim()
	}
}
