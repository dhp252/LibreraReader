// "The book, updated": what is known since the chapter was written.
import { useMemo } from "react"
import { updated, type Updated as Data } from "../../core/tools"
import { strings } from "../../i18n"
import type { PanelProps } from "../panels"
import { Make, type Wanted } from "./making"
import { Bars, By, ChapterPick, None, Quote, Tool, useChapter, useJump, type Jump } from "./parts"

const t = strings({
	honest: "Written by the AI from its own knowledge. Check the source before you rely on it.", since: "Since {year}", source: "Source check", missed: "Missed cause", doubtful: "Doubtful story", newer: "Newer findings",
	settled: "How settled", "well established": "Well established", debated: "Debated", speculative: "Speculative", unsaid: "Not stated", from: "Source", noSource: "No source given",
	objection: "Strongest objection", claim: "The author's claim", against: "The objection", strong: "Strong", moderate: "Moderate", weak: "Weak", twist: "The twist: {head}", memory: "Quoted by the AI from memory, not found in this chapter. Check it in the book.",
	pushed: "Pushed further", disagree: "Where they really disagree", author: "The author", other: "The objection", none: "The AI had nothing solid to add to this chapter.", ask: "What has changed since?", redo: "Ask again",
}, {
	honest: "AI viết phần này từ hiểu biết của nó. Hãy kiểm tra nguồn trước khi dựa vào.", since: "Kể từ {year}", source: "Kiểm tra nguồn", missed: "Nguyên nhân bị bỏ sót", doubtful: "Câu chuyện đáng ngờ", newer: "Phát hiện mới hơn",
	settled: "Mức chắc chắn", "well established": "Đã được xác lập", debated: "Còn tranh luận", speculative: "Mới là phỏng đoán", unsaid: "Không nói rõ", from: "Nguồn", noSource: "Không có nguồn",
	objection: "Phản biện mạnh nhất", claim: "Khẳng định của tác giả", against: "Phản biện", strong: "Mạnh", moderate: "Vừa", weak: "Yếu", twist: "Điểm bất ngờ: {head}", memory: "AI trích từ trí nhớ, không tìm thấy trong chương này. Hãy kiểm tra lại trong sách.",
	pushed: "Đẩy xa hơn", disagree: "Hai bên thật sự khác nhau ở đâu", author: "Tác giả", other: "Phản biện", none: "AI không có gì chắc chắn để bổ sung cho chương này.", ask: "Từ đó đến nay có gì mới?", redo: "Hỏi lại",
})
const SURE = { "well established": 3, debated: 2, speculative: 1, "": 0 }, FORCE = { strong: 3, moderate: 2, weak: 1, "": 0 }

export function Updated(p: PanelProps) {
	const at = useChapter(p, "UPDATED"), { r } = p, data = useMemo(() => updated(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from)
	const make: Wanted = { r, row: "UPDATED", jobs: ["updated"], chapter: at.now }
	return <Tool row="UPDATED" {...p}>
		<ChapterPick of={at} />
		{data ? <>
			<p className="quiet">{t("honest")}{data.first_published > 0 && ` ${t("since", { year: String(data.first_published) })}.`}</p>
			{data.notes.length ? <ul className="cards">{data.notes.map((n, i) => <li key={i} className="card">
				<h3 className="label">{t(n.kind)}</h3><b>{n.title}</b><p>{n.body}</p>
				<Quote text={n.quote} page={n.page} jump={jump} />
				<dl><div><dt>{t("settled")}</dt><dd><Bars of={SURE[n.settled] ?? 0} /> {t(n.settled || "unsaid")}{n.settled_note && <p className="quiet">{n.settled_note}</p>}</dd></div>
					<div><dt>{t("from")}</dt><dd>{n.source ? [n.source.author, n.source.work, n.source.year].filter(Boolean).join(", ") : t("noSource")}</dd></div></dl>
			</li>)}</ul> : !data.objection && <p>{t("none")}</p>}
			{data.objection && <Objection of={data.objection} jump={jump} />}
			<By of={data} />
			{at.now?.chapter && <Make {...make} label={t("redo")} redo />}
		</> : <None row="UPDATED" of={at}><Make {...make} label={t("ask")} /></None>}
	</Tool>
}

const Objection = ({ of: { claim, objection, strength, twist, pushed, disagree }, jump }: { of: NonNullable<Data["objection"]>, jump: Jump }) => <section>
	<h3>{t("objection")}{strength && <span className="quiet"> <Bars of={FORCE[strength] ?? 0} /> {t(strength)}</span>}</h3>
	<div className="card"><h4 className="label">{t("claim")}</h4><p>{claim}</p><h4 className="label">{t("against")}</h4><p>{objection}</p>
		{twist && <><h4 className="label">{t("twist", { head: twist.head })}</h4>{twist.in_chapter ? <Quote text={twist.quote} page={twist.page} jump={jump} /> : twist.quote && <><p className="words">“{twist.quote}”</p><p className="quiet">{t("memory")}</p></>}<p>{twist.note}</p></>}
		{pushed && <><h4 className="label">{t("pushed")}</h4><p>{pushed.text}</p><p className="quiet">{[pushed.who, pushed.work, pushed.year].filter(Boolean).join(", ")}</p></>}
		{disagree && <><h4 className="label">{t("disagree")}</h4><p>{disagree.text}</p><dl>{disagree.author && <div><dt>{t("author")}</dt><dd>{disagree.author}</dd></div>}{disagree.other && <div><dt>{t("other")}</dt><dd>{disagree.other}</dd></div>}</dl></>}
	</div>
</section>
