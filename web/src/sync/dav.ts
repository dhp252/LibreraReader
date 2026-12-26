// The WebDAV folder. The page reaches it through its own origin, where a relay passes /dav/... on to one
// fixed host. Only the few files in may.ts are ever written, and only if they are still as last seen.
import { DataError, type Login, type ProblemKind } from "../state/contract"
import { BIG, mayDrop, mayMake, mayMove, mayWrite, RELAY, TAG, WHY, WIDE } from "./may"

/** The folder proposed at the first sign-in. The relay speaks to its host only. */
export const PROPOSED: string = import.meta.env.VITE_DAV_URL ?? "https://app.koofr.net/dav/Koofr/Yggdrasil/"
const ASK = `<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>`
/** Without a byte for this long a request is given up. */
const PATIENCE = 30_000
/** And for this long when a book went up: the server puts it away before it answers. */
const STORING = 130_000
const AT_ONCE = 4
/** Two clocks that are no further apart count as the same, ms. */
export const CLOSE = 2 * 60_000

/**
 * A file or folder as the server lists it. path is below the root, without "/" at its ends; size is
 * -1 and modified (ms) 0 when the server does not say; tag is another one whenever the file changed.
 */
export interface Entry { path: string, name: string, dir: boolean, size: number, modified: number, tag: string }

/** Asked before each request, and told of a 401: after that nothing more is sent. */
export interface Guard { allowed: () => Promise<boolean>, refused: () => Promise<void> }

/** progress hears how many bytes have come, or gone; `now` does not wait behind the small files, for a reader is waiting. */
interface Options { signal?: AbortSignal, progress?: (bytes: number) => void, now?: boolean }
interface Ask extends Options { headers?: Record<string, string>, body?: string | Blob }
/** A file with the tag it had when it was read. */
export interface Copy { text: string, tag: string }

const decode = (s: string) => {
	try {
		return decodeURIComponent(s)
	} catch {
		return s // a "%" that means itself
	}
}
const segments = (path: string) => path.split("/").filter(Boolean).map(decode)
const encode = (names: string[]) => names.map(encodeURIComponent).join("/")
const SCHEME = /^[a-z][a-z\d+.-]*:\/\//i

/** The typed address, whole, for showing; and its path on this page's origin. */
export function address(typed: string): { url: string, path: string } {
	const plain = typed.trim().replace(/[?#][^]*/, ""), url = (SCHEME.test(plain) ? "" : "https://") + plain.replace(/\/?$/, "/")
	const to = URL.canParse(url) ? new URL(url) : undefined
	if (!to || !/^https?:$/.test(to.protocol) || to.username || to.password || to.host !== new URL(PROPOSED).host || !to.pathname.startsWith("/dav/"))
		throw new DataError({ kind: "host" })
	return { url, path: "/" + encode(segments(to.pathname)) + "/" }
}

/** What stands in each element of that name, whatever its prefix. */
const inside = (xml: string, name: string) =>
	[...xml.matchAll(new RegExp(`<(?:[\\w.-]+:)?${name}(?:\\s[^>]*?)?(?:/>|>([^]*?)</(?:[\\w.-]+:)?${name}\\s*>)`, "g"))].map(m => m[1] ?? "")

const NAMED: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'" }
const words = (xml = "") => xml.replace(/<!\[CDATA\[([^]*?)\]\]>|&(?:#x([\da-f]+)|#(\d+)|(\w+));/gi, (all, cdata?: string, hex?: string, dec?: string, name?: string) => {
	const code = hex ? parseInt(hex, 16) : Number(dec)
	return cdata ?? (name ? NAMED[name] ?? all : code <= 0x10ffff ? String.fromCodePoint(code) : all)
}).trim()

/** The entries of an answer to PROPFIND, `at` being the whole path. null when it is no such answer, or not all of one. */
export function multistatus(xml: string): (Omit<Entry, "path"> & { at: string[] })[] | null {
	const [all] = inside(xml.replace(/<!--[^]*?-->/g, ""), "multistatus")
	return all === undefined ? null : inside(all, "response").flatMap(one => {
		// one block for each status: only what was found counts
		const found = inside(one, "propstat").filter(p => / 200\b/.test(inside(p, "status")[0] ?? " 200")).join("")
		if (!found)
			return []
		const at = segments(words(inside(one, "href")[0]).replace(/^[a-z][a-z\d+.-]*:\/\/[^/]*/i, "")), value = (name: string) => words(inside(found, name)[0])
		const size = /^\d+$/.test(value("getcontentlength")) ? +value("getcontentlength") : -1, modified = value("getlastmodified")
		return [{
			at, name: at.at(-1) ?? "", dir: inside(inside(found, "resourcetype").join(""), "collection").length > 0,
			size, modified: Date.parse(modified) || 0, tag: value("getetag") || `${modified}:${size}`,
		}]
	})
}

/** The kinds of the root folder first: a login page, or this app itself, answers PROPFIND with a page or "no such method". */
const ROOT: Record<number, ProblemKind> = { 403: "locked", 404: "address", 409: "address", 410: "address", 200: "notWebdav", 405: "notWebdav", 501: "notWebdav" }
const KINDS: Record<number, ProblemKind> = { 401: "login", 423: "locked", 429: "locked", 507: "full" }
/** Of a book that goes up: more than the way there takes, or slower than it waits for. */
const TOO_BIG = [413, 504]
const GOOD = { GET: [200], PROPFIND: [207], PUT: [200, 201, 204], MKCOL: [201, 405], MOVE: [201, 204], DELETE: [200, 204, 404] } // 405: there is one already
/** A tag that If-Match takes: a weak one (W/"...") may stay the same though the file changed. */
const strong = (tag: string | null | undefined) => tag && /^"[^"]*"$/.test(tag) ? tag : undefined
const statusOf = (e: unknown) => e instanceof DataError ? e.problem.status : undefined
const TRIAL = ".web-check"

/** Sends as fetch does. Only this older way tells how much of a file has gone. */
const carry = (url: string, { method, headers, body, signal }: { method: string, headers: Record<string, string>, body: Blob, signal: AbortSignal }, gone: (bytes: number) => void) => new Promise<Response>((resolve, reject) => {
	signal.throwIfAborted()
	const ask = new XMLHttpRequest()
	ask.open(method, url)
	Object.entries(headers).forEach(([name, value]) => ask.setRequestHeader(name, value))
	ask.upload.onprogress = e => gone(e.loaded)
	ask.onload = () => resolve(new Response(null, { status: ask.status, headers: ask.getAllResponseHeaders().trim().split(/\r?\n/).filter(Boolean).map(line => line.split(/: ?(.*)/, 2) as [string, string]) }))
	ask.onerror = ask.onabort = () => reject(new TypeError("no answer"))
	signal.addEventListener("abort", () => ask.abort())
	ask.send(body)
})

/** When this page last got something through the login in front. */
export let through = 0

export class Dav {
	readonly #root: string
	readonly #login: string
	readonly #guard?: Guard
	#accepted = false
	#refused = false
	#busy = 0
	#waiting: (() => void)[] = []
	/** The way past the relay for what is too big for it, once it told of one. */
	#wide = ""
	/** By how many ms this computer's clock is behind the server's; 0 when they are close. */
	off = 0

	constructor(path: string, { user, password }: Omit<Login, "url">, guard?: Guard) {
		this.#root = path
		this.#login = "Basic " + btoa(String.fromCharCode(...new TextEncoder().encode(user + ":" + password)))
		this.#guard = guard
	}

	/** The files and folders right below a folder ("" is the root). */
	async list(folder: string, signal?: AbortSignal): Promise<Entry[]> {
		const all = await this.#find(folder, 1, signal), asked = segments(this.#root + encode(folder.split("/")))
		const under = (top: string[]) => all.filter(e => top.every((s, i) => s === e.at[i]))
		// where a server writes the folder's path another way, it is the shortest one listed
		const top = under(asked).length ? asked : all.map(e => e.at).reduce((a, b) => b.length < a.length ? b : a)
		return under(top).filter(e => e.at.length === top.length + 1 && !/^\.\.?$|\//.test(e.name)).map(({ at: _, ...e }) => ({ ...e, path: folder ? folder + "/" + e.name : e.name }))
	}

	tag = async (path: string) => (await this.#find(path, 0))[0].tag
	size = async (path: string) => (await this.#find(path, 0))[0].size
	/** A file as it is now; undefined when there is none. */
	async stat(path: string): Promise<Entry | undefined> {
		try {
			const [{ at: _, ...e }] = await this.#find(path, 0)
			return { ...e, path }
		} catch (e) {
			if (statusOf(e) === 404)
				return undefined
			throw e
		}
	}
	get = async (path: string, options?: Options) => (await this.#send("GET", path, options)).blob

	/** What a file says now, with the tag to write it back by; undefined when there is none. */
	async look(path: string): Promise<Copy | undefined> {
		try {
			for (let tries = 0; tries < 3; tries++) {
				const before = tries ? await this.tag(path) : undefined, { blob, tag } = await this.#send("GET", path)
				// some servers name the tag in listings only: then it must be the same before and after
				const sure = strong(tag) ?? (tries && await this.tag(path) === before ? strong(before) : undefined)
				if (sure)
					return { text: await blob.text(), tag: sure }
			}
		} catch (e) {
			if (statusOf(e) === 404)
				return undefined
			throw e
		}
		throw new DataError({ kind: "unsafe", detail: "no tag" })
	}

	/**
	 * Writes a file if it still has the tag `match`, or, without one, if there is none yet. Gives the new
	 * tag, or undefined when another device wrote at the same moment. Rejects with status 412 when the file
	 * is no longer as it was. A 200 may come from something in between that never passed the file on: a server
	 * has 201 or 204 for it, so then only the file itself counts.
	 */
	async put(path: string, text: string, match?: string): Promise<string | undefined> {
		if (!mayWrite(path, match ?? null, match ? null : "*") || !text)
			throw new Error("may not write " + path)
		const { tag, status } = await this.#send("PUT", path, { body: text, headers: match ? { "If-Match": match } : { "If-None-Match": "*" } })
		if (strong(tag) && status !== 200)
			return tag!
		const now = await this.look(path)
		if (now?.text === text)
			return now.tag
		if (status === 200 || now?.tag === match)
			throw new DataError({ kind: "server", detail: "not written" })
		return undefined
	}
	/** Leaves word for the other devices that something changed. */
	word = async (profile: string, text: string) => void await this.#send("PUT", profile + "/.changed", { body: text })
	async folder(path: string) {
		if (!mayMake(path))
			throw new Error("may not make " + path)
		await this.#send("MKCOL", path)
	}

	/** Sends a new book under a name for the way, see PART in may.ts. */
	async send(path: string, file: Blob, options: Options) {
		if (!mayWrite(path, null, null))
			throw new Error("may not send " + path)
		await this.#send("PUT", path, { ...options, body: file })
	}
	/** Gives it its real name, `over` the file that has it. Rejects with status 412 when there is one and it shall stay. */
	async move(path: string, to: string, over: boolean) {
		if (!mayMove(path, to))
			throw new Error("may not move " + path)
		await this.#send("MOVE", path, { headers: { Destination: this.#root + encode(to.split("/")), Overwrite: over ? "T" : "F" } })
	}
	/** Takes away what did not get there. */
	async drop(path: string) {
		if (!mayDrop(path))
			throw new Error("may not delete " + path)
		await this.#send("DELETE", path)
	}

	/** Tries on a file made for it whether the server refuses to write over a file that changed. Names the step that went wrong, if any. */
	async trial(): Promise<string | undefined> {
		const text = (n: string) => `Yggdrasil in the browser tried here whether this server keeps two devices from undoing each other. ${n}\n`
		const refused = (match?: string, words = "no") => this.put(TRIAL, text(words), match).then(() => false, e => {
			if (statusOf(e) === 412)
				return true
			throw e
		})
		if (!await this.look(TRIAL))
			await this.put(TRIAL, text("first"))
		const old = await this.look(TRIAL)
		if (!old)
			return "first"
		if (!await refused())
			return "new"
		const other = old.tag.replace(/[\da-f]/gi, c => c === "0" ? "1" : "0") // it looks like a tag of this server
		if (!await refused(other === old.tag ? '"wrong"' : other))
			return "wrong"
		const next = old.text.endsWith("again.\n") ? "once more." : "again."
		if (await refused(old.tag, next))
			return "right"
		const now = await this.look(TRIAL)
		if (now?.text !== text(next) || now.tag === old.tag)
			return "changed"
		return await refused(old.tag) ? undefined : "old"
	}

	async #find(path: string, depth: 0 | 1, signal?: AbortSignal) {
		const { blob } = await this.#send("PROPFIND", path, { signal, body: ASK, headers: { Depth: String(depth), "Content-Type": "application/xml; charset=utf-8" } }, depth > 0), found = multistatus(await blob.text())
		if (!found?.length)
			throw new DataError({ kind: "notWebdav", detail: "not a whole WebDAV answer" })
		return found
	}

	async #send(method: keyof typeof GOOD, path: string, { signal, progress, now, headers, body }: Ask = {}, folder = false): Promise<{ blob: Blob, tag: string | null, status: number }> {
		const queued = !now || !this.#accepted, quiet = new AbortController(), book = body instanceof Blob ? body : undefined
		if (queued)
			await this.#turn()
		let timer: ReturnType<typeof setTimeout> | undefined
		const alive = (patience = PATIENCE) => {
			clearTimeout(timer)
			timer = setTimeout(() => quiet.abort(), patience)
		}
		try {
			signal?.throwIfAborted()
			if (this.#refused || await this.#guard?.allowed() === false)
				throw new DataError({ kind: "login", status: 401 })
			alive()
			const url = location.origin + (book && book.size > BIG ? this.#wide : "") + this.#root + encode(path.split("/")) + (folder && path ? "/" : "")
			const how = {
				method, signal: AbortSignal.any([quiet.signal, ...signal ? [signal] : []]),
				headers: { Authorization: this.#login, "X-Requested-With": "XMLHttpRequest", ...method === "PUT" && { "Content-Type": "application/octet-stream" }, ...headers } as Record<string, string>,
			}
			// cookies only for a login in front, which the relay does not pass on; asked this way it says 401 and shows no page
			const answer = await (book ? carry(url, { ...how, body: book }, bytes => {
				alive(bytes < book.size ? PATIENCE : STORING)
				progress?.(bytes)
			}) : fetch(url, { ...how, credentials: "same-origin", cache: "no-store", redirect: "manual", body: body as string | undefined }))
			const { status } = answer, moved = answer.type === "opaqueredirect" || status >= 300 && status < 400
			if (moved || [401, 403].includes(status) && !answer.headers.has(RELAY))
				throw new DataError({ kind: "door", status, detail: answer.headers.get("x-vercel-mitigated") ?? undefined })
			through = Date.now()
			this.#wide = answer.headers.get(WIDE) ?? this.#wide
			const date = Date.parse(answer.headers.get("date") ?? "")
			if (date)
				this.off = Math.abs(date - Date.now()) > CLOSE ? date - Date.now() : 0
			if (status === 401) {
				this.#refused = true
				await this.#guard?.refused()
			}
			if (!GOOD[method].includes(status)) {
				answer.body?.cancel().catch(() => {})
				// a file that cannot be written is locked by itself: some servers do that after an upload that broke off
				throw new DataError({ kind: book && TOO_BIG.includes(status) ? "big" : method === "PUT" && status === 423 ? "server" : KINDS[status] ?? (path ? undefined : ROOT[status]) ?? "server", status, detail: answer.headers.get(WHY) ?? undefined })
			}
			this.#accepted = true
			this.#next()
			const parts: BlobPart[] = [], from = answer.body?.getReader()
			for (let bytes = 0, part = await from?.read(); part && !part.done; part = await from!.read()) {
				alive()
				parts.push(part.value)
				progress?.(bytes += part.value.length)
			}
			return { blob: new Blob(parts, { type: answer.headers.get("content-type") ?? "" }), tag: answer.headers.get(TAG) ?? answer.headers.get("etag"), status }
		} catch (e) {
			signal?.throwIfAborted()
			throw e instanceof DataError ? e : new DataError({ kind: "offline", detail: quiet.signal.aborted ? "no answer" : undefined }, { cause: e })
		} finally {
			clearTimeout(timer)
			if (queued) {
				this.#busy--
				this.#next()
			}
		}
	}

	/** One request alone until the server has taken the password, so a wrong one is sent only once. */
	#room = () => (this.#accepted ? AT_ONCE : 1) - this.#busy
	async #turn() {
		while (this.#room() <= 0)
			await new Promise<void>(go => this.#waiting.push(go))
		this.#busy++
	}
	#next() {
		this.#waiting.splice(0, Math.max(0, this.#room())).forEach(go => go())
	}
}
