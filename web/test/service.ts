// A made-up AI service, for the tests: it speaks as Claude's Messages API and as OpenAI's chat completions do.
import { createServer, type IncomingMessage } from "node:http"
import type { AddressInfo } from "node:net"

export interface Asked { path: string, headers: IncomingMessage["headers"], system: string, user: string, body: Record<string, unknown> }
/** status: a no, before anything was written. trouble: one within the answer. ends: how the connection does when the answer has no proper end. */
export interface Told { text?: string, stop?: string | null, category?: string, status?: number, trouble?: { type?: string, code?: string | number | null, message: string }, ends?: "early" | "broken" }

const textOf = (x: unknown): string => typeof x === "string" ? x : Array.isArray(x) ? x.map(b => (b as { text: string }).text).join("") : ""

export async function service(tell: (asked: Asked, n: number) => string | Told | Promise<string | Told>) {
	const asked: Asked[] = []
	const server = createServer(async (request, response) => {
		const allow = { "access-control-allow-origin": "*", "access-control-allow-headers": "*", "access-control-allow-methods": "*" }
		if (request.method === "OPTIONS")
			return void response.writeHead(204, { ...allow, "access-control-allow-headers": request.headers["access-control-request-headers"] ?? "*" }).end()
		let sent = ""
		for await (const part of request)
			sent += part
		const body = JSON.parse(sent) as Record<string, unknown> & { messages: { role: string, content: unknown }[] }, claude = request.url!.includes("/messages")
		const of = (role: string) => textOf(body.messages.find(m => m.role === role)?.content)
		const one: Asked = { path: request.url!, headers: request.headers, system: claude ? textOf(body.system) : of("system"), user: of("user"), body }
		const told = await tell(one, asked.push(one)), { text = "", stop, category, status, trouble, ends }: Told = typeof told === "string" ? { text: told } : told
		if (status)
			return void response.writeHead(status, { ...allow, "content-type": "application/json" }).end(JSON.stringify({ type: "error", error: trouble }))
		response.writeHead(200, { ...allow, "content-type": "text/event-stream" })
		const say = (data: unknown, event?: string) => response.write((event ? `event: ${event}\n` : "") + `data: ${typeof data === "string" ? data : JSON.stringify(data)}\n\n`)
		// a little at a time, and never at the end of a word
		const pieces = text.match(/[\s\S]{1,40}/g) ?? []
		if (claude) {
			const event = (type: string, rest: object) => say({ type, ...rest }, type)
			event("message_start", { message: { id: "m", type: "message", role: "assistant", model: body.model, content: [], stop_reason: null, stop_sequence: null, usage: { input_tokens: 1, output_tokens: 1 } } })
			event("content_block_start", { index: 0, content_block: { type: "text", text: "" } })
			pieces.forEach(text => event("content_block_delta", { index: 0, delta: { type: "text_delta", text } }))
			if (trouble)
				event("error", { error: trouble })
			else if (!ends) {
				event("content_block_stop", { index: 0 })
				event("message_delta", { delta: { stop_reason: stop ?? "end_turn", stop_sequence: null, stop_details: category ? { type: "refusal", category } : null }, usage: { output_tokens: 1 } })
				event("message_stop", {})
			}
		} else {
			pieces.forEach(content => say({ choices: [{ index: 0, delta: { content }, finish_reason: null }] }))
			if (trouble)
				say({ error: trouble })
			else if (!ends) {
				say({ choices: [{ index: 0, delta: {}, finish_reason: stop === undefined ? "stop" : stop }] })
				say("[DONE]")
			}
		}
		if (ends === "broken")
			setTimeout(() => response.destroy(), 20)
		else
			response.end()
	})
	await new Promise<void>(go => server.listen(0, "127.0.0.1", go))
	return {
		url: `http://127.0.0.1:${(server.address() as AddressInfo).port}`, asked,
		close: () => {
			server.closeAllConnections()
			server.close()
		},
	}
}
