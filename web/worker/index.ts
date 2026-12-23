// The relay: a page may not speak to another site by itself, so what the app reads passes through
// here, on the app's own address. It keeps nothing, logs nothing, and only reads.
// The files of the app do not come this way: Cloudflare sends them itself, with public/_headers.

interface Env {
	/** The files in dist/. */
	ASSETS: { fetch(url: URL): Promise<Response> }
	/** The one server this relay speaks to; never taken from a request. */
	UPSTREAM: string
	/** The one folder there that can be read, with a slash at its end. The app asks for it by the same path. */
	ROOT: string
}

const METHODS = ["GET", "PROPFIND"]
const SEND = ["authorization", "content-type", "depth"]
// www-authenticate stays out: the browser would open a password window of its own
const BACK = ["content-type", "content-encoding", "content-length", "etag", "last-modified", "retry-after"]
// what is in the folder was written by others: opened as a page, it must not run on the app's address
const ALWAYS = {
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

export default {
	async fetch(request: Request, { ASSETS, UPSTREAM, ROOT }: Env): Promise<Response> {
		const { origin, pathname, search } = new URL(request.url)
		// No file has this name, so it is an address inside the app, which is one page. Not so a file of
		// an older version: with the page in its place, the browser would keep that under its name.
		if (!pathname.startsWith("/dav/"))
			return pathname.startsWith("/assets/") ? refuse(404) : ASSETS.fetch(new URL("/", origin))
		if (!METHODS.includes(request.method))
			return refuse(405, { allow: METHODS.join(", ") })
		if (!own(request.headers, origin))
			return refuse(403)
		if (!inside(pathname, ROOT) || search)
			return refuse(404) // the app reads it as "no such folder", which is what it means to the reader

		const answer = await fetch(UPSTREAM + pathname, {
			method: request.method,
			headers: pick(request.headers, SEND),
			body: request.method === "PROPFIND" ? await request.arrayBuffer() : null,
			redirect: "manual", // following one would carry the password to wherever it points
			cache: "no-store", // else Cloudflare might keep a book for whoever asks next
		}).catch(() => null)
		if (!answer || (answer.status >= 300 && answer.status < 400))
			return refuse(502)
		return new Response(answer.body, { status: answer.status, headers: [...pick(answer.headers, BACK), ...Object.entries(ALWAYS)] })
	},
}
