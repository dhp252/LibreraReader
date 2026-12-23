// The contents list of the book, with the place of the reader in it.
import { ChevronDown, ChevronRight, ListFilter } from "lucide-react"
import { useEffect, useMemo, useRef, useState, type CSSProperties } from "react"
import type { PanelProps } from "."
import { fold } from "../../engine/words"
import { number, strings } from "../../i18n"
import type { TocRow } from "../../types"
import { IconButton, Panel } from "../../ui/kit"
import { closeSheet } from "./parts"

const t = strings({
	title: "Contents", filter: "Filter contents", parts: "Parts of {title}",
	none: "No entry has these words.", empty: "This book has no contents list.",
}, {
	title: "Mục lục", filter: "Lọc mục lục", parts: "Các phần của {title}",
	none: "Không có mục nào khớp.", empty: "Sách này không có mục lục.",
})

/** A list longer than this has a filter, and shows only the branch the reader is in. */
const MANY = 30

/** An entry with those below it; i is its place in the list, end that of the last one below it. */
export interface Branch { i: number, end: number, row: TocRow, below: Branch[] }

export function branches(toc: TocRow[]): Branch[] {
	const top: Branch[] = [], path: Branch[] = []
	toc.forEach((row, i) => {
		while (path.length && path.at(-1)!.row.level >= row.level)
			path.pop()
		const b: Branch = { i, end: i, row, below: [] }
		;(path.at(-1)?.below ?? top).push(b)
		path.forEach(p => p.end = i)
		path.push(b)
	})
	return top
}

/** The last entry that starts on the page or before it, -1 for none. */
export const entryAt = (toc: TocRow[], page: number) =>
	toc.reduce((best, row, i) => row.page >= (toc[best]?.page ?? 0) && row.page <= page ? i : best, -1)

export function Contents({ r, onClose }: PanelProps) {
	const { toc } = r.laid, tree = useMemo(() => branches(toc), [toc]), list = useRef<HTMLDivElement>(null)
	const [filter, setFilter] = useState(""), [folds, setFolds] = useState<Record<number, boolean>>({}), [chosen, setChosen] = useState(-1)
	const words = fold(filter)
	// Of two pages the chapter may start on the second. And several entries can start on one page:
	// the one the reader chose stays the current one there.
	const here = r.shown.includes(toc[chosen]?.page ?? -1) ? chosen : entryAt(toc, Math.max(r.page, r.chapter?.from ?? 0))

	useEffect(() => {
		const mine = list.current?.contains(document.activeElement)
		list.current?.querySelector("[aria-current]")?.scrollIntoView({ block: mine ? "nearest" : "center" })
	}, [here, !words])

	const go = (b: Branch) => {
		setChosen(b.i)
		r.go(b.row.page)
		closeSheet(onClose)
	}
	const draw = (some: Branch[], depth = 0) => <ul>{some.map(b => {
		const open = folds[b.i] ?? (toc.length <= MANY || b.i <= here && here <= b.end), text = <><span>{b.row.title}</span>{b.row.page >= 0 && <small>{number(b.row.page + 1)}</small>}</>
		return <li key={b.i}>
			<div className="toc-row" data-branch={b.below.length ? "" : undefined} style={{ "--depth": Math.min(depth, 5) } as CSSProperties}>
				{b.row.page < 0 ? <span className="toc-entry">{text}</span>
					: <button type="button" className="toc-entry" aria-current={b.i === here ? "location" : undefined} onClick={() => go(b)}>{text}</button>}
				{!!b.below.length && <IconButton icon={open ? ChevronDown : ChevronRight} label={t("parts", { title: b.row.title })} aria-expanded={open} onClick={() => setFolds({ ...folds, [b.i]: !open })} />}
			</div>
			{open && !!b.below.length && draw(b.below, depth + 1)}
		</li>
	})}</ul>
	const found = words && toc.flatMap((row, i): Branch[] => fold(row.title).includes(words) ? [{ i, end: i, row, below: [] }] : [])

	return <Panel title={t("title")} side="left" onClose={onClose}>
		{toc.length > MANY && <div className="panel-top"><div className="search"><ListFilter size={18} aria-hidden /><input type="search" value={filter} aria-label={t("filter")} placeholder={t("filter")} onChange={e => setFilter(e.target.value)} /></div></div>}
		{!toc.length && <p className="quiet">{t("empty")}</p>}
		{found && !found.length && <p className="quiet" role="status">{t("none")}</p>}
		<div className="toc" ref={list} data-deep={!words && toc.some(row => row.level > toc[0].level) ? "" : undefined}>{draw(found || tree)}</div>
	</Panel>
}
