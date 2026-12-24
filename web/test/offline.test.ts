import { createHash } from "node:crypto"
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import { expect, test } from "vitest"
import { kept, serviceWorker } from "../scripts/offline"

const SITE = "https://app.example"
const FIRST = {
	"index.html": "page 1", "_headers": "h", "robots.txt": "r", "icon.svg": "i", "icons/192.png": "p",
	"assets/a-1.js": "a", "assets/a-1.js.map": "m", "assets/old.woff": "w", "assets/engine-1.wasm": "wasm",
}
const SECOND = { ...FIRST, "index.html": "page 2", "assets/a-2.js": "a2" }

function build(files: Record<string, string>) {
	const dist = mkdtempSync(join(tmpdir(), "dist-"))
	for (const [name, text] of Object.entries(files)) {
		mkdirSync(dirname(join(dist, name)), { recursive: true })
		writeFileSync(join(dist, name), text)
	}
	return dist
}

/** A browser as far as the service worker sees it; `store` outlives a version, `asked` is what went to the server. */
function browser() {
	const store = new Map<string, Map<string, Response>>(), asked: string[] = []
	const open = (name: string) => {
		const files = store.get(name) ?? store.set(name, new Map()).get(name)!
		return { match: async (url: string) => files.get(url)?.clone(), put: async (url: string, r: Response) => void files.set(url, r) }
	}
	const caches = {
		open: async (name: string) => open(name), keys: async () => [...store.keys()], delete: async (name: string) => store.delete(name),
		match: async (url: string) => [...store.values()].find(files => files.has(url))?.get(url)!.clone(),
	}
	async function start(files: Record<string, string>, { broken, installing }: { broken?: string, installing?: boolean } = {}) {
		const on: Record<string, (e: object) => void> = {}
		const fetch = async (to: string | Request, { integrity }: RequestInit = {}) => {
			const url = typeof to === "string" ? to : to.url
			asked.push(url)
			if (url === broken)
				throw new TypeError("broken off")
			const body = files[url === "/" ? "index.html" : url.slice(1)]
			if (integrity && integrity !== "sha256-" + createHash("sha256").update(body).digest("base64"))
				throw new TypeError("not the file of this version")
			return new Response(body)
		}
		new Function("self", "caches", "fetch", "location", await serviceWorker(build(files)))(
			{ addEventListener: (type: string, f: (e: object) => void) => on[type] = f, clients: { claim: async () => {} }, registration: { installing } }, caches, fetch, { origin: SITE })
		const life = (type: string) => new Promise((resolve, reject) => on[type]({ waitUntil: (work: Promise<unknown>) => work.then(resolve, reject) }))
		return {
			install: () => life("install"), activate: () => life("activate"),
			/** What it answers, or undefined when it leaves the request alone. */
			async get(path: string, { method = "GET", mode = "cors" } = {}) {
				let answer: Promise<Response> | undefined
				on.fetch({ request: { method, mode, url: new URL(path, SITE).href }, respondWith: (r: Promise<Response>) => answer = r })
				const a = await answer
				return a?.headers.get("location") ?? a?.text()
			},
		}
	}
	return { store, asked, start }
}

test("keeps what the app needs, and nothing else", () => {
	expect(Object.keys(kept(build(FIRST))).sort()).toEqual(["/", "/assets/a-1.js", "/assets/engine-1.wasm", "/icon.svg"])
})

test("answers with the kept page and files, and leaves the data alone", async () => {
	const b = browser(), app = await b.start(FIRST)
	await app.install()
	await app.activate()
	b.asked.length = 0
	for (const path of ["/", "/settings", "/read/x%2Fy.epub?panel=search"])
		expect(await app.get(path, { mode: "navigate" })).toBe("page 1")
	expect(await app.get("/assets/engine-1.wasm")).toBe("wasm")
	expect(b.asked).toEqual([])
	for (const path of ["/dav/Koofr/Yggdrasil/a", "/robots.txt", "https://other.example/icon.svg"])
		expect(await app.get(path)).toBeUndefined()
	// but for the first, ways back from a login in front
	for (const path of ["/dav/x", "/cdn-cgi/access/authorized", "/_vercel/x", "/.well-known/vercel/x?a=b", "/?_vercel_jwt=x", "/read/x?panel=search&_vercel_share=x", "/?x-vercel-protection-bypass=x&x-vercel-set-bypass-cookie=true"])
		expect(await app.get(path, { mode: "navigate" })).toBeUndefined()
	expect(await app.get("/icon.svg", { method: "POST" })).toBeUndefined()
})

test("the way to a login in front of the app goes to the server, and back to the app without a connection", async () => {
	const door = SITE + "/dav/door", b = browser(), app = await b.start({ ...FIRST, [door.slice(1)]: "login" }), off = await b.start(FIRST, { broken: door })
	expect([await app.get("/dav/door", { mode: "navigate" }), await app.get("/dav/door")]).toEqual(["login", undefined])
	expect(await off.get("/dav/door", { mode: "navigate" })).toBe(SITE + "/")
})

test("a new version fetches only what changed and then takes the place of the old one", async () => {
	const b = browser(), one = await b.start(FIRST)
	await one.install()
	b.store.set("books", new Map())
	b.asked.length = 0
	const two = await b.start(SECOND)
	await two.install()
	expect(b.asked.sort()).toEqual(["/", "/assets/a-2.js", "/icon.svg"])
	expect(await one.get("/", { mode: "navigate" })).toBe("page 1")
	await two.activate()
	expect(await two.get("/", { mode: "navigate" })).toBe("page 2")
	expect(b.store.size).toBe(2)
	expect(b.store.has("books")).toBe(true)
})

test("a download that breaks off leaves the old version working, and is taken up again", async () => {
	const b = browser(), one = await b.start(FIRST)
	await one.install()
	await one.activate()
	await expect((await b.start({ ...SECOND, "assets/b-2.js": "b2" }, { broken: "/assets/b-2.js" })).install()).rejects.toThrow("broken off")
	expect(await one.get("/", { mode: "navigate" })).toBe("page 1")
	b.asked.length = 0
	await (await b.start({ ...SECOND, "assets/b-2.js": "b2" })).install()
	expect(b.asked.filter(url => url.startsWith("/assets/"))).toEqual(["/assets/b-2.js"])
})

test("a version that takes over leaves alone what a newer one is fetching", async () => {
	const b = browser(), one = await b.start(FIRST), two = await b.start(SECOND, { installing: true }), three = await b.start({ ...SECOND, "index.html": "page 3" })
	for (const app of [one, two, three])
		await app.install()
	await two.activate()
	expect(await three.get("/", { mode: "navigate" })).toBe("page 3")
	b.asked.length = 0
	await three.activate()
	expect([await three.get("/", { mode: "navigate" }), b.asked, b.store.size]).toEqual(["page 3", [], 1])
})

test("the version follows the files and the headers", async () => {
	const version = async (files: Record<string, string>) => /VERSION = "(\w+)"/.exec(await serviceWorker(build(files)))![1]
	expect(await version(FIRST)).toBe(await version({ ...FIRST }))
	expect(await version(SECOND)).not.toBe(await version(FIRST))
	expect(await version({ ...FIRST, "_headers": "other" })).not.toBe(await version(FIRST))
})
