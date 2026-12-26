// The key passages: those of a chapter, and of the whole book.
import { ChevronRight } from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import { drop, useUnfinished } from "../../ai/long"
import { marks } from "../../core/asking"
import { strings } from "../../i18n"
import { setSettings, useSettings } from "../../state/settings"
import type { AiBook, AiHighlights, Passage } from "../../types"
import { Button, Switch } from "../../ui/kit"
import { CATEGORIES, categoryOf, type Category } from "../pages"
import type { PanelProps } from "../panels"
import { pageNo } from "../panels/parts"
import { chaptersOf, type About } from "./chapters"
import { Make, useRun, type Wanted } from "./making"
import { Busy, By, ChapterPick, None, Tool, useChapter, useGoal, useJump } from "./parts"
import { Chapters, LeftOut } from "./whole"

const t = strings({
	show: "Show marked passages on the page", goal: "Reading goal", here: "You are here", others: "Chapters this copy does not have", markedOnes: "Marked chapters",
	none: "{n} chapter, not marked yet.|{n} chapters, none marked yet.", noneX: "The AI reads one chapter after the other and marks its key passages. Each chapter is kept as soon as it is done.", some: "{n} of {of} chapters are marked.", all: "All {of} chapters are marked.", renewed: "{n} of {of} chapters are marked again.", older: "The others still have their older passages.", keepOlder: "Keep the older ones", ideas: "{n} idea so far.|{n} ideas so far.", allIdeas: "{n} idea in all.|{n} ideas in all.", left: "{n} chapter is left.|{n} chapters are left.",
	markBook: "Mark the whole book", goOn: "Go on with the {n} left", againBook: "Mark all chapters again", againX: "The AI reads the whole book once more. The passages of each chapter are replaced as soon as it is done.",
	sends: "Sends the text of this {n} chapter to {service} with your key.|Sends the text of these {n} chapters to {service} with your key.", side: "The contents, the index and the copyright page are left out.", soon: "The marks show on the page as soon as their chapter is done.",
	clean: "The AI found nothing to mark in this chapter.", mark: "Mark this chapter", again: "Mark it again",
	main: "Main idea", evidence: "Evidence", concept: "Concept", caveat: "Caveat", apply: "Apply", example: "Example", whole: "read in full",
}, {
	show: "Hiện các đoạn được đánh dấu trên trang", goal: "Mục tiêu đọc", here: "Bạn đang ở đây", others: "Các chương không có trong bản này", markedOnes: "Các chương đã đánh dấu",
	none: "{n} chương, chưa chương nào được đánh dấu.", noneX: "AI đọc lần lượt từng chương và đánh dấu các đoạn quan trọng. Chương nào xong là được lưu ngay.", some: "Đã đánh dấu {n} trên {of} chương.", all: "Cả {of} chương đã được đánh dấu.", renewed: "Đã đánh dấu lại {n} trên {of} chương.", older: "Các chương khác vẫn còn các đoạn cũ.", keepOlder: "Giữ các đoạn cũ", ideas: "Đến giờ có {n} ý.", allIdeas: "Tất cả có {n} ý.", left: "Còn {n} chương.",
	markBook: "Đánh dấu cả cuốn", goOn: "Làm tiếp {n} chương còn lại", againBook: "Đánh dấu lại mọi chương", againX: "AI sẽ đọc lại cả cuốn sách. Chương nào xong thì các đoạn mới thay cho các đoạn cũ của chương đó.",
	sends: "Gửi chữ của {n} chương này tới {service} bằng khóa của bạn.", side: "Mục lục, bảng tra cứu và trang bản quyền được bỏ qua.", soon: "Chương nào xong thì các đoạn của nó hiện ngay trên trang.",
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
	const { chapters } = r.laid, { key } = r.book, rest = useUnfinished("marks", key), run = useRun("marks", key), goal = useGoal(p)
	const stages = useMemo(() => marks(r.aiFiles.ai, chapters, rest?.since, rest?.none), [r.aiFiles.ai, chapters, rest?.since, rest?.none])
	const todo = chapters.filter((_, i) => stages[i][0] === "todo"), of = stages.filter(([s]) => s !== "side").length, n = of - todo.length, ideas = stages.reduce((sum, [stage, some]) => sum + (stage === "done" ? some : 0), 0)
	const make = { r, row: "MARK_BOOK", jobs: [], whole: { what: "marks", since: rest?.since, none: rest?.none, left: rest?.left } } satisfies Wanted, says = (n: number) => [t("sends", { n, service: "{service}" }), of < chapters.length && t("side")].filter(Boolean).join(" ")
	const renews = !!rest?.since && !!todo.length, own = list.filter(c => c.chapter), others = list.filter(c => !c.chapter), [first] = useState(r.chapter?.key), start = useRef<HTMLElement>(null)
	useEffect(() => {
		start.current?.scrollIntoView({ block: "nearest" })
	}, [!list.length]) // the results can come after the panel
	const draw = (some: (About & { of: AiHighlights })[]) => some.map(({ key, title, chapter, of }) => <details key={key} open={key === first}>
		<summary ref={key === first ? start : undefined}><span>{title}</span>{key === r.chapter?.key && <span className="pill pill-here">{t("here")}</span>}{chapter && <small>{pageNo(chapter.from)}</small>}<ChevronRight size={18} aria-hidden /></summary>
		<List {...p} of={of} from={chapter?.from} />
	</details>)
	return <Tool row="MARK_BOOK" {...p}>
		{!run && <p>{renews ? <><b>{t("renewed", { n, of })}</b> {t("older")}</> : n ? <><b>{t(todo.length ? "some" : "all", { n, of })}</b> {t(todo.length ? "ideas" : "allIdeas", { n: ideas })} {!!todo.length && t("left", { n: todo.length })}</> : <><b>{t("none", { n: of })}</b> {t("noneX")}</>}</p>}
		{todo.length || run ? <Make {...make} label={n || renews ? t("goOn", { n: todo.length }) : t("markBook")} before={n || renews ? undefined : goal.keep} says={says(todo.length)} beside={renews && !run && <Button onClick={() => drop("marks", key)}>{t("keepOlder")}</Button>}>{!n && !renews && goal.field}</Make>
			: <Make {...make} label={t("againBook")} before={goal.keep} says={says(of)} redo={t("againX")} fresh>{goal.field}</Make>}
		{!run && <LeftOut what="marks" book={key} todo={todo} />}
		{run?.far && <><Chapters task={run} chapters={chapters} stages={stages} /><p className="quiet">{t("soon")}</p></>}
		{!run && !!list.length && <>
			<Top r={r} />
			{!!own.length && <section className="stored"><h3>{t("markedOnes")}</h3>{draw(own)}</section>}
			{!!others.length && <section className="stored"><h3>{t("others")}</h3>{draw(others)}</section>}
		</>}
	</Tool>
}
