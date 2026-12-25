// What stands in the page area until there is a page: the download, a question for the password, or what went wrong.
import { useState } from "react"
import { percent, size, strings } from "../i18n"
import { Link } from "../router"
import { useData } from "../state/data"
import type { Book } from "../types"
import { Unlock, useDoor } from "../screens/door"
import { problemWords } from "../screens/Shell"
import { Bar, Button, Cover } from "../ui/kit"
import type { Fault } from "./session"

const t = strings({
	loading: "Downloading, {share} of {size}", loadingSome: "Downloading", opening: "Opening", stop: "Stop", again: "Try again", library: "Back to the library",
	missing: "This book is not in your library", missingHelp: "It may have been removed or renamed on the server.",
	locked: "This file is locked with a password", password: "Password", open: "Open", wrong: "That password does not open this file.",
	stopped: "The download was stopped", failed: "This book could not be opened",
	kind: "Files of the type {type} cannot be read here. Open it in the phone app.",
	broken: "The file is damaged, or not what its name says. Copy it to the server again.",
	memory: "The book needs more memory than this browser gives. Close other tabs and try again.",
	other: "Try again. If it stays like this, reload the page.",
	offline: "There is no connection, and the book is not kept in this browser yet.",
	address: "The file is no longer on the server.", signIn: "Sign in",
}, {
	loading: "Đang tải về, {share} của {size}", loadingSome: "Đang tải về", opening: "Đang mở", stop: "Dừng", again: "Thử lại", library: "Về thư viện",
	missing: "Sách này không có trong thư viện", missingHelp: "Có thể sách đã bị xóa hoặc đổi tên trên máy chủ.",
	locked: "Tệp này có mật khẩu", password: "Mật khẩu", open: "Mở", wrong: "Mật khẩu này không mở được tệp.",
	stopped: "Đã dừng tải về", failed: "Không mở được sách",
	kind: "Ở đây không đọc được tệp {type}. Hãy mở bằng ứng dụng trên điện thoại.",
	broken: "Tệp bị hỏng hoặc không đúng như tên của nó. Hãy chép lại tệp lên máy chủ.",
	memory: "Sách cần nhiều bộ nhớ hơn trình duyệt cho phép. Hãy đóng bớt thẻ rồi thử lại.",
	other: "Hãy thử lại. Nếu vẫn vậy, hãy tải lại trang.",
	offline: "Không có kết nối và sách chưa được lưu trong trình duyệt này.",
	address: "Tệp không còn trên máy chủ.", signIn: "Đăng nhập",
})

export function Opening({ book, loading, onStop }: { book: Book, loading?: number, onStop: () => void }) {
	const share = useData().downloads[book.key], down = share != null
	const words = !down ? t("opening") : share < 0 ? t("loadingSome") : t("loading", { share: percent(share), size: size(book.size) })
	return <div className="notice notice-calm">
		<div className="notice-cover"><Cover book={book} small /></div>
		<h2>{book.title}</h2>
		<Bar share={down ? share : loading} label={words} />
		<p>{words}</p>
		{down && <Button onClick={onStop}>{t("stop")}</Button>}
	</div>
}

export function Password({ book, wrong, onOpen }: { book: Book, wrong: boolean, onOpen: (password: string) => void }) {
	const [text, setText] = useState("")
	return <form className="notice" onSubmit={e => {
		e.preventDefault()
		onOpen(text)
	}}>
		<h2>{t("locked")}</h2>
		<p>{book.title}</p>
		<div className="field">
			<label htmlFor="book-password">{t("password")}</label>
			<input id="book-password" type="password" autoComplete="off" autoFocus value={text} onChange={e => setText(e.target.value)} aria-invalid={wrong} aria-describedby={wrong ? "book-wrong" : undefined} />
			{wrong && <small id="book-wrong" role="alert" className="notice-wrong">{t("wrong")}</small>}
		</div>
		<Button kind="solid" type="submit" disabled={!text}>{t("open")}</Button>
	</form>
}

/** What went wrong, for this book; troubles with the server have the same words as in the library. */
function wordsOf({ kind, status }: Fault) {
	switch (kind) {
		case "broken": case "memory": case "other": case "offline": case "address":
			return t(kind)
		default:
			return problemWords({ kind, status }).join(" ")
	}
}

/** Without a fault it was the reader who stopped the download. */
export function Failed({ book, fault, onRetry }: { book: Book, fault?: Fault, onRetry: () => void }) {
	const why = !book.readable ? t("kind", { type: book.type }) : fault && wordsOf(fault), away = useDoor(fault?.kind === "door")
	return away ? <Opening book={book} onStop={onRetry} /> : <div className="notice" role="alert">
		<h2>{t(fault || !book.readable ? "failed" : "stopped")}</h2>
		<p><b>{book.title}</b></p>
		{why && <p>{why}</p>}
		{fault?.kind === "other" && fault.detail && <p className="notice-detail">{fault.detail}</p>}
		<div className="notice-acts">
			{fault?.kind === "door" ? <Unlock /> : fault?.kind === "login" ? <Link to="/connect" className="btn btn-solid">{t("signIn")}</Link> : book.readable && <Button kind="solid" onClick={onRetry}>{t("again")}</Button>}
			<Link to="/" className="btn">{t("library")}</Link>
		</div>
	</div>
}

export function Missing({ looking }: { looking: boolean }) {
	return <main className="notice notice-page">
		{looking ? <Bar label={t("opening")} /> : <>
			<h1>{t("missing")}</h1>
			<p>{t("missingHelp")}</p>
			<div className="notice-acts"><Link to="/" className="btn btn-solid">{t("library")}</Link></div>
		</>}
	</main>
}
