// The data side of the app: a mirror of the phone's WebDAV folder in this browser, compared with it now
// and then. What the reader changes here is kept and sent by the writer.
import { fileName } from "../core"
import { DataError, type Adding, type AppData, type Clash, type Login, type Logs, type NewBook, type Problem, type Snapshot, type Waiting } from "../state/contract"
import type { AiFolder, Bookmark, Mark, Place, ReadEvent } from "../types"
import { plan } from "./adding"
import { address, Dav, type Entry, type Guard } from "./dav"
import { CLEARED, uncleared } from "./made"
import { mayDrop, partOf } from "./may"
import { aboutBook, BOOKMARKS, booksFolder, only, touched, type Change, type Json } from "./outbox"
import { aiFilesOf, aiOf, isSound, marksOf, newest, object, same, shape } from "./shape"
import { closed, FAVOURITES, NAMELESS, opened, RECENT, tagged, TAGS } from "./shelf"
import { ALL, empty, entries, erase, read, transaction, type Stores } from "./store"
import { choose, front, library, NEW, profileFiles, type Listing } from "./walk"
import { problemOf, writeAs, Writer, type Lines } from "./writer"

const MINUTE = 60_000, EVERYTHING = 15 * MINUTE
/** Minutes to the next try by itself after one, two, ... failures. */
const WAITS = [1, 2, 5, 15]
/** How long somebody may take at the login in front of the app, ms. */
const AT_DOOR = 60 * 60_000
/** In sessionStorage, of someone who does not stay signed in: the `at` of that sign-in, the password, and the keys to AI services as JSON. A lock of this name is held by every tab of the visit. */
const VISIT = "ygg.visit"

/**
 * Who is signed in, as kept in IndexedDB. id is the address and the user name: what is kept here
 * belongs to this pair only. at is when they signed in, which tells a new sign-in from an old one.
 * password: only when they stay signed in, and only then `keys`, by AI service. refused: the server said 401, so no tab sends anything
 * until they sign in again. out: they signed out, and their books and what is `waiting` wait for them.
 * door: when the last tab of a visit left for the login in front of the app.
 */
interface Account { id: string, at: number, url: string, path: string, user: string, password?: string, keys?: Keys, refused?: boolean, out?: boolean, waiting?: Waiting[], door?: number }
type Keys = Record<string, string>
/** The last whole comparison, of which profile, and the tag of its .changed file then. */
interface Synced { at: number, profile?: string, marker?: string }

/** Between tabs: read IndexedDB again; a place moved in a profile; who has the password of this sign-in; here it is, with the keys. */
type News = "changed" | { place: [profile: string, key: string, place: Place] } | { ask: string } | { visit: string[] }

const NOTHING: Snapshot = { state: "loading", profile: "", profiles: [], books: [], doubles: [], bookmarks: [], tags: [], elsewhere: [], syncedAt: 0, syncing: false, downloads: {}, changes: 0, waiting: [], writing: { on: false, sending: false }, clashes: [], log: [] }
/** Stands for the server's tag of a cover, and of what is told about a book, that this browser found in the file itself. A phone makes those for all devices. */
const OWN = "own", ABOUT = "Books/.covers/"
const DAY = 24 * 60 * MINUTE
/** A book opened again so soon is still the one read last, on every device. */
const JUST = 5 * MINUTE
const REFUSED: Problem = { kind: "login", status: 401 }

/** Work of the reader. A place, the book read last and the reading time wait after each page, and are no great loss. */
const isWork = ({ kind }: Waiting) => !["place", "recent", "time"].includes(kind)
/** Not about one book: these are held in memory, the others are read when a book asks for them. */
const isList = ({ path }: { path: string }) => !/\/(marks|ai)\//.test(path)
/** The phone's settings of its AI tools, below a profile. Keys in it are sealed and of no use here. */
const PHONE_AI = "/.shared/app-AI.json"
/** The reading logs, below a profile: stats/<device>/2026-12.jsonl. */
const STATS = "/stats/", LOG = /\/[^/]+\/\d{4}-\d\d\.jsonl$/
/** Written by the phone that cleared the statistics: the time of that. */
const CLEARED_AT = STATS + "cleared.txt"
/** The settings of the phone's screens, of which only the goal is kept here, under the other name. */
const PHONE = "/.shared/app-State.json", GOAL = STATS + "goal"
/** Stands for a book in the file of the AI tools that is about all of them. */
const LIBRARY = "@library"
/** A hundred-thousandth of a page is far below a pixel; the phone rounds alike. */
const round = (n: number) => Math.round(n * 1e5) / 1e5
/** A mark as its file has it, without its name and its times. The phone holds the width of the ink in 32 bits: any other would seem changed there. */
const entry = ({ id: _, t: _t, ct: _ct, ...mark }: Mark): Json => ({
	...mark, note: mark.note?.trim() ? mark.note : undefined, pdf: mark.pdf?.map(x => ({ ...x, r: x.r.map(round) })), ink: mark.ink?.map(x => ({ ...x, w: Math.fround(x.w), p: x.p.map(round) })),
})
/** What of an entry is otherwise than it was: only that is written. */
const different = (now: Json, before: Json): Json => Object.fromEntries(Object.entries(now).filter(([n, v]) => !same(v, before[n])))
const visit = () => JSON.parse(sessionStorage.getItem(VISIT) ?? "[]") as string[]
const keysOf = (visit: string[]) => object(JSON.parse(visit[2] ?? "{}")) as Keys
const text = (v: unknown) => typeof v === "string" ? v : ""
const jsonOf = async (file: Blob): Promise<unknown> => file.text().then(JSON.parse).catch(() => undefined)

class Mirror implements AppData {
	#now = NOTHING
	#hearers = new Set<() => void>()
	#news = new BroadcastChannel("yggdrasil")
	#answered?: () => void
	#account?: Account
	#keys: Keys = {}
	/** Of one who is not signed in: what waits, as a file has it. */
	#unsent?: object
	#dav?: Dav
	#listing?: Listing
	#synced: Synced = { at: 0 }
	/** JSON files by path, the lists. */
	#files = new Map<string, unknown>()
	#tags = new Map<string, string>()
	/** Counts what was kept, for one who was reading meanwhile. */
	#writes = 0
	/** Files fetched since the last comparison began. */
	#got = 0
	/** On the way to the login in front of the app. */
	#leaves = false
	#writer = new Writer({
		dav: () => this.#account?.refused ? undefined : this.#dav,
		at: () => this.#account?.at,
		id: () => this.#account?.id,
		profile: () => this.#listing?.profile,
		profiles: () => this.#listing?.profiles ?? [],
		compared: age => this.#synced.at > 0 && (!age || Date.now() - this.#synced.at < age && this.#synced.profile === this.#listing?.profile),
		show: all => all ? this.#changed() : this.#account && this.#set(this.#writer.state()), // signed out, what waits was said already
		kept: (path, tag, json) => {
			this.#writes++
			if (tag)
				this.#tags.set(path, tag)
			else
				this.#tags.delete(path)
			if (path.startsWith(this.#listing?.profile + "/") && isList({ path }))
				this.#files.set(path, json)
		},
		word: async (profile, before, after) => {
			// ours is no news here, but one left since the last comparison still is
			if (profile !== this.#listing?.profile || before !== this.#synced.marker)
				return
			this.#synced = { ...this.#synced, marker: after }
			await this.#write(this.#account!.at, s => s.kv.put(this.#synced, "synced"))
		},
	})
	/** The comparison under way, and the way to end it. */
	#run?: Promise<void>
	#cut = new AbortController()
	#timer?: ReturnType<typeof setTimeout>
	#tried = 0
	#fails = 0
	#loads = new Map<string, { stop: AbortController, done: Promise<Blob> }>()
	#lasting?: Promise<boolean>
	/** Ends the sending of new books. */
	#adds?: AbortController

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
		const { url, user, password } = this.#account, { profile, profiles } = this.#listing ?? NOTHING, files = new Map(this.#files)
		for (const path of [BOOKMARKS, FAVOURITES, RECENT, TAGS].map(name => profile + name))
			files.set(path, closed(path, this.#held(path), files.get(path)))
		this.#set({
			state: "ready", account: { url, user, kept: !!password, keys: Object.keys(this.#keys) }, profile, profiles, syncedAt: this.#synced.at, books: [], doubles: [], bookmarks: [], tags: [], elsewhere: [], ...this.#writer.state(),
			...this.#listing && shape({ ...this.#listing, covers: this.#covers() }, files, key => this.#due(key), key => this.#tags.has("book/" + key), this.time()), ...change,
		})
	}
	/** The covers on the server, and those found here. */
	#covers = () => new Map([...[...this.#tags].flatMap(([name, tag]): [string, string][] => tag === OWN && name.startsWith("cover/") ? [[name.slice("cover/".length), tag]] : []), ...this.#listing?.covers ?? []])
	/** Shows what was changed in this tab, and lets the others read it. */
	#changed() {
		this.#publish({ changes: this.#now.changes + 1 })
		this.#tell("changed")
	}
	#tell = (news: News) => this.#news.postMessage(news)

	// --- signing in and out
	async start() {
		this.#news.onmessage = e => this.#hear(e.data)
		document.addEventListener("visibilitychange", () => {
			if (document.hidden)
				this.#writer.leave()
			if (document.hidden || Date.now() - this.#tried < this.#wait())
				this.#plan()
			else
				void this.#compare()
		})
		addEventListener("online", () => {
			if (this.#now.problem?.kind === "offline")
				void this.#compare()
			void this.#writer.send(true)
		})
		addEventListener("pagehide", () => this.#tell("changed")) // the last change is written down, but this tab may not live to say so
		// the password would be gone with the last tab, and what waits could not go before the next sign-in
		addEventListener("beforeunload", e => !this.#leaves && (this.#adds || this.#account && !this.#account.password && this.#now.waiting.some(w => this.#now.writing.on || isWork(w))) && e.preventDefault())
		await this.#load().catch(e => this.#set({ state: "signed-out", problem: problemOf(e) }))
		await this.#atDoor() // it is back
		await this.#compare()
	}

	leaving() {
		this.#leaves = true
		setTimeout(() => this.#leaves = false, 1000) // it may not come to it
		if (!this.#account?.password)
			void this.#atDoor(Date.now())
	}
	/** Notes in IndexedDB, for another tab, since when this visit is at the login in front, or that it is not. */
	async #atDoor(door?: number) {
		const account = this.#account
		if (account && account.door !== door)
			await this.#write(account.at, s => s.kv.put({ ...account, door }, "account")).then(() => this.#account === account && (this.#account = { ...account, door }), () => {})
	}

	async test(login: Login) {
		const dav = new Dav(address(login.url).path, login)
		const there = await front(dav, async e => jsonOf(await dav.get(e.path)))
		return { profiles: there.profiles.length, books: there.library ? (await library(dav)).books.size : 0 }
	}

	async connect(login: Login, keep: boolean) {
		const { url, path } = address(login.url), { user, password } = login, id = JSON.stringify([path, user.toLowerCase()]), at = Date.now()
		const keys = this.#account?.id === id ? this.#keys : {} // the name or the password was typed anew
		await front(new Dav(path, login), async () => undefined)
		await transaction(ALL, "readwrite", s => {
			const before = s.kv.get("account")
			before.onsuccess = () => {
				if (before.result?.id !== id)
					empty(s)
				s.kv.put({ id, at, url, path, user, ...keep && { password, keys } } satisfies Account, "account")
			}
		})
		sessionStorage.setItem(VISIT, JSON.stringify(keep ? [] : [String(at), password, JSON.stringify(keys)]))
		await this.#load()
		this.#tell("changed")
		await this.#run // of the sign-in before, just ended
		void this.sync()
	}

	async signOut(files: boolean) {
		const account = this.#account, { waiting } = this.#now
		this.#end()
		if (files)
			await erase()
		else if (account)
			await this.#write(account.at, s => s.kv.put({ ...account, password: undefined, keys: undefined, out: true, waiting }, "account"))
		await this.#load()
		this.#tell("changed")
	}

	/** Reads what this browser holds: at start, and when a tab changed it. */
	async #load(): Promise<void> {
		const account = await read<Account>("kv", "account")
		const password = account && !account.out ? account.password ?? await this.#visit(String(account.at)) : undefined
		if (!account || password === undefined) {
			const before = this.#account
			if (!account || !(+visit()[0] > account.at)) // a newer one is of somebody who signs in here just now
				sessionStorage.removeItem(VISIT)
			// the visit ended with its last tab; one that lives may only be slow to answer, or asleep, and what waits there would go with another sign-in all the same
			const left = account && await navigator.locks.request(VISIT, { ifAvailable: true }, alone => alone && !account.out && !(Date.now() - (account.door ?? 0) < AT_DOOR) ? this.#over(account) : this.#left(account))
			if (this.#account !== before)
				return // somebody signed in here meanwhile
			this.#end()
			this.#unsent = left?.unsent
			return this.#set({ ...NOTHING, state: "signed-out", account: undefined, ...left && {
				account: { url: account!.url, user: account!.user, kept: false, keys: [] }, waiting: account!.waiting ?? left.waiting, clashes: left.clashes, // an earlier version did not note what waits
			} })
		}
		const writes = this.#writes, listing = await read<Listing>("kv", "listing"), profile = listing?.profile
		const [synced, tags, ...files] = await Promise.all([
			read<Synced>("kv", "synced"), entries<string>("tags"),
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
		this.#keys = account.password ? account.keys ?? {} : keysOf(visit())
		this.#listing = listing
		this.#synced = synced ?? { at: 0 }
		this.#tags = new Map(tags)
		this.#files = new Map(files.flat())
		await this.#writer.refresh()
		this.#publish({ changes: this.#now.changes + 1, problem: account.refused ? REFUSED : good ? undefined : this.#now.problem })
		if (good)
			this.#there()
		this.#plan()
	}

	/** What waits for one who is not signed in. Read by a writer of its own, as somebody may be signing in just now. */
	async #left({ at, id }: Account) {
		const listing = await read<Listing>("kv", "listing"), { profile, profiles } = listing ?? NOTHING
		const writer = new Writer({
			dav: () => undefined, at: () => at, id: () => id, profile: () => profile, profiles: () => profiles,
			compared: () => false, show: () => {}, kept: () => {}, word: async () => {},
		})
		await writer.refresh()
		const left = { ...writer.state(), unsent: writer.unsent(), profile, profiles, sent: [...writer.places].filter(([, p]) => !p.due) }
		writer.end()
		return left
	}

	/**
	 * A visit is over. Marks and bookmarks that were not sent wait as after signing out, with the entries they
	 * go out from, and places and reading time beside them; so do notes with two texts, as the one that lost
	 * is nowhere else. They are given then.
	 * Nothing else of it stays.
	 */
	async #over(account: Account) {
		const left = await this.#left(account), { waiting, clashes, profile, profiles, sent } = left
		if (!waiting.some(isWork) && !clashes.length)
			return void await erase()
		const needed = await Promise.all((await entries<Change>("outbox")).map(async ([path, c]) => [path, closed(path, only(opened(path, await read("kept", path)), touched(c)))] as const))
		await writeAs(account.at, ["kept", "tags", "places", "copies"], s => {
			s.kv.put({ ...account, out: true, waiting } satisfies Account, "account")
			s.kv.put({ profile, profiles, books: new Map(), covers: new Map() } satisfies Listing, "listing")
			for (const name of ["synced", "log"])
				s.kv.delete(name)
			for (const store of [s.kept, s.tags, s.copies])
				store.clear()
			needed.forEach(([path, json]) => s.kept.put(json, path))
			sent.forEach(([name]) => s.places.delete(name))
		})
		this.#tell("changed") // a tab opened together with this one found the visit neither alive nor over
		return left
	}

	/** Stops everything done for the one signed in. */
	#end() {
		this.#cut.abort()
		this.#adds?.abort()
		this.#loads.forEach(l => l.stop.abort())
		this.#loads.clear()
		clearTimeout(this.#timer)
		this.#writer.end()
		this.#account = this.#dav = this.#listing = undefined
		this.#keys = {}
		this.#fails = this.#tried = 0
		this.#set({ syncing: false, problem: undefined, downloads: {}, adding: undefined })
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
			this.#writer.heard(profile + "/" + key, { ...place, due: true })
			if (profile === this.#listing?.profile)
				this.#moved(key, place)
		} else if ("visit" in news) {
			if (news.visit[0] < (visit()[0] ?? ""))
				return // a tab that slept answers only now, with the sign-in from before this tab's own
			sessionStorage.setItem(VISIT, JSON.stringify(news.visit))
			this.#answered?.()
			if (this.#account && !this.#account.password && String(this.#account.at) === news.visit[0]) {
				this.#keys = keysOf(news.visit)
				this.#publish()
			}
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
		// while this browser sends, the word may be its own
		if (whole || profile && await word() !== this.#synced.marker && !this.#now.writing.sending)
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
				this.#set({ problem: undefined })
				this.#there(true)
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

	/** The server answered, here or in another tab: what could not be sent need not wait longer. The first try waits for a comparison made `here`. */
	#there(here = false) {
		this.#fails = 0
		const { problem, trying, sending } = this.#now.writing, { kind, status = 0 } = problem ?? {}
		if (here && trying && !problem && !sending || kind === "offline" || kind === "door" || kind === "locked" || kind === "server" && status >= 500 || kind === "noProfile" && this.#now.profiles.length)
			void this.#writer.send(true)
	}

	async #look(signal: AbortSignal) {
		const dav = this.#dav!, { at } = this.#account!, before = this.#listing?.profile, tags = new Map(this.#tags)
		this.#got = 0
		const there = await front(dav, e => this.#file(e, signal), signal)
		const { profiles } = there, profile = choose(profiles, before), first = !this.#listing?.profiles.length
		// the marker first: what changes from here on moves it again
		const mine = profiles.length ? await profileFiles(dav, profile, signal) : undefined
		const shelf = there.library ? await library(dav, signal) : undefined
		const files = [...mine?.files ?? [], ...shelf?.files ?? []]
		// The first list shown shall have the right order, and not the books left out. What fails here is asked for again below.
		if (!before)
			await this.#fetch((mine?.files ?? []).filter(isList), signal).catch(() => signal.throwIfAborted())
		// what waited for a phone goes to the profile that is shown now; an earlier version had no name for it
		for (const none of ["", ...first || !there.deleted.includes(NEW) ? [NEW] : []])
			if (none !== profile && !profiles.includes(none))
				await this.#writer.move(none, profile)
		await this.#take(at, { profile, profiles, books: shelf?.books ?? new Map(), doubles: shelf?.doubles, covers: shelf?.covers ?? new Map() }, files, tags)
		try {
			await this.#fetch(files, signal)
			this.#synced = { at: Date.now(), profile, marker: mine?.marker }
			await this.#write(at, s => s.kv.put(this.#synced, "synced"))
			if (this.#got)
				await this.#writer.note({ sent: 0, got: this.#got })
		} finally {
			if (!signal.aborted)
				await this.#writer.refresh() // a note with two texts may say something else now
			this.#changed()
		}
	}

	/**
	 * The new listing takes the place of the old one, and what is gone from the server goes here too.
	 * `before` are the tags of when it was asked: what was sent since is not in it yet.
	 */
	async #take(at: number, listing: Listing, files: Entry[], before: Map<string, string>) {
		const { books, profile, profiles } = listing, there = new Set([...files.map(e => e.path), ...[...books.keys()].flatMap(key => ["book/" + key, "cover/" + key])])
		const stays = (name: string) => there.has(name) || name.startsWith(".") || profiles.some(p => p !== profile && name.startsWith(p + "/"))
			// an emptied library is more likely a fault than a wish: the books kept here outlive it
			|| !books.size && /^(book|cover|Books)\//.test(name)
			|| name.startsWith(profile + STATS) // getLogs sees to them
			|| this.#tags.get(name) === OWN && books.has(name.slice(ABOUT.length, -".json".length))
		await this.#write(at, s => {
			s.kv.put(listing, "listing")
			for (const name of [...this.#tags].filter(([name, tag]) => before.get(name) === tag && !stays(name)).map(([name]) => name)) {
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
			const { at } = this.#account!, before = this.#tags.get(e.path), got = await this.#dav!.get(e.path, { signal })
			const json = await jsonOf(got), sound = isSound(e.path, json), known = await read<unknown>("kept", e.path)
			signal.throwIfAborted()
			// damaged, and of another length than listed: it is being written just now, so ask again next time
			const kept = (sound || got.size === e.size) && await this.#keep(at, e.path, e.tag, sound ? json : undefined, before)
			if (!sound || known === undefined || !same(json, known)) // else it is what was sent from here: Koofr has another tag for it
				this.#got++
			if (kept && sound && isList(e))
				this.#files.set(e.path, json)
		}
		return this.#files.get(e.path)
	}

	#write = (at: number, work: (s: Stores) => void) => writeAs(at, ["kept", "tags"], work)
	/** Keeps what was fetched, unless its tag here is no longer `before`: then it was sent from here meanwhile, and this is the older one. */
	async #keep(at: number, name: string, tag: string, value: unknown, before = this.#tags.get(name)): Promise<boolean> {
		let kept = false
		await this.#write(at, s => {
			const now = s.tags.get(name)
			now.onsuccess = () => {
				if (!(kept = now.result === before))
					return
				s.tags.put(tag, name)
				if (value !== undefined)
					s.kept.put(value, name)
			}
		})
		if (kept) {
			this.#writes++
			this.#tags.set(name, tag)
		}
		return kept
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

	// --- new books
	async pick(files: File[], folder: string) {
		const dav = this.#dav!, missing = (e: unknown) => {
			if (problemOf(e).status !== 404)
				throw e
		}
		// not there may be Books itself, or one of its folders that went away meanwhile
		const { books, doubles } = await library(dav).catch(missing) ?? (await dav.list("Books").catch(missing) ? await library(dav) : { books: new Map<string, Entry>(), doubles: [] })
		const there = [...doubles, ...books.values()]
		return { ...plan(files, there, folder), names: there.map(e => e.name) }
	}

	async add(books: NewBook[]) {
		const dav = this.#dav, { at } = this.#account ?? {}, stop = new AbortController(), left: File[] = [], done: string[] = []
		let problem: Problem | undefined
		if (!dav || !at || this.#adds || !books.length)
			return done
		this.#adds = stop
		const show = (now?: Adding["now"]) => this.#account?.at === at && this.#set({ adding: { total: books.length, done: done.length, now, left, problem } })
		for (const [i, book] of books.entries()) {
			const name = book.path.replace(/^.*\//, "")
			let shown = 0
			show({ name, share: 0 })
			try {
				if (!i)
					await this.#ready(dav)
				await this.#up(dav, at, name, book, stop.signal, share => (share === 1 || share - shown >= 0.01) && show({ name, share: shown = share }))
				done.push(name)
			} catch (e) {
				left.push(book.file)
				problem = problemOf(e)
				if (!stop.signal.aborted && ["server", "big", "taken", "file"].includes(problem.kind) && problem.status !== 403)
					continue // the next one may do
				left.push(...books.slice(i + 1).map(b => b.file))
				break
			}
		}
		this.#adds = undefined
		if (this.#account?.at !== at)
			return done // signed out meanwhile
		this.#set({ adding: undefined })
		if (left.length && !stop.signal.aborted)
			show()
		if (done.length) {
			const { profile, profiles } = this.#listing!
			if (profiles.includes(profile))
				await this.#writer.word(dav, at, profile).catch(() => {}) // the other devices find them all the same, later
			await this.#run // it may have begun before they were there
			void this.sync()
		}
		return done
	}
	hides = (key: string) => !!this.#listing?.books.has(key) && !this.#now.books.some(b => b.key === key)
	stopAdding() {
		if (this.#adds)
			this.#adds.abort()
		else
			this.#set({ adding: undefined })
	}

	/** Makes the folder Books if there is none, and takes away what an earlier try left half way, once no tab can be at it any more. */
	async #ready(dav: Dav) {
		const old = await dav.list("Books").catch(async e => {
			if (problemOf(e).status !== 404)
				throw e
			await dav.folder("Books")
			return []
		})
		for (const { path } of old.filter(e => mayDrop(e.path) && e.modified < this.time() - DAY))
			await dav.drop(path).catch(() => {})
	}

	/** Under a hidden name first, so that no device ever finds half a book. */
	async #up(dav: Dav, at: number, key: string, { file, path, over }: NewBook, signal: AbortSignal, progress: (share: number) => void) {
		const part = partOf([...crypto.getRandomValues(new Uint8Array(8))].map(b => b.toString(16).padStart(2, "0")).join("")), to = "Books/" + path
		try {
			await dav.send(part, file, { signal, progress: bytes => progress(Math.min(1, bytes / file.size)) }).catch(async e => {
				// a browser has the same word for no connection and for a file that is not on the disk any more as it was
				throw await file.slice(0, 1).arrayBuffer().then(() => e, () => new DataError({ kind: "file" }))
			})
			const { size } = await dav.stat(part) ?? {}
			if (size !== file.size && size !== -1)
				throw new DataError({ kind: "server", detail: `${size ?? 0} of ${file.size} bytes` })
			signal.throwIfAborted()
			// the server may not mind "Overwrite: F", as Koofr does not mind such conditions elsewhere
			if ((await dav.stat(to))?.tag !== over)
				throw new DataError({ kind: "taken" })
			await dav.move(part, to, !!over).catch(async e => {
				if (problemOf(e).status === 412)
					throw new DataError({ kind: "taken" })
				// perhaps only the answer did not get here
				if (await dav.stat(part).catch(() => true) || (await dav.stat(to))?.size !== size)
					throw e
			})
		} catch (e) {
			void dav.drop(part).catch(() => {})
			throw e
		}
		// It is there. What follows only saves the reader from waiting for the next comparison, and from getting the book again.
		const e = await dav.stat(to).catch(() => undefined), listing = this.#listing
		if (!e || !listing || this.#account?.at !== at)
			return
		await this.#keep(at, "book/" + key, e.tag, file).catch(() => {}) // no room here
		this.#listing = { ...listing, books: new Map(listing.books).set(key, e) }
		await this.#write(at, s => s.kv.put(this.#listing, "listing")).catch(() => {})
		this.#publish()
		this.#tell("changed")
		this.#found = this.#found.then(() => this.#find(at, key, file)).catch(() => {})
	}
	/** One book after the other: each may take the page engine's memory. */
	#found: Promise<unknown> = Promise.resolve()
	/** Its cover and title, out of the file itself, until a phone has put its own there for all devices. Those of the file that had this name before go first. */
	async #find(at: number, key: string, file: File) {
		if (this.#account?.at !== at)
			return
		const old = ["cover/" + key, ABOUT + key + ".json"].filter(name => this.#tags.get(name) === OWN)
		if (old.length) {
			await this.#write(at, s => old.forEach(name => [s.kept, s.tags].forEach(store => store.delete(name))))
			this.#writes++
			for (const name of old) {
				this.#tags.delete(name)
				this.#files.delete(name)
			}
			this.#publish()
		}
		const { describe } = await import("../engine/describe"), { cover, about } = await describe(file, key)
		if (this.#account?.at !== at || this.#listing?.covers.has(key))
			return
		if (cover)
			await this.#keep(at, "cover/" + key, OWN, cover)
		const path = ABOUT + key + ".json"
		if ([undefined, OWN].includes(this.#tags.get(path)) && await this.#keep(at, path, OWN, about))
			this.#files.set(path, about)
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

	#marksOf = (key: string, profile = this.#listing?.profile) => aboutBook(profile, "marks", key)
	marks = async (key: string) => marksOf(this.#writer.over(this.#marksOf(key), await read("kept", this.#marksOf(key))))
	/** With what was made here; undefined when nothing is left of it. */
	async #aiFile(key: string, folder: AiFolder | "ai/map") {
		const path = aboutBook(this.#listing?.profile, folder, key), file = this.#writer.over(path, uncleared(path, object(await read("kept", path)), this.#cleared()))
		return Object.keys(file).length ? file : undefined
	}
	/** The entries of a list held in memory, with what was changed here. */
	#held = (path: string) => this.#writer.over(path, this.#files.get(path))
	#cleared = () => this.#held(this.#listing?.profile + CLEARED)
	ai = async (key: string) => aiOf(key, await this.#aiFile(key, "ai"), this.#cleared())
	aiFiles = async (key: string) => {
		const [ai, assist, study, map] = await Promise.all([this.#aiFile(key, "ai"), this.#aiFile(key, "ai/assist"), this.#aiFile(key, "ai/study"), this.#aiFile(key, "ai/map")])
		return aiFilesOf(key, { ai, assist, study, map }, this.#cleared())
	}
	aiKey = (service: string): string | undefined => this.#keys[service]
	async setKey(service: string, key: string) {
		const account = this.#account, keys = { ...this.#keys }
		if (!account)
			return
		if (key.trim())
			keys[service] = key.trim()
		else
			delete keys[service]
		if (account.password)
			await this.#write(account.at, s => s.kv.put({ ...account, keys }, "account"))
		else
			sessionStorage.setItem(VISIT, JSON.stringify([...visit().slice(0, 2), JSON.stringify(keys)]))
		if (this.#account !== account)
			return // signed out meanwhile
		this.#account = account.password ? { ...account, keys } : account
		this.#keys = keys
		this.#publish()
		this.#tell(account.password ? "changed" : { visit: visit() })
	}
	/** What the phones share of their settings: read when it is asked for, and never written. */
	phoneAi = async () => object(await this.#dav?.get(this.#listing?.profile + PHONE_AI).then(jsonOf).catch(() => undefined)) as Record<string, unknown>
	saveAi = (key: string, folder: AiFolder, name: string, made?: object, profile = this.#listing?.profile) =>
		this.#writer.edit(aboutBook(profile, folder, key), name, { set: { ...made ?? { del: true }, t: this.time() } }, key)
	async clearAi(key?: string, profile = this.#listing?.profile) {
		const t = this.time()
		await this.#writer.edit(profile + CLEARED, key ? fileName(key) : "*", { set: { t } }, key)
		if (!key)
			return
		// what the list for all books says of this one only repeats what was cleared
		const [path, name] = [aboutBook(profile, "ai/assist", LIBRARY), "review:index:" + key], lines = this.#writer.over(path, await read("kept", path))
		for (const [line, item] of Object.entries(lines).map(([line, item]) => [line, object(item)] as const))
			if (!item.del && (line === name || line.startsWith("use:index:") && item.book === key))
				await this.saveAi(LIBRARY, "ai/assist", line, undefined, profile)
	}

	// --- places
	/** Now, by the server's clock where this one is wrong: a day off, the places of all other devices would not count. */
	time = () => Date.now() + (this.#dav?.off ?? 0)
	#own = (key: string) => this.#writer.places.get(this.#listing?.profile + "/" + key)
	/** What the server took is in its list; until then it counts from here. */
	#due(key: string) {
		const own = this.#own(key)
		return own?.due && own
	}
	ownPlace(key: string): Place | undefined {
		const { due: _, ...place } = this.#own(key) ?? {}
		return "t" in place ? place : undefined
	}

	async savePlace(key: string, { p, pt }: { p: number, pt: string }) {
		if (!this.#listing)
			return // signed out in another tab
		const before = newest([this.#now.books.find(b => b.key === key)?.place, this.#own(key)], this.time())
		const place: Place = { p, pt, t: Math.max(this.time(), (before?.t ?? 0) + 1), dv: "Web" }
		const { profile } = this.#listing
		const kept = this.#writer.place(profile + "/" + key, place)
		this.#moved(key, place)
		this.#tell({ place: [profile, key, place] })
		await kept
	}
	#moved(key: string, place: Place) {
		this.#set({ books: this.#now.books.map(b => b.key === key ? { ...b, place, recent: place.t } : b), ...this.#writer.state() })
	}

	// --- marks and bookmarks
	/** The entry as the phone writes it; what a newer phone added to it stays. */
	async saveMark(key: string, mark: Mark, was?: Mark, profile?: string) {
		const t = this.time(), { id } = mark, now = entry(mark), set = was ? different(now, entry(was)) : now
		await this.#writer.edit(this.#marksOf(key, profile), id, { once: { ...now, ct: mark.ct || t }, set: { ...set, t }, was: was?.note ?? "" }, key)
	}
	removeMark = (key: string, id: string, was?: Mark, profile?: string) => this.#writer.edit(this.#marksOf(key, profile), id, { was: was && (was.note ?? "") }, key)

	/** Where a phone has a book, as its lists write it. */
	#pathOf(book: string, profile?: string) {
		const books = this.#listing?.books ?? new Map<string, Entry>(), below = (e: Entry) => e.path.slice("Books/".length), entry = books.get(book)
		return booksFolder(name => this.#files.get(`${profile}/${name}`), new Set([...books.values()].map(below))) + (entry ? below(entry) : book)
	}
	/** Whether a phone means the book where it is now. It may have been moved since the phone wrote the path. */
	#isAt = (book: string, path: unknown) => String(path).normalize().endsWith("/" + (this.#listing?.books.get(book)?.path ?? book).normalize())
	saveBookmark({ t, book, path, text, pt, p, floating }: Bookmark, was?: Bookmark, profile = this.#listing?.profile) {
		const now = { text, pt, p, isF: floating }, set = was ? different(now, { ...was, isF: was.floating }) : now
		path ??= this.#pathOf(book, profile)
		return this.#writer.edit(profile + BOOKMARKS, String(t), { once: { ...now, path, t }, set, was: was?.text ?? "" })
	}
	removeBookmark = (t: number, was?: Bookmark, profile = this.#listing?.profile) => this.#writer.edit(profile + BOOKMARKS, String(t), { was: was?.text })

	// --- the lists about the library
	setFavourite = (key: string, on: boolean, profile = this.#listing?.profile) =>
		this.#writer.edit(profile + FAVOURITES, key, on ? { once: { ...NAMELESS, path: this.#pathOf(key, profile), time: this.time() }, set: {} } : {})
	/** The phone takes a tag only for a path that is letter by letter its own, and here not a short one: that of another tag of the book, if there is one. */
	setTag(key: string, tag: string, on: boolean, profile = this.#listing?.profile) {
		const path = profile + TAGS, known = Object.entries(this.#held(path)).flatMap(([name, entry]) => name.endsWith("/" + key) ? object(entry).paths : []).filter(p => this.#isAt(key, p))
		const paths = known.length ? [...new Set(known)] : [this.#pathOf(key, profile).replace("internal-storage:", "/storage/emulated/0")]
		return this.#writer.edit(path, tagged(tag, key), on ? { once: { paths }, set: {} } : {})
	}
	async opened(key: string, profile = this.#listing?.profile) {
		const path = profile + RECENT, rows = this.#held(path), time = (row: unknown) => Number(object(row).time) || 0, [last] = Object.entries(rows).sort(([, a], [, b]) => time(b) - time(a))
		// later it is said again: another device may have opened another one, which is not known here yet
		if ((last?.[0] !== key || time(last[1]) < this.time() - JUST) && this.#listing?.books.has(key)) {
			const { path: at } = object(rows[key])
			await this.#writer.edit(path, key, { once: NAMELESS, set: { path: this.#isAt(key, at) ? at : this.#pathOf(key, profile), time: this.time() } })
		}
	}
	async forget(key: string, profile = this.#listing?.profile) {
		const path = profile + RECENT, row = object(this.#held(path)[key])
		await this.#writer.edit(path, key)
		return () => this.#writer.edit(path, key, { once: row, set: {} })
	}

	async saveEvents(events: ReadEvent[]) {
		if (this.#listing)
			await this.#writer.events(this.#listing.profile, events)
	}

	// --- the statistics
	async logs(): Promise<Logs> {
		const start = this.#listing?.profile + STATS
		const waiting = (await entries<Lines>("time")).filter(([, l]) => l.path.startsWith(start)) // before the files: what goes meanwhile is in both then
		const [files, mine = ""] = await Promise.all([entries<unknown>("kept", start), read<string>("kv", "device")]), kept = new Map(files), devices = new Map<string, string>()
		for (const path of [...new Set([...kept.keys(), ...waiting.map(([, l]) => l.path)])].filter(path => LOG.test(path)).sort()) {
			const [device] = path.slice(start.length).split("/"), there = text(kept.get(path)), known = new Set(waiting.length ? there.split("\n") : [])
			const more = waiting.flatMap(([, l]) => l.path === path ? l.text.split("\n") : []).filter(line => line && !known.has(line))
			// a line that is only half there counts when all of it is
			devices.set(device, (devices.get(device) ?? "") + there.slice(0, there.lastIndexOf("\n") + 1) + more.map(line => line + "\n").join(""))
		}
		return { devices, mine, cleared: Number(kept.get(this.#listing?.profile + CLEARED_AT)) || 0, goal: Number(kept.get(this.#listing?.profile + GOAL)) || 0 }
	}
	async getLogs() {
		const dav = this.#dav, { at } = this.#account ?? {}, profile = this.#listing?.profile, start = profile + STATS
		if (!dav || !at || !profile)
			return
		const tags = new Map(await entries<string>("tags", start)) // before the lists: a log of this browser can be sent meanwhile
		const orNone = async <T>(answer: Promise<T>): Promise<T | undefined> => answer.catch(e => {
			if (problemOf(e).status !== 404)
				throw e
			return undefined
		})
		const top = await orNone(dav.list(start.slice(0, -1))) ?? [], inside = await Promise.all(top.filter(e => e.dir).map(e => orNone(dav.list(e.path))))
		const there = [...top, ...inside.flatMap(list => list ?? [])].filter(e => e.path === profile + CLEARED_AT || LOG.test(e.path)), paths = new Set(there.map(e => e.path))
		const gone = [...tags.keys()].filter(path => !paths.has(path))
		if (gone.length) {
			await this.#write(at, s => gone.forEach(path => [s.kept, s.tags].forEach(store => store.delete(path))))
			gone.forEach(path => this.#tags.delete(path))
		}
		const goal = async () => {
			const phone = await orNone(dav.get(profile + PHONE)), minutes = Math.round(Number(object(phone && await jsonOf(phone)).readingGoalMinutes)) || 0
			await this.#write(at, s => s.kept.put(Math.min(DAY / MINUTE, Math.max(0, minutes)), profile + GOAL))
		}
		const log = async ({ path, tag, size }: Entry) => {
			const file = await dav.get(path), text = await file.text()
			// longer than in the list: written on meanwhile, or a page of something in between
			if (file.size !== size && size >= 0 && !(file.size > size && /^([{\d]|$)/.test(text)))
				throw new DataError({ kind: "server", detail: `${file.size} of ${size} bytes` })
			await this.#keep(at, path, tag, text, tags.get(path))
		}
		// one that does not come does not hold up the others
		const got = await Promise.allSettled([goal(), ...there.filter(e => tags.get(e.path) !== e.tag).map(log)])
		const failed = got.find(x => x.status === "rejected")
		if (failed)
			throw failed.reason
	}

	// --- writing to the server
	async setWriting(on: boolean, sure = false) {
		await this.#writer.allow(on, sure)
		if (!on)
			return
		await this.sync() // the safety copy shall be of today
		await (this.#writer.run ?? this.#writer.send(true)) // it begins by itself when the server answered
	}
	async send() {
		if (!this.#now.profiles.length)
			await this.sync() // the reader was told to let a phone sync first
		await this.#writer.send(true)
	}
	settle = (clash: Clash, use: boolean) => this.#writer.settle(clash, use)
	copies = async () => (await entries<object>("copies")).map(([at, copy]) => ({ at: +at, size: JSON.stringify(copy).length })).sort((a, b) => b.at - a.at)
	async copy(at?: number) {
		const copy = at === undefined ? this.#account ? this.#writer.unsent() : this.#unsent : await read<object>("copies", String(at))
		if (!copy)
			throw new DataError({ kind: "address", status: 404 })
		return new File([JSON.stringify(copy, null, "\t")], `yggdrasil-${at === undefined ? "waiting-" : ""}${new Date(at ?? Date.now()).toLocaleDateString("sv")}.json`, { type: "application/json" })
	}

	async usage() {
		const books = (await entries<Blob>("kept", "book/")).reduce((sum, [, blob]) => sum + blob.size, 0)
		const { usage = 0, quota = 0 } = await navigator.storage?.estimate?.() ?? {}
		return { books, other: Math.max(0, usage - books), quota }
	}
}

export const createData = (): AppData => new Mirror()
