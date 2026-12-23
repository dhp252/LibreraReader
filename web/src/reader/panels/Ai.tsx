// What an AI wrote about the book on another device. Reading it here asks no AI.
import { ChevronRight, LoaderCircle, Sparkles } from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import type { PanelProps } from "."
import { engine } from "../../engine/client"
import { strings, when } from "../../i18n"
import { setSettings, useSettings } from "../../state/settings"
import type { AiBook, AiHighlights, AiSummary, Chapter, Passage } from "../../types"
import { Panel, Switch, toast } from "../../ui/kit"
import { CATEGORIES, categoryOf } from "../pages"
import { Markdown } from "./Markdown"
import { chapterTitle, closeSheet, pageNo } from "./parts"

const t = strings({
	title: "AI results", intro: "Made on your other devices. Opening this asks no AI.", show: "Show marked passages on the page",
	goal: "Reading goal", book: "Whole book", here: "You are here", passages: "Key passages", others: "Chapters this copy does not have",
	main: "Main idea", evidence: "Evidence", concept: "Concept", caveat: "Caveat", apply: "Apply", example: "Example", whole: "read in full",
	lost: "This passage was not found in this copy of the book.", empty: "Nothing is stored for this book", phone: "Summaries and key passages made on your phone appear here.",
}, {
	title: "Kết quả AI", intro: "Được tạo trên thiết bị khác của bạn. Mở phần này không gọi AI.", show: "Hiện các đoạn được đánh dấu trên trang",
	goal: "Mục tiêu đọc", book: "Cả cuốn", here: "Bạn đang ở đây", passages: "Đoạn quan trọng", others: "Các chương không có trong bản này",
	main: "Ý chính", evidence: "Dẫn chứng", concept: "Khái niệm", caveat: "Lưu ý", apply: "Áp dụng", example: "Ví dụ", whole: "nên đọc cả đoạn",
	lost: "Không tìm thấy đoạn này trong bản sách này.", empty: "Chưa có gì được lưu cho sách này", phone: "Tóm tắt và đoạn quan trọng tạo trên điện thoại sẽ hiện ở đây.",
})

/** The marked passages of a chapter, those of one idea together, first those without one. */
export function passages(quotes: Passage[]): Passage[] {
	const first = ({ idea }: Passage) => idea ? quotes.findIndex(q => q.idea === idea) : -1
	return quotes.toSorted((a, b) => first(a) - first(b))
}

export interface Stored { key: string, title: string, chapter?: Chapter, summary?: AiSummary, marked?: AiHighlights }

/** The results chapter by chapter in the order of the book, then those of chapters that are not in it. */
export function stored({ summaries = [], highlights = [], chapterKeys = [] }: Partial<AiBook>, chapters: Chapter[]): Stored[] {
	const all = new Map<string, Stored>(), order = [...chapters.map(c => c.key), ...chapterKeys]
	const entry = ({ key, title }: { key: string, title: string }) => all.get(key) ?? all.set(key, { key, title: title || key }).get(key)!
	summaries.filter(s => s.text).forEach(s => entry(s).summary = s)
	highlights.filter(h => h.quotes.length).forEach(h => entry(h).marked = h)
	for (const chapter of chapters)
		if (all.has(chapter.key))
			Object.assign(all.get(chapter.key)!, { chapter, title: chapterTitle(chapter) })
	const at = ({ key }: Stored) => order.indexOf(key) + 1 || Infinity
	return [...all.values()].filter(s => s.key !== "@book").sort((a, b) => at(a) === at(b) ? 0 : at(a) - at(b))
}

export function Ai({ r, onClose }: PanelProps) {
	const { quotes } = useSettings(), list = useMemo(() => stored(r.ai ?? {}, r.laid.chapters), [r.ai, r.laid])
	const book = r.ai?.summaries.find(s => s.key === "@book" && s.text), [first] = useState(r.chapter?.key), start = useRef<HTMLElement>(null)
	const others = list.filter(s => !s.chapter)
	useEffect(() => {
		start.current?.scrollIntoView({ block: "nearest" })
	}, [!list.length]) // the results can come after the panel

	const draw = (some: Stored[]) => some.map(s => {
		const here = s.key === r.chapter?.key
		return <details key={s.key} open={s.key === first}>
			<summary ref={s.key === first ? start : undefined}><span>{s.title}</span>{here && <span className="pill pill-here">{t("here")}</span>}{s.chapter && <small>{pageNo(s.chapter.from)}</small>}<ChevronRight size={18} aria-hidden /></summary>
			{s.summary && <Summary s={s.summary} />}
			{s.marked && <Passages s={s} r={r} onClose={onClose} />}
		</details>
	})
	return <Panel title={t("title")} onClose={onClose}>
		{book || list.length ? <>
			<p className="quiet">{t("intro")}</p>
			{!!r.ai?.highlights.length && <Switch label={t("show")} checked={quotes} onChange={v => setSettings({ quotes: v })} />}
			{r.ai?.goal && <div className="goal"><h3 className="label">{t("goal")}</h3><p>{r.ai.goal}</p></div>}
			{book && <section><h3 className="label">{t("book")}</h3><Summary s={book} /></section>}
			<div className="stored">{draw(list.filter(s => s.chapter))}</div>
			{!!others.length && <section className="stored"><h3>{t("others")}</h3>{draw(others)}</section>}
		</> : <div className="nothing"><Sparkles size={28} strokeWidth={1.5} aria-hidden /><b>{t("empty")}</b><p>{t("phone")}</p></div>}
	</Panel>
}

const By = ({ of: { model, time } }: { of: { model?: string, time?: number } }) => <p className="quiet">{[model, time && when(time)].filter(Boolean).join(" · ")}</p>

const Summary = ({ s }: { s: AiSummary }) => <>
	<Markdown text={s.text} />
	<By of={s} />
</>

function Passages({ s, r, onClose }: PanelProps & { s: Stored }) {
	const all = useMemo(() => passages(s.marked!.quotes), [s.marked]), [busy, setBusy] = useState(-1), latest = useRef(0)
	useEffect(() => () => void latest.current++, [])
	const go = async (i: number) => {
		const mine = ++latest.current
		setBusy(i)
		const page = await pageOf(all[i], s.chapter?.from ?? 0, r.laid.pages, r.opened.flow, () => mine === latest.current).catch(() => -1)
		if (mine !== latest.current)
			return
		setBusy(-1)
		if (page < 0)
			return void toast(t("lost"))
		r.go(page)
		closeSheet(onClose)
	}
	return <>
		<h4 className="label">{t("passages")}</h4>
		<ul>{all.map((q, i) => {
			const kind = categoryOf(q)
			return <li key={i}><button type="button" className="entry" aria-busy={i === busy} onClick={() => go(i)}>
				{q.category && <small><i className="colour" style={{ backgroundColor: kind && CATEGORIES[kind] }} />{kind ? t(kind) : q.category}{q.whole && " · " + t("whole")}{i === busy && <LoaderCircle className="spin" size={14} aria-hidden />}</small>}
				{q.idea && q.idea !== all[i - 1]?.idea && <b>{q.idea}</b>}
				<span className="words" data-whole={q.whole}>{q.text}</span>
			</button></li>
		})}</ul>
		<By of={s.marked!} />
	</>
}

/** Looks through the pages for a passage by the rule that colours it there. The page the phone noted only holds for fixed pages. */
async function pageOf({ text, page: noted = -1 }: Passage, from: number, pages: number, flow: boolean, wanted: () => boolean) {
	const has = async (page: number) => (await engine.overlay({ page, quotes: [text] })).quotes.length > 0
	if (!flow && noted >= 0 && noted < pages && await has(noted))
		return noted
	// its chapter first; it can also stand on the page where the next one begins, or in one of several short chapters
	for (let i = 0; i < pages && wanted(); i++)
		if (await has((from + i) % pages))
			return (from + i) % pages
	return -1
}
