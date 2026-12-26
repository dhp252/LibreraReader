// A small WebDAV server for tests: a tree in memory below /dav/Koofr/Yggdrasil/ that writes down what
// it was asked and can be told to fail.
import { createHash } from "node:crypto"
import { createServer } from "node:http"
import type { AddressInfo } from "node:net"

const ROOT = "/dav/Koofr/Yggdrasil/"
export interface File { body: Uint8Array, tag?: string, modified: number }
/** A status, "drop": the line breaks, "cut": it breaks half way, "silent": no answer, "short": less than there is, "lost": it does what it was asked and the line breaks before it says so, "page": something in between answers with a page of its own, "door": the login in front lets nobody by, "moved": it sends to its page. */
export type Fault = number | "drop" | "cut" | "silent" | "short" | "lost" | "page" | "door" | "moved" | undefined

const xml = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;")
const href = (path: string) => path.split("/").map(encodeURIComponent).join("/")

export async function serve(tree: Record<string, string | Uint8Array | object> = {}) {
	const files = new Map<string, File>(), folders = new Set<string>(), log: { method: string, path: string, status: number }[] = []
	let version = 0
	const server = {
		url: "", files, log, user: "reader@example.com", password: "mật khẩu",
		/** Decides per request what goes wrong. */
		fault: (() => undefined) as (method: string, path: string) => Fault,
		/** Whether it sends ETags; else a time and size have to do. */
		tags: true,
		/** Whether its answers are packed on the way, as Vercel does: that makes a weak tag, and the relay's own is the one to go by. */
		packed: false,
		/** Whether it minds If-Match and If-None-Match. */
		careful: true,
		/** The places of Koofr's own interface, which it has beside WebDAV then, and which minds what a file must still be. */
		mounts: undefined as { id: string, name: string, isPrimary: boolean }[] | undefined,
		/** Koofr's interface writes whatever the file is, or gives the new one another name. */
		careless: undefined as "over" | "renames" | undefined,
		/** How far its clock is ahead, ms. */
		ahead: 0,
		/** What a JSON file holds now. */
		json: (path: string) => files.has(path) ? JSON.parse(Buffer.from(files.get(path)!.body).toString()) : undefined,
		text: (path: string) => files.has(path) ? Buffer.from(files.get(path)!.body).toString() : undefined,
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
		const file = files.get(path), start = path ? path + "/" : "", below = [...files.keys(), ...folders].filter(p => p.startsWith(start))
		if (!file && path && !below.length && !folders.has(path))
			return null
		const names = file || depth === "0" ? [] : [...new Set(below.map(p => p.slice(start.length).split("/")[0]))]
		return `<?xml version="1.0"?>\n<x:multistatus xmlns:x="DAV:">${entry(path, file)}${names.map(n => entry(start + n, files.get(start + n))).join("")}</x:multistatus>`
	}
	/** Koofr's own interface as github.com/koofr/go-koofrclient speaks to it: a file that is not as it was told to be is a conflict (409), and a name that is taken a bad request (400), as rclone and OpenDAL found. */
	async function koofr(request: Request): Promise<Response> {
		const { pathname, searchParams: q } = new URL(request.url), line = { method: request.method, path: pathname, status: 0 }
		log.push(line)
		const send = (status: number, json: object = {}) => {
			line.status = status
			return Response.json(json, { status })
		}
		if (request.headers.get("authorization") !== "Basic " + Buffer.from(server.user + ":" + server.password).toString("base64"))
			return send(401)
		const fault = server.fault(request.method, pathname)
		if (typeof fault === "number")
			return send(fault)
		if (pathname === "/api/v2/mounts")
			return send(200, { mounts: server.mounts })
		const [, id, act] = /^(?:\/content)?\/api\/v2\/mounts\/([^/]+)\/files\/(info|put)$/.exec(pathname) ?? [], md5 = (b: Uint8Array) => createHash("md5").update(b).digest("hex")
		if (request.method !== (act === "put" ? "POST" : "GET") || !server.mounts!.find(m => m.id === id)?.isPrimary)
			return send(404)
		if (act === "info") {
			const name = q.get("path")!.replace(/^\/Yggdrasil\//, ""), file = files.get(name)
			return file ? send(200, { name: name.split("/").pop(), type: "file", size: file.body.length, hash: md5(file.body) }) : send(404)
		}
		const folder = (q.get("path") + "/").replace(/^\/Yggdrasil\//, ""), path = folder + q.get("filename"), now = files.get(path)
		const part = (await request.formData()).get("file") as Blob, bytes = new Uint8Array(await part.arrayBuffer()), match = q.get("overwriteIfHash")
		if (!list(folder.replace(/\/$/, ""), "0"))
			return send(404)
		const free = match === null ? !now : !!now && match === md5(now.body)
		if (!free && !server.careless)
			return match === null ? send(400, { error: "Bad request" }) : send(409)
		const name = free || server.careless === "over" ? path : path.replace(/(\.\w+)?$/, " (1)$1")
		server.put(name, bytes)
		return send(200, { name: name.slice(folder.length), size: bytes.length, hash: md5(bytes) })
	}
	const http = createServer((ask, answer) => {
		if (server.mounts && /^\/(content\/)?api\//.test(ask.url!)) {
			const parts: Buffer[] = []
			return void ask.on("data", part => parts.push(part)).on("end", () => void koofr(new Request("http://x" + ask.url, { method: ask.method, headers: ask.headers as Record<string, string>, body: parts.length ? Buffer.concat(parts) : undefined })).then(async r =>
				answer.writeHead(r.status, { "content-type": "application/json" }).end(await r.text())))
		}
		const path = decodeURIComponent(ask.url!.slice(ROOT.length)).replace(/\/$/, ""), method = ask.method!, fault = server.fault(method, path)
		const line = { method, path, status: 0 }
		log.push(line)
		const tagged = (tag: string) => {
			answer.setHeader("etag", server.packed ? "W/" + tag : tag)
			if (server.packed)
				answer.setHeader("x-tag", tag)
		}
		const send = (status: number, body: string | Uint8Array = "") => {
			line.status = status
			if (fault === "lost")
				return void ask.socket.destroy()
			answer.setHeader("x-relay", "1")
			answer.setHeader("date", new Date(Date.now() + server.ahead).toUTCString())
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
		if (fault === "door")
			return void answer.writeHead(ask.headers["x-requested-with"] ? 401 : 302, { location: "https://login.example/" }).end()
		if (fault === "moved")
			return void answer.writeHead(302, { location: "https://login.example/" }).end()
		if (ask.headers.authorization !== "Basic " + Buffer.from(server.user + ":" + server.password).toString("base64"))
			return send(401)
		if (typeof fault === "number")
			return send(fault)
		if (fault === "page") {
			answer.setHeader("etag", '"page"')
			return send(200, "<!DOCTYPE html>\n<p>Please accept the terms\n")
		}
		if (method === "PROPFIND" && ["0", "1"].includes(String(ask.headers.depth))) {
			const found = list(path, String(ask.headers.depth))
			return found ? send(207, found) : send(404)
		}
		const file = files.get(path), up = path.slice(0, Math.max(0, path.lastIndexOf("/"))), { "if-match": match, "if-none-match": none } = ask.headers
		if (method === "GET") {
			if (file && server.tags)
				tagged(file.tag!)
			return file ? send(200, file.body) : send(404)
		}
		if (method === "DELETE")
			return send(files.delete(path) ? 204 : 404)
		if (method === "MOVE") {
			const to = decodeURIComponent(String(ask.headers.destination).replace(/^https?:\/\/[^/]+/, "").slice(ROOT.length)), there = files.get(to)
			if (!file || !list(to.slice(0, to.lastIndexOf("/")), "0"))
				return send(file ? 409 : 404)
			if (there && ask.headers.overwrite === "F" && server.careful)
				return send(412)
			files.delete(path)
			server.put(to, file.body)
			return send(there ? 204 : 201)
		}
		if (method !== "PUT" && method !== "MKCOL")
			return send(405)
		const parts: Buffer[] = []
		ask.on("data", part => parts.push(part)).on("end", () => {
			const now = files.get(path)
			if (!list(up, "0"))
				return send(409)
			if (method === "MKCOL")
				return send(list(path, "0") ? 405 : (folders.add(path), 201))
			if (server.careful && (match && match !== now?.tag || none === "*" && now))
				return send(412)
			server.put(path, Buffer.concat(parts))
			if (server.tags)
				tagged(files.get(path)!.tag!)
			send(now ? 204 : 201)
		})
	})
	await new Promise<void>(up => http.listen(0, "127.0.0.1", up))
	server.url = `http://127.0.0.1:${(http.address() as AddressInfo).port}`
	return server
}
