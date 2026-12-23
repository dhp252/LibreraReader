import { ArrowDownWideNarrow, Trash2 } from "lucide-react"
import { useDeferredValue, useMemo, useState } from "react"
import { percent, strings, when } from "../i18n"
import { Link, readPath } from "../router"
import { data, useData } from "../state/data"
import type { Book, Bookmark } from "../types"
import { Cover, IconButton, toast } from "../ui/kit"
import { foundMarks, grouped, langOf, opensNow } from "./lists"
import { Choice, Empty, SearchBox, Shell } from "./Shell"

const t = strings({
	bookmarks: "Bookmarks", search: "Search bookmarks", order: "Order", book: "By book", new: "Newest first", n: "{n} bookmark|{n} bookmarks",
	phone: "Only on your phone, so it cannot be opened here", there: "Opens on your phone, not here", away: "Not in this browser, so it needs a connection",
	none: "Nothing found", noneX: "No bookmark has these words. Try fewer of them.", empty: "No bookmarks yet", emptyX: "The ribbon at the top of an open book sets one. Those from your phone show up here too.",
	remove: "Delete the bookmark at {at} of {book}", gone: "Bookmark deleted", undo: "Undo", unkept: "This browser could not keep the change. Free some space, then try again.",
}, {
	bookmarks: "Dấu trang", search: "Tìm trong dấu trang", order: "Thứ tự", book: "Theo sách", new: "Mới nhất trước", n: "{n} dấu trang",
	phone: "Chỉ có trên điện thoại nên không mở được ở đây", there: "Mở được trên điện thoại, không mở được ở đây", away: "Chưa tải về nên cần có mạng",
	none: "Không tìm thấy", noneX: "Không có dấu trang nào chứa các từ này. Hãy thử ít từ hơn.", empty: "Chưa có dấu trang", emptyX: "Hãy mở một cuốn sách rồi bấm hình dải ruy băng ở trên cùng. Dấu trang từ điện thoại cũng hiện ở đây.",
	remove: "Xóa dấu trang ở {at} của {book}", gone: "Đã xóa dấu trang", undo: "Hoàn tác", unkept: "Trình duyệt không lưu được thay đổi. Hãy giải phóng dung lượng rồi thử lại.",
})

export function Bookmarks() {
	const { books, bookmarks, problem } = useData(), [query, setQuery] = useState(""), [order, setOrder] = useState<"book" | "new">("book"), wanted = useDeferredValue(query)
	const byKey = useMemo(() => new Map(books.map(b => [b.key, b])), [books])
	const found = useMemo(() => foundMarks(bookmarks, byKey, wanted), [bookmarks, byKey, wanted])
	/** Why its bookmarks lead nowhere, or "". */
	const closed = (b?: Book) => !b ? t("phone") : !b.readable ? t("there") : opensNow(b, problem) ? "" : t("away")
	const titleOf = (m: Bookmark) => byKey.get(m.book)?.title ?? m.book

	if (!bookmarks.length)
		return <Shell title={t("bookmarks")}><Empty title={t("empty")}><p>{t("emptyX")}</p></Empty></Shell>
	return <Shell title={t("bookmarks")} tools={<>
		<SearchBox label={t("search")} value={query} onChange={setQuery} />
		<Choice label={t("order")} icon={ArrowDownWideNarrow} value={order} options={[["book", t("book")], ["new", t("new")]]} onChange={setOrder} />
	</>}>
		<p className="sr" role="status">{wanted ? t("n", { n: found.length }) : ""}</p>
		{!found.length ? <Empty title={t("none")}><p>{t("noneX")}</p></Empty>
			: order === "new" ? <ul className="lines">{found.map(m => <Row key={m.t} mark={m} opens={!closed(byKey.get(m.book))} title={titleOf(m)} named />)}</ul>
			: grouped(found, m => m.book).map(([key, marks]) => {
				const book = byKey.get(key), title = titleOf(marks[0])
				return <section className="group" key={key}>
					<div className="of-book">
						<Cover book={book ?? { key, title, cover: false }} small />
						<div><h2 lang={langOf(title)}>{title}</h2><p>{[closed(book) || book?.author, t("n", { n: marks.length })].filter(Boolean).join(" · ")}</p></div>
					</div>
					<ul className="lines">{marks.sort((a, b) => a.p - b.p).map(m => <Row key={m.t} mark={m} opens={!closed(book)} title={title} />)}</ul>
				</section>
			})}
	</Shell>
}

function remove(mark: Bookmark, button: HTMLElement) {
	const all = [...document.querySelectorAll<HTMLElement>(".lines button")], at = all.indexOf(button), unkept = () => toast(t("unkept"), undefined, "bookmark"), { profile } = data.get()
	;(all[at + 1] ?? all[at - 1])?.focus({ preventScroll: true })
	data.removeBookmark(mark.t, mark, profile).then(() => toast(t("gone"), { label: t("undo"), run: () => void data.saveBookmark(mark, mark, profile).catch(unkept) }, "bookmark"), unkept)
}

/** `named`: the title of its book is shown too. */
function Row({ mark, opens, title, named }: { mark: Bookmark, opens: boolean, title: string, named?: boolean }) {
	const row = <>
		<span className="at">{percent(mark.p)}</span>
		<span className="names" lang={langOf(mark.text)}><span>{mark.text}</span>{named && <small lang={langOf(title)}>{title}</small>}</span>
		<span className="where"><span>{when(mark.t)}</span></span>
	</>
	return <li>
		{opens ? <Link to={`${readPath(mark.book)}?mark=${mark.t}`}>{row}</Link> : <div>{row}</div>}
		<IconButton icon={Trash2} label={t("remove", { at: percent(mark.p), book: title })} onClick={e => e.detail < 2 && remove(mark, e.currentTarget)} />
	</li>
}
