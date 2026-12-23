// What this browser keeps: one IndexedDB database, and a transaction as a promise.
import { DataError } from "../state/contract"

/**
 * kv: the account, the listing and when it was compared, and what else there is one of. kept: what came
 * from the server, JSON files as values by their path, and "book/<key>" and "cover/<key>" as Blobs.
 * tags: the server's tag of each thing in kept, by the same name. places: this browser's own, by profile
 * and book: "profile.Librera/Emma.epub". outbox: changes the server does not have, and time: this
 * browser's reading log, both by the path of their file. copies: the safety copies, by the time.
 */
const STORES = ["kv", "kept", "tags", "places", "outbox", "time", "copies"] as const
export type StoreName = typeof STORES[number]
export type Stores = Record<StoreName, IDBObjectStore>

let database: Promise<IDBDatabase> | undefined

/** A private window may have no database, or one that never answers. */
const open = () => database ??= new Promise<IDBDatabase>((resolve, reject) => {
	const timer = setTimeout(() => reject(new Error("the browser's storage does not answer")), 10_000)
	const ask = indexedDB.open("yggdrasil", 2)
	ask.onupgradeneeded = () => STORES.forEach(name => ask.result.objectStoreNames.contains(name) || ask.result.createObjectStore(name))
	ask.onerror = () => reject(ask.error)
	ask.onsuccess = () => {
		clearTimeout(timer)
		// closed by the browser, or for a newer version of the app in another tab: opened again when needed
		ask.result.onclose = ask.result.onversionchange = () => {
			ask.result.close()
			database = undefined
		}
		resolve(ask.result)
	}
}).catch(e => {
	database = undefined
	throw refusal(e)
})

const refusal = (cause: unknown) => new DataError({ kind: "space", detail: cause instanceof Error ? cause.message : undefined }, { cause })

/** One transaction. `work` must ask everything at once or from the events of its own requests. */
export async function transaction<T = void>(names: StoreName[], mode: IDBTransactionMode, work: (stores: Stores, tx: IDBTransaction) => IDBRequest<T> | void): Promise<T> {
	const db = await open()
	return new Promise<T>((resolve, reject) => {
		const tx = db.transaction(names, mode)
		const answer = work(Object.fromEntries(names.map(n => [n, tx.objectStore(n)])) as Stores, tx)
		tx.oncomplete = () => resolve(answer?.result as T)
		// without an error it was given up on purpose
		tx.onabort = () => reject(tx.error ?? new DOMException("signed out", "AbortError"))
	}).catch(e => {
		throw e.name === "AbortError" ? e : refusal(e)
	})
}

export const read = <T>(name: StoreName, key: string) => transaction<T | undefined>([name], "readonly", s => s[name].get(key))

/** All entries whose names start so, or all there are. */
export async function entries<T>(name: StoreName, start = ""): Promise<[string, T][]> {
	const range = IDBKeyRange.bound(start, start + "\uffff")
	let keys: IDBRequest<IDBValidKey[]>
	const values = await transaction<T[]>([name], "readonly", s => {
		keys = s[name].getAllKeys(range)
		return s[name].getAll(range)
	})
	return values.map((v, i) => [keys.result[i] as string, v])
}

export const empty = (stores: Stores) => Object.values(stores).forEach(store => store.clear())
export const ALL: StoreName[] = [...STORES]
export const erase = () => transaction(ALL, "readwrite", empty)
