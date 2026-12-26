// "What is stored": every result of the book, one square a chapter.
import { Download, FileText } from "lucide-react"
import { useMemo } from "react"
import { bookMap, skeleton, study, type Row } from "../../core/tools"
import { number, strings, when } from "../../i18n"
import type { AiBook, AiFiles } from "../../types"
import { Button } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { BOOK, chaptersOf, madeFor } from "./chapters"
import { exportBook } from "./exported"
import { placeOf, Tool } from "./parts"
import { ICONS, nameOf, OPENS } from "./rows"

const t = strings({
	about: "Made here, on your phone or by your nightly agent. Opening it asks no AI and needs no key.", export: "Export to Markdown", whole: "Whole book", summary: "Summary of the book", of: "{n} of {all}", more: "and {n} not in this copy", open: "Open", openOf: "Open: {name}",
	squares: "One square is one chapter, in the order of the book. A full square is stored.", empty: "Nothing is stored for this book yet", phone: "What you make in the AI menu, here or on your phone, shows here.",
}, {
	about: "Được tạo ở đây, trên điện thoại hoặc trong lượt chạy ban đêm. Mở ra không gọi AI và không cần khóa.", export: "Xuất ra Markdown", whole: "Cả cuốn", summary: "Tóm tắt cả cuốn", of: "{n} trên {all}", more: "và {n} chương không có trong bản này", open: "Mở", openOf: "Mở: {name}",
	squares: "Mỗi ô là một chương, theo thứ tự của sách. Ô tô đậm là đã lưu.", empty: "Cuốn sách này chưa có gì được lưu", phone: "Những gì bạn tạo trong menu AI, ở đây hay trên điện thoại, sẽ hiện ở đây.",
})
const CHAPTERS = ["IN_SHORT", "MARK_CHAPTER", "XRAY", "LENS", "PICTURE", "UPDATED", "RECALL"] as const satisfies Row[]
const ITEMS = { IN_SHORT: "zoom:", XRAY: "xray:", LENS: "lens:bridge:", PICTURE: "picture:", UPDATED: "updated:", RECALL: "recall:" }

/** Who made the newest result of a tool, and when. */
export function newest(row: typeof CHAPTERS[number], ai: AiBook | null, files: AiFiles) {
	const own = row === "IN_SHORT" ? ai?.summaries.filter(s => s.text && s.key !== BOOK) : row === "MARK_CHAPTER" ? ai?.highlights.filter(h => h.quotes.length) : undefined
	const items = row === "MARK_CHAPTER" ? [] : Object.entries(files.assist).filter(([k]) => k.startsWith(ITEMS[row])).map(([, item]) => ({ model: typeof item.model === "string" ? item.model : undefined, time: Number(item.t) || undefined }))
	return [...own ?? [], ...items].map(({ model, time }) => ({ model, time })).sort((a, b) => (b.time ?? 0) - (a.time ?? 0))[0] ?? {}
}

export function Stored(p: PanelProps) {
	const { r } = p, { ai, aiFiles: files } = r, list = useMemo(() => chaptersOf(ai, files, r.laid.chapters), [ai, files, r.laid]), own = r.laid.chapters.length
	const whole = useMemo(() => {
		const at = placeOf(r), item = (key: string) => files.assist[key] && { model: files.assist[key].model as string | undefined, time: Number(files.assist[key].t) || undefined }
		const book = ai?.summaries.find(s => s.key === BOOK && s.text), plan = files.assist["skeleton:book"] ? skeleton(files, at) : undefined, map = bookMap(files, at), studied = study(files), people = item("fiction:cast") ?? item("fiction:timeline")
		return ([["SKELETON", plan], ["BOOK_MAP", map], ["STUDY", studied], ["WHOS_WHO", people], ["IN_SHORT", book]] as [Row, { model?: string, time?: number } | undefined][]).filter(([, made]) => made)
	}, [ai, files, r.laid])
	const chapters = CHAPTERS.map(row => ({ row, made: madeFor(files, row, list) })).filter(x => x.made.some(Boolean))
	const line = (row: Row, by: { model?: string, time?: number }, name: string, shows: React.ReactNode, about?: string) => {
		const Icon = about === BOOK ? FileText : ICONS[row as keyof typeof ICONS]
		return <li key={row + name}><Icon size={20} strokeWidth={1.75} aria-hidden /><span className="what"><b>{name}</b><small>{[by.model, by.time && when(by.time)].filter(Boolean).join(" · ")}</small></span><span className="squares">{shows}</span><Button kind="ghost" aria-label={t("openOf", { name })} onClick={() => r.openPanel(OPENS[row], about)}>{t("open")}</Button></li>
	}
	return <Tool row="STORED" {...p}>
		<div className="stored-top"><p className="quiet">{t("about")}</p><Button icon={Download} onClick={() => exportBook(r)}>{t("export")}</Button></div>
		{whole.length + chapters.length ? <>
			<ul className="matrix">
				{whole.map(([row, by]) => line(row, by!, row === "IN_SHORT" ? t("summary") : nameOf(row), <span className="pill pill-here">{t("whole")}</span>, row === "IN_SHORT" ? BOOK : undefined))}
				{chapters.map(({ row, made }) => {
					const n = made.slice(0, own).filter(Boolean).length, others = made.slice(own).filter(Boolean).length, mine = list.findIndex(c => c.key === r.chapter?.key)
					return line(row, newest(row, ai, files), nameOf(row), <><span aria-hidden>{made.slice(0, own).map((is, i) => <i key={i} data-on={is || undefined} title={list[i].title} />)}</span><small>{t("of", { n, all: own })}{others > 0 && `, ${t("more", { n: number(others) })}`}</small></>, list[made[mine] ? mine : made.indexOf(true)].key)
				})}
			</ul>
			{!!chapters.length && <p className="quiet">{t("squares")}</p>}
		</> : <div className="nothing"><b>{t("empty")}</b><p>{t("phone")}</p></div>}
	</Tool>
}
