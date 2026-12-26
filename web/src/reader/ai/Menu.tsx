// The ✦ menu: the phone's groups and rows in its order, each with whether its result is ready.
import { useMemo, useState } from "react"
import { forget, unfinished } from "../../ai/long"
import { leftOf, stagesOf } from "../../core/asking"
import { menu, study, type Row } from "../../core/tools"
import { strings } from "../../i18n"
import { useSettings } from "../../state/settings"
import { Ask, tell } from "../../screens/Shell"
import { data, useData } from "../../state/data"
import { Button, Panel, toast } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { exportBook } from "./exported"
import { Running, runs, tasks, useTask } from "./making"
import { ICONS, nameOf, OPENS } from "./rows"

const t = strings({
	title: "AI tools", ready: "Ready", phone: "Phone only for now", panel: "Study panel",
	about: "“Ready” opens at once and asks no AI: it was made before, here, on your phone or by your nightly agent.", making: "Being made", far: "{n} of {of}",
	clear: "Clear all AI results of this book?", clearAll: "Clear the AI results of all books?", clearX: "Summaries, key passages, X-rays, the study plan and all others go, with what you answered in them. Making them again asks the AI again.",
	everywhere: "They go from your folder and from your other devices too.", onlyHere: "Changes made here are not sent to your folder, so they go from this browser only.", stays: "Your own marks, notes, bookmarks and places stay.", staysAll: "Your lens, and your own marks, notes, bookmarks and places stay.", doClear: "Clear", cleared: "The AI results are cleared.",
}, {
	title: "Công cụ AI", ready: "Sẵn sàng", phone: "Tạm thời chỉ có trên điện thoại", panel: "Bảng học",
	about: "Mục “Sẵn sàng” mở ra ngay và không gọi AI: kết quả đã được tạo từ trước, ở đây, trên điện thoại hoặc trong lượt chạy ban đêm.", making: "Đang làm", far: "{n} trên {of}",
	clear: "Xóa mọi kết quả AI của cuốn sách này?", clearAll: "Xóa kết quả AI của tất cả các cuốn sách?", clearX: "Tóm tắt, đoạn quan trọng, soi lập luận, kế hoạch học và mọi kết quả khác sẽ mất, cùng những gì bạn đã trả lời trong đó. Muốn có lại thì phải hỏi AI lần nữa.",
	everywhere: "Chúng cũng mất khỏi thư mục và các thiết bị khác của bạn.", onlyHere: "Những thay đổi ở đây không được gửi vào thư mục, nên chúng chỉ mất khỏi trình duyệt này.", stays: "Đánh dấu, ghi chú, dấu trang và vị trí đọc của bạn vẫn còn.", staysAll: "Các lĩnh vực bạn đã chọn, đánh dấu, ghi chú, dấu trang và vị trí đọc của bạn vẫn còn.", doClear: "Xóa", cleared: "Đã xóa các kết quả AI.",
})

type Line = [row: Row, ready: boolean | null]
/** "12 of 20", for work on the whole book that did not come to its end. What was made of it since, here or on another device, counts too. */
function farOf(row: Row, { aiFiles, laid: { chapters }, book }: PanelProps["r"]) {
	const what = ({ MARK_BOOK: "marks", BOOK_MAP: "map" } as const)[row as "BOOK_MAP"], half = what && unfinished(what, book.key)
	if (!half)
		return
	const { n, of } = leftOf(stagesOf(what, aiFiles, chapters, half.since, half.none))
	return n < of ? t("far", { n, of }) : undefined
}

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
	const task = useTask(), long = useTask(runs), s = useSettings(), left = useMemo(() => ({ MARK_BOOK: farOf("MARK_BOOK", r), BOOK_MAP: farOf("BOOK_MAP", r) }), [r.aiFiles, r.laid, s]), { writing } = useData(), [asks, setAsks] = useState<Row>()
	const run = (row: Row) => {
		if (row === "CLEAR_ALL" || row === "CLEAR_EVERY_BOOK")
			return setAsks(row)
		if (row !== "EXPORT_MD")
			return r.openPanel(OPENS[row])
		exportBook(r)
		onClose()
	}
	async function clear(all: boolean) {
		setAsks(undefined)
		if (all || task?.order.book.key === r.book.key)
			tasks.stop() // or its result would come back
		if (all || long?.order.book.key === r.book.key)
			runs.stop()
		forget(all ? undefined : r.book.key)
		await data.clearAi(all ? undefined : r.book.key).then(() => toast(t("cleared")), tell)
	}
	return <Panel title={t("title")} shape="over" onClose={onClose}>
		{task?.does && <Running task={task} named />}
		{long?.does && <Running task={long} named />}
		<div className="ai-menu">{all.map(({ head, rows }) => <section key={head} data-danger={head === "HEAD_DANGER" || undefined} aria-labelledby={head}>
			<h3 className="label" id={head}>{nameOf(head)}</h3>
			{head === "HEAD_CHAPTER" && r.chapter?.title && <p className="quiet ai-where">{r.chapter.title}</p>}
			<ul>{rows.map(([row, ready]) => {
				const Icon = ICONS[row as keyof typeof ICONS], here = row in OPENS || row === "EXPORT_MD" || head === "HEAD_DANGER"
				const far = left[row as "MARK_BOOK"]
				const making = long?.does && long.order.row === row && long.order.book.key === r.book.key || task?.does && task.order.row === row && task.order.book.key === r.book.key && (!task.order.chapter || head !== "HEAD_CHAPTER" || task.order.chapter.key === key)
				return <li key={row}><button type="button" className="ai-row" aria-disabled={!here || undefined} title={here ? undefined : t("phone")} onClick={() => here ? run(row) : toast(t("phone"))}>
					<Icon size={18} strokeWidth={1.75} aria-hidden /><span>{row === "STUDY" && studying ? t("panel") : nameOf(row)}</span>
					{making || far ? <span className="pill">{far || t("making")}</span> : ready && <span className="pill pill-here">{t("ready")}</span>}{!here && <span className="sr">{t("phone")}</span>}
				</button></li>
			})}</ul>
			{asks && rows.some(([row]) => row === asks) && <Ask title={t(asks === "CLEAR_ALL" ? "clear" : "clearAll")} text={[t("clearX"), t(writing.on ? "everywhere" : "onlyHere"), t(asks === "CLEAR_ALL" ? "stays" : "staysAll")].join(" ")} onCancel={() => setAsks(undefined)}>
				<Button kind="danger" onClick={() => void clear(asks !== "CLEAR_ALL")}>{t("doClear")}</Button>
			</Ask>}
		</section>)}</div>
		<p className="quiet">{t("about")}</p>
	</Panel>
}
