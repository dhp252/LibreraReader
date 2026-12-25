// What the form for the AI service takes from the phone, and what it lacks.
import { describe, expect, it, test } from "vitest"
import { fromPhone, isLocal, missing, serviceName } from "../src/ai/choices"

test("the choices of the phone, under the names here, and only what makes sense", () => {
	expect(fromPhone({ provider: "openai", "openai.url": "https://openrouter.ai/api/v1 ", "openai.model": "a-model", "openai.maxChars": "120000", "claude.maxChars": 900, answerLanguage: "Tiếng Việt", masterPrompt: " " })).toEqual({
		aiService: "openai", openaiUrl: "https://openrouter.ai/api/v1", openaiModel: "a-model", openaiChars: 120000, aiLanguage: "Tiếng Việt",
	})
	expect(fromPhone({ provider: "gemini", "claude.model": 5, "claude.url": null })).toEqual({})
})
describe("the service", () => {
	it("has a name for a sentence", () => {
		expect([["claude", "https://api.anthropic.com"], ["openai", "https://api.openai.com/v1"], ["openai", " http://localhost:1234/v1"], ["claude", "http://127.0.0.1:9"]].map(([kind, url]) => serviceName(kind as "claude", url))).toEqual(["Claude", "openai.com", "localhost", "127.0.0.1"])
		expect(["http://localhost.example.com", "nonsense", ""].map(isLocal)).toEqual([false, false, false])
	})
	it.each([["claude", "https://api.anthropic.com", "a-model", "", "key"], ["claude", "https://api.anthropic.com", " ", "x", "model"], ["claude", "https://example.com", "a-model", "x", "url"], ["openai", "http://localhost:1234/v1", "a-model", "", undefined], ["claude", "http://127.0.0.1:9", "a-model", "", "key"], ["openai", "https://openrouter.ai/api/v1", "a-model", "x", undefined]] as const)("%s at %s with the model %s and the key %s lacks %s", (kind, url, model, key, lacks) => {
		expect(missing(kind, url, model, key)).toBe(lacks)
	})
})
