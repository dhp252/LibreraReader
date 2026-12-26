// The login that may stand in front of the whole app (Vercel's, Cloudflare Access). When it has run out the app still opens,
// but nothing gets through to the server.
import { useEffect, useLayoutEffect, useSyncExternalStore } from "react"
import { strings } from "../i18n"
import { markWay, useRoute } from "../router"
import { data, useData } from "../state/data"
import { through } from "../sync/dav"
import { DOOR } from "../sync/may"

const t = strings({ unlock: "Unlock" }, { unlock: "Mở khóa" })

/** In localStorage: when the app last went there by itself, and how many times in a row that makes. */
const WENT = "ygg.went"
type Went = [at: number, times: number]
const went = () => JSON.parse(localStorage.getItem(WENT) ?? "[0,0]") as Went
/** In localStorage: when something last got through. */
const THROUGH = "ygg.through"
const passed = () => Math.max(through, Number(localStorage.getItem(THROUGH)))
const OFTEN = 5 * 60e3, DAY = 24 * 3600e3, IN_A_ROW = 3, LONG = 20e3

/** What the screens note before the page leaves, to go on with it afterwards. */
const notes = new Set<() => void>()
const note = () => {
	markWay()
	notes.forEach(f => f())
}
function leave() {
	note()
	data.leaving()
}

let going = false // this page is on its way
const hearers = new Set<() => void>()
const set = (now: boolean) => {
	going = now
	hearers.forEach(f => f())
}
globalThis.addEventListener?.("pagehide", () => going && note()) // the reader may have gone on meanwhile
globalThis.addEventListener?.("pageshow", e => going && e.persisted && location.reload()) // back from there, and the page is as it was when it left

/**
 * Whether to go there once more. Not for a day when it did not help: who has to type a password there, and does not want to
 * now, shall still get to the books kept here. passed: when something last got through.
 */
export const again = ([at, times]: Went, now: number, passed: number) => now - at > (passed <= at ? DAY : times < IN_A_ROW ? 0 : OFTEN)

/** Goes there, if it helps and nothing is lost by it. `typed`: the screen keeps what is typed in it. */
export function pass(typed = false) {
	const { state, account, waiting, downloads, adding } = data.get(), [at, times] = went(), now = Date.now(), field = document.activeElement
	if (going || document.hidden || !navigator.onLine || !again([at, times], now, passed()) || Object.keys(downloads).length || adding // the files picked would be forgotten, and the reader not told
		|| state === "ready" && !account?.kept && waiting.length // whoever closes the page there would lose that without a question
		|| !typed && field?.matches("input:not([type=checkbox]), textarea") && (field as HTMLInputElement).value)
		return
	localStorage.setItem(WENT, JSON.stringify([now, now - at > OFTEN ? 1 : times + 1]))
	set(true)
	setTimeout(() => set(false), LONG) // it may not come to it
	leave()
	location.assign(DOOR)
}

/**
 * That login mostly still knows the browser and sends it straight back. So the app goes there by itself, and only when that
 * does not help the reader is told that it is locked. true: it is on its way, and there is nothing to say.
 */
export function useDoor(locked: boolean, onLeave?: () => void) {
	const here = useRoute(), { downloads, adding } = useData(), loading = Object.keys(downloads).length > 0 || !!adding, typed = !!onLeave
	const gone = useSyncExternalStore(f => {
		hearers.add(f)
		return () => void hearers.delete(f)
	}, () => going)
	useEffect(() => {
		if (through && through === passed())
			localStorage.setItem(THROUGH, String(through))
	}, [through])
	useLayoutEffect(() => {
		if (locked && onLeave)
			notes.add(onLeave)
		return () => void notes.delete(onLeave!)
	})
	useLayoutEffect(() => {
		if (!locked)
			return
		const go = () => pass(typed)
		go()
		document.addEventListener("visibilitychange", go)
		return () => document.removeEventListener("visibilitychange", go)
	}, [locked, here, loading, typed])
	return locked && gone
}

/** The way there for the reader. */
export const Unlock = () => <a className="btn" href={DOOR} onClick={leave}>{t("unlock")}</a>
