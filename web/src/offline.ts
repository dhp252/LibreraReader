// Keeps the app itself in this browser (offline/sw.ts), and says when a newer one is ready.
import { strings } from "./i18n"
import { toast } from "./ui/kit"

const t = strings({ ready: "A new version is ready", reload: "Reload" }, { ready: "Đã có phiên bản mới", reload: "Tải lại" })
const HOUR = 3600e3

export function startOffline() {
	if (import.meta.env.PROD && "serviceWorker" in navigator)
		watch(navigator.serviceWorker).catch(() => {}) // a private window, or storage refused: the app works, with a connection
}

async function watch(workers: ServiceWorkerContainer) {
	let served = !!workers.controller, asked = false, old = false
	const app = await workers.register("/sw.js")
	const offer = () => void toast(t("ready"), { label: t("reload"), run: () => {
		asked = true
		if (app.waiting)
			app.waiting.postMessage("take over")
		else
			location.reload()
	} })
	const follow = (fresh: ServiceWorker | null) => fresh?.addEventListener("statechange", () => {
		if (fresh.state === "installed" && served)
			offer()
	})
	if (app.waiting && served)
		offer()
	follow(app.installing)
	app.addEventListener("updatefound", () => follow(app.installing))

	workers.addEventListener("controllerchange", () => {
		if (asked)
			location.reload()
		else if (served) { // the reader took the new version in another tab
			old = true
			offer()
		}
		served = true
	})
	// what this tab had not loaded of the old version is gone by then
	addEventListener("vite:preloadError", () => old && location.reload())

	// an installed app may stay open for weeks: look again when the reader comes back to it
	let looked = Date.now()
	document.addEventListener("visibilitychange", () => {
		if (document.hidden || Date.now() - looked < HOUR)
			return
		looked = Date.now()
		if (app.waiting || old)
			offer()
		else
			app.update().catch(() => {})
	})
}
