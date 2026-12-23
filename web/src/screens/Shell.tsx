// What the screens around the books share: navigation, heading, state of the sync, problems in words.
import { Bookmark, ChevronDown, Clock, CloudAlert, CloudCheck, CloudOff, Library, RefreshCw, Search, Settings, X, type LucideIcon } from "lucide-react"
import { useEffect, useRef, useState, type ReactNode } from "react"
import { clock, strings, when } from "../i18n"
import { Link, route, useRoute } from "../router"
import { DataError, type Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { Button, IconButton } from "../ui/kit"
import "./screens.css"

const t = strings({
	nav: "Main", library: "Library", recent: "Recent", bookmarks: "Bookmarks", settings: "Settings",
	synced: "Synced", syncing: "Syncing…", off: "Offline", failed: "Not synced", compare: "Sync now", clear: "Clear the search",
	again: "Try again", login: "Sign in again", address: "Check the address", space: "Open settings", source: "AGPL-3.0, source code",
	offlineT: "No connection.", offlineFirst: "Your books show up here when the connection is back.",
	offline: "This is the last listing, from {at}. The one book kept here opens as usual; the others need the server.|This is the last listing, from {at}. The {n} books kept here open as usual; the others need the server.",
	offlineNone: "This is the last listing, from {at}. No book is kept in this browser yet, so they open again when the connection is back.",
	loginT: "Your server refused the login.", loginX: "Nothing more is sent until you sign in again, so the account does not get locked.",
	lockedT: "The server has closed the account for now.", lockedX: "This happens after too many wrong passwords, or when the account is full. Wait an hour or check the account, then try again.",
	addressT: "The folder was not found.", addressX: "Check the address. It is the folder that holds Books, the same one your phone syncs to.",
	hostT: "This site is not allowed to connect to that server.", hostX: "It only connects to servers its owner allowed. Check the address, or ask the owner to add this one.",
	notWebdavT: "This address does not answer as a WebDAV folder.", notWebdavX: "Check the address. The sign-in page of a public Wi-Fi can also get in the way.",
	serverT: "The server did not answer as it should.", serverX: "This usually passes. Try again in a few minutes.", status: "(Error {status})",
	spaceT: "This browser has no space left, or is not allowed to keep anything for this site.", spaceX: "Remove some books from it in Settings, free some space on this device, or leave the private window.",
}, {
	nav: "Điều hướng", library: "Thư viện", recent: "Gần đây", bookmarks: "Dấu trang", settings: "Cài đặt",
	synced: "Đã đồng bộ", syncing: "Đang đồng bộ…", off: "Không có mạng", failed: "Chưa đồng bộ", compare: "Đồng bộ ngay", clear: "Xóa từ tìm kiếm",
	again: "Thử lại", login: "Đăng nhập lại", address: "Kiểm tra địa chỉ", space: "Mở cài đặt", source: "AGPL-3.0, mã nguồn",
	offlineT: "Không có mạng.", offlineFirst: "Sách của bạn sẽ hiện ra khi có mạng trở lại.",
	offline: "Đây là danh sách từ {at}. {n} cuốn đã tải về vẫn mở được như thường; các cuốn khác cần có mạng.",
	offlineNone: "Đây là danh sách từ {at}. Chưa có cuốn nào được tải về, nên phải chờ có mạng mới mở được.",
	loginT: "Máy chủ từ chối đăng nhập.", loginX: "Ứng dụng không gửi gì thêm cho đến khi bạn đăng nhập lại, để tài khoản không bị khóa.",
	lockedT: "Máy chủ đang tạm khóa tài khoản.", lockedX: "Có thể do nhập sai mật khẩu nhiều lần, hoặc tài khoản đã đầy. Hãy chờ khoảng một giờ hoặc kiểm tra tài khoản rồi thử lại.",
	addressT: "Không tìm thấy thư mục.", addressX: "Hãy kiểm tra địa chỉ. Đó là thư mục chứa Books, cũng là thư mục điện thoại đang đồng bộ.",
	hostT: "Trang này không được phép kết nối tới máy chủ đó.", hostX: "Trang chỉ kết nối tới những máy chủ mà chủ trang cho phép. Hãy kiểm tra địa chỉ, hoặc nhờ chủ trang thêm máy chủ này.",
	notWebdavT: "Địa chỉ này không phải là thư mục WebDAV.", notWebdavX: "Hãy kiểm tra địa chỉ. Trang đăng nhập của Wi-Fi công cộng cũng có thể gây ra lỗi này.",
	serverT: "Máy chủ đang gặp lỗi.", serverX: "Thường sẽ sớm hết. Hãy thử lại sau vài phút.", status: "(Lỗi {status})",
	spaceT: "Trình duyệt đã hết chỗ trống, hoặc không được lưu gì cho trang này.", spaceX: "Hãy xóa bớt sách đã tải về trong Cài đặt, giải phóng dung lượng máy, hoặc thoát cửa sổ ẩn danh.",
})

/** Whatever a method of the data side rejected with. */
export const problemOf = (e: unknown): Problem => e instanceof DataError ? e.problem : { kind: "server" }

/** What happened, and what to do about it. */
export function problemWords(p: Problem): [string, string] {
	const { syncedAt, books } = data.get(), n = books.filter(b => b.here).length
	if (p.kind === "offline") {
		const today = new Date(syncedAt).toDateString() === new Date().toDateString()
		return [t("offlineT"), syncedAt ? t(n ? "offline" : "offlineNone", { n, at: today ? clock(syncedAt) : when(syncedAt) }) : t("offlineFirst")]
	}
	return [t(`${p.kind}T`), t(`${p.kind}X`) + (p.kind === "server" && p.status ? " " + t("status", { status: p.status }) : "")]
}

const PLACES: ["library" | "recent" | "bookmarks" | "settings", string, LucideIcon][] =
	[["library", "/", Library], ["recent", "/recent", Clock], ["bookmarks", "/bookmarks", Bookmark], ["settings", "/settings", Settings]]

// After "back" the browser itself puts the page where it was; any other way in starts at the top.
let popped: unknown, visit = route()
addEventListener("popstate", e => popped = e.state, true)

/** Names the browser tab, and starts a new screen at its heading. Drawn anew in another language it stays where it is. */
export function useScreen(title: string) {
	const heading = useRef<HTMLHeadingElement>(null), { screen } = useRoute()
	useEffect(() => {
		document.title = title + " · Yggdrasil"
		if (visit === route())
			return
		visit = route()
		heading.current?.focus({ preventScroll: true })
		if (popped !== history.state)
			scrollTo(0, 0)
	}, [title, screen])
	return heading
}

/** The library with a book's panel. It has an address, so the back button of a phone closes the panel. */
export const panelPath = (key: string) => "/?book=" + encodeURIComponent(key)

export function Shell({ title, tools, first, panel, children }: { title: string, tools?: ReactNode, first?: ReactNode, panel?: ReactNode, children: ReactNode }) {
	const heading = useScreen(title), { screen } = useRoute()
	return <div className="shell">
		<nav className="rail" aria-label={t("nav")}>
			{PLACES.map(([name, to, Icon]) => <Link key={name} to={to} aria-current={name === screen ? "page" : undefined}><span><Icon size={20} strokeWidth={1.75} aria-hidden /></span>{t(name)}</Link>)}
		</nav>
		<main className="screen" data-plain={tools ? undefined : ""}>
			{tools && <div className="tools">{tools}</div>}
			{screen !== "settings" && <SyncState />}
			<Trouble />
			{first}
			<h1 ref={heading} tabIndex={-1}>{title}</h1>
			{children}
		</main>
		{panel}
	</div>
}

function SyncState() {
	const { syncing, syncedAt, problem } = useData(), [, tick] = useState(0)
	useEffect(() => {
		const id = setInterval(() => tick(n => n + 1), 30000)
		return () => clearInterval(id)
	}, [])
	const good = !syncing && !problem && syncedAt > 0
	const [Icon, words] = syncing ? [RefreshCw, t("syncing")] : good ? [CloudCheck, t("synced")] : problem?.kind === "offline" ? [CloudOff, t("off")] : [CloudAlert, t("failed")]
	return <button type="button" className="sync" data-bad={problem && !syncing ? "" : undefined} title={t("compare")} onClick={() => void data.sync()}>
		<Icon size={18} strokeWidth={1.75} className={syncing ? "spin" : undefined} aria-hidden />
		<span>{words}{good && <span className="when"> {when(syncedAt)}</span>}</span>
	</button>
}

function Trouble() {
	const { problem, syncing } = useData(), { screen } = useRoute()
	if (!problem)
		return null
	const [what, todo] = problemWords(problem), { kind } = problem
	return <div className="banner" role="status">
		{kind === "offline" ? <CloudOff size={20} aria-hidden /> : <CloudAlert size={20} aria-hidden />}
		<div><b>{what}</b> {todo}</div>
		{kind === "login" || kind === "address" || kind === "host" ? <Link className="btn" to="/connect">{t(kind === "login" ? "login" : "address")}</Link>
			: kind === "space" ? screen !== "settings" && <Link className="btn" to="/settings">{t("space")}</Link>
			: <Button onClick={() => void data.sync()}>{t(syncing ? "syncing" : "again")}</Button>}
	</div>
}

export function SearchBox({ label, value, onChange }: { label: string, value: string, onChange: (v: string) => void }) {
	const box = useRef<HTMLInputElement>(null)
	return <div className="search" role="search">
		<Search size={20} strokeWidth={1.75} aria-hidden />
		<input ref={box} type="search" aria-label={label} placeholder={label} value={value} onChange={e => onChange(e.target.value)} />
		{value && <IconButton icon={X} label={t("clear")} onClick={() => {
			onChange("")
			box.current?.focus()
		}} />}
	</div>
}

/** One of several, with the browser's own list. With an icon only that is left on a phone. */
export function Choice<T extends string>({ label, icon: Icon, value, options, onChange }: { label: string, icon?: LucideIcon, value: T, options: [T, string][], onChange: (v: T) => void }) {
	return <span className="btn choice" data-icon={Icon ? "" : undefined}>
		{Icon && <Icon size={18} aria-hidden />}
		<select aria-label={label} title={label} value={value} onChange={e => onChange(e.target.value as T)}>
			{options.map(([v, words]) => <option key={v} value={v}>{words}</option>)}
		</select>
		<ChevronDown size={16} aria-hidden />
	</span>
}

declare const COMMIT: string // of this build, see vite.config.ts
/** The licence asks for this link to lead everyone who uses the app to the source of what runs here. */
export const Source = () => <a href={`https://github.com/dhp252/LibreraReader/tree/${COMMIT}/web`} target="_blank" rel="noreferrer">{t("source")}</a>

/** Nothing to show, and why. */
export const Empty = ({ title, children }: { title: string, children?: ReactNode }) => <div className="empty"><h2>{title}</h2>{children}</div>
