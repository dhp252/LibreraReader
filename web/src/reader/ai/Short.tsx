// "Chapter in short": from one line to the chapter in its own words, shortened.
import { useMemo, useState } from "react"
import { zoom, type Zoom } from "../../core/tools"
import { percent, strings } from "../../i18n"
import { Segments } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Markdown } from "../panels/Markdown"
import { BOOK } from "./chapters"
import { Busy, By, ChapterPick, None, Quote, Tool, useChapter, useJump, type Jump } from "./parts"

const t = strings({
	level: "How much of the chapter", line: "1 line", summary: "Summary", claims: "Claims", lean: "Lean", book: "The whole book", sections: "One line per section",
	claim: "Claim", evidence: "Evidence", why: "Why", caveat: "Caveat", so_what: "So what", example: "e.g. {text}", fold: "Folded: {label}", foldOf: "Folded: {label} ({share} of the chapter)", hint: "A sentence shows the author's own words when you choose it.",
	part: "A long chapter: only its first part (about {share}) is condensed here.",
}, {
	level: "Lấy bao nhiêu của chương", line: "1 câu", summary: "Tóm tắt", claims: "Các ý", lean: "Rút gọn", book: "Cả cuốn sách", sections: "Mỗi mục một câu",
	claim: "Khẳng định", evidence: "Dẫn chứng", why: "Vì sao", caveat: "Lưu ý", so_what: "Vậy thì sao", example: "Ví dụ: {text}", fold: "Đã gấp: {label}", foldOf: "Đã gấp: {label} ({share} của chương)", hint: "Chọn một câu để xem chính lời của tác giả.",
	part: "Chương này dài: ở đây chỉ rút gọn phần đầu (khoảng {share}).",
})
type Level = "line" | "summary" | "claims" | "lean"

export function Short(p: PanelProps) {
	const at = useChapter(p, "IN_SHORT"), { r } = p, data = useMemo(() => zoom(r.aiFiles, at.key), [r.aiFiles, at.key])
	const summary = r.ai?.summaries.find(s => s.key === at.key && s.text), book = r.ai?.summaries.some(s => s.key === BOOK && s.text), [chosen, setChosen] = useState<Level>("summary"), jump = useJump(p, at.now?.chapter?.from)
	const levels = ([data?.line || data?.sections.some(s => s.line) ? "line" : "", summary ? "summary" : "", data?.claims.length ? "claims" : "", data?.sections.some(s => s.blocks.length) ? "lean" : ""] as (Level | "")[]).filter(l => l !== "")
	const level = levels.includes(chosen) ? chosen : levels[0]
	return <Tool row="IN_SHORT" {...p}>
		<ChapterPick of={at} first={book ? { key: BOOK, title: t("book") } : undefined} />
		{level ? <>
			{levels.length > 1 && <Segments label={t("level")} value={level} options={levels.map(value => ({ value, label: t(value) }))} onChange={setChosen} />}
			{level === "summary" ? <><Markdown text={summary!.text} /><By of={summary!} /></> : <>
				{level === "line" ? <Lines of={data!} jump={jump} /> : level === "claims" ? <Claims of={data!} jump={jump} /> : <Lean key={at.key} of={data!} jump={jump} />}
				{data!.chars < data!.fullChars && <p className="quiet">{t("part", { share: percent(data!.chars / data!.fullChars) })}</p>}
				<By of={data!} />
			</>}
		</> : <None row="IN_SHORT" of={at} />}
	</Tool>
}

function Lines({ of: { line, sections }, jump }: { of: Zoom, jump: Jump }) {
	const lines = sections.filter(s => s.line)
	return <>
		{line && <p className="words big">{line}</p>}
		{!!lines.length && <section><h3 className="label">{t("sections")}</h3><ul>{lines.map((s, i) => <li key={i}><button type="button" className="entry" aria-busy={jump.busy === s.start} disabled={!s.start} onClick={() => void jump.to(s.start, s.page)}>
			{s.title && <small>{s.title}{!!s.start && jump.busy === s.start && <Busy />}</small>}<span className="words">{s.line}</span>
		</button></li>)}</ul></section>}
	</>
}

const Claims = ({ of: { claims }, jump }: { of: Zoom, jump: Jump }) => <ul>{claims.map((c, i) => <li key={i}><button type="button" className="entry" data-kind={c.kind} aria-busy={jump.busy === c.quote} disabled={!c.quote} onClick={() => void jump.to(c.quote, c.page)}>
	<small>{t(c.kind)}{!!c.quote && jump.busy === c.quote && <Busy />}</small><span className={c.kind === "claim" ? "strong" : ""}>{c.text}</span>{c.example && <span className="quiet">{t("example", { text: c.example })}</span>}
</button></li>)}</ul>

function Lean({ of: { sections }, jump }: { of: Zoom, jump: Jump }) {
	const [open, setOpen] = useState("")
	return <>
		<p className="quiet">{t("hint")}</p>
		{sections.map((s, i) => !!s.blocks.length && <section key={i}>
			{(s.question || s.title) && <h3 className="label">{s.question || s.title}</h3>}
			{s.blocks.map((b, n) => b.fold ? <button key={n} type="button" className="fold" aria-busy={jump.busy === b.quote} disabled={!b.quote} onClick={() => void jump.to(b.quote, b.page)}>{t(b.percent > 0 ? "foldOf" : "fold", { label: b.label, share: percent(b.percent / 100) })}{!!b.quote && jump.busy === b.quote && <Busy />}</button>
				: <div key={n}><p className="words">{b.sentences.map((x, k) => {
					const id = [i, n, k].join()
					return <span key={k}><button type="button" className="sentence" aria-expanded={x.quote ? open === id : undefined} disabled={!x.quote} onClick={() => setOpen(open === id ? "" : id)}>{x.text}</button> </span>
				})}</p>{b.sentences.map((x, k) => open === [i, n, k].join() && <Quote key={k} text={x.quote} page={x.page} jump={jump} />)}</div>)}
		</section>)}
	</>
}
