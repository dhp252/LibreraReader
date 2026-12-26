// "Skeleton first": the argument of the book before reading it, and where the reader is in it.
import { useMemo, useState } from "react"
import { skeleton, type Skeleton as Data } from "../../core/tools"
import { strings } from "../../i18n"
import { Segments } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { pageNo } from "../panels/parts"
import { Make, type Wanted } from "./making"
import { By, None, placeOf, Tool } from "./parts"

const t = strings({
	length: "Length of the skeleton", line: "1 line", paragraph: "1 paragraph", map: "Chapter map", ends: "Where the book ends up", conclusionIn: "The conclusion is in {part}.", here: "You are here", conclusion: "Conclusion", optional: "Optional",
	study: "From the study preview of this book. The AI skeleton adds the parts, the conclusion and what is optional.", chapters: "{n} chapter|{n} chapters", make: "Make the skeleton", again: "Make it again",
}, {
	length: "Độ dài khung sườn", line: "1 câu", paragraph: "1 đoạn", map: "Bản đồ chương", ends: "Cuốn sách đi tới đâu", conclusionIn: "Kết luận nằm ở {part}.", here: "Bạn đang ở đây", conclusion: "Kết luận", optional: "Có thể bỏ qua",
	study: "Lấy từ phần xem trước của chế độ học. Khung sườn do AI tạo có thêm các phần, kết luận và những gì có thể bỏ qua.", chapters: "{n} chương", make: "Dựng khung sườn", again: "Dựng lại",
})

export function Skeleton(p: PanelProps) {
	const { r } = p, at = placeOf(r), data = useMemo(() => skeleton(r.aiFiles, at), [r.aiFiles, r.laid, at.page]), [level, setLevel] = useState<"line" | "paragraph" | "map">("map")
	const make: Wanted = { r, row: "SKELETON", jobs: ["skeleton"] }
	if (!data)
		return <Tool row="SKELETON" {...p}><None row="SKELETON"><Make {...make} label={t("make")} sends="book" /></None></Tool>
	const { parts, conclusion } = data, last = parts[conclusion]
	return <Tool row="SKELETON" {...p}>
		<Segments label={t("length")} value={level} options={(["line", "paragraph", "map"] as const).map(value => ({ value, label: t(value) }))} onChange={setLevel} />
		<div className="ends"><h3 className="label">{t("ends")}</h3><p className="words big">{level === "paragraph" && data.paragraph || data.line || data.paragraph}</p></div>
		{(data.note || last) && <p className="quiet">{data.note || t("conclusionIn", { part: last.title })}</p>}
		{level === "map" && <ol className="cards">{parts.map(part => <Part key={part.key} of={part} go={page => {
			r.go(page)
			p.onClose()
		}} />)}</ol>}
		{data.fromStudy && <p className="quiet">{t("study")}</p>}
		<By of={data} />
		<Make {...make} label={t(data.fromStudy ? "make" : "again")} sends="book" redo={!data.fromStudy} />
	</Tool>
}

const Part = ({ of: { title, label, line, count, here, conclusion, optional, from, chapters }, go }: { of: Data["parts"][number], go: (page: number) => void }) => <li className="card" data-here={here || undefined} data-optional={optional || undefined}>
	<div className="card-head"><b>{label && !title.startsWith(label) ? `${label} · ` : ""}{title}</b><button type="button" className="to-page" onClick={() => go(from)}>{pageNo(from)}</button></div>
	{(here || conclusion || optional) && <p className="pills">{here && <span className="pill pill-here">{t("here")}</span>}{conclusion && <span className="pill">{t("conclusion")}</span>}{optional && <span className="pill">{t("optional")}</span>}</p>}
	{line && <p>{line}</p>}
	{chapters.length > 1 ? <ul>{chapters.map(c => <li key={c.key} aria-current={c.here || undefined}><button type="button" onClick={() => go(c.from)}><span>{c.title}</span><small>{pageNo(c.from)}</small></button>{c.line && <p className="quiet">{c.line}</p>}</li>)}</ul>
		: count > 1 && <p className="quiet">{t("chapters", { n: count })}</p>}
</li>
