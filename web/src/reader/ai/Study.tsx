// "Study this book": the plan of a studied book, and what the reader answered on the phone.
import { ChevronRight } from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import { study, type Branch, type Study as Data } from "../../core/tools"
import { strings } from "../../i18n"
import { Button } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { closeSheet } from "../panels/parts"
import { By, None, Quote, Tool, useJump, type Jump } from "./parts"

const t = strings({
	thesis: "What the book argues", goal: "Reading goal", counts: "Read {read} · Skim {skim} · Skip {skip}", time: "About {some} instead of {all}.", minutes: "{n} min", hours: "{h} h {m} min",
	read: "Read closely", skim: "Skim", skip: "Skip", here: "You are here", go: "Go to the chapter", questions: "Read for", answers: "Your answers", none: "Not answered yet: answer on your phone.", right: "right", partly: "partly", missed: "missed", map: "Mind map", recall: "What you remembered", left: "You did not mention",
}, {
	thesis: "Cuốn sách lập luận điều gì", goal: "Mục tiêu đọc", counts: "Đọc kỹ {read} · Đọc lướt {skim} · Bỏ qua {skip}", time: "Khoảng {some} thay vì {all}.", minutes: "{n} phút", hours: "{h} giờ {m} phút",
	read: "Đọc kỹ", skim: "Đọc lướt", skip: "Bỏ qua", here: "Bạn đang ở đây", go: "Tới chương này", questions: "Đọc để tìm", answers: "Câu trả lời của bạn", none: "Chưa trả lời: hãy trả lời trên điện thoại.", right: "đúng", partly: "đúng một phần", missed: "bỏ sót", map: "Sơ đồ tư duy", recall: "Những gì bạn nhớ được", left: "Bạn chưa nhắc tới",
})
const long = (n: number) => n < 60 ? t("minutes", { n }) : t("hours", { h: Math.floor(n / 60), m: n % 60 })

export function Study(p: PanelProps) {
	const { r } = p, data = useMemo(() => study(r.aiFiles), [r.aiFiles]), jump = useJump(p), [first] = useState(r.chapter?.key), start = useRef<HTMLElement>(null)
	useEffect(() => {
		start.current?.scrollIntoView({ block: "nearest" })
	}, [!data])
	return <Tool row="STUDY" {...p}>
		{data ? <>
			{data.thesis && <div className="goal"><h3 className="label">{t("thesis")}</h3><p className="words">{data.thesis}</p></div>}
			{data.goal && <section><h3 className="label">{t("goal")}</h3><p>{data.goal}</p></section>}
			<p>{t("counts", { read: data.read, skim: data.skim, skip: data.skip })}{data.minutes > 0 && data.minutes < data.fullMinutes && <span className="quiet"> · {t("time", { some: long(data.minutes), all: long(data.fullMinutes) })}</span>}</p>
			<div className="stored">{data.chapters.map(c => {
				const own = r.laid.chapters.find(x => x.key === c.key)
				return <details key={c.key} open={c.key === first}>
					<summary ref={c.key === first ? start : undefined}><span>{c.title}<small>{c.line}</small><span className="pills">{c.key === r.chapter?.key && <span className="pill pill-here">{t("here")}</span>}<span className="pill" data-label={c.label}>{t(c.label)}</span></span></span><ChevronRight size={18} aria-hidden /></summary>
					<One of={c} jump={jump} />
					{own && <Button onClick={() => {
						r.go(own.from)
						closeSheet(p.onClose)
					}}>{t("go")}</Button>}
				</details>
			})}</div>
			<By of={data} />
		</> : <None row="STUDY" />}
	</Tool>
}

function One({ of: c, jump }: { of: Data["chapters"][number], jump: Jump }) {
	const answered = c.a.some(a => a.trim()) || c.recall
	return <div className="person">
		{c.reason && <p>{c.reason}</p>}
		{!!c.q.length && <><h4 className="label">{t("questions")}</h4><ol className="asked">{c.q.map((q, i) => {
			const found = c.fb?.items.find(f => f.q === i)
			return <li key={i}><p>{q}</p>{c.a[i]?.trim() && <p className="yours">{c.a[i]}</p>}{found && <><p className="quiet"><b>{t(found.v as "right")}</b>{found.note && ` · ${found.note}`}</p><Quote text={found.quote} page={found.p} jump={jump} /></>}</li>
		})}</ol>{!answered && <p className="quiet">{t("none")}</p>}</>}
		{c.recall && <><h4 className="label">{t("recall")}</h4><p className="yours">{c.recall}</p></>}
		{c.fb?.recall && <><h4 className="label">{t("left")}</h4><p>{c.fb.recall}</p></>}
		{c.fb?.text && <p>{c.fb.text}</p>}
		{!!c.branch?.length && <details className="more"><summary>{t("map")}</summary><Tree of={c.branch} jump={jump} /></details>}
	</div>
}
const Tree = ({ of, jump }: { of: Branch[], jump: Jump }) => <ul className="branch">{of.map((b, i) => <li key={i}>{b.quote ? <button type="button" aria-busy={jump.busy === b.quote} onClick={() => void jump.to(b.quote, b.p)}>{b.text}</button> : b.text}{!!b.kids?.length && <Tree of={b.kids} jump={jump} />}</li>)}</ul>
