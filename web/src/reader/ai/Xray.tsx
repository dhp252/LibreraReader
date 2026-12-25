// "Argument X-ray": what a chapter claims, and what holds each claim up.
import { useMemo, useState } from "react"
import { xray, type Role, type Xray as Data } from "../../core/tools"
import { strings } from "../../i18n"
import { Segments } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Make, type Wanted } from "./making"
import { Bars, Busy, By, ChapterPick, None, Tool, useChapter, useJump, type Jump } from "./parts"

const t = strings({
	view: "How to show it", map: "Argument map", kinds: "Kinds",
	MAIN_CLAIM: "Main claim", CLAIM: "Claim", WHY: "Why", EVIDENCE: "Evidence", EXAMPLE: "Example", CAVEAT: "Caveat", CONCEPT: "Concept", APPLY: "Apply",
	strong: "Strong", fair: "Fair", observation: "An observation", questioned: "Source questioned", weak: "Weak", spot: "Weak spot",
	support: "Supported by {n}", caveats: "{n} caveat|{n} caveats", unrated: "How well each claim is supported is not rated yet.", stale: "The key passages were made again since these ratings.", rate: "Rate the claims", again: "Rate them again", make: "X-ray this chapter", first: "The AI marks the key passages first, then rates each claim.",
}, {
	view: "Cách hiển thị", map: "Sơ đồ lập luận", kinds: "Theo loại",
	MAIN_CLAIM: "Ý chính", CLAIM: "Khẳng định", WHY: "Vì sao", EVIDENCE: "Dẫn chứng", EXAMPLE: "Ví dụ", CAVEAT: "Lưu ý", CONCEPT: "Khái niệm", APPLY: "Áp dụng",
	strong: "Vững", fair: "Khá", observation: "Là một quan sát", questioned: "Nguồn bị nghi ngờ", weak: "Yếu", spot: "Điểm yếu",
	support: "{n} ý chống đỡ", caveats: "{n} lưu ý", unrated: "Chưa có đánh giá từng ý được chống đỡ tốt đến đâu.", stale: "Các đoạn quan trọng đã được tạo lại sau lần đánh giá này.", rate: "Đánh giá các ý", again: "Đánh giá lại", make: "Soi chương này", first: "AI đánh dấu các đoạn quan trọng trước, rồi đánh giá từng ý.",
})
const ROLES: Role[] = ["MAIN_CLAIM", "CLAIM", "WHY", "EVIDENCE", "EXAMPLE", "CAVEAT", "CONCEPT", "APPLY"]

export function Xray(p: PanelProps) {
	const at = useChapter(p, "XRAY"), { r } = p, data = useMemo(() => xray(r.aiFiles, at.key), [r.aiFiles, at.key]), [view, setView] = useState<"map" | "kinds">("map"), jump = useJump(p, at.now?.chapter?.from)
	const make: Wanted = { r, row: "XRAY", jobs: ["passages", "xray"], chapter: at.now }
	return <Tool row="XRAY" {...p}>
		<ChapterPick of={at} />
		{data ? <>
			<Segments label={t("view")} value={view} options={(["map", "kinds"] as const).map(value => ({ value, label: t(value) }))} onChange={setView} />
			{data.weakest && <div className="ai-note"><h3 className="label">{t("spot")}</h3><b>{data.weakest.title}</b><p>{data.weakest.why}</p></div>}
			{view === "map" ? <ul className="tree">{data.nodes.map(n => <Node key={n.id} of={n} jump={jump} depth={n.depth} />)}</ul>
				: ROLES.map(role => {
					const some = data.nodes.filter(n => n.role === role)
					return !!some.length && <section key={role}><h3 className="label">{t(role)} · {some.length}</h3><ul className="tree">{some.map(n => <Node key={n.id} of={n} jump={jump} />)}</ul></section>
				})}
			<p className="quiet">{data.rated ? data.stale && t("stale") : t("unrated")}</p>
			<By of={data} />
			{at.now?.chapter && <Make {...make} jobs={["xray"]} sends="ideas" label={t(data.rated ? "again" : "rate")} redo={data.rated} />}
		</> : <None row="XRAY" of={at}><Make {...make} label={t("make")}><p className="quiet">{t("first")}</p></Make></None>}
	</Tool>
}

function Node({ of: { text, role, quote, page, support, caveats, strength, bars, label, why }, depth = 0, jump }: { of: Data["nodes"][number], depth?: number, jump: Jump }) {
	const held = [support && t("support", { n: support }), caveats && t("caveats", { n: caveats })].filter(Boolean).join(" · ")
	return <li style={{ paddingLeft: Math.min(depth, 4) * 18 }}><button type="button" className="entry" data-role={role} aria-busy={jump.busy === quote} disabled={!quote} onClick={() => void jump.to(quote, page)}>
		<small><i className="sign" />{t(role)}{!!quote && jump.busy === quote && <Busy />}</small>
		<span className={role.endsWith("CLAIM") ? "strong" : ""}>{text}</span>
		{strength && <small><Bars of={bars} />{label || t(strength)}</small>}
		{why && <span className="quiet">{why}</span>}
		{held && <small>{held}</small>}
	</button></li>
}
