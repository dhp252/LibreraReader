// "Export to Markdown": the phone's file, made and saved by the browser.
import { markdown, type Place } from "../../core/tools"
import { number, strings } from "../../i18n"
import type { Mark } from "../../types"
import type { Reading } from "../contract"
import { chapterTitle } from "../panels/parts"
import { toast } from "../../ui/kit"
import { nameOfKind } from "./Passages"
import { placeOf } from "./parts"

const t = strings({ mark: "Page {at}", nothing: "There is nothing to export yet: no marks, notes or AI results.", failed: "The file could not be made." },
	{ mark: "Trang {at}", nothing: "Chưa có gì để xuất: không có đánh dấu, ghi chú hay kết quả AI.", failed: "Không tạo được tệp." })

/** How far down its page a mark stands, 0 to 1. */
const down = (m: Mark) => m.pdf?.[0]?.r[1] ?? m.ink?.[0]?.p[1] ?? 0
const KIND = { highlight: "highlight", underline: "underline", strike: "strikethrough", ink: "" }
const day = (d: Date) => [d.getFullYear(), d.getMonth() + 1, d.getDate()].map(n => String(n).padStart(2, "0")).join("-")

/** The text of the file; undefined when there is nothing to put into it. */
export function exported(r: Pick<Reading, "book" | "opened" | "laid" | "marks" | "bookmarks" | "aiFiles">, at: Place, now = new Date()) {
	// those of the pen have no words, and a mark that is not found in this copy has no page
	const marks = r.marks.filter(({ mark: m, page = -1 }) => page >= 0 && (m.q || m.note))
	return markdown(r.aiFiles, at, {
		title: r.book.title, author: r.book.author || r.opened.author || "", file: r.book.key, date: day(now), chapters: r.laid.chapters.map(c => [c.key, chapterTitle(c)]), names: nameOfKind(),
		marks: marks.map(({ mark: m, page }, i) => ({ page: page! + 1, order: down(m) || i / marks.length, quote: m.q ?? "", note: m.note ?? "", color: m.col, kind: KIND[m.k] })),
		bookmarks: r.bookmarks.filter(b => (b.page ?? -1) >= 0).map(b => [b.page! + 1, b.bookmark.text || t("mark", { at: number(b.page! + 1) })]),
	})
}

/** A name that every system takes, as on the phone. */
export const fileName = (title: string) => (title.replace(/[\\/:*?"<>|\p{Cc}]/gu, "_").trim().slice(0, 120).trim() || "notes") + ".md"

function save(title: string, text: string) {
	const url = URL.createObjectURL(new Blob([text], { type: "text/markdown" })), a = Object.assign(document.createElement("a"), { href: url, download: fileName(title) })
	a.click()
	setTimeout(() => URL.revokeObjectURL(url), 60000)
}

/** Makes the file and saves it, or says why there is none. */
export function exportBook(r: Reading) {
	try {
		const text = exported(r, placeOf(r))
		if (text)
			save(r.book.title, text)
		else
			toast(t("nothing"))
	} catch {
		toast(t("failed"))
	}
}
