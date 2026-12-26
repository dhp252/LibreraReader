// The key passages: those of a chapter, and of the whole book.
import { ChevronRight } from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import { strings } from "../../i18n"
import { setSettings, useSettings } from "../../state/settings"
import type { AiBook, AiHighlights, Passage } from "../../types"
import { Switch } from "../../ui/kit"
import { CATEGORIES, categoryOf, type Category } from "../pages"
import type { PanelProps } from "../panels"
import { pageNo } from "../panels/parts"
import { chaptersOf, type About } from "./chapters"
import { Make, type Wanted } from "./making"
import { Busy, By, ChapterPick, None, Tool, useChapter, useGoal, useJump } from "./parts"

const t = strings({
	show: "Show marked passages on the page", goal: "Reading goal", here: "You are here", others: "Chapters this copy does not have", some: "{n} of {of} chapters are marked.",
	clean: "The AI found nothing to mark in this chapter.", mark: "Mark this chapter", again: "Mark it again",
	main: "Main idea", evidence: "Evidence", concept: "Concept", caveat: "Caveat", apply: "Apply", example: "Example", whole: "read in full",
}, {
	show: "Hiện các đoạn được đánh dấu trên trang", goal: "Mục tiêu đọc", here: "Bạn đang ở đây", others: "Các chương không có trong bản này", some: "Đã đánh dấu {n} trên {of} chương.",
	clean: "AI không thấy gì cần đánh dấu trong chương này.", mark: "Đánh dấu chương này", again: "Đánh dấu lại",
	main: "Ý chính", evidence: "Dẫn chứng", concept: "Khái niệm", caveat: "Lưu ý", apply: "Áp dụng", example: "Ví dụ", whole: "nên đọc cả đoạn",
})
export const nameOfKind = () => Object.fromEntries((Object.keys(CATEGORIES) as Category[]).map(k => [k, t(k)])) as Record<Category, string>

/** The marked passages of a chapter, those of one idea together, first those without one. */
export function passages(quotes: Passage[]): Passage[] {
	const first = ({ idea }: Passage) => idea ? quotes.findIndex(q => q.idea === idea) : -1
	return quotes.toSorted((a, b) => first(a) - first(b))
}
const markedIn = (ai: AiBook | null, key: string) => ai?.highlights.find(h => h.key === key && h.quotes.length)

/** Whether they are coloured on the page, and what they were chosen for. */
function Top({ r }: Pick<PanelProps, "r">) {
	const { quotes } = useSettings()
	return <>
		<Switch label={t("show")} checked={quotes} onChange={v => setSettings({ quotes: v })} />
		{r.ai?.goal && <div className="goal"><h3 className="label">{t("goal")}</h3><p>{r.ai.goal}</p></div>}
	</>
}

function List({ of, from, ...p }: PanelProps & { of: AiHighlights, from?: number }) {
	const all = useMemo(() => passages(of.quotes), [of]), jump = useJump(p, from)
	return <>
		<ul>{all.map((q, i) => {
			const kind = categoryOf(q)
			return <li key={i}><button type="button" className="entry" aria-busy={jump.busy === q.text} onClick={() => void jump.to(q.text, q.page)}>
				{q.category && <small><i className="colour" style={{ backgroundColor: kind && CATEGORIES[kind] }} />{kind ? t(kind) : q.category}{q.whole && " · " + t("whole")}{jump.busy === q.text && <Busy />}</small>}
				{q.idea && q.idea !== all[i - 1]?.idea && <b>{q.idea}</b>}
				<span className="words" data-whole={q.whole}>{q.text}</span>
			</button></li>
		})}</ul>
		<By of={of} />
	</>
}

export function Passages(p: PanelProps) {
	const at = useChapter(p, "MARK_CHAPTER"), of = markedIn(p.r.ai, at.key), clean = !of && at.made[at.list.indexOf(at.now!)], goal = useGoal(p), make: Wanted = { r: p.r, row: "MARK_CHAPTER", jobs: ["passages"], chapter: at.now }
	const again = at.now?.chapter && <Make {...make} label={t("again")} before={goal.keep} redo>{goal.field}</Make>
	return <Tool row="MARK_CHAPTER" {...p}>
		<ChapterPick of={at} />
		{of ? <><Top r={p.r} /><div><List key={at.key} {...p} of={of} from={at.now?.chapter?.from} /></div>{again}</> : clean ? <><p>{t("clean")}</p>{again}</> : <None row="MARK_CHAPTER" of={at}><Make {...make} label={t("mark")} before={goal.keep}>{goal.field}</Make></None>}
	</Tool>
}

export function Marked(p: PanelProps) {
	const { r } = p, list = useMemo(() => chaptersOf(r.ai, r.aiFiles, r.laid.chapters).flatMap(c => {
		const of = markedIn(r.ai, c.key)
		return of ? [{ ...c, of }] : []
	}), [r.ai, r.aiFiles, r.laid])
	const own = list.filter(c => c.chapter), others = list.filter(c => !c.chapter), [first] = useState(r.chapter?.key), start = useRef<HTMLElement>(null)
	useEffect(() => {
		start.current?.scrollIntoView({ block: "nearest" })
	}, [!list.length]) // the results can come after the panel
	const draw = (some: (About & { of: AiHighlights })[]) => some.map(({ key, title, chapter, of }) => <details key={key} open={key === first}>
		<summary ref={key === first ? start : undefined}><span>{title}</span>{key === r.chapter?.key && <span className="pill pill-here">{t("here")}</span>}{chapter && <small>{pageNo(chapter.from)}</small>}<ChevronRight size={18} aria-hidden /></summary>
		<List {...p} of={of} from={chapter?.from} />
	</details>)
	return <Tool row="MARK_BOOK" {...p}>
		{list.length ? <>
			<Top r={r} />
			<p className="quiet">{t("some", { n: own.length, of: r.laid.chapters.length })}</p>
			<div className="stored">{draw(own)}</div>
			{!!others.length && <section className="stored"><h3>{t("others")}</h3>{draw(others)}</section>}
		</> : <None row="MARK_BOOK" />}
	</Tool>
}
