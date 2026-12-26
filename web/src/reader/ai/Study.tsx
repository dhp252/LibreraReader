// "Study this book": the plan of a studied book, the reader's answers, and what the AI says to them.
import { ChevronRight } from "lucide-react"
import { useEffect, useId, useMemo, useRef, useState } from "react"
import { studied } from "../../core/asking"
import { study, type Branch, type Study as Data } from "../../core/tools"
import { strings } from "../../i18n"
import { tell } from "../../screens/Shell"
import { data as store } from "../../state/data"
import type { Chapter, Mark } from "../../types"
import { Button, Segments } from "../../ui/kit"
import type { Reading } from "../contract"
import type { PanelProps } from "../panels"
import { Markdown } from "../panels/Markdown"
import { closeSheet } from "../panels/parts"
import { Make, type Wanted } from "./making"
import { By, None, Quote, Tool, useGoal, useJump, type Jump } from "./parts"

const t = strings({
	thesis: "What the book argues", goal: "Reading goal", counts: "Read {read} · Skim {skim} · Skip {skip}", time: "About {some} instead of {all}.", minutes: "{n} min", hours: "{h} h {m} min",
	label: "How to read it", read: "Read closely", skim: "Skim", skip: "Skip", here: "You are here", go: "Go to the chapter", questions: "Read for", right: "right", partly: "partly", missed: "missed", map: "Mind map", recall: "What you remembered", left: "You did not mention",
	plan: "Skim the book and make a plan", again: "Make the plan again", stop: "Stop studying", stopX: "The plan and your answers stay. Your phone no longer asks after each chapter.", on: "Study it again",
	answer: "Answer the questions", change: "Change your answers", done: "Done", more: "Anything else you remember?", check: "Check", recheck: "Check again", add: "Add the chapter to the mind map", rebuild: "Make the mind map again",
	look: "Look back", lookX: "What do you still remember of this book?", empty: "Write what you remember first.",
}, {
	thesis: "Cuốn sách lập luận điều gì", goal: "Mục tiêu đọc", counts: "Đọc kỹ {read} · Đọc lướt {skim} · Bỏ qua {skip}", time: "Khoảng {some} thay vì {all}.", minutes: "{n} phút", hours: "{h} giờ {m} phút",
	label: "Đọc thế nào", read: "Đọc kỹ", skim: "Đọc lướt", skip: "Bỏ qua", here: "Bạn đang ở đây", go: "Tới chương này", questions: "Đọc để tìm", right: "đúng", partly: "đúng một phần", missed: "bỏ sót", map: "Sơ đồ tư duy", recall: "Những gì bạn nhớ được", left: "Bạn chưa nhắc tới",
	plan: "Đọc lướt cả cuốn và lập kế hoạch", again: "Lập lại kế hoạch", stop: "Ngừng học", stopX: "Kế hoạch và câu trả lời của bạn vẫn còn. Điện thoại sẽ không hỏi sau mỗi chương nữa.", on: "Học tiếp cuốn này",
	answer: "Trả lời các câu hỏi", change: "Sửa câu trả lời", done: "Xong", more: "Bạn còn nhớ gì nữa không?", check: "Kiểm tra", recheck: "Kiểm tra lại", add: "Thêm chương vào sơ đồ tư duy", rebuild: "Dựng lại sơ đồ tư duy",
	look: "Nhìn lại", lookX: "Bạn còn nhớ gì về cuốn sách này?", empty: "Hãy viết những gì bạn nhớ trước.",
})
const long = (n: number) => n < 60 ? t("minutes", { n }) : t("hours", { h: Math.floor(n / 60), m: n % 60 })
type Part = Data["chapters"][number]

/** The chapters of a studied book in this layout: a long part is studied by the chapters in it. */
const partsOf = (study: string, { toc, pages }: Pick<Reading["laid"], "toc" | "pages">): Chapter[] => studied(study, toc, pages).map(([from, to, title, key]) => ({ from, to, title, key }))
/** The reader's marks in a chapter, as the phone tells them to the AI. */
export const marksIn = (marks: { mark: Mark, page?: number }[], { from, to }: Pick<Chapter, "from" | "to">) =>
	marks.filter(({ mark: { k, q, note }, page = -1 }) => k !== "ink" && page >= from && page < to && (q?.trim() || note?.trim())).slice(0, 30).map(({ mark: { q, note } }) => [q?.trim() && `"${q.trim()}"`, note?.trim() && `(note: ${note.trim()})`].filter(Boolean).join(" "))

export function Study(p: PanelProps) {
	const { r } = p, { study: text } = r.aiFiles, data = useMemo(() => study(r.aiFiles), [r.aiFiles]), parts = useMemo(() => text ? partsOf(text, r.laid) : [], [text, r.laid]), here = parts.findLast(c => r.page >= c.from && r.page < c.to)?.key ?? r.chapter?.key
	const jump = useJump(p), [first] = useState(r.about ?? here), start = useRef<HTMLElement>(null), goal = useGoal(p), make: Wanted = { r, row: "STUDY", jobs: ["preview"] }
	useEffect(() => {
		start.current?.scrollIntoView({ block: "nearest" })
	}, [!data])
	/** Every chapter is an entry of its own, so that answers given on two devices both stay. */
	const change = (key: string, some: object) => store.saveAi(r.book.key, "ai/study", key, { ...(JSON.parse(text) as Record<string, object>)[key], ...some }).catch(tell)
	return <Tool row="STUDY" {...p}>
		{data ? <>
			{data.thesis && <div className="goal"><h3 className="label">{t("thesis")}</h3><p className="words">{data.thesis}</p></div>}
			{data.goal && <section><h3 className="label">{t("goal")}</h3><p>{data.goal}</p></section>}
			<p>{t("counts", { read: data.read, skim: data.skim, skip: data.skip })}{data.minutes > 0 && data.minutes < data.fullMinutes && <span className="quiet"> · {t("time", { some: long(data.minutes), all: long(data.fullMinutes) })}</span>}</p>
			<div className="stored">{data.chapters.map(c => {
				const own = parts.find(x => x.key === c.key)
				return <details key={c.key} open={c.key === first}>
					<summary ref={c.key === first ? start : undefined}><span>{c.title}<small>{c.line}</small><span className="pills">{c.key === here && <span className="pill pill-here">{t("here")}</span>}<span className="pill" data-label={c.label}>{t(c.label)}</span></span></span><ChevronRight size={18} aria-hidden /></summary>
					<Segments label={t("label")} value={c.label} options={(["read", "skim", "skip"] as const).map(value => ({ value, label: t(value) }))} onChange={label => void change(c.key, { label, mine: true })} />
					<One of={c} own={own} r={r} jump={jump} change={change} />
					{own && <Button onClick={() => {
						r.go(own.from)
						closeSheet(p.onClose)
					}}>{t("go")}</Button>}
				</details>
			})}</div>
			{data.chapters.some(c => c.branch?.length) && <Look r={r} />}
			<By of={data} />
			<Make {...make} label={t("again")} sends="book" before={goal.keep} redo>{goal.field}</Make>
			<div className="make"><div className="buttons"><Button onClick={() => void change("@book", { on: !data.on })}>{t(data.on ? "stop" : "on")}</Button></div>{data.on && <p className="quiet">{t("stopX")}</p>}</div>
		</> : <None row="STUDY"><Make {...make} label={t("plan")} sends="book" before={goal.keep}>{goal.field}</Make></None>}
	</Tool>
}

interface OneOf { of: Part, own?: Chapter, r: Reading, jump: Jump, change: (key: string, some: object) => Promise<unknown> }
function One({ of: c, own, r, jump, change }: OneOf) {
	const [open, setOpen] = useState(false), answered = c.a.some(a => a.trim()) || !!c.recall
	return <div className="person">
		{c.reason && <p>{c.reason}</p>}
		{open && own ? <Answers of={c} own={own} r={r} change={change} onDone={() => setOpen(false)} /> : <>
			{!!c.q.length && <><h4 className="label">{t("questions")}</h4><ol className="asked">{c.q.map((q, i) => {
				const found = c.fb?.items.find(f => f.q === i)
				return <li key={i}><p>{q}</p>{c.a[i]?.trim() && <p className="yours">{c.a[i]}</p>}{found && <><p className="quiet"><b>{t(found.v as "right")}</b>{found.note && ` · ${found.note}`}</p><Quote text={found.quote} page={found.p} jump={jump} /></>}</li>
			})}</ol></>}
			{c.fb?.text && <Markdown text={c.fb.text} />}
			{c.recall && <><h4 className="label">{t("recall")}</h4><p className="yours">{c.recall}</p></>}
			{c.fb?.recall && <><h4 className="label">{t("left")}</h4><p>{c.fb.recall}</p></>}
			{own && <Button onClick={() => setOpen(true)}>{t(answered ? "change" : "answer")}</Button>}
		</>}
		{!!c.branch?.length && <details className="more"><summary>{t("map")}</summary><Tree of={c.branch} jump={jump} /></details>}
	</div>
}

/** The questions with a box each. What is typed is kept when a box is left, also without asking the AI. */
function Answers({ of: c, own, r, change, onDone }: Omit<OneOf, "jump"> & { own: Chapter, onDone: () => void }) {
	const [typed, setTyped] = useState<Record<number, string>>({}), [more, setMore] = useState<string>(), id = useId(), { checked } = c, [was] = useState(checked)
	const answers = c.q.map((_, i) => (typed[i] ?? c.a[i] ?? "").trim()), said = (more ?? c.recall).trim(), any = !!said || answers.some(Boolean)
	const keep = () => said === c.recall.trim() && answers.every((a, i) => a === (c.a[i] ?? "").trim()) ? undefined : change(c.key, { a: answers, recall: said })
	const last = useRef(keep)
	last.current = keep
	useEffect(() => () => void last.current(), [])
	useEffect(() => {
		if (checked > was)
			onDone() // what the AI said to them shows in their place
	}, [checked])
	const make: Wanted = { r, row: "STUDY", jobs: ["check"], chapter: own, more: { answers, said, marks: marksIn(r.marks, own) }, read: (_, need, at) => r.read(laid => partsOf(r.aiFiles.study, laid).find(x => x.key === c.key), need, at) }
	return <Make {...make} label={t(any ? checked ? "recheck" : "check" : c.branch?.length ? "rebuild" : "add")} before={async () => keep()} beside={<Button onClick={onDone}>{t("done")}</Button>}>
		<ol className="asked" onBlur={keep}>{c.q.map((q, i) => <li key={i}><div className="field"><label htmlFor={id + i}>{q}</label><textarea id={id + i} rows={2} value={typed[i] ?? c.a[i] ?? ""} onChange={e => setTyped({ ...typed, [i]: e.target.value })} /></div></li>)}</ol>
		<div className="field" onBlur={keep}><label htmlFor={id}>{t("more")}</label><textarea id={id} rows={2} value={more ?? c.recall} onChange={e => setMore(e.target.value)} /></div>
	</Make>
}

/** What is still there of the whole book: checked against its mind map, and shown, not kept. */
function Look({ r }: { r: Reading }) {
	const [said, setSaid] = useState(""), id = useId()
	return <details className="more"><summary>{t("look")}</summary>
		<Make r={r} row="STUDY" jobs={["back"]} more={{ said: said.trim() }} label={t("check")} sends="words" lacks={said.trim() ? undefined : t("empty")}>
			<div className="field"><label htmlFor={id}>{t("lookX")}</label><textarea id={id} rows={5} value={said} onChange={e => setSaid(e.target.value)} /></div>
		</Make>
	</details>
}
const Tree = ({ of, jump }: { of: Branch[], jump: Jump }) => <ul className="branch">{of.map((b, i) => <li key={i}>{b.quote ? <button type="button" aria-busy={jump.busy === b.quote} onClick={() => void jump.to(b.quote, b.p)}>{b.text}</button> : b.text}{!!b.kids?.length && <Tree of={b.kids} jump={jump} />}</li>)}</ul>
