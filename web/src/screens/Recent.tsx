import { clock, locale, percent, strings, when } from "../i18n"
import { Link, readPath } from "../router"
import { useData } from "../state/data"
import { Cover } from "../ui/kit"
import { deviceOf } from "./BookPanel"
import { dayGroup, finished, grouped, langOf, opensNow, readLately, type Read } from "./lists"
import { Empty, panelPath, Shell } from "./Shell"

const t = strings({
	recent: "Recent", today: "Today", yesterday: "Yesterday", week: "This week",
	phone: "Only on the phone", there: "Opens on the phone", away: "Needs a connection", finished: "Finished", empty: "Nothing read yet", emptyX: "Books you read on any of your devices show up here, the last one first.",
}, {
	recent: "Gần đây", today: "Hôm nay", yesterday: "Hôm qua", week: "Tuần này",
	phone: "Chỉ trên điện thoại", there: "Mở trên điện thoại", away: "Cần có mạng", finished: "Đọc xong", empty: "Chưa đọc cuốn nào", emptyX: "Sách bạn đọc trên bất kỳ thiết bị nào sẽ hiện ở đây, cuốn mới đọc nằm trên cùng.",
})

function groupName(id: string, at: number) {
	if (id === "today" || id === "yesterday" || id === "week")
		return t(id)
	const month = new Date(at).toLocaleDateString(locale(), { month: "long", year: "numeric" })
	return month[0].toUpperCase() + month.slice(1)
}

export function Recent() {
	const { books, elsewhere } = useData(), groups = grouped(readLately(books, elsewhere), r => dayGroup(r.at))
	return <Shell title={t("recent")}>
		{!groups.length && <Empty title={t("empty")}><p>{t("emptyX")}</p></Empty>}
		{groups.map(([id, items]) => <section className="group" key={id}>
			<h2 className="label">{groupName(id, items[0].at)}</h2>
			<ul className="lines">{items.map(r => <li key={r.key}><Row read={r} at={id === "today" || id === "yesterday" ? clock(r.at) : when(r.at)} /></li>)}</ul>
		</section>)}
	</Shell>
}

function Row({ read: { key, book }, at }: { read: Read, at: string }) {
	const { problem } = useData(), opens = book && opensNow(book, problem), device = book && deviceOf(book)
	const row = <>
		<Cover book={book ?? { key, title: key, cover: false }} small />
		<span className="names" lang={langOf(book ? book.title + book.author : key)}><b>{book?.title ?? key}</b>{book?.author && <span>{book.author}</span>}</span>
		<span className="where">
			<span>{!book ? t("phone") : !book.readable ? t("there") : !opens ? t("away") : finished(book) ? t("finished") : book.place && percent(book.place.p)}</span>
			<span>{device && device + ", "}{at}</span>
		</span>
	</>
	return book ? <Link to={opens ? readPath(key) : panelPath(key)} data-off={opens ? undefined : ""}>{row}</Link> : <div data-off="">{row}</div>
}
