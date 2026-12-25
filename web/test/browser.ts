// What the data side needs of a browser, in Node, and the app opened on it against the test server.
import "fake-indexeddb/auto"
import { IDBFactory } from "fake-indexeddb"
import { expect, vi } from "vitest"
import type { AppData, Login } from "../src/state/contract"
import { serve } from "./dav"

export const store = new Map<string, string>(), held = new Map<string, Promise<unknown>>()
/** The document of the tab. */
export let page: EventTarget & { hidden: boolean }
const channels: BroadcastChannel[] = []
export const define = (on: object, name: string, value: unknown) => Object.defineProperty(on, name, { value, configurable: true, writable: true })
for (const name of ["sessionStorage", "localStorage"]) define(globalThis, name, { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => store.set(k, v), removeItem: (k: string) => store.delete(k) })
/** What the app sends books with: fetch, which tells in Node no more than that all is gone. */
define(globalThis, "XMLHttpRequest", class {
	upload: { onprogress?: (e: { loaded: number }) => void } = {}
	onload?: () => void
	onerror?: () => void
	status = 0
	#to: [string, string] = ["", ""]
	#headers = new Headers()
	#stop = new AbortController()
	#got = new Headers()
	open = (method: string, url: string) => void (this.#to = [method, url])
	setRequestHeader = (name: string, value: string) => this.#headers.set(name, value)
	getAllResponseHeaders = () => [...this.#got].map(([name, value]) => `${name}: ${value}\r\n`).join("")
	abort = () => this.#stop.abort()
	async send(body: Blob) {
		const [method, url] = this.#to
		try {
			this.upload.onprogress?.({ loaded: Math.ceil(body.size / 2) })
			const answer = await fetch(url, { method, headers: this.#headers, body: await body.arrayBuffer(), signal: this.#stop.signal })
			this.status = answer.status
			this.#got = answer.headers
			this.upload.onprogress?.({ loaded: body.size })
			this.onload?.()
		} catch {
			this.onerror?.()
		}
	}
})
const Channel = BroadcastChannel
define(globalThis, "BroadcastChannel", class extends Channel {
	constructor(name: string) {
		super(name)
		channels.push(this)
	}
})
let onWindow = new EventTarget()
define(globalThis, "addEventListener", (type: string, f: (e: Event) => void) => onWindow.addEventListener(type, f))
/** An event of the window: "online", "beforeunload". Gives false when it was held up. */
export const happens = (type: string) => onWindow.dispatchEvent(new Event(type, { cancelable: true }))
define(navigator, "locks", {
	async request(name: string, { ifAvailable, mode }: LockOptions, work: (lock: unknown) => Promise<unknown>) {
		if (mode === "shared")
			return void held.set(name, work({})) // until the tab is closed
		if (held.has(name) && ifAvailable)
			return work(null)
		const mine = (held.get(name) ?? Promise.resolve()).then(() => work({})), end = mine.catch(() => {})
		held.set(name, end)
		return mine.finally(() => held.get(name) === end && held.delete(name))
	},
})

export type Server = Awaited<ReturnType<typeof serve>>
export let server: Server
export const login = (change: Partial<Login> = {}): Login => ({ url: "app.koofr.net/dav/Koofr/Yggdrasil", user: server.user, password: server.password, ...change })
/** Starts the server with these files; the app is opened with tab(). */
export async function served(tree: Record<string, string | object>) {
	server = await serve(tree)
	define(globalThis, "location", { origin: server.url })
}
const tabs: AppData[] = []
/** Opens the app anew: another tab on the same browser. */
export async function tab() {
	const { createData } = await import("../src/sync"), data = createData()
	tabs.push(data)
	return data
}
export async function signedIn(tree: Record<string, string | object>) {
	await served(tree)
	const data: AppData = await tab()
	await data.start()
	await data.connect(login(), true)
	await data.sync()
	return data
}
export const text = async (f: Blob) => f.text()
export const failure = (p: Promise<unknown>) => p.then(() => "none", e => e.problem?.kind ?? e.name)

/** Another browser: nothing kept, no tab open. */
export async function fresh() {
	// their server is gone, so what they still do ends at once; else it would reach the next server
	for (const data of tabs.splice(0)) {
		await vi.waitFor(() => expect([data.get().syncing, data.get().writing.sending]).toEqual([false, false]), 5000)
		await data.signOut(false).catch(() => {})
	}
	channels.splice(0).forEach(c => c.close())
	vi.resetModules()
	held.clear()
	store.clear()
	onWindow = new EventTarget()
	page = Object.assign(new EventTarget(), { hidden: false })
	define(globalThis, "document", page)
	define(globalThis, "indexedDB", new IDBFactory())
}
/** Ends the server; gives the methods it was asked. */
export function ended() {
	const methods = new Set(server?.log.map(x => x.method))
	server?.close()
	channels.splice(0).forEach(c => c.close())
	vi.restoreAllMocks()
	return [...methods]
}
