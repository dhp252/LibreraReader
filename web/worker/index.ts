// The relay: a page may not speak to another site by itself, so what the app reads and writes passes
// through here, on the app's own address. It keeps nothing and logs nothing, writes only what
// src/sync/may.ts lists, and over a file only when that is still as the app last saw it.
// The files of the app do not come this way: Cloudflare sends them itself, with public/_headers.
// On Vercel it is called by api/dav.ts.

import { DOOR, isGuarded, mayDrop, mayMake, mayMove, mayWrite, RELAY, TAG, WHY, WIDE } from "../src/sync/may.ts"
import { put, tagOf } from "./koofr.ts"

interface Env {
	/** The files in dist/. */
	ASSETS: { fetch(url: URL): Promise<Response> }
	/** The one server this relay speaks to; never taken from a request. */
	UPSTREAM: string
	/** The one folder there that can be reached, with a slash at its end. The app asks for it by the same path. */
	ROOT: string
	/** Where Koofr's own interface is, "" for another server; see koofr.ts. */
	KOOFR?: string
	/** See WIDE in may.ts. */
	PAST?: string
}

const METHODS = ["GET", "PROPFIND", "PUT", "MKCOL", "MOVE", "DELETE"]
const SEND = ["authorization", "content-type", "depth", "if-match", "if-none-match"]
// www-authenticate stays out: the browser would open a password window of its own
const BACK = ["date", "content-type", "etag", "last-modified", "retry-after"]
// what is in the folder was written by others: opened as a page, it must not run on the app's address
const ALWAYS = {
	[RELAY]: "1",
	"cache-control": "no-store",
	"content-security-policy": "default-src 'none'; frame-ancestors 'none'; sandbox",
	"cross-origin-resource-policy": "same-origin",
	"x-content-type-options": "nosniff",
}

const pick = (from: Headers, names: string[]) => names.flatMap(name => {
	const value = from.get(name)
	return value === null ? [] : [[name, value] as [string, string]]
})
const refuse = (status: number, more = {}) => new Response(null, { status, headers: { ...ALWAYS, ...more } })

/** Asked by this app's own code: not by another site, and not as a page, script or frame. */
function own(headers: Headers, origin: string) {
	const site = headers.get("sec-fetch-site")
	return (site ? site === "same-origin" : headers.get("origin") === origin)
		&& (headers.get("sec-fetch-dest") ?? "empty") === "empty"
}

/** Whether a path stays below the folder however the server reads it. */
function inside(path: string, root: string) {
	if (/%(00|2f)/i.test(path))
		return false
	try {
		const plain = decodeURIComponent(path)
		return (plain + "/").startsWith(root) && !/[\\/]\.\.?([;\\/]|$)/.test(plain)
	} catch {
		return false
	}
}

/** Whether a request changes nothing but what the app may change. `to`: the new name of what is moved. */
function harmless({ method, headers }: Request, path: string, to: string) {
	return method === "MKCOL" ? mayMake(path.replace(/\/$/, "")) : method === "MOVE" ? mayMove(path, to) && /^[TF]$/.test(headers.get("overwrite") ?? "")
		: method === "DELETE" ? mayDrop(path) : method !== "PUT" || mayWrite(path, headers.get("if-match"), headers.get("if-none-match"))
}

export default {
	async fetch(request: Request, { ASSETS, UPSTREAM, ROOT, PAST, KOOFR = UPSTREAM === "https://app.koofr.net" ? UPSTREAM : "" }: Env): Promise<Response> {
		const { origin, pathname, search } = new URL(request.url)
		// No file has this name, so it is an address inside the app, which is one page. Not so a file of
		// an older version: with the page in its place, the browser would keep that under its name.
		if (!pathname.startsWith("/dav/"))
			return pathname.startsWith("/assets/") ? refuse(404) : ASSETS.fetch(new URL("/", origin))
		if (pathname === DOOR) // who gets here is past the login in front, or there is none
			return refuse(303, { location: "/" })
		if (!METHODS.includes(request.method))
			return refuse(405, { allow: METHODS.join(", ") })
		if (!own(request.headers, origin))
			return refuse(403)
		if (!inside(pathname, ROOT) || search)
			return refuse(404) // the app reads it as "no such folder", which is what it means to the reader
		const path = decodeURIComponent(pathname), guarded = isGuarded(path.slice(ROOT.length)), to = request.headers.get("destination") ?? ""
		if (!harmless(request, path.slice(ROOT.length), inside(to, ROOT) && !/[?#]/.test(to) ? decodeURIComponent(to).slice(ROOT.length) : ""))
			return refuse(403) // before its body is read, which may be long

		const body = ["PROPFIND", "PUT"].includes(request.method) ? await request.arrayBuffer() : null
		if (request.method === "PUT" && !body?.byteLength)
			return refuse(403) // an empty file is never meant
		if (KOOFR && guarded && request.method === "PUT") {
			const { status, tag, why } = await put(KOOFR, path.slice("/dav/".length), body!, request.headers.get("authorization") ?? "", request.headers.get("if-match"))
			return refuse(status, { ...tag && { [TAG]: tag }, ...why && { [WHY]: why } })
		}
		const answer = await fetch(UPSTREAM + pathname, {
			method: request.method,
			headers: [...pick(request.headers, SEND), ...request.method === "MOVE" ? [["destination", UPSTREAM + to], ...pick(request.headers, ["overwrite"])] as [string, string][] : []],
			body,
			redirect: "manual", // following one would carry the password to wherever it points
			cache: "no-store", // else a book might be kept here for whoever asks next
		}).catch(() => null)
		if (!answer || (answer.status >= 300 && answer.status < 400))
			return refuse(502)
		const { status, headers } = answer, whole = KOOFR && guarded && request.method === "GET" && status === 200 ? await answer.arrayBuffer().catch(() => null) : undefined
		if (whole === null)
			return refuse(502) // it broke off
		const content = whole ?? answer.body, tag = whole ? tagOf(whole) : headers.get("etag")
		// what came packed (gzip) is unpacked by now, and longer than was said
		const back = pick(headers, headers.has("content-encoding") ? BACK : [...BACK, "content-length"])
		return new Response(content, { status, headers: [...back, ...Object.entries({ ...ALWAYS, ...tag && { [TAG]: tag }, ...PAST && { [WIDE]: PAST } })] })
	},
}
