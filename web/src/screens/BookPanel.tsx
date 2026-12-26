// Everything about one book, beside the library or as a sheet from below on a phone.
import { Check, Download, HardDrive, Save } from "lucide-react"
import { lazy, Suspense, useEffect, useRef, useState } from "react"
import { percent, size, strings, when } from "../i18n"
import { Link, readPath } from "../router"
import type { Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { lang } from "../state/settings"
import type { Book } from "../types"
import { Bar, Button, Cover, Panel, toast } from "../ui/kit"
import { finished, idOf, langOf, opensNow, stuck } from "./lists"
import { Unlock, useDoor } from "./door"
import { Organise } from "./Organise"
import { download, problemOf, problemWords } from "./Shell"

const Reading = lazy(() => import("../stats/Reading").then(m => ({ default: m.Reading }), () => ({ default: () => null })))

const t = strings({
	book: "Book", open: "Open", get: "Download", stop: "Stop", getting: "Getting the book", of: "{part} of {all}", stays: "It opens when it is here, and stays for reading offline.",
	finished: "Finished", last: "last read on {device}, {at}", lastPlain: "last read {at}", browser: "this browser",
	phone: "This web app cannot open {type} files. Open it on your phone.", away: "This book is only on the server, which cannot be reached now. It opens when the connection is back.",
	instead: "A newer file with the same name, in {folder}, is the one that opens here, because places and marks go by the file name. Rename one of the two to read both.",
	info: "Information", publisher: "Publisher", year: "Year", language: "Language", series: "Series", folder: "Folder", file: "File", size: "File size",
	about: "About the book", save: "Save a copy to this device", remove: "Remove from this browser", removed: "Removed from this browser. It is still on the server.",
}, {
	book: "Sách", open: "Mở", get: "Tải về", stop: "Dừng", getting: "Đang tải sách", of: "{part} trên {all}", stays: "Tải xong là mở được, và đọc được cả khi không có mạng.",
	finished: "Đọc xong", last: "đọc lần cuối trên {device}, {at}", lastPlain: "đọc lần cuối {at}", browser: "trình duyệt này",
	phone: "Ứng dụng web không mở được tệp {type}. Hãy mở sách trên điện thoại.", away: "Cuốn này chỉ có trên máy chủ, mà hiện không kết nối được. Có kết nối trở lại là mở được.",
	instead: "Ứng dụng web mở tệp mới hơn có cùng tên, nằm trong {folder}, vì vị trí đọc và đánh dấu được lưu theo tên tệp. Hãy đổi tên một trong hai tệp để đọc được cả hai.",
	info: "Thông tin", publisher: "Nhà xuất bản", year: "Năm", language: "Ngôn ngữ", series: "Bộ sách", folder: "Thư mục", file: "Tệp", size: "Dung lượng",
	about: "Giới thiệu", save: "Lưu một bản vào máy", remove: "Xóa khỏi trình duyệt này", removed: "Đã xóa khỏi trình duyệt này. Sách vẫn còn trên máy chủ.",
})

/** The device a book's place comes from, or "". */
export const deviceOf = (b: Book) => b.place && data.ownPlace(b.key)?.t === b.place.t ? t("browser") : b.place?.dv ?? ""

/** "42% · last read on Pixel 8, today, 20:14" */
export function placeLine(b: Book): string {
	const device = deviceOf(b), at = when(b.place?.t ?? b.recent)
	return `${b.place ? percent(b.place.p) + " · " : ""}${device ? t("last", { device, at }) : t("lastPlain", { at })}`
}

/** The words of a description: the phone leaves "&amp;" and the like in it. The page made here is never shown and loads nothing. */
export const plain = (text: string) => new DOMParser().parseFromString(text, "text/html").body.textContent.trim()

const folderOf = (path: string) => ["Books", ...path.split("/").slice(0, -1)].join("/")

/** "en" as "English", or as it stands when it is no language code. */
export function languageName(code: string): string {
	try {
		return new Intl.DisplayNames(lang(), { type: "language" }).of(code.replace("_", "-")) ?? code
	} catch {
		return code
	}
}

/** In sessionStorage: the book, and what was pressed for it, while the page is at the login in front of the app. */
const PRESSED = "ygg.pressed"

export function BookPanel({ book, onClose }: { book: Book, onClose: () => void }) {
	const { downloads, problem } = useData(), share = book.instead ? undefined : downloads[book.key], { meta } = book
	const [failed, setFailed] = useState<Problem & { save: boolean }>(), buttons = useRef<HTMLDivElement>(null)

	async function get(save = false) {
		setFailed(undefined)
		try {
			const file = await data.open(book.key)
			if (save)
				download(file)
		} catch (e) {
			if ((e as Error).name !== "AbortError")
				setFailed({ ...problemOf(e), save })
		}
	}
	useEffect(() => {
		const [id, save] = JSON.parse(sessionStorage.getItem(PRESSED) ?? "[]") as [string?, boolean?]
		sessionStorage.removeItem(PRESSED)
		if (id === idOf(book))
			void get(save)
	}, [])
	async function remove() {
		buttons.current?.querySelector("a")?.focus() // this button goes away
		await data.remove(book.key)
		toast(t("removed"))
	}

	const facts: [string, string | undefined][] = [
		[t("publisher"), meta?.publisher], [t("year"), meta?.year ? String(meta.year) : meta?.pubDate], [t("language"), meta?.lang && languageName(meta.lang)], [t("series"), meta?.sequence],
		[t("folder"), folderOf(book.path)], [t("file"), book.key], [t("size"), size(book.size)],
	]
	const about = meta?.annotation && plain(meta.annotation), ready = opensNow(book, problem), atDoor = failed?.kind === "door"
	const away = useDoor(atDoor || problem?.kind === "door", atDoor ? () => sessionStorage.setItem(PRESSED, JSON.stringify([idOf(book), failed.save])) : undefined)
	const told = (p?: Problem) => p && !(away && p.kind === "door")
	return <Panel title={t("book")} onClose={onClose}>
		<div className="book-top">
			<Cover book={book} />
			<div lang={langOf(book.title + book.author)}>
				<h3>{book.title}</h3>
				{book.author && <p>{book.author}</p>}
				<p lang={lang()}><small>{book.type} · {size(book.size)}</small></p>
				<p lang={lang()}>{finished(book) ? <span className="pill pill-here"><Check size={14} aria-hidden />{t("finished")}</span> : book.place && <small>{placeLine(book)}</small>}</p>
			</div>
		</div>

		{share != null && <div className="book-getting">
			<div><span>{t("getting")}</span><span>{share < 0 ? size(book.size) : t("of", { part: size(share * book.size), all: size(book.size) })}</span></div>
			<Bar share={share} label={t("getting")} />
			<small>{t("stays")}</small>
		</div>}
		{failed && told(failed) && <p className="banner" role="alert"><span><b>{problemWords(failed)[0]}</b> {problemWords(failed)[1]}</span>{failed.kind === "door" && <Unlock />}</p>}
		{book.instead ? <p className="banner banner-info">{t("instead", { folder: folderOf(book.instead) })}</p> : !book.readable ? <p className="banner banner-info">{t("phone", { type: book.type })}</p> : !ready && problem?.kind !== failed?.kind && told(problem) && <p className="banner banner-info"><span>{problem?.kind === "offline" ? t("away") : problemWords(problem!).join(" ")}</span>{problem?.kind === "door" && <Unlock />}</p>}
		<div className="book-buttons" ref={buttons}>
			{ready && <Link className="btn btn-solid" to={readPath(book.key)}>{t("open")}</Link>}
			{share != null ? <Button onClick={() => data.stop(book.key)}>{t("stop")}</Button> : ready && !book.here && <Button icon={Download} onClick={() => void get()}>{t("get")}</Button>}
		</div>

		{!book.instead && <Organise book={book} />}
		<div>
			{!book.instead && (book.here || !stuck(problem)) && <button type="button" className="line" onClick={() => void get(true)}><Save size={20} strokeWidth={1.75} aria-hidden />{t("save")}</button>}
			{book.here && <button type="button" className="line" onClick={() => void remove()}><HardDrive size={20} strokeWidth={1.75} aria-hidden />{t("remove")}</button>}
		</div>

		{(book.place || book.recent) && !book.instead && <Suspense><Reading book={book} /></Suspense>}
		{about && <section><h3 className="label">{t("about")}</h3><p className="book-about" lang={meta?.lang}>{about}</p></section>}
		<section><h3 className="label">{t("info")}</h3>
			<dl>{facts.map(([name, value]) => value && <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}</dl>
		</section>
	</Panel>
}
