// The login that may stand in front of the whole app (Vercel's, Cloudflare Access). When it has run out the app still opens,
// but nothing gets through to the server.
import { useLayoutEffect, useState } from "react"
import { strings } from "../i18n"
import { markWay, useRoute } from "../router"
import { data, useData } from "../state/data"
import { through } from "../sync/dav"
import { DOOR } from "../sync/may"

const t = strings({ unlock: "Unlock" }, { unlock: "Mở khóa" })

/** In localStorage: when the app last went there by itself, and how many times in a row that makes. */
const WENT = "ygg.went"
const OFTEN = 5 * 60e3, DAY = 24 * 3600e3, IN_A_ROW = 3
type Went = [at: number, times: number]
const went = () => JSON.parse(localStorage.getItem(WENT) ?? "[0,0]") as Went
let going = false // this page is on its way

// The browser's back button brought the page back as it was when it left.
globalThis.addEventListener?.("pageshow", e => going && e.persisted && location.reload())

/** Notes where the reader is, as the way leads back to this very screen. */
function leave(onLeave?: () => void) {
	markWay()
	data.leaving()
	onLeave?.()
}

/**
 * Whether to go there once more. Not at once when it did not help: who has to type a password there, and does not want to
 * now, shall still get to the books kept here. through: since then something got through, before this.
 */
export const again = ([at, times]: Went, now: number, syncedAt: number, through: boolean) => now - at > (syncedAt > at ? OFTEN : DAY) || through && times < IN_A_ROW

/** Not from a tab nobody looks at, and not where a text being typed would be lost. */
function mayGo(typed: boolean) {
	const field = document.activeElement
	return !document.hidden && again(went(), Date.now(), data.get().syncedAt, through)
		&& (typed || !(field?.matches("input:not([type=checkbox]), textarea") && (field as HTMLInputElement).value))
}

/**
 * That login mostly still knows the browser and sends it straight back. So the app goes there by itself, and only when that
 * does not help the reader is told that it is locked. true: it is on its way, and there is nothing to say.
 * onLeave keeps what was typed.
 */
export function useDoor(locked: boolean, onLeave?: () => void) {
	const [gone, setGone] = useState(false), here = useRoute(), loading = Object.keys(useData().downloads).length > 0
	useLayoutEffect(() => {
		if (!locked)
			return
		const go = () => {
			if (!going && !loading && mayGo(!!onLeave)) {
				const [at, times] = went(), now = Date.now()
				going = true
				setTimeout(() => going = false, 20e3) // it may not come to it
				localStorage.setItem(WENT, JSON.stringify([now, now - at > OFTEN ? 1 : times + 1]))
				leave(onLeave)
				location.assign(DOOR)
			}
			setGone(going)
		}
		go()
		document.addEventListener("visibilitychange", go)
		return () => document.removeEventListener("visibilitychange", go)
	}, [locked, here, loading])
	return locked && gone
}

/** The way there for the reader. */
export const Unlock = ({ onLeave }: { onLeave?: () => void }) => <a className="btn" href={DOOR} onClick={() => leave(onLeave)}>{t("unlock")}</a>
