// "Blank-page recall": what the reader remembered of a chapter, beside its ideas.
import { useEffect, useId, useMemo, useState } from "react"
import { recall } from "../../core/tools"
import { percent, strings, when } from "../../i18n"
import { Button } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Make, type Wanted } from "./making"
import { ChapterPick, None, Quote, Tool, useChapter, useJump } from "./parts"

const t = strings({
	result: "You expected {expected}. You got {got}.", got: "You remembered {got}.", earlier: "Earlier tries: {list}", words: "Your words", ideas: "The ideas of the chapter", remembered: "remembered", unsure: "unsure", missed: "missed", hint: "The words of an idea lead to it in the book.",
	ask: "What did this chapter say?", askX: "Close the book in your mind and type for about 30 seconds.", guess: "First, a guess: how much will you remember?", eg: "Start anywhere. Half-remembered is fine.", check: "Check my recall", empty: "Write what you remember first.", again: "Try once more from memory", back: "Back to the last try",
}, {
	result: "Bạn đoán {expected}. Bạn nhớ được {got}.", got: "Bạn nhớ được {got}.", earlier: "Các lần trước: {list}", words: "Lời của bạn", ideas: "Các ý của chương", remembered: "nhớ", unsure: "chưa chắc", missed: "bỏ sót", hint: "Chọn trích đoạn của một ý để tới chỗ đó trong sách.",
	ask: "Chương này nói gì?", askX: "Đừng nhìn sách, hãy viết trong khoảng 30 giây.", guess: "Đoán trước đã: bạn sẽ nhớ được bao nhiêu?", eg: "Bắt đầu từ đâu cũng được. Nhớ mang máng cũng không sao.", check: "Kiểm tra trí nhớ của tôi", empty: "Hãy viết những gì bạn nhớ trước.", again: "Thử nhớ lại lần nữa", back: "Về lần thử trước",
})

/** What was typed stays when the panel is closed, until it was checked. */
const drafts = new Map<string, { said: string, expected: number }>()

export function Recall(p: PanelProps) {
	const at = useChapter(p, "RECALL"), { r } = p, data = useMemo(() => recall(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from), id = useId(), draft = JSON.stringify([r.book.key, at.key])
	const [now, setNow] = useState({ said: "", expected: 70 }), [again, setAgain] = useState(false), done = !!data && (data.ideas.length > 0 || !!data.words)
	useEffect(() => {
		setNow(drafts.get(draft) ?? { said: "", expected: 70 })
		setAgain(drafts.has(draft))
	}, [draft])
	useEffect(() => {
		// checked: the draft is in the result
		if (drafts.get(draft)?.said.trim() === data?.words.trim() && drafts.delete(draft))
			setAgain(false)
	}, [data?.date])
	const type = (change: Partial<typeof now>) => {
		const next = { ...now, ...change }
		setNow(next)
		if (next.said.trim())
			drafts.set(draft, next)
		else
			drafts.delete(draft)
	}
	const share = (n: number) => n > 0 ? percent(Math.min(n, 100) / 100) : "0%", make: Wanted = { r, row: "RECALL", jobs: ["recall"], chapter: at.now, more: { said: now.said.trim(), expected: now.expected } }
	const form = <Make {...make} label={t("check")} sends="words" lacks={now.said.trim() ? undefined : t("empty")}>
		<div className="field"><label htmlFor={id + "guess"}>{t("guess")}</label><div className="guess"><input id={id + "guess"} type="range" min={0} max={100} step={10} value={now.expected} onChange={e => type({ expected: Number(e.target.value) })} /><output>{share(now.expected)}</output></div></div>
		<div className="field"><label htmlFor={id}>{t("ask")}</label><textarea id={id} rows={6} value={now.said} placeholder={t("eg")} aria-describedby={id + "x"} onChange={e => type({ said: e.target.value })} /><small id={id + "x"}>{t("askX")}</small></div>
	</Make>
	return <Tool row="RECALL" {...p}>
		<ChapterPick of={at} />
		{data && done && !again ? <>
			{!!data.ideas.length && <p className="strong">{data.expected >= 0 ? t("result", { expected: share(data.expected), got: share(data.got) }) : t("got", { got: share(data.got) })}</p>}
			{data.history && data.history.length > 1 && <p className="quiet">{t("earlier", { list: data.history.slice(0, -1).map(h => `${share(h.got)} (${when(h.date)})`).join(", ") })}</p>}
			{!!data.ideas.length && <section><h3 className="label">{t("ideas")}</h3><p className="quiet">{t("hint")}</p><ul className="cards">{data.ideas.map(i => <li key={i.id} className="card" data-state={i.state}><small className="pill">{t(i.state)}</small><b>{i.idea}</b><Quote text={i.quote} page={i.page} jump={jump} /></li>)}</ul></section>}
			{data.words && <section><h3 className="label">{t("words")}</h3><p className="words lines">{data.words}</p></section>}
			{data.date > 0 && <p className="quiet">{when(data.date)}</p>}
			{at.now?.chapter && <div className="buttons"><Button onClick={() => setAgain(true)}>{t("again")}</Button></div>}
		</> : done ? <>{form}<div className="buttons"><Button kind="ghost" onClick={() => setAgain(false)}>{t("back")}</Button></div></> : <None row="RECALL" of={at}>{form}</None>}
	</Tool>
}
