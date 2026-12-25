// The panels of the open book. Each draws itself with <Panel>; Reader.tsx shows the one that is open.
import { lazy, Suspense } from "react"
import { strings } from "../../i18n"
import { Panel } from "../../ui/kit"
import { COVERS, type PanelName, type Reading } from "../contract"
import { Contents } from "./Contents"
import { Info } from "./Info"
import { Notes } from "./Notes"
import { Search } from "./Search"
import { Style } from "./Style"
import "./panels.css"

const t = strings({ ai: "AI tools", checking: "Checking what is ready…" }, { ai: "Công cụ AI", checking: "Đang xem những gì đã sẵn sàng…" })

export type PanelProps = { r: Reading, onClose: () => void }

/** The AI menu and what it opens bring the phone's rules for them along, which are large: they come when asked for. */
const Tools = lazy(() => import("../ai"))
const Ai = (p: PanelProps) => <Suspense fallback={<Panel title={t("ai")} shape={p.r.panel === "ai" ? "over" : COVERS.includes(p.r.panel!) ? "cover" : undefined} onClose={p.onClose}><p className="quiet" role="status">{t("checking")}</p></Panel>}>
	<Tools {...p} />
</Suspense>

const panels: Partial<Record<PanelName, (p: PanelProps) => React.ReactNode>> = {
	contents: Contents, search: Search, notes: Notes, style: Style, info: Info,
}
export const panelOf = (name: PanelName) => panels[name] ?? Ai
export { NotePopover } from "./NotePopover"
