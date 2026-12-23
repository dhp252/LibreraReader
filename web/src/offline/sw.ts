// The service worker: keeps every file of the app, so it starts and reads without a connection.
// It never touches /dav/ (books and data are kept by src/sync), /cdn-cgi/ (where a login of Cloudflare in
// front of the app comes back to) or anything but GET on its own address.
// scripts/offline.ts turns it into dist/sw.js, with VERSION and FILES in front.
declare const VERSION: string
/** Every file by its address, with the checksum the browser compares it to. */
declare const FILES: Record<string, string>

// The types TypeScript has for this do not go together with those of a page.
interface Work extends Event { waitUntil(work: Promise<unknown>): void }
interface Asked extends Work { request: Request, respondWith(answer: Promise<Response>): void }
const worker = self as unknown as {
	addEventListener(type: "install" | "activate", then: (e: Work) => void): void
	addEventListener(type: "message", then: (e: MessageEvent) => void): void
	addEventListener(type: "fetch", then: (e: Asked) => void): void
	skipWaiting(): Promise<void>
	clients: { claim(): Promise<void> }
	registration: { installing: unknown }
}

const OURS = "yggdrasil-app-", NAME = OURS + VERSION

/** Any file that fails, or is not the one of this version, ends it: the version before stays, and the browser tries again later. */
async function install() {
	const cache = await caches.open(NAME)
	await Promise.all(Object.entries(FILES).map(async ([url, integrity]) => {
		// a name in assets/ stands for its content: the version before may have it, or a try that broke off
		const lasting = url.startsWith("/assets/"), kept = lasting ? await caches.match(url) : undefined
		await cache.put(url, kept ?? await fetch(url, { integrity, cache: lasting ? "default" : "no-cache" }))
	}))
}

async function takeOver() {
	// a still newer version may be filling its own cache just now: then the next one to take over tidies up
	for (const name of worker.registration.installing ? [] : await caches.keys())
		if (name.startsWith(OURS) && name !== NAME)
			await caches.delete(name)
	await worker.clients.claim()
}

worker.addEventListener("install", e => e.waitUntil(install()))
worker.addEventListener("activate", e => e.waitUntil(takeOver()))
worker.addEventListener("message", e => void (e.data === "take over" && worker.skipWaiting()))
worker.addEventListener("fetch", e => {
	const { method, mode, url } = e.request, { origin, pathname } = new URL(url)
	if (method !== "GET" || origin !== location.origin || /^\/(dav|cdn-cgi)\//.test(pathname))
		return
	// every address of the app is the same page
	const file = mode === "navigate" ? "/" : pathname
	if (file in FILES)
		e.respondWith(caches.open(NAME).then(c => c.match(file)).then(kept => kept ?? fetch(e.request)))
})
