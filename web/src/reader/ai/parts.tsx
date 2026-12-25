// What the screens of the AI tools share.
import { ArrowLeft, LoaderCircle, Sparkles } from "lucide-react"
import { useEffect, useId, useMemo, useRef, useState, type ReactNode } from "react"
import type { Place, Row } from "../../core/tools"
import { strings, when } from "../../i18n"
import { data, useData } from "../../state/data"
import type { AiFiles } from "../../types"
import { IconButton, Panel, toast } from "../../ui/kit"
import { COVERS, type Reading } from "../contract"
import type { PanelProps } from "../panels"
import { closeSheet, pageOf } from "../panels/parts"
import { chaptersOf, madeFor, type About } from "./chapters"
import { aboutOf, nameOf } from "./rows"
import "./ai.css"

const t = strings({
	menu: "Back to the AI tools", chapter: "Chapter", ready: "Ready", others: "Chapters this copy does not have", nothing: "Nothing stored for this chapter", never: "Nothing stored for this book",
	phone: "For now only your phone makes this, in the AI menu under “{name}”. It then opens here too.", away: "This copy of the book does not have the chapter, so nothing can be made for it here.", elsewhere: "{n} other chapter has it: choose it above.|{n} other chapters have it: choose one above.",
	lost: "These words were not found in this copy of the book.", goal: "What do you want from this book?", goalEg: "e.g. negotiate a raise", goalX: "Optional. The AI marks what you could use for this goal.",
}, {
	menu: "Về danh sách công cụ AI", chapter: "Chương", ready: "Sẵn sàng", others: "Các chương không có trong bản này", nothing: "Chương này chưa có gì được lưu", never: "Cuốn sách này chưa có gì được lưu",
	phone: "Tạm thời chỉ tạo được trên điện thoại, trong menu AI, mục “{name}”. Kết quả sau đó cũng mở được ở đây.", away: "Bản sách này không có chương đó nên không tạo gì cho nó ở đây được.", elsewhere: "{n} chương khác đã có: hãy chọn ở trên.",
	lost: "Không tìm thấy những chữ này trong bản sách này.", goal: "Bạn muốn gì ở cuốn sách này?", goalEg: "ví dụ: thương lượng tăng lương", goalX: "Không bắt buộc. AI sẽ đánh dấu những gì bạn dùng được cho mục tiêu này.",
})

export const placeOf = (r: Reading): Place => ({ toc: r.laid.toc, pages: r.laid.pages, page: Math.max(...r.shown, r.page), chapter: r.chapter, title: r.book.title, flow: r.opened.flow })

/** One tool, with the way back to the menu. */
export const Tool = ({ row, r, onClose, title = nameOf(row), children }: PanelProps & { row: Row, title?: string, children: ReactNode }) =>
	<Panel title={title} shape={COVERS.includes(r.panel!) ? "cover" : undefined} onClose={onClose} before={<IconButton icon={ArrowLeft} label={t("menu")} onClick={() => r.openPanel("ai")} />}>{children}</Panel>

/** The chapter a tool shows: the one asked for, or the reader's when it was opened. It stays while the reader turns pages. */
export function useChapter({ r }: PanelProps, row: Row) {
	const list = useMemo(() => chaptersOf(r.ai, r.aiFiles, r.laid.chapters), [r.ai, r.aiFiles, r.laid]), made = useMemo(() => madeFor(r.aiFiles, row, list), [r.aiFiles, row, list])
	const [key, setKey] = useState(r.about ?? r.chapter?.key ?? list[0]?.key ?? "")
	useEffect(() => {
		if (r.about)
			setKey(r.about) // another one was asked for while this tool was open
	}, [r.about])
	return { row, key, setKey, list, made, now: list.find(c => c.key === key) as About | undefined }
}
type Chosen = ReturnType<typeof useChapter>

export function ChapterPick({ of: { key, setKey, list, made }, first }: { of: Chosen, first?: { key: string, title: string } }) {
	const option = (c: About, i: number) => <option key={c.key} value={c.key}>{c.title}{made[i] ? " · " + t("ready") : ""}</option>, own = list.filter(c => c.chapter).length
	return <select className="pick" aria-label={t("chapter")} value={key} onChange={e => setKey(e.target.value)}>
		{first && <option value={first.key}>{first.title} · {t("ready")}</option>}
		{list.slice(0, own).map(option)}
		{own < list.length && <optgroup label={t("others")}>{list.slice(own).map((c, i) => option(c, own + i))}</optgroup>}
	</select>
}

/** Says what a tool that has no result yet would give, and where to get it: `children` make it here. */
export function None({ row, of, children }: { row: Parameters<typeof aboutOf>[0], of?: Chosen, children?: ReactNode }) {
	const more = of?.made.filter(Boolean).length, away = of?.now && !of.now.chapter
	return <div className="nothing"><Sparkles size={28} strokeWidth={1.5} aria-hidden /><b>{t(of ? "nothing" : "never")}</b><p>{aboutOf(row)}</p>{!!more && <p>{t("elsewhere", { n: more })}</p>}{away ? <p>{t("away")}</p> : children ?? <p>{t("phone", { name: nameOf(row) })}</p>}</div>
}

/** What the AI tools keep about all books, such as the lens; undefined until it is read. */
export function useLibrary() {
	const { changes } = useData(), [items, setItems] = useState<AiFiles["assist"]>()
	useEffect(() => {
		let gone = false
		data.aiFiles("@library").then(({ assist }) => gone || setItems(assist), () => gone || setItems({}))
		return () => void (gone = true)
	}, [changes])
	return items
}

/** What the reader wants from the book: the AI goes by it. `keep` saves what was typed. */
export function useGoal({ r }: PanelProps) {
	const [typed, setTyped] = useState<string>(), id = useId(), goal = (typed ?? r.ai?.goal ?? "").trim()
	return {
		keep: () => goal === (r.ai?.goal ?? "") ? undefined : data.saveAi(r.book.key, "ai", "goal", { goal }),
		field: <div className="field"><label htmlFor={id}>{t("goal")}</label><input id={id} value={typed ?? r.ai?.goal ?? ""} placeholder={t("goalEg")} aria-describedby={id + "x"} onChange={e => setTyped(e.target.value)} /><small id={id + "x"}>{t("goalX")}</small></div>,
	}
}

/** Who made it, and when. */
export const By = ({ of: { model, time } }: { of: { model?: string, time?: number } }) => model || time ? <p className="quiet">{[model, time && when(time)].filter(Boolean).join(" · ")}</p> : null

/** Leads to words of the book and colours them there; `from` is the page where the search for them begins. */
export function useJump({ r, onClose }: PanelProps, from = 0) {
	const [busy, setBusy] = useState(""), latest = useRef(0)
	useEffect(() => () => void latest.current++, [])
	const to = async (text: string, page?: number, start = from) => {
		const mine = ++latest.current
		setBusy(text)
		const at = await pageOf({ text, page }, Math.max(0, start), r.laid.pages, r.opened.flow, () => mine === latest.current).catch(() => -1)
		if (mine !== latest.current)
			return
		setBusy("")
		if (at < 0)
			return void toast(t("lost"))
		r.lead(text, at)
		if (COVERS.includes(r.panel!))
			onClose()
		else
			closeSheet(onClose)
	}
	return { busy, to }
}
export type Jump = ReturnType<typeof useJump>
export const Busy = () => <LoaderCircle className="spin" size={14} aria-hidden />

/** Words of the book: a tap leads to them. */
export const Quote = ({ text, page, jump }: { text: string, page?: number, jump: Jump }) => text ? <button type="button" className="quote words" aria-busy={jump.busy === text} onClick={() => void jump.to(text, page)}>“{text}”{jump.busy === text && <Busy />}</button> : null

/** How strong or how sure something is: up to three bars. The word for it stands beside them. */
export const Bars = ({ of }: { of: number }) => <span className="strength" aria-hidden>{[1, 2, 3].map(i => <i key={i} data-on={i <= of || undefined} />)}</span>
