// Which screen is shown, in which language and colours.
import { lazy, Suspense, useEffect } from "react"
import { go, useRoute } from "./router"
import { Bookmarks } from "./screens/Bookmarks"
import { Connect } from "./screens/Connect"
import { Library } from "./screens/Library"
import { Recent } from "./screens/Recent"
import { NotLoaded } from "./screens/NotLoaded"
import { SettingsScreen } from "./screens/Settings"
import { SyncScreen } from "./screens/Sync"
import { useData } from "./state/data"
import { lang, themeOf, useSettings } from "./state/settings"
import { Toasts } from "./ui/kit"

const Reader = lazy(() => import("./reader/Reader").catch(() => ({ default: NotLoaded })))
const Statistics = lazy(() => import("./stats/Statistics").then(m => ({ default: m.Statistics }), () => ({ default: NotLoaded })))

export function App() {
	const { screen, key } = useRoute(), { state } = useData(), s = useSettings(), theme = themeOf(s), language = lang(s)
	useEffect(() => {
		document.documentElement.lang = language
	}, [language])
	useEffect(() => {
		document.documentElement.dataset.theme = theme
		// the bar of an installed app follows the choice made here, not only the system
		document.querySelectorAll<HTMLMetaElement>("meta[name=theme-color]").forEach(m => m.content = theme === "dark" ? "#14161B" : "#FBFAF6")
	}, [theme])
	const out = state === "signed-out"
	useEffect(() => {
		if (out && screen !== "connect")
			go("/connect", { replace: true })
	}, [out, screen])

	// the key draws all screens anew in another language, so their words need no state of their own
	return <div className="app" key={language} data-theme={theme}>
		{state === "loading" ? null
			: out || screen === "connect" ? <Connect />
			: screen === "read" ? <Suspense><Reader key={key} bookKey={key!} /></Suspense>
			: screen === "recent" ? <Recent />
			: screen === "bookmarks" ? <Bookmarks />
			: screen === "stats" ? <Suspense><Statistics /></Suspense>
			: screen === "settings" ? <SettingsScreen />
			: screen === "sync" ? <SyncScreen />
			: <Library />}
		<Toasts />
	</div>
}
