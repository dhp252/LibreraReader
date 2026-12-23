// A small WebDAV server for tests: a tree in memory below /dav/Koofr/Yggdrasil/, read only, that
// writes down what it was asked and can be told to fail.
import { createServer } from "node:http"
import type { AddressInfo } from "node:net"

const ROOT = "/dav/Koofr/Yggdrasil/"
export interface File { body: Uint8Array, tag?: string, modified: number }
/** A status, "drop": the line breaks, "cut": it breaks half way, "silent": no answer, "short": less than there is. */
export type Fault = number | "drop" | "cut" | "silent" | "short" | undefined

const xml = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;")
const href = (path: string) => path.split("/").map(encodeURIComponent).join("/")

export async function serve(tree: Record<string, string | Uint8Array | object> = {}) {
	const files = new Map<string, File>(), log: { method: string, path: string, status: number }[] = []
	let version = 0
	const server = {
		url: "", files, log, user: "reader@example.com", password: "mật khẩu",
		/** Decides per request what goes wrong. */
		fault: (() => undefined) as (method: string, path: string) => Fault,
		/** Whether it sends ETags; else a time and size have to do. */
		tags: true,
		put(path: string, body: string | Uint8Array | object) {
			const bytes = body instanceof Uint8Array ? body : Buffer.from(typeof body === "string" ? body : JSON.stringify(body))
			files.set(path, { body: bytes, tag: `"v${++version}"`, modified: Date.UTC(2026, 0, 1) + version * 1000 })
		},
		/** The paths asked for since the last call, "PROPFIND Books" and so on. */
		asked: () => log.splice(0).map(x => x.method + " " + x.path),
		close: () => {
			http.closeAllConnections()
			http.close()
		},
	}
	Object.entries(tree).forEach(([path, body]) => server.put(path, body))

	const entry = (path: string, file?: File) => `<x:response><x:href>${xml(ROOT + href(path) + (file || !path ? "" : "/"))}</x:href><x:propstat><x:prop>`
		+ (file ? `<x:resourcetype/><x:getcontentlength>${file.body.length}</x:getcontentlength><x:getlastmodified>${new Date(file.modified).toUTCString()}</x:getlastmodified>${server.tags ? `<x:getetag>${xml(file.tag!)}</x:getetag>` : ""}` : "<x:resourcetype><x:collection/></x:resourcetype>")
		+ `</x:prop><x:status>HTTP/1.1 200 OK</x:status></x:propstat><x:propstat><x:prop><x:getetag/></x:prop><x:status>HTTP/1.1 404 Not Found</x:status></x:propstat></x:response>`

	function list(path: string, depth: string) {
		const file = files.get(path), start = path ? path + "/" : "", below = [...files.keys()].filter(p => p.startsWith(start))
		if (!file && path && !below.length)
			return null
		const names = file || depth === "0" ? [] : [...new Set(below.map(p => p.slice(start.length).split("/")[0]))]
		return `<?xml version="1.0"?>\n<x:multistatus xmlns:x="DAV:">${entry(path, file)}${names.map(n => entry(start + n, files.get(start + n))).join("")}</x:multistatus>`
	}
	const http = createServer((ask, answer) => {
		const path = decodeURIComponent(ask.url!.slice(ROOT.length)).replace(/\/$/, ""), method = ask.method!, fault = server.fault(method, path)
		const line = { method, path, status: 0 }
		log.push(line)
		const send = (status: number, body: string | Uint8Array = "") => {
			line.status = status
			const bytes = Buffer.from(body as string)
			if (fault === "cut") {
				answer.writeHead(status, { "content-length": bytes.length })
				return void answer.write(bytes.subarray(0, bytes.length / 2), () => ask.socket.destroy())
			}
			answer.writeHead(status).end(fault === "short" ? bytes.subarray(0, bytes.length / 2) : bytes)
		}
		if (fault === "drop")
			return void ask.socket.destroy()
		if (fault === "silent")
			return
		if (ask.headers.authorization !== "Basic " + Buffer.from(server.user + ":" + server.password).toString("base64"))
			return send(401)
		if (typeof fault === "number")
			return send(fault)
		if (method === "PROPFIND" && ["0", "1"].includes(String(ask.headers.depth))) {
			const found = list(path, String(ask.headers.depth))
			return found ? send(207, found) : send(404)
		}
		const file = files.get(path)
		return method !== "GET" ? send(405) : file ? send(200, file.body) : send(404)
	})
	await new Promise<void>(up => http.listen(0, "127.0.0.1", up))
	server.url = `http://127.0.0.1:${(http.address() as AddressInfo).port}`
	return server
}
