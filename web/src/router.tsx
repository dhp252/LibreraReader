// Addresses of the screens. /read/<book>?panel=search opens a book with a panel, so the browser's
// back button closes the panel first and then the book.
import { useSyncExternalStore, type AnchorHTMLAttributes, type MouseEvent } from "react"

export interface Route {
	screen: "library" | "recent" | "bookmarks" | "stats" | "settings" | "sync" | "connect" | "read"
	/** The book, on "read". */
	key?: string
	query: URLSearchParams
}

const SCREENS = ["recent", "bookmarks", "stats", "settings", "sync", "connect"] as const

function parse(): Route {
	const [, first = "", second = ""] = location.pathname.split("/"), query = new URLSearchParams(location.search)
	if (first === "read" && second) {
		try {
			return { screen: "read", key: decodeURIComponent(second), query }
		} catch { /* a broken address: the library */ }
	}
	return { screen: SCREENS.find(s => s === first) ?? "library", query }
}

/** In sessionStorage: where the reader was when they left for the login in front of the app, which leads back to "/". */
const WAY = "ygg.way"
export const markWay = () => sessionStorage.setItem(WAY, location.pathname + location.search)
if (typeof location !== "undefined") {
	const way = sessionStorage.getItem(WAY)
	if (way && location.pathname === "/")
		history.replaceState(null, "", location.origin + way)
	sessionStorage.removeItem(WAY)
}

const hearers = new Set<() => void>()
let now: Route = typeof location === "undefined" ? { screen: "library", query: new URLSearchParams() } : parse()
const changed = () => {
	leaving = false
	now = parse()
	hearers.forEach(f => f())
}
globalThis.addEventListener?.("popstate", changed)

export const route = () => now
export const useRoute = () => useSyncExternalStore(f => {
	hearers.add(f)
	return () => void hearers.delete(f)
}, route)

/** How many of this app's own pages lie behind this one, so "back" never leaves the app. */
const depth = () => (history.state as { depth?: number } | null)?.depth ?? 0

export function go(to: string, { replace = false } = {}) {
	if (to === location.pathname + location.search)
		return
	if (replace)
		history.replaceState({ depth: depth() }, "", to)
	else
		history.pushState({ depth: depth() + 1 }, "", to)
	changed()
}
let leaving = false
/** So many steps back inside the app, or to `otherwise` when the visit began later than that. */
export function back(otherwise = "/", steps = 1) {
	if (leaving)
		return // a second press before the browser went back must not go back twice
	leaving = depth() >= steps
	if (leaving)
		history.go(-steps)
	else
		go(otherwise, { replace: true })
}

export const readPath = (key: string, panel?: string, about?: string) => "/read/" + encodeURIComponent(key) + (panel ? "?panel=" + panel + (about ? "&about=" + encodeURIComponent(about) : "") : "")

export function Link({ to, onClick, ...rest }: { to: string } & AnchorHTMLAttributes<HTMLAnchorElement>) {
	return <a {...rest} href={to} onClick={(e: MouseEvent<HTMLAnchorElement>) => {
		onClick?.(e)
		if (e.defaultPrevented || e.button || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey)
			return
		e.preventDefault()
		go(to)
	}} />
}
