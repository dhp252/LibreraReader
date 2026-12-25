// The ✦ menu: the phone's groups and rows in its order, each with whether its result is ready.
import { useMemo } from "react"
import { menu, study, type Row } from "../../core/tools"
import { strings } from "../../i18n"
import { Panel, toast } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { exportBook } from "./exported"
import { ICONS, nameOf, OPENS } from "./rows"

const t = strings({
	title: "AI tools", ready: "Ready", phone: "Phone only for now", panel: "Study panel",
	about: "“Ready” opens at once and asks no AI: it was made on your phone or by your nightly agent.",
}, {
	title: "Công cụ AI", ready: "Sẵn sàng", phone: "Tạm thời chỉ có trên điện thoại", panel: "Bảng học",
	about: "Mục “Sẵn sàng” mở ra ngay và không gọi AI: kết quả đã được tạo trên điện thoại hoặc trong lượt chạy ban đêm.",
})

type Line = [row: Row, ready: boolean | null]
/** The rows under their headings. */
export function groups(rows: Line[]) {
	const out: { head: Row, rows: Line[] }[] = []
	for (const line of rows)
		if (line[0].startsWith("HEAD_"))
			out.push({ head: line[0], rows: [] })
		else
			out.at(-1)?.rows.push(line)
	return out
}

export function Menu({ r, onClose }: PanelProps) {
	const key = r.chapter?.key, all = useMemo(() => groups(menu(r.aiFiles, key)), [r.aiFiles, key]), studying = useMemo(() => study(r.aiFiles)?.on, [r.aiFiles])
	const run = (row: Row) => {
		if (row !== "EXPORT_MD")
			return r.openPanel(OPENS[row])
		exportBook(r)
		onClose()
	}
	return <Panel title={t("title")} shape="over" onClose={onClose}>
		<div className="ai-menu">{all.map(({ head, rows }) => <section key={head} data-danger={head === "HEAD_DANGER" || undefined} aria-labelledby={head}>
			<h3 className="label" id={head}>{nameOf(head)}</h3>
			{head === "HEAD_CHAPTER" && r.chapter?.title && <p className="quiet ai-where">{r.chapter.title}</p>}
			<ul>{rows.map(([row, ready]) => {
				const Icon = ICONS[row as keyof typeof ICONS], here = row in OPENS || row === "EXPORT_MD"
				return <li key={row}><button type="button" className="ai-row" aria-disabled={!here || undefined} title={here ? undefined : t("phone")} onClick={() => here ? run(row) : toast(t("phone"))}>
					<Icon size={18} strokeWidth={1.75} aria-hidden /><span>{row === "STUDY" && studying ? t("panel") : nameOf(row)}</span>
					{ready && <span className="pill pill-here">{t("ready")}</span>}{!here && <span className="sr">{t("phone")}</span>}
				</button></li>
			})}</ul>
		</section>)}</div>
		<p className="quiet">{t("about")}</p>
	</Panel>
}
