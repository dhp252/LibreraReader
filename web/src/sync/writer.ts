// Keeps what was changed here until the server has it, and sends it: places, bookmarks, marks, favourites, tags and
// the books read last (shelf.ts), what an AI made (made.ts) and the reading log. Nothing is sent unless the reader allowed it, and a file only if it is still as it was
// read a moment before (Dav.put). In it only the entries touched here are changed (outbox.ts).
import { DataError, type Clash, type Problem, type Snapshot, type Waiting } from "../state/contract"
import type { Place, ReadEvent } from "../types"
import { CLOSE, type Copy, type Dav } from "./dav"
import { CHAPTERS, CLEARED, isMade, join, madeAt, uncleared } from "./made"
import { aboutBook, again, apply, BOOKMARKS, change, clashes, left, only, profileOf, still, textOf, touched, withPlaces, type Change, type Json } from "./outbox"
import { isSound, object, same } from "./shape"
import { closed, FAVOURITES, isShelf, opened, RECENT, TAGS } from "./shelf"
import { entries, read, transaction, type StoreName, type Stores } from "./store"
import { NEW } from "./walk"

/** When this version was built, ms (vite.config.ts). */
declare const BUILD: number

const SECOND = 1000, MINUTE = 60 * SECOND, DAY = 24 * 60 * MINUTE
/** How long a change waits for the next one, and the longest it waits for all that follow. */
const TOUCHED = 3 * SECOND, MOVED = 10 * SECOND, LONGEST = MINUTE
/** The reading log is sent this often, and when a book is left. */
const LOG = 15 * MINUTE
/** Minutes to the next try after one, two, ... failures. */
const WAITS = [1, 2, 5, 15]
const PLACES = "/app-Progress.json"

/** This browser's own place in a book. due: the server does not have it yet. */
export type Own = Place & { due?: true }
/** Of what an AI made, `set` is all of the entry. Else `set` goes over what an entry of a file holds, `once` is the rest of one that is not there; without `set` the entry goes, unless it has another text than `was`, the one the reader saw there. */
export interface Edit { once?: Json, set?: Json, was?: string }
/** An edit as it was made, by names that begin with LATE and stand in the order of the day. id: of the account it was made for. */
interface Late extends Edit { id?: string, path: string, key: string, book?: string, since: number }
const LATE = "late "
/**
 * The reader wants to send, but the trial did not pass yet; "sure": also with a phone that has an older app. It is
 * kept beside "writing", which is true only after the trial, as a tab of an earlier version goes by that one alone.
 */
type Wish = "try" | "sure"
/** Lines of the reading log for one of its files, and the reading time in them. */
export interface Lines { path: string, at: number, ms: number, text: string }

/** What this needs of the rest of the data side. */
export interface Desk {
	dav: () => Dav | undefined
	/** When the reader signed in, which names the sign-in; undefined when nobody is. */
	at: () => number | undefined
	/** The account: the address and the user name. */
	id: () => string | undefined
	/** The profile shown, and all there are. */
	profile: () => string | undefined
	profiles: () => string[]
	/** Whether there was a whole comparison, or, with `age`, one of the profile shown and less than that ago: a safety copy is made of what it brought. */
	compared: (age?: number) => boolean
	/** Shows the new state; `all`: what books hold changed too, and other tabs have to read it. */
	show: (all?: boolean) => void
	/** The server has this now. No tag: it has to be asked at the next comparison. */
	kept: (path: string, tag: string | undefined, json: unknown) => void
	/** Left word in a profile: the tag of the word that was there, and that of ours. */
	word: (profile: string, before: string | undefined, after: string) => Promise<void>
}

export const problemOf = (e: unknown): Problem => e instanceof DataError ? e.problem : { kind: "server", detail: String(e) }
const statusOf = (e: unknown) => problemOf(e).status
/** After one of these no other file would fare better. */
const hopeless = (e: unknown) => !["server", "damaged"].includes(problemOf(e).kind) || statusOf(e) === 503
const ifThere = <T>(answer: Promise<T>) => answer.catch(e => {
	if (statusOf(e) === 404)
		return undefined
	throw e
})

/** What a change is about, for the reader; none of these for what an AI made. */
const kindOf = (path: string, { book }: Change) =>
	path.endsWith(FAVOURITES) ? "favourites" : path.endsWith(TAGS) ? "tags" : path.endsWith(RECENT) ? "recent" : book ? "marks" : "bookmarks"
/** The file a pair of texts is about: a bookmark is named by its time. */
const fileOf = ({ profile, book, id }: Omit<Clash, "at">) => +id ? profile + BOOKMARKS : aboutBook(profile, "marks", book)
/** The pairs of texts found when a change is joined into `theirs`, which gives `now`. */
const pairs = (path: string, change: Change, theirs: Json, now: Json) => clashes(change, theirs, now).map(c =>
	({ ...c, profile: profileOf(path), book: change.book ?? String(object(now[c.id]).path).split("/").pop()! }))
/** With more pairs, each under a time of its own, and without those `known` to the reader. */
const told = (all: Clash[] = [], more: Omit<Clash, "at">[], known: (c: Omit<Clash, "at">) => boolean = () => false) =>
	more.filter(c => !known(c)).reduce<Clash[]>((list, c) => [{ ...c, at: Math.max(Date.now(), (list[0]?.at ?? 0) + 1) }, ...list], all.filter(c => !known(c)))

export class Writer {
	/** Whether the reader wants it. */
	on = false
	#wish?: Wish
	/** By profile and book: "profile.Librera/Emma.epub". */
	places = new Map<string, Own>()
	#outbox = new Map<string, Change>()
	#lines = new Map<string, Lines>()
	/** Profiles whose other devices have to be told that something changed. */
	#words: string[] = []
	#clashes: Clash[] = []
	#log: Snapshot["log"] = []
	/** Names this browser in the reading log. */
	#device = ""
	/** Counts what was put in memory first, for one who was reading meanwhile. */
	#writes = 0
	#names = 0
	/** Reading and joining what was written down, and the next time, for all that is written down until it begins. Gives what could not be joined. */
	#joining: Promise<unknown> = Promise.resolve()
	#joins?: Promise<string[]>
	#good = false
	#problem?: Problem
	#fails = 0
	#next = 0
	#refusals = new Map<string, number>()
	#timer?: ReturnType<typeof setTimeout>
	#first?: number
	#leaving = false
	/** The sending under way. */
	run?: Promise<void>

	constructor(private desk: Desk) {}

	/** Reads what this browser keeps: other tabs change it too. */
	async refresh(): Promise<void> {
		const late = await this.#late()
		if (late.length)
			await this.#join(IDBKeyRange.bound(LATE, LATE + "\uffff")).catch(async () => {
				for (const name of late)
					await this.#join(name)
			}).catch(() => {}) // no room for it: those after it wait, as they were made over it, and what is kept can be read all the same
		const writes = this.#writes
		if (!this.#device) {
			await this.#write([], s => update<string>(s.kv, "device", id => this.#device = id ?? crypto.randomUUID().slice(0, 8))).catch(() => {})
			this.#leaving = true // what an earlier visit could not send goes at once
		}
		// one from before they had a profile is about the one shown
		const clashes = (await read<Clash[]>("kv", "clashes") ?? []).filter(c => c.at > Date.now() - 30 * DAY).map(c => ({ ...c, profile: c.profile ?? this.desk.profile() }))
		const [writing, wish, words, log, outbox, places, lines, notes] = await Promise.all([
			read<boolean>("kv", "writing"), read<Wish>("kv", "wish"), read<string[]>("kv", "words"), read<Snapshot["log"]>("kv", "log"),
			entries<Change>("outbox"), entries<Own>("places"), entries<Lines>("time"), Promise.all(clashes.map(c => read("kept", fileOf(c)))),
		])
		if (writes !== this.#writes)
			return this.refresh()
		if (this.on !== (writing || !!wish) || this.#wish !== wish) { // turned on or off, or the trial passed, here or in another tab: what was in the way of it is over
			clearTimeout(this.#timer)
			this.#timer = this.#problem = undefined
			this.#fails = this.#next = 0
			this.#refusals.clear()
		}
		this.on = writing || !!wish
		this.#wish = wish
		this.#words = words ?? []
		this.#log = log ?? []
		this.#outbox = new Map(outbox)
		this.#clashes = clashes.map((c, i) => {
			const entry = this.over(fileOf(c), notes[i])[c.id]
			return { ...c, now: entry ? textOf(entry) : undefined }
		})
		this.places = new Map(places)
		this.#lines = new Map(lines)
		if (lines.length > 100)
			await this.#pack().catch(() => {})
		if (!this.#timer && this.#due())
			this.#soon(TOUCHED)
	}
	/**
	 * One entry for each file instead of one for each page: they add up while nothing may be sent. Under
	 * a new name, as a tab that sends the old ones now deletes them by theirs.
	 */
	#pack = () => this.#write(["time"], s => {
		const keys = s.time.getAllKeys(), all = s.time.getAll()
		all.onsuccess = () => {
			s.time.clear()
			for (const [path, same] of grouped((all.result as Lines[]).map((l, i) => ({ ...l, key: keys.result[i] })), l => l.path))
				s.time.put({ path, at: same[0].at, ms: same.reduce((sum, l) => sum + l.ms, 0), text: same.map(l => l.text).join("") } satisfies Lines, same[0].key + "+")
		}
	})

	/** Forgets all of the one who was signed in. */
	end() {
		clearTimeout(this.#timer)
		this.on = this.#leaving = this.#good = false
		this.#timer = this.#problem = this.#first = this.#wish = undefined
		this.#fails = this.#next = 0
		this.#device = ""
		this.#words = []
		this.#clashes = []
		this.#log = []
		for (const all of [this.places, this.#outbox, this.#lines, this.#refusals])
			all.clear()
	}

	state(): Pick<Snapshot, "waiting" | "writing" | "clashes" | "log"> {
		const waiting = [...this.#outbox].filter(([path]) => this.#there(path)).map(([path, c]): Waiting =>
			({ kind: isMade(path) ? "ai" : kindOf(path, c), book: c.book, count: touched(c).filter(name => !isMade(path) || name !== CHAPTERS).length, since: c.since, status: this.#refusals.get(path) }))
		for (const [name, { due, t }] of this.places)
			if (due && this.#there(name))
				waiting.push({ kind: "place", book: name.slice(name.indexOf("/") + 1), count: 1, since: t, status: this.#refusals.get(profileOf(name) + PLACES) })
		const lines = [...this.#lines.values()].filter(l => this.#there(l.path))
		if (lines.length)
			waiting.push({
				kind: "time", count: Math.round(lines.reduce((sum, l) => sum + l.ms, 0) / MINUTE), since: Math.min(...lines.map(l => l.at)),
				status: lines.map(l => this.#refusals.get(l.path)).find(Boolean),
			})
		return {
			waiting: waiting.sort((a, b) => a.since - b.since), clashes: this.#clashes, log: this.#log,
			writing: { on: this.on, trying: !!this.#wish || undefined, sending: !!this.run, problem: this.#problem, next: this.#problem && Number.isFinite(this.#next) ? this.#next : undefined },
		}
	}
	/** The places the server does not have, by their file. */
	#moved = () => grouped([...this.places].filter(([, p]) => p.due), ([name]) => profileOf(name) + PLACES)
	/** What waits, as a safety copy has it; null stands for an entry that was removed. With it the texts of notes that lost. */
	unsent() {
		return { at: Date.now(), earlier: this.#clashes, files: Object.fromEntries<unknown>([
			...this.#moved().map(([path, all]) => [path, Object.fromEntries(all.map(([name, { due: _, ...place }]) => [name.slice(name.indexOf("/") + 1), place]))] as const),
			...[...this.#outbox].map(([path, c]) => [path, Object.fromEntries(touched(c).map(id => [id, c.mine[id] ?? null]))] as const),
			...grouped([...this.#lines.values()], l => l.path).map(([path, all]) => [path, all.map(l => l.text).join("")] as const),
		]) }
	}
	/** Whether its profile still is, or is still to be made: what was changed in one that was deleted goes nowhere. */
	#there = (path: string) => (this.desk.profiles().length ? this.desk.profiles() : [NEW]).includes(profileOf(path))
	/** Whether something waits that may go now. */
	#due() {
		return this.on && (!!this.#wish || this.#words.some(p => this.desk.profiles().includes(p)) || [...this.#outbox.keys()].some(this.#there)
			|| [...this.places].some(([name, p]) => p.due && this.#there(name)) || [...this.#lines.values()].some(l => this.#there(l.path) && this.#ripe(l)))
	}
	#ripe = (l: Lines) => this.#leaving || Date.now() - l.at >= LOG

	// --- what the reader does
	/** The entries of the server's file as they will be with what was changed here. */
	over(path: string, kept: unknown): Json {
		const c = this.#outbox.get(path), theirs = opened(path, kept)
		return c ? (isMade(path) ? join(path, c.mine, theirs) : apply(path, c, theirs)) : theirs
	}

	/**
	 * Changes one entry of a file. It is written down at once, as the page may be closing, and then joined
	 * with what waits. What there is no room to join is taken back: the reader hears that it was not kept.
	 */
	async edit(path: string, key: string, edit: Edit = {}, book?: string) {
		const id = this.desk.id()
		if (id === undefined)
			throw new DataError({ kind: "login" })
		const name = LATE + this.#name()
		await last("kv", name, { ...edit, id, path, key, book, since: Date.now() } satisfies Late)
		const left = await (this.#joins ??= this.#joining.then(() => {
			this.#joins = undefined
			const run = this.refresh().then(this.#late).finally(() => this.desk.show(true)) // last: until this ends the open book shows its own version
			this.#joining = run.catch(() => {})
			return run
		}))
		if (left.includes(name)) {
			let late: IDBRequest | undefined
			await this.#write([], s => {
				late = s.kv.get(name)
				s.kv.delete(name)
			})
			if (late?.result)
				throw new DataError({ kind: "space" })
		}
		this.#soon(TOUCHED)
	}
	#late = async () => (await entries("kv", LATE)).map(([name]) => name)

	/**
	 * All of it in one step: while one is under way nothing else can be written down, and a sweep of the eraser
	 * makes hundreds. Another tab, or the next visit, may have done it already. What was made for another account,
	 * whose tab was still open, goes nowhere.
	 */
	#join = (names: IDBKeyRange | string) => this.#write(["kept", "outbox"], s => {
		const clashes = s.kv.get("clashes") as IDBRequest<Clash[] | undefined>, late = s.kv.getAll(names) as IDBRequest<Late[]>
		late.onsuccess = () => {
			s.kv.delete(names)
			let all = clashes.result
			for (const [path, edits] of grouped(late.result.filter(({ id }) => !id || id === this.desk.id()), l => l.path)) {
				const kept = s.kept.get(path)
				kept.onsuccess = () => update<Change>(s.outbox, path, waits => {
					if (isMade(path))
						return edits.reduce<Change>((all, { key, set, book, since }) => ({
							...all, mine: { ...all.mine, [key]: { ...set, t: Math.max(Number(set!.t), 1 + madeAt(path, object(kept.result), key), 1 + (Number(object(all.mine[key]).t) || 0)) } }, book, since: Math.min(all.since, since),
						}), waits ?? { base: {}, mine: {}, since: Infinity })
					for (const { key, once, set, was, book, since } of edits) {
						const there = only(opened(path, kept.result), [key]), mine = waits && { ...waits, base: only(waits.base, [key]), mine: only(waits.mine, [key]), tried: only(waits.tried ?? {}, [key]) }
						const now = mine ? apply(path, mine, there) : there, before = now[key], text = textOf(before)
						const next = set && { ...before ? object(before) : once, ...set, ...!isShelf(path) && { t: +key || Math.max(Number(set.t), (Number(object(before).t) || 0) + 1) } }
						// nothing is changed, or a device wrote something at it that the reader did not see: then it stays
						if (before && (next ? still(next, before) : was !== undefined && text && text !== textOf({ note: was })))
							continue
						const over = !set || "note" in set || "text" in set ? was?.trim() : undefined // the reader had it before them, and wrote on
						all = told(all, [
							...mine ? pairs(path, mine, there, now) : [], // from here on it is a change of what is there now
							...was === undefined ? [] : pairs(path, { base: { [key]: { note: was } }, mine: { [key]: next }, book, since }, now, { [key]: next }), // it came when it could not be seen yet
						], c => c.id === key && c.other === over && fileOf(c) === path)
						waits = change(waits, there, key, next, { book, since })
					}
					if (all?.length)
						s.kv.put(all, "clashes")
					else
						s.kv.delete("clashes")
					return waits
				})
			}
		}
	})
	/** In the order of the day. */
	#name = () => `${Date.now()} ${String(++this.#names).padStart(9, "0")} ${crypto.randomUUID()}`

	/** Remembers a place. */
	place(name: string, place: Place) {
		const own: Own = { ...place, due: true }
		this.heard(name, own)
		return last("places", name, own)
	}
	/** The same from another tab, which keeps it itself but may be closing. */
	heard(name: string, own: Own) {
		this.#writes++
		this.places.set(name, own)
		this.#soon(MOVED)
	}

	/** Adds lines to the reading log. */
	events(profile: string, events: ReadEvent[]) {
		const at = Date.now() + (this.desk.dav()?.off ?? 0), now = new Date(at), key = this.#name()
		const lines: Lines = {
			path: `${profile}/stats/${this.#device}/${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}.jsonl`, at,
			ms: events.reduce((sum, e) => sum + Math.min(5 * MINUTE, Number(e.raw) || 0), 0), // the most the phone counts for a page
			text: events.map(({ e, ...rest }) => JSON.stringify({ ts: at, tz: -now.getTimezoneOffset(), e, ...rest }) + "\n").join(""),
		}
		this.#writes++
		this.#lines.set(key, lines)
		if (events.some(({ e }) => e === "close" || e === "pause"))
			this.leave()
		this.desk.show()
		return last("time", key, lines)
	}
	/** The book or the page is left: what waits goes at once. */
	leave() {
		this.#leaving = true
		this.#soon(0)
	}

	/**
	 * Forgets a pair of texts. `use` writes the one that lost into the note first, and when that says something
	 * else again by now, this is what lost then. When there is nothing to write into, the pair stays.
	 */
	async settle(clash: Clash, use: boolean) {
		const { at, id, book, shown, other } = clash, path = fileOf(clash), more: Omit<Clash, "at">[] = []
		if (use) {
			const entry = this.#there(path) && this.over(path, await read("kept", path))[id], now = textOf(entry)
			if (!entry)
				throw new DataError({ kind: "gone" })
			if (now !== other)
				await this.edit(path, id, { set: { [+id ? "text" : "note"]: other, t: Date.now() } }, +id ? undefined : book)
			if (now && now !== shown && now !== other)
				more.push({ ...clash, mine: !clash.mine, shown: other, other: now })
		}
		await this.#write([], s => update<Clash[]>(s.kv, "clashes", all => told(all?.filter(c => c.at !== at), more)))
		await this.refresh()
		this.desk.show(true)
	}
	/** Takes what waits in one profile to another. */
	async move(from: string, to: string) {
		const of = (all: Iterable<string>) => [...all].filter(path => profileOf(path) === from), there = (path: string) => to + path.slice(from.length)
		const files = of(this.#outbox.keys()), places = of(this.places.keys()), lines = [...this.#lines].filter(([, { path }]) => profileOf(path) === from)
		if (!files.length && !places.length && !lines.length)
			return
		await this.#write(["outbox", "places", "time"], s => {
			for (const path of files)
				update<Change>(s.outbox, path, c => void (c && update<Change>(s.outbox, there(path), now => ({ ...c, ...now, base: { ...c.base, ...now?.base }, mine: { ...c.mine, ...now?.mine } }))))
			for (const name of places)
				update<Own>(s.places, name, p => void (p && update<Own>(s.places, there(name), now => now && now.t > p.t ? now : p)))
			for (const [key] of lines)
				update<Lines>(s.time, key, l => l && { ...l, path: there(l.path) })
		})
		await this.refresh()
	}
	async note(what: { sent: number, got: number }) {
		await this.#write([], s => update<Snapshot["log"]>(s.kv, "log", all => [{ at: Date.now(), ...what }, ...all ?? []].slice(0, 20)))
		await this.refresh()
	}

	// --- whether it may write
	/** Notes what the reader wants. */
	async allow(on: boolean, sure = false) {
		await this.#write([], s => {
			if (on)
				return update<boolean>(s.kv, "writing", passed => {
					if (!passed)
						update<Wish>(s.kv, "wish", now => sure ? "sure" : now ?? "try")
					return passed
				})
			s.kv.delete("writing")
			s.kv.delete("wish")
		})
		await this.refresh()
		this.desk.show(true)
	}

	/**
	 * Comes before the first change: whether the server and this clock can be trusted, whether the device that wrote
	 * last has the fixes this needs in its app, and a safety copy. What is in the way is thrown, and tried again like all that is sent.
	 */
	async #trial(dav: Dav, at: number) {
		const wrong = this.#good ? undefined : await dav.trial()
		if (this.desk.at() !== at)
			throw new DataError({ kind: "login" }) // it says nothing about the server of who signed in meanwhile
		if (wrong)
			throw new DataError({ kind: "unsafe", detail: wrong })
		inTime(dav)
		this.#good = true
		const going = [...this.#outbox.keys(), ...this.#moved().map(([path]) => path), ...[...this.#lines.values()].map(l => l.path)].map(profileOf)
		for (const profile of new Set([this.desk.profile()!, ...this.#words, ...going]))
			if (this.#wish !== "sure" && this.desk.profiles().includes(profile)) {
				// the phone writes "name time", and with the fixes "name time v1.2.3"
				const word = await ifThere(dav.get(profile + "/.changed")), [, old] = /^(.+) \d{13}$/.exec((await word?.text() ?? "").trim()) ?? []
				if (old)
					throw new DataError({ kind: "phone", detail: old })
			}
		await this.#copy(DAY, at)
		await this.#write([], s => update<Wish>(s.kv, "wish", wish => void (wish && s.kv.put(true, "writing"))), at) // unless it was turned off meanwhile
		await this.refresh()
		this.desk.show(true)
	}

	/** Keeps a copy of the files this may write and those beside them, unless one is younger than `age`. The last four stay. */
	async #copy(age: number, account: number) {
		const at = Date.now(), before = (await entries<unknown>("copies")).map(([key]) => +key).sort((a, b) => a - b)
		if (at - (before.at(-1) ?? 0) < age)
			return
		const files = (await Promise.all(this.desk.profiles().map(p => entries<unknown>("kept", p + "/")))).flat().filter(([path]) => !/\/(ai|stats\/)/.test(path))
		await this.#write(["copies"], s => {
			s.copies.put({ at, files: Object.fromEntries(files) }, String(at))
			before.slice(0, -3).forEach(old => s.copies.delete(String(old)))
		}, account)
	}

	// --- sending
	/** Sends in a while, so that what follows goes along, but no change waits longer than a minute for that. */
	#soon(ms: number) {
		if (!this.on || this.#next === Infinity)
			return
		const now = Date.now(), at = Math.max(Math.min(now + ms, (this.#first ??= now) + LONGEST), this.#next)
		clearTimeout(this.#timer)
		this.#timer = setTimeout(() => void this.send(), at - now)
	}

	/** Sends what waits, one tab at a time. asked: a person waits for it, or there is a connection again. */
	async send(asked = false): Promise<void> {
		await this.run
		clearTimeout(this.#timer)
		this.#timer = this.#first = undefined
		this.#leaving ||= asked
		if (!this.on || !this.desk.dav() || !this.desk.compared(this.#wish && DAY) || !asked && !this.#due())
			return
		if (!asked && Date.now() < this.#next)
			return this.#soon(0)
		this.run ??= this.#all().finally(() => {
			this.run = undefined
			this.desk.show()
			if (this.#due())
				this.#soon(TOUCHED)
		})
		this.desk.show()
		return this.run
	}

	async #all() {
		const { dav, at } = this.#who()
		try {
			await navigator.locks.request("ygg.send", {}, () => this.#deliver(dav, at))
			this.#problem = undefined
			this.#fails = this.#next = 0
		} catch (e) {
			if (this.desk.at() !== at || !this.on)
				return // signed out or turned off meanwhile
			this.#leaving = true // the next try takes all that waits
			this.#problem = problemOf(e)
			const { kind } = this.#problem
			this.#next = Date.now() + MINUTE * (kind === "login" || kind === "old" ? Infinity : kind === "locked" ? 60 : WAITS[Math.min(this.#fails, WAITS.length - 1)])
			this.#fails++
			await this.refresh().then(() => this.desk.show(true)).catch(() => {}) // what was read and noted before it failed
		}
	}

	/** Goes through all that waits. A file the server does not take does not hold up the others. */
	async #deliver(dav: Dav, at: number) {
		let newest = 0, sent = 0, problem: unknown
		await this.#write([], s => update<number>(s.kv, "build", before => newest = Math.max(before ?? 0, BUILD)), at)
		if (newest > BUILD)
			throw new DataError({ kind: "old" })
		await this.refresh() // another tab may have changed or sent some of it
		if (!this.desk.profiles().length)
			throw new DataError({ kind: "noProfile" })
		if (this.#wish)
			await this.#trial(dav, at)
		if (!this.on)
			return
		await this.#copy(7 * DAY, at).catch(() => {}) // there is an older one, and without room for another the changes go all the same
		const jobs: [string, () => Promise<boolean>][] = [
			...this.#moved().map(([path, places]) => [path, () => this.#moves(dav, at, path, places)] satisfies [string, unknown]),
			...[...this.#outbox].map(([path, c]) => [path, () => this.#change(dav, at, path, c)] satisfies [string, unknown]),
			...grouped([...this.#lines].filter(([, l]) => this.#ripe(l)), ([, l]) => l.path).map(([path, lines]) => [path, () => this.#time(dav, at, path, lines)] satisfies [string, unknown]),
		]
		this.#leaving = false
		for (const [path, job] of jobs)
			if (this.#there(path))
				try {
					sent += Number(await job())
					this.#refusals.delete(path)
				} catch (e) {
					if (hopeless(e) || this.desk.at() !== at)
						throw e
					this.#refusals.set(path, statusOf(e) ?? 0)
					problem ??= e
				}
		for (const profile of this.#words)
			if (this.desk.profiles().includes(profile))
				await this.word(dav, at, profile)
		if (sent)
			await this.note({ sent, got: 0 })
		if (problem)
			throw problem
	}

	/**
	 * Brings one file up to date: reads it, lets `make` give the new text (undefined: it is right as it
	 * is) and writes that if the file is still the same, three times at most. Gives what the server has
	 * then, or undefined for no file. `loud` runs before it is written over what `there` is.
	 */
	async #put(dav: Dav, path: string, make: (theirs?: string) => string | undefined | Promise<string | undefined>, loud?: (there?: Copy) => Promise<void>): Promise<Partial<Copy> & { wrote: boolean } | undefined> {
		for (let tries = 1; ; tries++) {
			const there = await dav.look(path)
			inTime(dav)
			let text = await make(there?.text)
			if (text === undefined)
				return there && { ...there, wrote: false }
			if (there && bytes(text) === bytes(there.text))
				text += "\n" // some servers tell two files apart by second and length only
			try {
				await loud?.(there)
				return { text, tag: await dav.put(path, text, there?.tag), wrote: true }
			} catch (e) {
				const status = statusOf(e)
				if (tries === 3 || status !== 412 && (there || status !== 404 && status !== 409))
					throw e
				if (status !== 412) { // the folder is missing
					const names = path.split("/")
					for (let n = 2; n < names.length; n++)
						await dav.folder(names.slice(0, n).join("/"))
				}
			}
		}
	}

	/**
	 * Joins entries into a file, and keeps what it is then; `done` notes in the same step what need not go
	 * again. It is also asked before the file is written over `theirs`, as the answer may be lost.
	 */
	async #merge(dav: Dav, at: number, path: string, make: (theirs: Json) => Json, done: (s: Stores, now: Json, theirs?: Json) => void) {
		let was: unknown, theirs: Json = {}, now: Json = {}
		const keep = async (copy: Partial<Copy> | undefined, json: unknown, work: (s: Stores) => void) => {
			await this.#write(["kept", "tags", "places", "outbox", "copies"], s => {
				work(s)
				if (copy) {
					s.kept.put(json, path)
					if (copy.tag)
						s.tags.put(copy.tag, path)
					else
						s.tags.delete(path)
				}
			}, at)
			if (copy)
				this.desk.kept(path, copy.tag, json)
		}
		const got = await this.#put(dav, path, text => {
			was = text === undefined ? undefined : parsed(text)
			if (text !== undefined && !isSound(path, was))
				throw new DataError({ kind: "damaged", detail: path })
			now = make(theirs = opened(path, was))
			return same(now, theirs) ? undefined : JSON.stringify(closed(path, now, was))
		}, there => keep(there, was, s => {
			update<string[]>(s.kv, "words", all => [...new Set([...all ?? [], profileOf(path)])])
			done(s, now, theirs)
		}))
		await keep(got, closed(path, now, was), s => done(s, now))
		await this.refresh()
		this.desk.show(true)
		return !!got?.wrote
	}

	#moves(dav: Dav, at: number, path: string, places: [string, Own][]) {
		const mine = places.map(([name, { due: _, ...place }]) => ({ name, key: name.slice(name.indexOf("/") + 1), place }))
		return this.#merge(dav, at, path, theirs => withPlaces(theirs, new Map(mine.map(({ key, place }) => [key, place]))), (s, now, theirs) => {
			for (const one of mine) {
				const { name, key, place } = one
				one.place = { ...place, t: Math.min(place.t, Number(object(now[key]).t)) } // it goes again with the date it went with
				update<Own>(s.places, name, own => own?.t === place.t ? { ...one.place, due: theirs && true } : own)
			}
		})
	}

	/** What an AI made goes over an older one, unless it was cleared on another device since. */
	async #make(dav: Dav, at: number, path: string, { mine }: Change) {
		const cleared = profileOf(path) + CLEARED, clears = this.over(cleared, await read("kept", cleared))
		// dated now when the clock ran ahead, or right after what it goes over
		const dated = (theirs: Json) => Object.fromEntries(Object.entries(mine).map(([name, entry]) => {
			const t = Number(object(entry).t), now = Date.now()
			return [name, t > now + CLOSE ? { ...object(entry), t: Math.max(now, Math.min(t, madeAt(path, theirs, name) + 1)) } : entry]
		}))
		return this.#merge(dav, at, path, theirs => {
			const now = uncleared(path, theirs, clears), next = uncleared(path, join(path, dated(now), now), clears)
			return same(next, now) ? theirs : next // the phone takes away what was cleared
		}, (s, _, theirs) => {
			if (theirs) { // the safety copy has these files only from here
				const all = s.copies.getAllKeys()
				all.onsuccess = () => all.result.length && update<{ files: Json }>(s.copies, String(all.result.at(-1)), copy => copy && { ...copy, files: { [path]: theirs, ...copy.files } })
			} else
				update<Change>(s.outbox, path, c => {
					const left = c && Object.fromEntries(Object.entries(c.mine).filter(([name, entry]) => !same(entry, mine[name]))) // made again meanwhile
					return left && Object.keys(left).length ? { ...c, mine: left } : undefined
				})
		})
	}

	#change(dav: Dav, at: number, path: string, sent: Change) {
		if (isMade(path))
			return this.#make(dav, at, path, sent)
		let found: ReturnType<typeof pairs> = []
		return this.#merge(dav, at, path, theirs => {
			sent = { ...sent, mine: past(sent.mine) }
			const joined = apply(path, sent, theirs)
			found = pairs(path, sent, theirs, joined)
			return joined
		}, (s, now, theirs) => {
			const was = sent, more = found
			update<Change>(s.outbox, path, c => {
				const since = c && again(path, c, was, now)
				update<Clash[]>(s.kv, "clashes", all => told(all, [...more, ...since ? pairs(path, since, now, apply(path, since, now)) : []]))
				return left(path, c, was, now, theirs)
			})
			// from here on it goes out from what is there now, and what was found is not found again
			sent = theirs ? left(path, sent, sent, now, theirs)! : sent
			found = []
		})
	}

	/** Only this browser writes this file. A line that is there already came through although its answer was lost. */
	async #time(dav: Dav, at: number, path: string, lines: [string, Lines][]) {
		const now = await this.#put(dav, path, async theirs => {
			// a page in its place, or an answer that was cut off: written back, it would be all there is. Half a letter, where the file itself is cut, is up to two bytes longer as text
			if (theirs && !/^\{[^]*\n$/.test(theirs) && ![0, 1, 2].includes(bytes(theirs) - await dav.size(path)))
				throw new DataError({ kind: "damaged", detail: path })
			const there = new Set(theirs?.split("\n")), more = lines.flatMap(([, l]) => l.text.split("\n")).filter(l => l && !there.has(l))
			if (!more.length)
				return
			const { ts, tz } = JSON.parse(more[0]), head = JSON.stringify({ ts, tz, e: "dev", id: path.split("/")[2], name: "Web" })
			return (theirs?.trim() ? theirs.trimEnd() : head) + "\n" + more.join("\n") + "\n"
		})
		await this.#write(["time", "kept", "tags"], s => {
			lines.forEach(([key]) => s.time.delete(key))
			if (now?.text && now.tag) { // the statistics need not get it again, nor do without it when there is no connection
				s.kept.put(now.text, path)
				s.tags.put(now.tag, path)
			}
		}, at)
		await this.refresh()
		return false // the phone reads it at its next whole comparison; no device has to be told
	}

	/** Tells the other devices. Seen by them once, so it comes last. */
	/** Leaves word for the other devices that something changed. */
	async word(dav: Dav, at: number, profile: string) {
		const tag = () => ifThere(dav.tag(profile + "/.changed")), before = await tag()
		await dav.word(profile, `Web ${Date.now()} web`)
		await this.#write([], s => update<string[]>(s.kv, "words", all => all?.filter(p => p !== profile)), at)
		await this.desk.word(profile, before, await tag() ?? "")
		await this.refresh()
	}

	#who() {
		const dav = this.desk.dav(), at = this.desk.at()
		if (!dav || at === undefined)
			throw new DataError({ kind: "login" })
		return { dav, at }
	}
	#write = (names: StoreName[], work: (s: Stores) => void, at = this.desk.at()) => writeAs(at, names, work)
}

/** Writes for one sign-in only: what comes late must not land in the data of the next person. Rejects with an AbortError then. */
export const writeAs = (at: number | undefined, names: StoreName[], work: (s: Stores) => void) => transaction(["kv", ...names], "readwrite", (s, tx) => {
	const account = s.kv.get("account")
	account.onsuccess = () => at !== undefined && account.result?.at === at && !account.result.out ? work(s) : tx.abort()
})
/** Changes what is kept under a name, as it is at that moment; undefined removes it. */
function update<T>(store: IDBObjectStore, key: string, change: (now: T | undefined) => T | undefined) {
	const now = store.get(key)
	now.onsuccess = () => {
		const next = change(now.result)
		if (next === undefined)
			store.delete(key)
		else
			store.put(next, key)
	}
}
/** Keeps one thing while the page may be closing: without commit() the transaction would wait for an event that never comes. */
const last = (store: StoreName, key: string, value: unknown) => transaction([store], "readwrite", (s, tx) => {
	s[store].put(value, key)
	tx.commit()
})

/** A place carries the time of this computer, and the latest wins on every device. */
function inTime(dav: Dav) {
	if (dav.off)
		throw new DataError({ kind: "clock", detail: String(Math.round(dav.off / MINUTE)) })
}
/** Dates of a clock that ran ahead, sent once it is right: left as they are they would win over all that is done until then. */
const past = <T>(made: T): T => JSON.parse(JSON.stringify(made), (name, x) => (name === "t" || name === "time") && x > Date.now() + CLOSE ? Date.now() : x)
const bytes = (text: string) => new TextEncoder().encode(text).length
function parsed(text: string): unknown {
	try {
		return JSON.parse(text)
	} catch {
		return undefined
	}
}
function grouped<T>(list: T[], by: (x: T) => string): [string, T[]][] {
	const groups = new Map<string, T[]>()
	list.forEach(x => groups.set(by(x), [...groups.get(by(x)) ?? [], x]))
	return [...groups]
}
