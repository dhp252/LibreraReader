// The data side of the app: a mirror of the phone's WebDAV folder in this browser. It only reads the
// server; what the reader does here stays here.
import { fileName } from "../core"
import { DataError, type AppData, type Login, type Problem, type Snapshot } from "../state/contract"
import type { Place } from "../types"
import { address, Dav, type Entry, type Guard } from "./dav"
import { aiOf, isSound, marksOf, newest, shape } from "./shape"
import { entries, erase, read, transaction, type Stores } from "./store"
import { front, library, profileFiles, type Listing } from "./walk"

const MINUTE = 60_000, EVERYTHING = 15 * MINUTE
/** Minutes to the next try by itself after one, two, ... failures. */
const WAITS = [1, 2, 5, 15]
/** In sessionStorage, the password of someone who does not stay signed in, after the `at` of that sign-in. A lock of this name is held by every tab of the visit. */
const VISIT = "ygg.visit"

/**
 * Who is signed in, as kept in IndexedDB. id is the address and the user name: what is kept here
 * belongs to this pair only. at is when they signed in, which tells a new sign-in from an old one.
 * password: only when they stay signed in. refused: the server said 401, so no tab sends anything
 * until they sign in again. out: they signed out, and their books wait for them.
 */
interface Account { id: string, at: number, url: string, path: string, user: string, password?: string, refused?: boolean, out?: boolean }
/** The last whole comparison, and the tag of the profile's .changed file then. */
interface Synced { at: number, marker?: string }

/** Between tabs: read IndexedDB again; a place moved in a profile; who has the password of this sign-in; here it is. */
type News = "changed" | { place: [profile: string, key: string, place: Place] } | { ask: string } | { visit: string[] }

const NOTHING: Snapshot = { state: "loading", profile: "", profiles: [], books: [], bookmarks: [], elsewhere: [], syncedAt: 0, syncing: false, downloads: {} }
const REFUSED: Problem = { kind: "login", status: 401 }

const problemOf = (e: unknown): Problem => e instanceof DataError ? e.problem : { kind: "server", detail: String(e) }
/** Not about one book: these are held in memory, the others are read when a book asks for them. */
const isList = ({ path }: Entry) => !/\/(marks|ai)\//.test(path)
const visit = () => JSON.parse(sessionStorage.getItem(VISIT) ?? "[]") as string[]
const jsonOf = async (file: Blob): Promise<unknown> => file.text().then(JSON.parse).catch(() => undefined)

class Mirror implements AppData {
	#now = NOTHING
	#hearers = new Set<() => void>()
	#news = new BroadcastChannel("yggdrasil")
	#answered?: () => void
	#account?: Account
	#dav?: Dav
	#listing?: Listing
	#synced: Synced = { at: 0 }
	/** JSON files by path, without marks/ and ai/, which are read when a book asks for them. */
	#files = new Map<string, unknown>()
	#tags = new Map<string, string>()
	#own = new Map<string, Place>()
	/** Counts what was kept, for one who was reading meanwhile. */
	#writes = 0
	/** The comparison under way, and the way to end it. */
	#run?: Promise<void>
	#cut = new AbortController()
	#timer?: ReturnType<typeof setTimeout>
	#tried = 0
	#fails = 0
	#loads = new Map<string, { stop: AbortController, done: Promise<Blob> }>()
	#lasting?: Promise<boolean>

	get = () => this.#now
	subscribe = (changed: () => void) => {
		this.#hearers.add(changed)
		return () => void this.#hearers.delete(changed)
	}
	#set(change: Partial<Snapshot>) {
		this.#now = { ...this.#now, ...change }
		this.#hearers.forEach(f => f())
	}
	/** Makes the snapshot anew from what is held in memory. */
	#publish(change: Partial<Snapshot> = {}) {
		if (!this.#account)
			return
		const { url, user } = this.#account, { profile, profiles } = this.#listing ?? NOTHING
		this.#set({
			state: "ready", account: { url, user }, profile, profiles, syncedAt: this.#synced.at, books: [], bookmarks: [], elsewhere: [],
			...this.#listing && shape(this.#listing, this.#files, this.#own, key => this.#tags.has("book/" + key)), ...change,
		})
	}
	#tell = (news: News) => this.#news.postMessage(news)

	// --- signing in and out
	async start() {
		this.#news.onmessage = e => this.#hear(e.data)
		document.addEventListener("visibilitychange", () => document.hidden || Date.now() - this.#tried < this.#wait() ? this.#plan() : void this.#compare())
		addEventListener("online", () => this.#now.problem?.kind === "offline" && void this.#compare())
		await this.#load().catch(e => this.#set({ state: "signed-out", problem: problemOf(e) }))
		await this.#compare()
	}

	async test(login: Login) {
		const dav = new Dav(address(login.url).path, login)
		const there = await front(dav, async e => jsonOf(await dav.get(e.path)))
		return { profiles: there.profiles.length, books: there.library ? (await library(dav)).books.size : 0 }
	}

	async connect(login: Login, keep: boolean) {
		const { url, path } = address(login.url), { user, password } = login, id = JSON.stringify([path, user.toLowerCase()]), at = Date.now()
		await front(new Dav(path, login), async () => undefined)
		await transaction(["kv", "kept", "tags", "places"], "readwrite", s => {
			const before = s.kv.get("account")
			before.onsuccess = () => {
				if (before.result?.id !== id)
					Object.values(s).forEach(store => store.clear())
				s.kv.put({ id, at, url, path, user, ...keep && { password } } satisfies Account, "account")
			}
		})
		sessionStorage.setItem(VISIT, JSON.stringify(keep ? [] : [String(at), password]))
		await this.#load()
		this.#tell("changed")
		await this.#run // of the sign-in before, just ended
		void this.sync()
	}

	async signOut(files: boolean) {
		const account = this.#account
		this.#end()
		if (files)
			await erase()
		else if (account)
			await this.#write(account.at, s => s.kv.put({ ...account, password: undefined, out: true }, "account"))
		await this.#load()
		this.#tell("changed")
	}

	/** Reads what this browser holds: at start, and when a tab changed it. */
	async #load(): Promise<void> {
		const account = await read<Account>("kv", "account"), password = account && !account.out ? account.password ?? await this.#visit(String(account.at)) : undefined
		if (!account || password === undefined) {
			// the visit ended with its last tab, and nothing of it stays; a tab that lives may only be slow to answer
			if (account && !account.out)
				await navigator.locks.request(VISIT, { ifAvailable: true }, alone => alone && erase())
			this.#end()
			sessionStorage.removeItem(VISIT)
			return this.#set({ ...NOTHING, state: "signed-out", account: account?.out ? { url: account.url, user: account.user } : undefined })
		}
		const writes = this.#writes, listing = await read<Listing>("kv", "listing"), profile = listing?.profile
		const [synced, tags, own, ...files] = await Promise.all([
			read<Synced>("kv", "synced"), entries<string>("tags"), entries<Place>("places", profile + "/"),
			...["Books/.covers/", ".", ...profile ? [profile + "/app-", profile + "/ai-"] : []].map(start => entries<unknown>("kept", start)),
		])
		if (writes !== this.#writes)
			return this.#load()
		if (account.at !== this.#account?.at) {
			this.#end()
			this.#dav = new Dav(account.path, { user: account.user, password }, this.#guard(account.at))
			if (!account.password)
				void navigator.locks.request(VISIT, { mode: "shared" }, () => new Promise(() => {}))
		}
		const good = !!synced && synced.at > this.#synced.at // another tab got through
		this.#account = account
		this.#listing = listing
		this.#synced = synced ?? { at: 0 }
		this.#tags = new Map(tags)
		this.#own = new Map(own.map(([name, place]) => [name.slice(profile!.length + 1), place]))
		this.#files = new Map(files.flat())
		this.#publish({ problem: account.refused ? REFUSED : good ? undefined : this.#now.problem })
		this.#plan()
	}

	/** Stops everything done for the one signed in. */
	#end() {
		this.#cut.abort()
		this.#loads.forEach(l => l.stop.abort())
		this.#loads.clear()
		clearTimeout(this.#timer)
		this.#account = this.#dav = this.#listing = undefined
		this.#fails = this.#tried = 0
		this.#set({ syncing: false, problem: undefined, downloads: {} })
	}

	/** Every request asks this first. IndexedDB, not memory: another tab may have been refused a moment ago. */
	#guard = (at: number): Guard => ({
		allowed: async () => {
			const account = await read<Account>("kv", "account")
			return account?.at === at && !account.refused && !account.out
		},
		refused: async () => {
			await this.#write(at, s => s.kv.put({ ...this.#account, refused: true }, "account"))
			await this.#load()
			this.#tell("changed")
		},
	})

	/** The password of a visit: this tab's own, or asked of another one that is open. undefined: it is over. */
	async #visit(at: string): Promise<string | undefined> {
		if (visit()[0] !== at)
			await new Promise<void>(go => {
				this.#answered = go
				this.#tell({ ask: at })
				setTimeout(go, 1000)
			})
		const [of, password] = visit()
		return of === at ? password : undefined
	}

	#hear(news: News) {
		if (news === "changed")
			void Promise.resolve(this.#run).then(() => this.#load()).catch(() => {})
		else if ("place" in news) {
			const [profile, key, place] = news.place
			if (profile === this.#listing?.profile)
				this.#moved(key, place)
		} else if ("visit" in news) {
			if (news.visit[0] < (visit()[0] ?? ""))
				return // a tab that slept answers only now, with the sign-in from before this tab's own
			sessionStorage.setItem(VISIT, JSON.stringify(news.visit))
			this.#answered?.()
		} else if (visit()[0] === news.ask)
			this.#tell({ visit: visit() })
	}

	// --- comparing with the server
	sync = () => this.#compare(true)

	async useProfile(profile: string) {
		const { at } = this.#account ?? {}, dav = this.#dav
		if (!at || !this.#listing?.profiles.includes(profile) || profile === this.#listing.profile)
			return
		this.#cut.abort()
		await this.#run
		const { signal } = this.#cut = new AbortController(), soon = AbortSignal.any([signal, AbortSignal.timeout(8000)])
		const change = async () => {
			this.#set({ syncing: true })
			// its lists first if none are here, so that the first thing shown is right; what does not come in time follows below
			if (dav && ![...this.#tags.keys()].some(path => path.startsWith(profile + "/app-")))
				await profileFiles(dav, profile, soon).then(({ files }) => this.#fetch(files.filter(isList), soon)).catch(() => {})
			if (signal.aborted) // another choice, or signed out
				return
			await this.#write(at, s => s.kv.put({ ...this.#listing!, profile }, "listing"))
			await this.#load()
			this.#tell("changed")
		}
		await (this.#run = change().finally(() => this.#run = undefined)) // a comparison waits for it
		if (!signal.aborted)
			await this.sync()
	}

	/** Time until the next try by itself. */
	#wait = () => MINUTE * (WAITS[Math.min(this.#fails, WAITS.length) - 1] ?? 1)
	/** Sets the clock for the next look at the server, as long as someone looks at the page. */
	#plan() {
		clearTimeout(this.#timer)
		if (this.#dav && !this.#run && !this.#account?.refused && !document.hidden)
			this.#timer = setTimeout(() => this.#peek(this.#dav!), this.#wait())
	}
	/** Asks only whether a device left word that something changed, unless it is time for everything. */
	async #peek(dav: Dav) {
		const whole = this.#fails > 0 || Date.now() - this.#synced.at >= EVERYTHING, profile = this.#listing?.profile
		// a failure is left to the comparison to meet again and to tell
		const word = () => dav.tag(profile + "/.changed").catch(e => problemOf(e).status === 404 ? undefined : "failed")
		if (whole || profile && await word() !== this.#synced.marker)
			void this.#compare()
		else
			this.#plan()
	}

	/** One at a time; whoever asks meanwhile joins. A person who asks does not stand back because another tab is at it. */
	#compare(asked = false): Promise<void> {
		return this.#run ??= this.#turn(asked).finally(() => {
			this.#run = undefined
			this.#plan()
		})
	}

	async #turn(asked: boolean) {
		if (!this.#dav || this.#account?.refused)
			return
		const { signal } = this.#cut = new AbortController()
		this.#tried = Date.now()
		this.#set({ syncing: true })
		try {
			await navigator.locks.request("ygg.compare", asked ? { signal } : { ifAvailable: true }, async lock => {
				if (!lock)
					return
				await this.#look(signal)
				this.#fails = 0
				this.#set({ problem: undefined })
			})
		} catch (e) {
			if (signal.aborted)
				return
			this.#cut.abort()
			this.#fails++
			this.#set({ problem: problemOf(e) })
		} finally {
			this.#set({ syncing: false })
		}
	}

	async #look(signal: AbortSignal) {
		const dav = this.#dav!, { at } = this.#account!, before = this.#listing?.profile
		const there = await front(dav, e => this.#file(e, signal), signal)
		const profile = [before, "profile.Librera", ...there.profiles].find(p => p && there.profiles.includes(p)) ?? ""
		// the marker first: what changes from here on moves it again
		const mine = profile ? await profileFiles(dav, profile, signal) : undefined
		const shelf = there.library ? await library(dav, signal) : undefined
		const files = [...mine?.files ?? [], ...shelf?.files ?? []]
		// The first list shown shall have the right order, and not the books left out. What fails here is asked for again below.
		if (!before)
			await this.#fetch((mine?.files ?? []).filter(isList), signal).catch(() => signal.throwIfAborted())
		await this.#take(at, { profile, profiles: there.profiles, books: shelf?.books ?? new Map(), covers: shelf?.covers ?? new Map() }, files)
		try {
			await this.#fetch(files, signal)
			this.#synced = { at: Date.now(), marker: mine?.marker }
			await this.#write(at, s => s.kv.put(this.#synced, "synced"))
		} finally {
			this.#publish()
			this.#tell("changed")
		}
	}

	/** The new listing takes the place of the old one, and what is gone from the server goes here too. */
	async #take(at: number, listing: Listing, files: Entry[]) {
		const { books, profile, profiles } = listing, there = new Set([...files.map(e => e.path), ...[...books.keys()].flatMap(key => ["book/" + key, "cover/" + key])])
		const stays = (name: string) => there.has(name) || name.startsWith(".") || profiles.some(p => p !== profile && name.startsWith(p + "/"))
			// an emptied library is more likely a fault than a wish: the books kept here outlive it
			|| !books.size && /^(book|cover|Books)\//.test(name)
		await this.#write(at, s => {
			s.kv.put(listing, "listing")
			for (const name of [...this.#tags.keys()].filter(name => !stays(name))) {
				s.kept.delete(name)
				s.tags.delete(name)
			}
		})
		await this.#load()
	}

	/** Gets the files that changed. One the server cannot give does not hold up the others. */
	async #fetch(files: Entry[], signal: AbortSignal) {
		const failed: unknown[] = []
		let shown = Date.now()
		await Promise.all(files.map(async e => {
			try {
				await this.#file(e, signal)
			} catch (x) {
				const { kind, status } = problemOf(x), gone = status === 404
				if (signal.aborted || !gone && (kind !== "server" || failed.push(x) > 4))
					throw x
			}
			if (Date.now() - shown > 1000 && !signal.aborted) {
				shown = Date.now()
				this.#publish()
			}
		}))
		if (failed.length)
			throw failed[0]
	}

	/** The content of a JSON file, asked of the server only when it changed. A damaged one keeps the last good copy. */
	async #file(e: Entry, signal: AbortSignal) {
		if (this.#tags.get(e.path) !== e.tag) {
			const { at } = this.#account!, got = await this.#dav!.get(e.path, { signal })
			const json = await jsonOf(got), sound = isSound(e.path, json)
			signal.throwIfAborted()
			// damaged, and of another length than listed: it is being written just now, so ask again next time
			if (sound || got.size === e.size)
				await this.#keep(at, e.path, e.tag, sound ? json : undefined)
			if (sound && isList(e))
				this.#files.set(e.path, json)
		}
		return this.#files.get(e.path)
	}

	/** Writes for the sign-in of that time only: what comes late must not land in the data of the next person. */
	#write = (at: number, work: (s: Stores) => void) => transaction(["kv", "kept", "tags"], "readwrite", (s, tx) => {
		const account = s.kv.get("account")
		account.onsuccess = () => account.result?.at === at && !account.result.out ? work(s) : tx.abort()
	})
	async #keep(at: number, name: string, tag: string, value: unknown) {
		await this.#write(at, s => {
			s.tags.put(tag, name)
			if (value !== undefined)
				s.kept.put(value, name)
		})
		this.#writes++
		this.#tags.set(name, tag)
	}

	// --- books
	async open(key: string, older = false): Promise<File> {
		const entry = this.#listing?.books.get(key), tag = this.#tags.get("book/" + key)
		const here = tag === undefined ? undefined : await read<Blob>("kept", "book/" + key)
		if (here && (!entry || entry.tag === tag))
			return new File([here], key)
		if (!entry)
			throw new DataError({ kind: "address", status: 404 })
		try {
			return new File([await (this.#loads.get(key) ?? this.#download(key, entry)).done], key)
		} catch (e) {
			if (e instanceof DataError && e.problem.kind === "server")
				void this.sync() // the listing may be out of date
			if (here && (older || (e as Error).name !== "AbortError"))
				return new File([here], key)
			throw e
		}
	}

	#download(key: string, { path, size, tag }: Entry) {
		const stop = new AbortController(), { at } = this.#account!
		let shown = 0
		const show = (share: number) => this.#set({ downloads: { ...this.#now.downloads, [key]: shown = share } })
		const get = async () => {
			const progress = (bytes: number) => size > 0 && bytes / size - shown >= 0.01 && show(Math.min(1, bytes / size))
			const blob = await this.#dav!.get(path, { signal: stop.signal, now: true, progress })
			if (size >= 0 && blob.size !== size)
				throw new DataError({ kind: "server", detail: `${blob.size} of ${size} bytes` })
			stop.signal.throwIfAborted()
			await this.#keep(at, "book/" + key, tag, blob)
			this.#tell("changed")
			return blob
		}
		const load = { stop, done: get().finally(() => this.#loads.get(key) === load && this.#loaded(key)) }
		this.#loads.set(key, load)
		show(size > 0 ? 0 : -1)
		// asks the browser not to clear all this when space gets short
		this.#lasting ??= navigator.storage?.persist?.()
		return load
	}
	#loaded(key: string) {
		const { [key]: _, ...downloads } = this.#now.downloads
		this.#loads.delete(key)
		this.#publish({ downloads })
	}

	stop(key: string) {
		this.#loads.get(key)?.stop.abort()
		this.#loaded(key)
	}

	async remove(key: string) {
		this.stop(key)
		await transaction(["kept", "tags"], "readwrite", s => {
			s.kept.delete("book/" + key)
			s.tags.delete("book/" + key)
		})
		this.#writes++
		this.#tags.delete("book/" + key)
		this.#publish()
		this.#tell("changed")
	}

	async cover(key: string): Promise<Blob | null> {
		const name = "cover/" + key, tag = this.#listing?.covers.get(key)
		const here = this.#tags.has(name) && await read<Blob>("kept", name) || null
		if (!tag || here && this.#tags.get(name) === tag)
			return here
		try {
			const { at } = this.#account!, blob = await this.#dav!.get(`Books/.covers/${key}.jpg`)
			await this.#keep(at, name, tag, blob)
			return blob
		} catch {
			return here
		}
	}

	#about = (folder: string, key: string) => read<unknown>("kept", `${this.#listing?.profile}/${folder}/${fileName(key)}`)
	marks = async (key: string) => marksOf(await this.#about("marks", key))
	ai = async (key: string) => aiOf(key, await this.#about("ai", key), this.#files.get(this.#listing?.profile + "/ai-cleared.json"))

	// --- places
	ownPlace = (key: string) => this.#own.get(key)

	async savePlace(key: string, { p, pt }: { p: number, pt: string }) {
		if (!this.#listing)
			return // signed out in another tab
		const before = newest([this.#now.books.find(b => b.key === key)?.place, this.#own.get(key)])
		const place: Place = { p, pt, t: Math.max(Date.now(), (before?.t ?? 0) + 1), dv: "Web" }
		const { profile } = this.#listing
		this.#moved(key, place)
		this.#tell({ place: [profile, key, place] })
		// commit() at once: the page may be closing, and then no event comes back to end the transaction
		await transaction(["places"], "readwrite", (s, tx) => {
			s.places.put(place, profile + "/" + key)
			tx.commit()
		})
	}
	#moved(key: string, place: Place) {
		this.#writes++
		this.#own.set(key, place)
		this.#set({ books: this.#now.books.map(b => b.key === key ? { ...b, place, recent: place.t } : b) })
	}

	async usage() {
		const books = (await entries<Blob>("kept", "book/")).reduce((sum, [, blob]) => sum + blob.size, 0)
		const { usage = 0, quota = 0 } = await navigator.storage?.estimate?.() ?? {}
		return { books, other: Math.max(0, usage - books), quota }
	}
}

export const createData = (): AppData => new Mirror()
