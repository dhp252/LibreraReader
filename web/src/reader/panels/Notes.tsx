// The marks, notes and bookmarks of the book, made on the phone and only shown here.
import { Bookmark as Ribbon } from "lucide-react"
import { useEffect, useRef, useState, type Ref } from "react"
import type { PanelProps } from "."
import { strings, when } from "../../i18n"
import type { Mark } from "../../types"
import { Panel, Segments } from "../../ui/kit"
import type { Reading } from "../contract"
import { closeSheet, pageNo } from "./parts"

const t = strings({
	title: "Notes and marks", show: "Show",
	all: "All {n}", marks: "Marks {n}", notes: "Notes {n}", bookmarks: "Bookmarks {n}",
	highlight: "Highlight", underline: "Underline", strike: "Strikethrough", ink: "Pen", bookmark: "Bookmark",
	lost: "Not found in this copy of the book", none: "This book has none.",
	empty: "Nothing here yet", phone: "Marks, notes and bookmarks you make on your phone appear here.",
}, {
	title: "Ghi chú và đánh dấu", show: "Hiện",
	all: "Tất cả {n}", marks: "Đánh dấu {n}", notes: "Ghi chú {n}", bookmarks: "Dấu trang {n}",
	highlight: "Tô sáng", underline: "Gạch chân", strike: "Gạch ngang", ink: "Nét bút", bookmark: "Dấu trang",
	lost: "Không tìm thấy trong bản sách này", none: "Không có mục nào.",
	empty: "Chưa có gì", phone: "Đánh dấu, ghi chú và dấu trang bạn tạo trên điện thoại sẽ hiện ở đây.",
})

export interface Item { id: string, kind: Mark["k"] | "bookmark", page?: number, t: number, words?: string, note?: string, colour?: string }

const FILTERS = {
	all: () => true,
	marks: (i: Item) => i.kind !== "bookmark",
	notes: (i: Item) => !!i.note,
	bookmarks: (i: Item) => i.kind === "bookmark",
}

/** One list in the order of the book; what has no page here stands at the end. */
export function inOrder({ marks, bookmarks }: Pick<Reading, "marks" | "bookmarks">): Item[] {
	const at = ({ page = -1 }: Item) => page < 0 ? Number.MAX_VALUE : page
	return [
		...marks.map(({ mark: m, page }): Item => ({ id: m.id, kind: m.k, page, t: m.t, words: m.q, note: m.note?.trim(), colour: m.col })),
		...bookmarks.map(({ bookmark: b, page }): Item => ({ id: "b" + b.t, kind: "bookmark", page, t: b.t, words: b.text })),
	].sort((a, b) => at(a) - at(b))
}

export function Notes({ r, onClose }: PanelProps) {
	const [filter, setFilter] = useState<keyof typeof FILTERS>("all"), items = inOrder(r), shown = items.filter(FILTERS[filter])
	const lost = shown.filter(i => i.page === -1), list = useRef<HTMLUListElement>(null), { chosen } = r
	const here = shown.filter(i => r.shown.includes(i.page!)).map(i => i.id).join(), hidden = !!chosen && !shown.some(i => i.id === chosen.id)
	useEffect(() => {
		if (hidden)
			setFilter("all")
	}, [chosen, hidden])
	useEffect(() => { // the mark that was clicked, else what stands on the page
		const clicked = list.current?.querySelector("[data-chosen]"), first = list.current?.querySelector("[aria-current]")
		if (clicked)
			clicked.scrollIntoView({ block: "center" })
		else
			first?.scrollIntoView({ block: "nearest" })
	}, [chosen, hidden, here])
	const draw = (some: Item[], ref?: Ref<HTMLUListElement>) => <ul ref={ref}>{some.map(i => <li key={i.id}>{i.page === -1 ? <div className="entry"><Text i={i} /></div>
		: <button type="button" className="entry" disabled={i.page == null} aria-current={r.shown.includes(i.page!) ? "true" : undefined} data-chosen={i.id === chosen?.id || undefined} onClick={() => {
			r.go(i.page!)
			closeSheet(onClose)
		}}><Text i={i} /></button>}</li>)}</ul>

	return <Panel title={t("title")} onClose={onClose}>
		{items.length ? <>
			<div className="chips panel-top"><Segments label={t("show")} value={filter} onChange={setFilter} options={(Object.keys(FILTERS) as (keyof typeof FILTERS)[]).map(value => ({ value, label: t(value, { n: items.filter(FILTERS[value]).length }) }))} /></div>
			{!shown.length && <p className="quiet">{t("none")}</p>}
			{draw(shown.filter(i => i.page !== -1), list)}
			{!!lost.length && <section><h3>{t("lost")}</h3>{draw(lost)}</section>}
		</> : <div className="nothing"><Ribbon size={28} strokeWidth={1.5} aria-hidden /><b>{t("empty")}</b><p>{t("phone")}</p></div>}
	</Panel>
}

const Text = ({ i }: { i: Item }) => <>
	<small>
		{i.kind === "bookmark" ? <Ribbon size={14} aria-hidden /> : <i className="colour" style={{ backgroundColor: i.colour }} />}
		{i.page != null && i.page >= 0 && pageNo(i.page) + " · "}{t(i.kind)}<time>{when(i.t)}</time>
	</small>
	{i.words && <span className="words">{i.words}</span>}
	{i.note && <span>{i.note}</span>}
</>
