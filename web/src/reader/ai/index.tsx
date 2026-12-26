// The AI menu and the screens of its tools. They show what is stored for the book, and what can be made here has a
// button for it (making.tsx): only that asks an AI.
import type { PanelName } from "../contract"
import type { PanelProps } from "../panels"
import { BookMap } from "./BookMap"
import { Lens } from "./Lens"
import { Marked, Passages } from "./Passages"
import { Menu } from "./Menu"
import { People } from "./People"
import { Pictures } from "./Pictures"
import { Recall } from "./Recall"
import { Short } from "./Short"
import { Skeleton } from "./Skeleton"
import { Stored } from "./Stored"
import { Study } from "./Study"
import { Updated } from "./Updated"
import { Xray } from "./Xray"

const screens: Partial<Record<PanelName, (p: PanelProps) => React.ReactNode>> = {
	skeleton: Skeleton, map: BookMap, study: Study, people: People, marked: Marked,
	short: Short, passages: Passages, xray: Xray, lens: Lens, picture: Pictures, updated: Updated, recall: Recall, stored: Stored,
}
export default function Ai(p: PanelProps) {
	const Screen = screens[p.r.panel!] ?? Menu
	return <Screen {...p} />
}
