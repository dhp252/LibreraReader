// "Blank-page recall": what the reader remembered of a chapter, beside its ideas.
import { useMemo } from "react"
import { recall } from "../../core/tools"
import { percent, strings, when } from "../../i18n"
import type { PanelProps } from "../panels"
import { ChapterPick, None, Quote, Tool, useChapter, useJump } from "./parts"

const t = strings({
	result: "You expected {expected}. You got {got}.", got: "You remembered {got}.", earlier: "Earlier tries: {list}", words: "Your words", ideas: "The ideas of the chapter", remembered: "remembered", unsure: "unsure", missed: "missed", hint: "The words of an idea lead to it in the book.",
}, {
	result: "Bạn đoán {expected}. Bạn nhớ được {got}.", got: "Bạn nhớ được {got}.", earlier: "Các lần trước: {list}", words: "Lời của bạn", ideas: "Các ý của chương", remembered: "nhớ", unsure: "chưa chắc", missed: "bỏ sót", hint: "Chọn trích đoạn của một ý để tới chỗ đó trong sách.",
})

export function Recall(p: PanelProps) {
	const at = useChapter(p, "RECALL"), { r } = p, data = useMemo(() => recall(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from)
	const share = (n: number) => n > 0 ? percent(Math.min(n, 100) / 100) : "0%"
	return <Tool row="RECALL" {...p}>
		<ChapterPick of={at} />
		{data && (data.ideas.length || data.words) ? <>
			{!!data.ideas.length && <p className="strong">{data.expected >= 0 ? t("result", { expected: share(data.expected), got: share(data.got) }) : t("got", { got: share(data.got) })}</p>}
			{!!data.history?.length && <p className="quiet">{t("earlier", { list: data.history.map(h => `${share(h.got)} (${when(h.date)})`).join(", ") })}</p>}
			{!!data.ideas.length && <section><h3 className="label">{t("ideas")}</h3><p className="quiet">{t("hint")}</p><ul className="cards">{data.ideas.map(i => <li key={i.id} className="card" data-state={i.state}><small className="pill">{t(i.state)}</small><b>{i.idea}</b><Quote text={i.quote} page={i.page} jump={jump} /></li>)}</ul></section>}
			{data.words && <section><h3 className="label">{t("words")}</h3><p className="words lines">{data.words}</p></section>}
			{data.date > 0 && <p className="quiet">{when(data.date)}</p>}
		</> : <None row="RECALL" of={at} />}
	</Tool>
}
