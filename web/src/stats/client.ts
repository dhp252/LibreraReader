// The statistics as the screens use them: the logs go to the worker, and what is asked comes back.
import { useEffect, useMemo, useState, useSyncExternalStore } from "react"
import type { Problem } from "../state/contract"
import { DataError } from "../state/contract"
import { data, useData } from "../state/data"
import { useSettings } from "../state/settings"
import type { Book } from "../types"
import type { BookReport, LibBook, Period, Report } from "./report"
import type { Ops } from "./worker"

/** Logs asked for a moment ago are not asked for again when a book's panel opens. */
const FRESH = 5 * 60_000

let worker: Worker | undefined, last = 0
const waiting = new Map<number, { resolve: (v: never) => void, reject: (e: Error) => void }>()

function start() {
	const made = new Worker(new URL("./worker.ts", import.meta.url), { type: "module" })
	made.onmessage = ({ data: { id, result, error } }) => {
		const { resolve, reject } = waiting.get(id)!
		waiting.delete(id)
		if (error)
			reject(new Error(error))
		else
			resolve(result as never)
	}
	made.onerror = e => {
		made.terminate()
		worker = undefined
		state = { ...state, of: "" } // the next one has to be told all again
		waiting.forEach(w => w.reject(new Error(e.message || "The statistics stopped")))
		waiting.clear()
	}
	return made
}
const ask = <K extends keyof Ops>(op: K, what: Parameters<Ops[K]>[0]) => new Promise<ReturnType<Ops[K]>>((resolve, reject) => {
	worker ??= start()
	waiting.set(++last, { resolve, reject })
	worker.postMessage({ id: last, op, ask: what })
})

/** of: whose logs the worker has, "" for nobody's. version: another one whenever it was given something. problem: why the newest did not come. */
interface State { of: string, version: number, busy: boolean, at: number, goal: number, mine: string, problem?: Problem }
let state: State = { of: "", version: 0, busy: false, at: 0, goal: 0, mine: "" }
const hearers = new Set<() => void>(), set = (change: Partial<State>) => {
	state = { ...state, ...change }
	hearers.forEach(f => f())
}
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}

/** Whose logs are shown: another account or profile has others. */
const owner = () => {
	const { account, profile } = data.get()
	return JSON.stringify([account?.url, account?.user, profile])
}

let running: Promise<void> | undefined, again = false
/** Gives the worker what is here, then what the server has more. Asked while it runs, it runs once more. */
function refresh(): Promise<void> {
	again = !!running
	return running ??= (async () => {
		do {
			again = false
			set({ busy: true })
			const at = Date.now(), of = owner(), problem = await take().then(() => data.getLogs()).then(() => undefined, (e: unknown): Problem => e instanceof DataError ? e.problem : { kind: "server" })
			await take().catch(() => {})
			set({ at: of === owner() ? at : 0, problem }) // another profile was chosen meanwhile: its logs were not asked for
		} while (again)
		set({ busy: false })
	})().finally(() => running = undefined)
}
async function take() {
	const of = owner(), logs = await data.logs()
	await ask("feed", logs)
	set({ of, version: state.version + 1, goal: logs.goal, mine: logs.mine })
}

/** The state of the logs. While it is shown they are kept up to date; `quiet` leaves the server alone when that was done a moment ago. */
function useLogs(quiet = false) {
	const now = useSyncExternalStore(subscribe, () => state), { syncedAt, problem } = useData(), of = owner(), good = !problem
	useEffect(() => {
		if (!(quiet && state.of === of && !state.problem && Date.now() - state.at < FRESH))
			void refresh()
		else if (!running) // what was read here since then
			void take().catch(() => {})
	}, [of, syncedAt])
	useEffect(() => { // what did not come is asked for again once the server answers
		const back = () => state.problem && !running && void refresh()
		if (good)
			back()
		addEventListener("online", back)
		return () => removeEventListener("online", back)
	}, [good])
	return { ...now, ready: now.of === of }
}

const libBook = (b: Book): LibBook => [b.key, b.author, b.meta?.genre ?? "", b.meta?.lang ?? "", b.meta?.pages ?? 0, b.modified, b.place?.p ?? 0]
/** The day it is here, as the next one brings other numbers. */
const day = () => new Date().toDateString()

/** The last one, so that who comes back finds the page as it was. */
let shown: { of: string, report: Report } | undefined

export function useReport(period: Period, device: string) {
	const logs = useLogs(), { books } = useData(), chosen = useSettings().goal, goal = chosen < 0 ? logs.goal : chosen
	const library = useMemo(() => JSON.stringify(books.map(libBook)), [books]), of = JSON.stringify([owner(), period, device]), [report, setReport] = useState(() => shown?.of === of ? shown.report : undefined), today = day()
	useEffect(() => {
		if (!logs.ready)
			return setReport(undefined)
		let gone = false
		ask("report", { period, device, goal, library: JSON.parse(library) }).then(r => {
			if (!gone)
				setReport((shown = { of, report: r }).report)
		}, () => {})
		return () => { gone = true }
	}, [logs.ready, logs.version, period, device, goal, library, today])
	return { report, goal, phoneGoal: logs.goal, mine: logs.mine, busy: logs.busy, problem: logs.problem }
}

/** What was read of a book; undefined while it is not known, or when there is nothing to tell. */
export function useBookReport(book: Book): BookReport | undefined {
	const logs = useLogs(true), [report, setReport] = useState<BookReport>()
	useEffect(() => {
		if (!logs.ready)
			return setReport(undefined)
		let gone = false
		ask("book", book.key).then(r => !gone && setReport(r), () => {})
		return () => { gone = true }
	}, [logs.ready, logs.version, book.key])
	return report
}

export const retry = () => void refresh()
