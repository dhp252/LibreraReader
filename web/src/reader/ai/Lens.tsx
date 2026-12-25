// "In your terms": the ideas of a chapter beside those of a field the reader knows.
import { useMemo } from "react"
import { lens } from "../../core/tools"
import { strings } from "../../i18n"
import type { PanelProps } from "../panels"
import { By, ChapterPick, None, Quote, Tool, useChapter, useJump } from "./parts"

const t = strings({ through: "Seen as: {name}", yours: "In your terms", breaks: "Where the comparison breaks", ladder: "From the principle to the world", principle: "Principle", mechanism: "Mechanism", example: "Example", world: "In your world" },
	{ through: "Nhìn qua: {name}", yours: "Theo cách hiểu của bạn", breaks: "Chỗ phép so sánh không còn đúng", ladder: "Từ nguyên lý đến đời thật", principle: "Nguyên lý", mechanism: "Cơ chế", example: "Ví dụ", world: "Trong thế giới của bạn" })
const STEPS = ["principle", "mechanism", "example", "world"] as const

export function Lens(p: PanelProps) {
	const at = useChapter(p, "LENS"), { r } = p, data = useMemo(() => lens(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from)
	return <Tool row="LENS" {...p}>
		<ChapterPick of={at} />
		{data ? <>
			{data.lensName && <p className="quiet">{t("through", { name: data.lensName })}</p>}
			<ul className="cards">{data.rows.map((row, i) => <li key={i} className="card">
				<b>{row.idea}</b>
				<div className="yours"><h3 className="label">{t("yours")}</h3><p>{row.yours}</p></div>
				<Quote text={row.quote} page={row.page} jump={jump} />
				{row.ladder && <details className="more"><summary>{t("ladder")}</summary><dl>{STEPS.map(s => row.ladder![s] && <div key={s}><dt>{t(s)}</dt><dd>{row.ladder![s]}</dd></div>)}</dl></details>}
			</li>)}</ul>
			{data.breaks && <div className="ai-note"><h3 className="label">{t("breaks")}</h3><p>{data.breaks}</p></div>}
			<By of={data} />
		</> : <None row="LENS" of={at} />}
	</Tool>
}
