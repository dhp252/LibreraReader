// The panels of the open book. Each draws itself with <Panel>; Reader.tsx shows the one that is open.
import type { PanelName, Reading } from "../contract"
import { Ai } from "./Ai"
import { Contents } from "./Contents"
import { Info } from "./Info"
import { Notes } from "./Notes"
import { Search } from "./Search"
import { Style } from "./Style"
import "./panels.css"

export type PanelProps = { r: Reading, onClose: () => void }
export const panels: Record<PanelName, (p: PanelProps) => React.ReactNode> = {
	contents: Contents, search: Search, notes: Notes, ai: Ai, style: Style, info: Info,
}
export { NotePopover } from "./NotePopover"
