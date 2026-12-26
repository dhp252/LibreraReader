// "In your terms": the ideas of a chapter beside those of a field the reader knows.
import { useId, useMemo, useState } from "react"
import { lens } from "../../core/tools"
import { strings } from "../../i18n"
import { data as store } from "../../state/data"
import type { AiFiles } from "../../types"
import { Segments, Switch } from "../../ui/kit"
import type { Reading } from "../contract"
import type { PanelProps } from "../panels"
import { Make, type Wanted } from "./making"
import { By, ChapterPick, None, Quote, Tool, useChapter, useJump, useLibrary } from "./parts"

const t = strings({
	through: "Seen as: {name}", yours: "In your terms", breaks: "Where the comparison breaks", ladder: "From the principle to the world", principle: "Principle", mechanism: "Mechanism", example: "Example", world: "In your world",
	map: "Map this chapter", again: "Map it again", step: "Make it concrete",
	known: "What do you already know well?", knownX: "Explanations borrow from these, in every book.", own: "Your own fields, separated by commas", level: "Your level in this book's subject", new: "New to it", some: "Some", expert: "Expert",
	analogies: "Analogies from my field", plain: "Plain words for old jargon", terms: "Keep the author's key terms", termsX: "Explain each once, then use it as written", pick: "Pick at least one field you know well.",
	"Machine learning": "Machine learning", "Software engineering": "Software engineering", Statistics: "Statistics", Product: "Product", Finance: "Finance", Medicine: "Medicine", Cooking: "Cooking", Football: "Football",
}, {
	through: "Nhìn qua: {name}", yours: "Theo cách hiểu của bạn", breaks: "Chỗ phép so sánh không còn đúng", ladder: "Từ nguyên lý đến đời thật", principle: "Nguyên lý", mechanism: "Cơ chế", example: "Ví dụ", world: "Trong thế giới của bạn",
	map: "Diễn giải chương này", again: "Diễn giải lại", step: "Nói cho cụ thể",
	known: "Bạn đã rành lĩnh vực nào?", knownX: "Lời giải thích sẽ mượn từ những lĩnh vực này, với mọi cuốn sách.", own: "Lĩnh vực khác của bạn, cách nhau bằng dấu phẩy", level: "Bạn biết chủ đề của sách này tới đâu", new: "Mới bắt đầu", some: "Biết một ít", expert: "Rành",
	analogies: "So sánh với lĩnh vực của tôi", plain: "Nói từ cổ bằng lời dễ hiểu", terms: "Giữ thuật ngữ chính của tác giả", termsX: "Giải thích mỗi từ một lần rồi dùng như trong sách", pick: "Hãy chọn ít nhất một lĩnh vực bạn rành.",
	"Machine learning": "Học máy", "Software engineering": "Phần mềm", Statistics: "Thống kê", Product: "Sản phẩm", Finance: "Tài chính", Medicine: "Y khoa", Cooking: "Nấu ăn", Football: "Bóng đá",
})
const STEPS = ["principle", "mechanism", "example", "world"] as const

export function Lens(p: PanelProps) {
	const at = useChapter(p, "LENS"), { r } = p, data = useMemo(() => lens(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from), here = !!at.now?.chapter
	const items = useLibrary(), look = useLens(r, items), make: Wanted = { r, row: "LENS", jobs: ["lens"], chapter: at.now }, how = { before: look.keep, lacks: look.set ? undefined : t("pick") }
	return <Tool row="LENS" {...p}>
		<ChapterPick of={at} />
		{data ? <>
			{data.lensName && <p className="quiet">{t("through", { name: data.lensName })}</p>}
			<ul className="cards">{data.rows.map((row, i) => <li key={i} className="card">
				<b>{row.idea}</b>
				<div className="yours"><h3 className="label">{t("yours")}</h3><p>{row.yours}</p></div>
				<Quote text={row.quote} page={row.page} jump={jump} />
				{row.ladder ? <details className="more"><summary>{t("ladder")}</summary><dl>{STEPS.map(s => row.ladder![s] && <div key={s}><dt>{t(s)}</dt><dd>{row.ladder![s]}</dd></div>)}</dl></details>
					: here && look.set && <Make {...make} jobs={["ladder"]} more={{ row: i }} label={t("step")} small />}
			</li>)}</ul>
			{data.breaks && <div className="ai-note"><h3 className="label">{t("breaks")}</h3><p>{data.breaks}</p></div>}
			<By of={data} />
			{here && items && <Make {...make} {...how} label={t("again")} redo>{look.fields}</Make>}
		</> : <None row="LENS" of={at}>{items && <Make {...make} {...how} label={t("map")}>{look.fields}</Make>}</None>}
	</Tool>
}

/** By the phone's names, which its questions to the AI have. */
const FIELDS = ["Machine learning", "Software engineering", "Statistics", "Product", "Finance", "Medicine", "Cooking", "Football"] as const
const LEVELS = ["new", "some", "expert"] as const
interface Profile { fields: string[], own: string, analogies: boolean, plainWords: boolean, keepTerms: boolean }

/** The fields the reader knows, the same for every book, and how well they know the subject of this one. */
function useLens(r: Reading, items: AiFiles["assist"] | undefined) {
	const { t: _, ...stored } = (items?.["lens:profile"] ?? {}) as Partial<Profile> & { t?: number }, was: Profile = { fields: [], own: "", analogies: true, plainWords: true, keepTerms: false, ...stored }
	const wasLevel = LEVELS.find(l => l === (r.aiFiles.assist["lens:level"] as { level?: string } | undefined)?.level) ?? "new"
	const [typed, setTyped] = useState<Partial<Profile>>({}), [level, setLevel] = useState<typeof LEVELS[number]>(), id = useId(), now = { ...was, ...typed }
	const change = (some: Partial<Profile>) => setTyped({ ...typed, ...some })
	return {
		set: now.fields.length > 0 || /[^\s,;]/.test(now.own),
		async keep() {
			if (JSON.stringify(now) !== JSON.stringify(was))
				await store.saveAi("@library", "ai/assist", "lens:profile", now)
			if (level && level !== wasLevel)
				await store.saveAi(r.book.key, "ai/assist", "lens:level", { level })
		},
		fields: <>
			<div role="group" aria-labelledby={id} className="field"><b id={id}>{t("known")}</b><div className="pills">{FIELDS.map(f => <button key={f} type="button" className="chip" aria-pressed={now.fields.includes(f)} onClick={() => change({ fields: [...FIELDS, ...now.fields.filter(x => !(FIELDS as readonly string[]).includes(x))].filter(x => x === f ? !now.fields.includes(f) : now.fields.includes(x)) })}>{t(f)}</button>)}</div>
				<input aria-label={t("own")} placeholder={t("own")} value={now.own} onChange={e => change({ own: e.target.value })} /><small>{t("knownX")}</small></div>
			<div className="field"><b>{t("level")}</b><Segments label={t("level")} value={level ?? wasLevel} options={LEVELS.map(value => ({ value, label: t(value) }))} onChange={setLevel} /></div>
			<div><Switch label={t("analogies")} checked={now.analogies} onChange={analogies => change({ analogies })} /><Switch label={t("plain")} checked={now.plainWords} onChange={plainWords => change({ plainWords })} /><Switch label={t("terms")} hint={t("termsX")} checked={now.keepTerms} onChange={keepTerms => change({ keepTerms })} /></div>
		</>,
	}
}
