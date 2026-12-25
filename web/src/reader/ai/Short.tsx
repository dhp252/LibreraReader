// "Chapter in short": from one line to the chapter in its own words, shortened.
import { useId, useMemo, useState } from "react"
import { zoom, type Zoom } from "../../core/tools"
import { percent, strings } from "../../i18n"
import { data as store } from "../../state/data"
import { Segments } from "../../ui/kit"
import type { Reading } from "../contract"
import type { PanelProps } from "../panels"
import { Markdown } from "../panels/Markdown"
import { BOOK } from "./chapters"
import { Make, type Wanted } from "./making"
import { Busy, By, ChapterPick, None, Quote, Tool, useChapter, useJump, type Jump } from "./parts"

const t = strings({
	level: "How much of the chapter", line: "1 line", summary: "Summary", claims: "Claims", lean: "Lean", book: "The whole book", sections: "One line per section",
	claim: "Claim", evidence: "Evidence", why: "Why", caveat: "Caveat", so_what: "So what", example: "e.g. {text}", fold: "Folded: {label}", foldOf: "Folded: {label} ({share} of the chapter)", hint: "A sentence shows the author's own words when you choose it.",
	part: "A long chapter: only its first part (about {share}) is condensed here.",
	summarize: "Summarize this chapter", again: "Summarize it again", condense: "Condense this chapter", recondense: "Condense it again", three: "One request makes “1 line”, “Claims” and “Lean”.",
	noClaims: "The AI found no claims in this chapter.", noLean: "The AI gave no lean version of this chapter.", noLine: "The AI gave no single line for this chapter.",
	purpose: "Why are you reading this?", purposeX: "Your answer decides what gets squeezed and what stays in full.", ideas: "Get the big ideas", work: "Use it at work", discuss: "Prepare to discuss it", study: "Study it closely", own: "In your own words (optional)", ownEg: "e.g. how this applies to running my team", other: "This chapter was condensed for another reading goal.",
}, {
	level: "Lấy bao nhiêu của chương", line: "1 câu", summary: "Tóm tắt", claims: "Các ý", lean: "Rút gọn", book: "Cả cuốn sách", sections: "Mỗi mục một câu",
	claim: "Khẳng định", evidence: "Dẫn chứng", why: "Vì sao", caveat: "Lưu ý", so_what: "Vậy thì sao", example: "Ví dụ: {text}", fold: "Đã gấp: {label}", foldOf: "Đã gấp: {label} ({share} của chương)", hint: "Chọn một câu để xem chính lời của tác giả.",
	part: "Chương này dài: ở đây chỉ rút gọn phần đầu (khoảng {share}).",
	summarize: "Tóm tắt chương này", again: "Tóm tắt lại", condense: "Rút gọn chương này", recondense: "Rút gọn lại", three: "Một lần hỏi cho ra cả “1 câu”, “Các ý” và “Rút gọn”.",
	noClaims: "AI không thấy khẳng định nào trong chương này.", noLean: "AI không đưa ra bản rút gọn cho chương này.", noLine: "AI không đưa ra câu tóm gọn cho chương này.",
	purpose: "Bạn đọc sách này để làm gì?", purposeX: "Câu trả lời quyết định phần nào được giữ nguyên và phần nào được gấp lại.", ideas: "Nắm các ý lớn", work: "Áp dụng vào công việc", discuss: "Chuẩn bị thảo luận", study: "Nghiên cứu kỹ", own: "Theo lời của bạn (không bắt buộc)", ownEg: "ví dụ: áp dụng thế nào khi điều hành nhóm của tôi", other: "Chương này được rút gọn cho một mục tiêu đọc khác.",
})
const LEVELS = ["line", "summary", "claims", "lean"] as const
type Level = typeof LEVELS[number]

export function Short(p: PanelProps) {
	const at = useChapter(p, "IN_SHORT"), { r } = p, data = useMemo(() => zoom(r.aiFiles, at.key), [r.aiFiles, at.key])
	const summary = r.ai?.summaries.find(s => s.key === at.key && s.text), book = r.ai?.summaries.some(s => s.key === BOOK && s.text), [chosen, setChosen] = useState<Level>(), jump = useJump(p, at.now?.chapter?.from)
	const has = { line: !!data?.line || !!data?.sections.some(s => s.line), summary: !!summary, claims: !!data?.claims.length, lean: !!data?.sections.some(s => s.blocks.length) }, here = !!at.now?.chapter
	// what another copy had can only be shown; a chapter of this one can have them all
	const levels = LEVELS.filter(l => here || has[l]), level = chosen && levels.includes(chosen) ? chosen : has.summary || here && !levels.some(l => has[l]) ? "summary" : levels.find(l => has[l])
	const why = usePurpose(r, data), make: Wanted = { r, row: "IN_SHORT", jobs: [level === "summary" ? "summary" : "zoom"], chapter: at.now }
	return <Tool row="IN_SHORT" {...p}>
		<ChapterPick of={at} first={book ? { key: BOOK, title: t("book") } : undefined} />
		{level && levels.length > 1 && <Segments label={t("level")} value={level} options={levels.map(value => ({ value, label: t(value) }))} onChange={setChosen} />}
		{level === "summary" && summary ? <>
			<Markdown text={summary.text} /><By of={summary} />
			{here && <Make key="again" {...make} label={t("again")} redo />}
		</> : level && level !== "summary" && data ? <>
			{!has[level] ? <p>{t(level === "line" ? "noLine" : level === "claims" ? "noClaims" : "noLean")}</p> : level === "line" ? <Lines of={data} jump={jump} /> : level === "claims" ? <Claims of={data} jump={jump} /> : <Lean key={at.key} of={data} jump={jump} />}
			{data.chars < data.fullChars && <p className="quiet">{t("part", { share: percent(data.chars / data.fullChars) })}</p>}
			{why.other && <p className="quiet">{t("other")}</p>}
			<By of={data} />
			{here && <Make key="again" {...make} label={t("recondense")} before={why.keep} redo>{why.fields}</Make>}
		</> : <None row="IN_SHORT" of={at}>{level && (level === "summary" ? <Make {...make} label={t("summarize")} /> : <Make {...make} label={t("condense")} before={why.keep}>{why.fields}<p className="quiet">{t("three")}</p></Make>)}</None>}
	</Tool>
}

const KINDS = ["ideas", "work", "discuss", "study"] as const
/** Why the reader reads the book: it decides what a condensed chapter keeps. In the phone's words for it, `zoom:goal`; own words that are the book's reading goal are not kept a second time. */
function usePurpose(r: Reading, data?: Zoom) {
	const kept = r.aiFiles.assist["zoom:goal"] as { kind?: string, text?: string } | undefined, goal = clean(r.ai?.goal), id = useId()
	const [typed, setTyped] = useState<{ kind?: typeof KINDS[number], text?: string }>({}), kind = typed.kind ?? KINDS.find(k => k === kept?.kind) ?? "ideas", text = typed.text ?? kept?.text ?? r.ai?.goal ?? "", words = clean(text), now = words ? kind + "|" + words : kind
	return {
		other: !!kept && data?.goal != null && data.goal !== now,
		keep: () => kept && kept.kind === kind && clean(kept.text ?? goal) === words ? undefined : store.saveAi(r.book.key, "ai/assist", "zoom:goal", { kind, ...words !== goal && { text: words } }),
		fields: <>
			<div className="field"><label htmlFor={id}>{t("purpose")}</label><select id={id} value={kind} aria-describedby={id + "x"} onChange={e => setTyped({ ...typed, kind: e.target.value as typeof kind })}>{KINDS.map(k => <option key={k} value={k}>{t(k)}</option>)}</select><small id={id + "x"}>{t("purposeX")}</small></div>
			<div className="field"><label htmlFor={id + "own"}>{t("own")}</label><input id={id + "own"} value={text} maxLength={300} placeholder={t("ownEg")} onChange={e => setTyped({ ...typed, text: e.target.value })} /></div>
		</>,
	}
}
const clean = (text = "") => text.trim().replace(/\s+/g, " ").slice(0, 300).trim()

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
