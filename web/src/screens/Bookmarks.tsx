import { ArrowDownWideNarrow } from "lucide-react"
import { useDeferredValue, useMemo, useState } from "react"
import { percent, strings, when } from "../i18n"
import { Link, readPath } from "../router"
import { useData } from "../state/data"
import type { Book, Bookmark } from "../types"
import { Cover } from "../ui/kit"
import { foundMarks, grouped, langOf, opensNow } from "./lists"
import { Choice, Empty, SearchBox, Shell } from "./Shell"

const t = strings({
	bookmarks: "Bookmarks", search: "Search bookmarks", order: "Order", book: "By book", new: "Newest first", n: "{n} bookmark|{n} bookmarks",
	phone: "Only on your phone, so it cannot be opened here", there: "Opens on your phone, not here", away: "Not in this browser, so it needs a connection",
	none: "Nothing found", noneX: "No bookmark has these words. Try fewer of them.", empty: "No bookmarks yet", emptyX: "Bookmarks you set on your phone show up here.",
}, {
	bookmarks: "Dấu trang", search: "Tìm trong dấu trang", order: "Thứ tự", book: "Theo sách", new: "Mới nhất trước", n: "{n} dấu trang",
	phone: "Chỉ có trên điện thoại nên không mở được ở đây", there: "Mở được trên điện thoại, không mở được ở đây", away: "Chưa tải về nên cần có mạng",
	none: "Không tìm thấy", noneX: "Không có dấu trang nào chứa các từ này. Hãy thử ít từ hơn.", empty: "Chưa có dấu trang", emptyX: "Dấu trang bạn đặt trên điện thoại sẽ hiện ở đây.",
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
			: order === "new" ? <ul className="lines">{found.map(m => <Row key={m.t} mark={m} opens={!closed(byKey.get(m.book))} title={titleOf(m)} />)}</ul>
			: grouped(found, m => m.book).map(([key, marks]) => {
				const book = byKey.get(key), title = titleOf(marks[0])
				return <section className="group" key={key}>
					<div className="of-book">
						<Cover book={book ?? { key, title, cover: false }} small />
						<div><h2 lang={langOf(title)}>{title}</h2><p>{[closed(book) || book?.author, t("n", { n: marks.length })].filter(Boolean).join(" · ")}</p></div>
					</div>
					<ul className="lines">{marks.sort((a, b) => a.p - b.p).map(m => <Row key={m.t} mark={m} opens={!closed(book)} />)}</ul>
				</section>
			})}
	</Shell>
}

function Row({ mark, opens, title }: { mark: Bookmark, opens: boolean, title?: string }) {
	const row = <>
		<span className="at">{percent(mark.p)}</span>
		<span className="names" lang={langOf(mark.text)}><span>{mark.text}</span>{title && <small lang={langOf(title)}>{title}</small>}</span>
		<span className="where"><span>{when(mark.t)}</span></span>
	</>
	return <li>{opens ? <Link to={`${readPath(mark.book)}?mark=${mark.t}`}>{row}</Link> : <div>{row}</div>}</li>
}
