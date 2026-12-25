import { ArrowDownWideNarrow, Check, ChevronRight, Cloud, CloudOff, EllipsisVertical, Folder as FolderIcon, Grid2x2, List, Smartphone } from "lucide-react"
import { Fragment, memo, useDeferredValue, useEffect, useMemo, useRef, useState } from "react"
import { number, percent, strings } from "../i18n"
import { back, go, Link, readPath, route, useRoute } from "../router"
import type { Problem } from "../state/contract"
import { useData } from "../state/data"
import { lang, setSettings, useSettings, type LibraryFilter } from "../state/settings"
import type { Book } from "../types"
import { Button, Cover, IconButton } from "../ui/kit"
import { BookPanel, placeLine } from "./BookPanel"
import { useDoor } from "./door"
import { current, everywhere, filters, finder, finished, fits, folders, idOf, langOf, lastRead, nearest, opensNow, rightIn, sorted, stuck, textOf, way, within, type Filter, type Folder } from "./lists"
import { Offer } from "./sending"
import { Choice, Empty, folderPath, panelPath, SearchBox, Shell } from "./Shell"

const t = strings({
	library: "Library", search: "Search title, author or @tag", sort: "Sort by", read: "Last read", title: "Title", author: "Author", new: "Newest file",
	list: "Show as a list", grid: "Show as covers", going: "Continue reading", go: "Continue", show: "Show",
	folders: "Folders", inside: "Search in {folder}", way: "Folders above", all: "All", here: "In this browser", reading: "Reading", favourites: "Favourites", epub: "EPUB", pdf: "PDF",
	isHere: "Here", server: "Server", away: "Needs a connection", isNew: "New", finished: "Finished", phone: "Opens on the phone", getting: "Getting it", more: "More about {title}",
	found: "{n} book|{n} books", none: "Nothing found", noneX: "No book fits. Try fewer words, or look in all books.", showAll: "Show all books",
	first: "Getting the list of your books…", firstX: "The first time takes a moment. After that the list opens at once.",
	empty: "No books in your folder yet", emptyX: "Put EPUB or PDF files into the Books folder, or add them on your phone. They show up here after the next sync.",
	unread: "The list of your books could not be read yet",
}, {
	library: "Thư viện", search: "Tìm tên sách, tác giả hoặc @thẻ", sort: "Sắp xếp theo", read: "Đọc gần đây", title: "Tên sách", author: "Tác giả", new: "Tệp mới nhất",
	list: "Xem dạng danh sách", grid: "Xem dạng bìa sách", going: "Đang đọc dở", go: "Đọc tiếp", show: "Lọc sách",
	folders: "Thư mục", inside: "Tìm trong {folder}", way: "Các thư mục phía trên", all: "Tất cả", here: "Đã tải về", reading: "Đang đọc", favourites: "Yêu thích", epub: "EPUB", pdf: "PDF",
	isHere: "Đã tải", server: "Máy chủ", away: "Cần có mạng", isNew: "Mới", finished: "Xong", phone: "Trên điện thoại", getting: "Đang tải", more: "Thông tin về {title}",
	found: "{n} cuốn", none: "Không tìm thấy", noneX: "Không có cuốn nào phù hợp. Hãy thử ít từ hơn, hoặc xem tất cả sách.", showAll: "Xem tất cả sách",
	first: "Đang tải danh mục sách của bạn…", firstX: "Lần đầu mất một chút thời gian. Những lần sau sách sẽ hiện ra ngay.",
	empty: "Thư mục của bạn chưa có sách", emptyX: "Hãy chép tệp EPUB hoặc PDF vào thư mục Books, hoặc thêm sách trên điện thoại. Sách sẽ hiện ra sau lần đồng bộ tới.",
	unread: "Chưa tải được danh mục sách",
})

/** Kept while the app is open, so a book opened from a search leads back to it. A search belongs to the folder it was made in. */
let last: { query: string, filter: Filter, folder: string } = { query: "", filter: "folders", folder: "" }

const openPanel = (id: string) => go(panelPath(id, route().query.get("in") ?? ""), { replace: route().query.has("book") })

export function Library() {
	const { books, doubles, problem, downloads, syncing, syncedAt } = useData(), { sort, view } = useSettings(), address = useRoute().query, open = address.get("book"), inside = address.get("in") ?? ""
	const [query, setQuery] = useState(last.folder === inside ? last.query : ""), [chosen, setFilter] = useState(last.filter), later = useDeferredValue(query), wanted = query && later, [was, setWas] = useState(inside)
	if (was !== inside) { // another folder: what was looked for was not looked for there
		setWas(inside)
		setQuery("")
		if (inside)
			setFilter("folders")
	}
	useEffect(() => {
		last = { query, filter: chosen, folder: inside }
	}, [query, chosen, inside])
	const all = useMemo(() => everywhere(books, doubles), [books, doubles]), inOrder = useMemo(() => sorted(all, sort, lang()), [all, sort])
	const folder = useMemo(() => nearest(all, inside), [all, inside]), below = useMemo(() => folders(all, folder, lang()), [all, folder])
	/** A library without folders shows all its books. */
	const filter = folder ? "folders" : chosen === "folders" && !below.length ? "all" : chosen, tree = filter === "folders" && !wanted
	const shown = useMemo(() => {
		const found = finder(wanted), here = tree ? rightIn(folder) : folder ? within(folder) : (b: Book) => !b.copy
		return inOrder.filter(b => here(b) && fits(b, filter) && found(textOf(b)))
	}, [inOrder, wanted, filter, tree, folder])
	const chips = useMemo(() => filters(all, filter), [all, filter])
	const next = current(books, problem), about = all.find(b => idOf(b) === open), away = useDoor(problem?.kind === "door")

	const list = useRef<HTMLUListElement>(null)
	useEffect(() => {
		if (!open)
			return
		const card = () => list.current?.querySelector(`[data-key="${CSS.escape(open)}"]`)
		card()?.scrollIntoView({ block: "nearest" }) // the panel makes the list narrower, so the book has moved
		return () => card()?.querySelector("button")?.focus()
	}, [open])

	if (!books.length)
		return <Shell title={t("library")} first={<Offer />}>
			{syncing || away || !syncedAt && !problem ? <Empty title={t("first")}><p>{t("firstX")}</p></Empty>
				: syncedAt ? <Empty title={t("empty")}><p>{t("emptyX")}</p></Empty>
				: <Empty title={t("unread")} />}
		</Shell>

	const everything = () => {
		setQuery("")
		setFilter("all")
		if (folder)
			go("/")
	}
	const name = way(folder).at(-1)?.name
	return <Shell title={name ?? t("library")}
		tools={<>
			<SearchBox label={name ? t("inside", { folder: name }) : t("search")} value={query} onChange={setQuery} />
			<Choice label={t("sort")} icon={ArrowDownWideNarrow} value={sort} options={[["read", t("read")], ["title", t("title")], ["author", t("author")], ["new", t("new")]]} onChange={sort => setSettings({ sort })} />
			<IconButton className="framed" icon={view === "grid" ? List : Grid2x2} label={t(view === "grid" ? "list" : "grid")} onClick={() => setSettings({ view: view === "grid" ? "list" : "grid" })} />
		</>}
		first={folder ? <nav className="way" aria-label={t("way")}>
			{[{ name: t("library"), path: "" }, ...way(folder).slice(0, -1)].map(f => <Fragment key={f.path}><Link to={folderPath(f.path)} lang={langOf(f.name)}>{f.name}</Link><ChevronRight size={16} aria-hidden /></Fragment>)}
		</nav> : <><Offer />{next && !query && <section className="going" aria-label={t("going")}>
			<Cover book={next} small />
			<div><p className="label">{t("going")}</p><p className="name" lang={langOf(next.title)}>{next.title}</p><p>{placeLine(next)}</p></div>
			<Link className="btn btn-solid" to={readPath(next.key)} aria-label={`${t("go")}: ${next.title}`}><span>{t("go")}</span><ChevronRight size={20} aria-hidden /></Link>
		</section>}</>}
		panel={about && <BookPanel key={idOf(about)} book={about} onClose={() => back(folderPath(inside))} />}>
		{!folder && <div className="chips" role="group" aria-label={t("show")}>
			{chips.map(([f, n]) => <button key={f} type="button" aria-pressed={f === filter} onClick={() => setFilter(f)}><span lang={langOf(f)}>{f[0] === "@" ? f : t(f as LibraryFilter)}</span> <span>{number(n)}</span></button>)}
		</div>}
		<p className="sr" role="status">{wanted || filter !== "all" && !tree ? t("found", { n: shown.length }) : ""}</p>
		{tree && below.length > 0 && <Folders all={below} view={view} />}
		{shown.length ? <ul className={view} ref={list}><Cards books={shown} problem={problem} downloads={downloads} open={open} /></ul>
			: !tree && <Empty title={t("none")}><p>{t("noneX")}</p><Button onClick={everything}>{t("showAll")}</Button></Empty>}
	</Shell>
}

const Folders = memo(function Folders({ all, view }: { all: Folder[], view: string }) {
	return <ul className="folders" data-view={view}>
		{all.map(({ path, name, books }) => <li key={path}><Link to={folderPath(path)}>
			<FolderIcon size={22} strokeWidth={1.75} aria-hidden /><span className="names"><b lang={langOf(name)}>{name}</b><span>{t("found", { n: books })}</span></span>
		</Link></li>)}
	</ul>
})

const Cards = memo(function Cards({ books, problem, downloads, open }: { books: Book[], problem?: Problem, downloads: Record<string, number>, open: string | null }) {
	return books.map(b => <Card key={idOf(b)} book={b} opens={opensNow(b, problem)} away={!b.here && stuck(problem)} share={b.instead ? undefined : downloads[b.key]} chosen={idOf(b) === open} />)
})

const Card = memo(function Card({ book, opens, away, share, chosen }: { book: Book, opens: boolean, away: boolean, share?: number, chosen: boolean }) {
	const { key, title, author, place } = book, id = idOf(book)
	const [Icon, where] = !book.readable ? [Smartphone, t("phone")] : book.here ? [Check, t("isHere")] : [away ? CloudOff : Cloud, t("server")]
	return <li data-key={id} data-off={opens ? undefined : ""} data-chosen={chosen ? "" : undefined} onContextMenu={e => {
		// the right mouse button, the menu key, and a long press on Android
		e.preventDefault()
		openPanel(id)
	}}>
		<Link to={opens ? readPath(key) : panelPath(id)} title={away && book.readable ? t("away") : undefined} onClick={opens ? undefined : e => {
			e.preventDefault()
			openPanel(id)
		}}>
			<span className="picture" lang={langOf(title)}><Cover book={book} /><span className="type">{book.type}</span>{!!place?.p && !finished(book) && <span className="read"><span style={{ width: place.p * 100 + "%" }} /></span>}</span>
			<span className="names" lang={langOf(title + author)}><b>{title}</b><span>{author}</span></span>
			<span className="state">
				<span className={book.here && book.readable ? "pill pill-here" : "pill"} data-phone={book.readable ? undefined : ""}><Icon size={14} aria-hidden /><span>{share != null ? t("getting") : where}</span></span>
				<span>{share != null ? share < 0 ? "" : percent(share) : finished(book) ? t("finished") : place ? percent(place.p) : lastRead(book) || !book.readable ? "" : t("isNew")}</span>
			</span>
		</Link>
		<IconButton icon={EllipsisVertical} label={t("more", { title })} onClick={() => openPanel(id)} />
	</li>
})
