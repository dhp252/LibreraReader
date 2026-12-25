// One question to an AI service, the answer as it is written: Claude, or anything that speaks as OpenAI's
// chat completions do (OpenAI, OpenRouter, LM Studio or Ollama on this computer). The browser asks the
// service itself, with the reader's own key: nothing of it passes the server of this app or the folder.
import type { Settings } from "../state/settings"

export type Kind = Settings["aiService"]
export interface Service { kind: Kind, url: string, model: string, key: string }

/** What this site may reach besides its own server: the same list as in vercel.json and public/_headers. */
export const REACH = ["https://api.anthropic.com", "https://api.openai.com", "https://openrouter.ai", "http://localhost:*", "http://127.0.0.1:*"]
export function reaches(url: string) {
	const { protocol, hostname, origin } = URL.parse(url.trim()) ?? {}
	return !!origin && REACH.includes(origin) || protocol === "http:" && REACH.includes(`http://${hostname}:*`)
}
/** Whether it can be asked at all. A server on this computer mostly needs no key. */
export const isReady = ({ kind, url, model, key }: Service) => reaches(url) && !!model.trim() && (kind !== "claude" || !!key)

/**
 * key: the service did not take it. declined: the model would not answer; `detail` says of what kind the
 * question was. refused: any other no, in the words of the service. These come again however often one asks.
 * busy: too many questions, or trouble at the service. broken: the answer ended before its end. lost: no
 * answer at all, as without a connection; a browser says no more when a server does not let pages ask it.
 */
export type Fault = "key" | "declined" | "refused" | "busy" | "broken" | "lost"
export class AiError extends Error {
	constructor(readonly fault: Fault, readonly detail = "", options?: ErrorOptions) {
		super(detail || fault, options)
		this.name = "AiError"
	}
}
/** The fault behind a status, as on the phone. */
export const faultOf = (status: number): Fault => status === 401 || status === 403 ? "key" : status === 408 || status === 429 || status >= 500 ? "busy" : "refused"

/** `cut`: it reached the greatest length the model may write. */
export interface Answer { text: string, cut: boolean }
/** Rejects with an AiError, or with the reason of the signal. `on` gets the answer in pieces. */
export type Ask = (service: Service, question: { system: string, user: string }, on: (piece: string) => void, signal: AbortSignal) => Promise<Answer>
export const ask: Ask = async (service, ...rest) => (await (service.kind === "claude" ? import("./claude") : import("./openai"))).ask(service, ...rest)
