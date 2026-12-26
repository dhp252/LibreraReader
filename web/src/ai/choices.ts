// The choices for asking an AI, as a form has them, and those a phone already has.
import type { Settings } from "../state/settings"
import { reaches, type Kind } from "./client"

/** The settings of the phone's AI tools under the names they have here: only what makes sense. It never has a key. */
export function fromPhone(phone: Record<string, unknown>): Partial<Settings> {
	const text = (name: string) => typeof phone[name] === "string" ? phone[name].trim() || undefined : undefined
	const chars = (name: string) => Number(phone[name]) >= 1000 ? Math.floor(Number(phone[name])) : undefined
	const service = text("provider"), all: Partial<Settings> = {
		aiService: service === "claude" || service === "openai" ? service : undefined,
		claudeUrl: text("claude.url"), claudeModel: text("claude.model"), claudeChars: chars("claude.maxChars"),
		openaiUrl: text("openai.url"), openaiModel: text("openai.model"), openaiChars: chars("openai.maxChars"),
		aiLanguage: text("answerLanguage"), aiMaster: text("masterPrompt"), aiMapIdeas: phone.mapFromIdeas === true || undefined,
	}
	return Object.fromEntries(Object.entries(all).filter(([, v]) => v !== undefined))
}

/** On this computer, or where the browser says it is. */
export const isLocal = (url: string) => /^(localhost|127\.0\.0\.1)$/.test(URL.parse(url.trim())?.hostname ?? "")
/** The service in a sentence. */
export const serviceName = (kind: Kind, url: string) => {
	const host = URL.parse(url.trim())?.hostname ?? url
	return kind === "claude" && host === "api.anthropic.com" ? "Claude" : isLocal(url) ? host : host.replace(/^api\./, "")
}
/** What still keeps the form from being enough. */
export const missing = (kind: Kind, url: string, model: string, key: string): "url" | "model" | "key" | undefined =>
	!reaches(url) ? "url" : !model.trim() ? "model" : !key && (kind === "claude" || !isLocal(url)) ? "key" : undefined
