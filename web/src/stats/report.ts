// The phone app's reading statistics (Java, see web/core), typed. It is large and reads long logs,
// so it runs in a worker of its own: the screens ask it through client.ts.
import * as java from "../core/stats.js"
import type { Logs } from "../state/contract"

export type Period = "DAY" | "WEEK" | "MONTH" | "YEAR" | "ALL"
/** Of a book in the library: file name, author, genre, language, pages, when it was added (ms), how far it is read (0 to 1). */
export type LibBook = [key: string, author: string, genre: string, lang: string, pages: number, added: number, progress: number]
export interface Ask {
	period: Period
	/** Its id; "" for all of them. */
	device: string
	/** Minutes a day, 0 for none. */
	goal: number
	library: LibBook[]
}

/** Name, or "?" where the book says none, and ms read, the most first. */
export type Part = [name: string, ms: number]
/** Times are ms, days are counted from 1 January 1970. */
export interface Report {
	/** Nothing was ever read. */
	empty: boolean
	/** The days of the period, both included. */
	from: number
	to: number
	/** The day it was made on, and the first day with anything read. */
	day: number
	first: number
	/** Read and listened in the period, each device by itself. This browser has no name before its log was sent. */
	devices: { id: string, name?: string, ms: number }[]

	read: number
	listened: number
	words: number
	pages: number
	/** Words a minute, and characters a minute of Chinese and Japanese books; 0: not known. */
	wpm: number
	cpm: number
	/** Of the period before. */
	wpmBefore: number
	sessions: number
	/** Share of the time Eye mode saw the reader look, -1 when it was off. */
	looking: number
	/** Minutes of today, and by how many the week is ahead of the goal. */
	today: number
	ahead: number
	/** Of every day of the period, or of every month; of a day the week up to it. */
	bars: { first: number, months: boolean, ms: number[], words: number[], pages: number[] }
	/** Words a minute of the last weeks, the first of which begins on `first`; 0: none was measured. */
	weeks: { first: number, wpm: number[] }
	finishedThisYear: number
	projected: number

	/** Days in a row, and of this month from `first` to `last` those with reading. */
	streak: { now: number, longest: number, first: number, last: number, days: number[] }
	/** By weekday, Monday first, and hour. */
	heat: number[][]
	/** The hour read fastest in, -1 when there is none to tell, and how fast. */
	best: number
	bestWpm: number
	/** Sessions a day, their average and longest time, and how often a book was left within seconds. */
	perDay: number
	average: number
	longest: number
	bounces: number
	/** Words a minute, by ten minutes of a session. */
	through: number[]
	/** At night, in the morning, afternoon and evening; 0: not known. */
	parts: number[]
	/** Words a minute, characters of Chinese, Japanese and Korean. */
	languages: [code: string, wpm: number][]

	starts: number
	finishes: number
	switches: number
	reading: Reading[]
	stopped: Reading[]
	finished: { key: string, title: string, days: number, ms: number }[]
	highlights: number
	notes: number
	bookmarks: number
	searches: number
	lookups: number
	skims: number
	/** By 1,000 words read. */
	marksPer: number
	lookupsPer: number
	backPer: number

	library: {
		unread: number, added: number
		/** Pages of a book on average, 0: not known. */
		finishedPages: number, stoppedPages: number
		genre: Part[], author: Part[], language: Part[], length: Part[]
	}
}
/** left: minutes to its end, -1 when that is not known. ago: days since it was open. */
export interface Reading { key: string, title: string, progress: number, ms: number, left: number, ago: number }

export interface BookReport {
	ms: number
	days: number
	opens: number
	sessions: number
	/** How fast it is read, and all books are; 0: not known. For Chinese and Japanese (cjk) characters a minute. */
	wpm: number
	usual: number
	cjk: boolean
	/** Share of its pages left within two seconds. */
	skimmed: number
	finishes: number
	highlights: number
	notes: number
	lookups: number
	listened: number
	looking: number
	/** Minutes to its end, and the day of that; -1: not known. */
	left: number
	until: number
	/** `slow`: well below the speed of the whole book. */
	chapters: { title: string, ms: number, wpm: number, slow: boolean }[]
}

let had: Pick<Logs, "devices" | "cleared"> | undefined

/** Takes the logs, all of them each time. What is new at their ends is added; else all are read again. */
export function feed({ devices, cleared }: Pick<Logs, "devices" | "cleared">): void {
	const goesOn = had?.cleared === cleared && [...had.devices].every(([device, log]) => devices.get(device)?.startsWith(log))
	if (!goesOn)
		java.start(cleared)
	for (const [device, log] of devices) {
		const from = goesOn ? had!.devices.get(device)?.length ?? 0 : 0
		if (log.length > from)
			java.feed(device, log.slice(from))
	}
	had = { devices, cleared }
}

/** The clock is that of this computer, as is the day. */
const clock = () => {
	const now = Date.now(), tz = -new Date(now).getTimezoneOffset()
	return { now, tz, today: Math.floor((now + tz * 60_000) / 86_400_000) }
}

export function report({ period, device, goal, library }: Ask): Report {
	const { now, tz, today } = clock()
	return { ...JSON.parse(java.report(period, device, today, now, tz, goal, JSON.stringify(library))), day: today }
}

/** What was read of one book, on all devices; undefined for less than a minute. */
export function book(key: string): BookReport | undefined {
	const found = java.book(key, clock().today)
	return found ? JSON.parse(found) : undefined
}
