// What is known about the open book.
import { NotebookPen, Sparkles } from "lucide-react"
import type { PanelProps } from "."
import { number, percent, size, strings, when } from "../../i18n"
import { deviceOf, languageName, plain } from "../../screens/BookPanel"
import { Button, Cover, Panel } from "../../ui/kit"

const t = strings({
	title: "About the book", series: "Series", year: "Year", publisher: "Publisher", language: "Language", subject: "Subject", isbn: "ISBN",
	file: "File", size: "Size", pages: "Pages", layout: "{n} in this layout", place: "Last read", at: "page {at}, {share}",
	marks: "{n} mark|{n} marks", bookmarks: "{n} bookmark|{n} bookmarks", ai: "AI results", about: "Description",
}, {
	title: "Thông tin sách", series: "Bộ sách", year: "Năm", publisher: "Nhà xuất bản", language: "Ngôn ngữ", subject: "Chủ đề", isbn: "ISBN",
	file: "Tệp", size: "Dung lượng", pages: "Số trang", layout: "{n} với cách trình bày này", place: "Đọc gần nhất", at: "trang {at}, {share}",
	marks: "{n} đánh dấu", bookmarks: "{n} dấu trang", ai: "Kết quả AI", about: "Giới thiệu",
})

export function Info({ r, onClose }: PanelProps) {
	const { book, laid } = r, { meta = {}, place } = book, marks = r.marks.length, bookmarks = r.bookmarks.length
	const ai = r.ai?.summaries.length || r.ai?.highlights.length || Object.keys(r.aiFiles.assist).length || r.aiFiles.study || r.aiFiles.map
	const facts = {
		series: meta.sequence, year: meta.year || meta.pubDate, publisher: meta.publisher, language: meta.lang && languageName(meta.lang), subject: meta.genre, isbn: meta.isbn,
		file: "Books/" + book.path, size: size(book.size), pages: r.opened.flow ? t("layout", { n: number(laid.pages) }) : number(laid.pages),
		// the pages of a flowing book change with the layout, so there its share is no page number
		place: place && [r.opened.flow ? percent(place.p) : t("at", { at: number(Math.max(1, Math.round(place.p * laid.pages))), share: percent(place.p) }), deviceOf(book), when(place.t)].filter(Boolean).join(" · "),
	}
	return <Panel title={t("title")} onClose={onClose}>
		<div className="info-head"><Cover book={book} /><div><b>{book.title}</b><p>{book.author || r.opened.author}</p></div></div>
		<dl>{(Object.keys(facts) as (keyof typeof facts)[]).map(k => facts[k] && <div key={k}><dt>{t(k)}</dt><dd>{facts[k]}</dd></div>)}</dl>
		{(marks + bookmarks > 0 || ai) && <div className="info-more">
			{marks + bookmarks > 0 && <Button icon={NotebookPen} onClick={() => r.openPanel("notes")}>{[marks && t("marks", { n: marks }), bookmarks && t("bookmarks", { n: bookmarks })].filter(Boolean).join(", ")}</Button>}
			{!!ai && <Button icon={Sparkles} onClick={() => r.openPanel("stored")}>{t("ai")}</Button>}
		</div>}
		{meta.annotation && <section><h3 className="label">{t("about")}</h3><p className="prose">{plain(meta.annotation)}</p></section>}
	</Panel>
}
