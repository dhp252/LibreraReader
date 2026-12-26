// What the screens around the books share: navigation, heading, state of the sync, problems in words.
import { Bookmark, ChartColumn, ChevronDown, Clock, CloudAlert, CloudCheck, CloudOff, CloudUpload, HardDrive, Library, RefreshCw, Search, Settings, Sparkles, StickyNote, X, type LucideIcon } from "lucide-react"
import { useEffect, useId, useRef, useState, type ReactNode } from "react"
import { useAtWork } from "../ai/long"
import { clock, strings, when } from "../i18n"
import { Link, readPath, route, useRoute } from "../router"
import { DataError, type Problem, type Snapshot } from "../state/contract"
import { data, useData } from "../state/data"
import { Bar, Button, IconButton, toast } from "../ui/kit"
import { Unlock, useDoor } from "./door"
import { changes, langOf } from "./lists"
import "./screens.css"

const t = strings({
	nav: "Main", library: "Library", recent: "Recent", bookmarks: "Bookmarks", stats: "Statistics", settings: "Settings",
	synced: "Synced", syncing: "Syncing…", off: "Offline", failed: "Not synced", compare: "Sync now", clear: "Clear the search", cancel: "Cancel", work: "AI at work", open: "Open", stop: "Stop",
	waiting: "{n} change waiting|{n} changes waiting", only: "{n} change only in this browser|{n} changes only in this browser", two: "{n} note changed in two places|{n} notes changed in two places",
	again: "Try again", load: "Load this page again", login: "Sign in again", address: "Check the address", space: "Open settings", source: "AGPL-3.0, source code",
	offlineT: "No connection.", offlineFirst: "Your books show up here when the connection is back.",
	offline: "This is the last listing, from {at}. The one book kept here opens as usual; the others need the server.|This is the last listing, from {at}. The {n} books kept here open as usual; the others need the server.",
	offlineX: "What you changed stays here and is sent when the connection is back.",
	offlineNone: "This is the last listing, from {at}. No book is kept in this browser yet, so they open again when the connection is back.",
	doorT: "This web app is locked.", doorX: "Unlock it, then it goes on. Your books and what you changed stay in this browser.",
	loginT: "Your server refused the login.", loginX: "Your books and changes stay in this browser. Nothing more is sent until you sign in again, so the account does not get locked.",
	lockedT: "The server has closed the account for now.", lockedX: "This happens after too many wrong passwords. Wait an hour, then try again.",
	addressT: "The folder was not found.", addressX: "Check the address. It is the folder that holds Books, the same one your phone syncs to.",
	hostT: "This site is not allowed to connect to that server.", hostX: "It only connects to servers its owner allowed. Check the address, or ask the owner to add this one.",
	notWebdavT: "This address does not answer as a WebDAV folder.", notWebdavX: "Check the address. The sign-in page of a public Wi-Fi can also get in the way.",
	serverT: "The server did not answer as it should.", serverX: "This usually passes. Try again in a few minutes.", status: "(Error {status})", check: "(Check: {step})",
	serverKept: "This usually passes. What you changed stays here and is tried again by itself.",
	readOnlyT: "The server does not let you write to this folder.", readOnlyX: "Check in your account there that the folder is not read-only, then try again. What you changed stays in this browser.",
	spaceT: "This browser has no space left, or is not allowed to keep anything for this site.", spaceX: "Remove some books from it in Settings, free some space on this device, or leave the private window.",
	unsafeT: "This server could let two devices undo each other.", unsafeX: "So nothing is written to it. What you change stays in this browser.",
	clockT: "The clock of this computer is wrong.", clockX: "The latest change wins on every device, so nothing is sent until the clock is right. Set it, then try again.",
	oldT: "Another tab has a newer version of this app.", oldX: "Load this page again. What you changed is kept.",
	damagedT: "A file on the server is cut off.", damagedX: "It is left alone, and your change waits here. Open the app on your phone: it puts its own good copy in place.",
	fullT: "The server has no space left.", fullX: "Free some space there, then try again. What you changed stays here.",
	noProfileT: "Sync once with your phone first.", noProfileX: "No phone has synced with this folder yet. Open the app on your phone, let it sync with this same folder, then try again here. Until then what you change waits in this browser.",
	phoneT: "{device} still has an older version of the phone app.", phoneX: "When you open a book on it, its old page can win over the page you read here, and you lose your place. Update the app on it first and read a page there: then sending starts by itself.",
	goneT: "The mark or bookmark was deleted meanwhile.", goneX: "So the text cannot be put back.",
	bigT: "This file is too big to go through this site.", bigX: "Or the connection is too slow for it. Add it on your phone, or put it into the Books folder on your server's own page.",
	fileT: "The file can no longer be read.", fileX: "It was moved, deleted or changed on this device since you chose it. Choose it again.",
	takenT: "There is a file with this name by now.", takenX: "Another device put it there. Try again to choose what to do.",
}, {
	nav: "Điều hướng", library: "Thư viện", recent: "Gần đây", bookmarks: "Dấu trang", stats: "Thống kê", settings: "Cài đặt",
	synced: "Đã đồng bộ", syncing: "Đang đồng bộ…", off: "Không có mạng", failed: "Chưa đồng bộ", compare: "Đồng bộ ngay", clear: "Xóa từ tìm kiếm", cancel: "Hủy", work: "AI đang làm việc", open: "Mở", stop: "Dừng",
	waiting: "{n} thay đổi đang chờ gửi", only: "{n} thay đổi chỉ có trong trình duyệt này", two: "{n} ghi chú được sửa ở hai nơi",
	again: "Thử lại", load: "Tải lại trang", login: "Đăng nhập lại", address: "Kiểm tra địa chỉ", space: "Mở cài đặt", source: "AGPL-3.0, mã nguồn",
	offlineT: "Không có mạng.", offlineFirst: "Sách của bạn sẽ hiện ra khi có mạng trở lại.",
	offline: "Đây là danh sách từ {at}. {n} cuốn đã tải về vẫn mở được như thường; các cuốn khác cần có mạng.",
	offlineX: "Những gì bạn thay đổi vẫn nằm ở đây và sẽ được gửi khi có mạng trở lại.",
	offlineNone: "Đây là danh sách từ {at}. Chưa có cuốn nào được tải về, nên phải chờ có mạng mới mở được.",
	doorT: "Ứng dụng web này đang khóa.", doorX: "Hãy mở khóa rồi dùng tiếp. Sách và những gì bạn thay đổi vẫn nằm trong trình duyệt này.",
	loginT: "Máy chủ từ chối đăng nhập.", loginX: "Sách và những thay đổi của bạn vẫn còn trong trình duyệt này. Ứng dụng không gửi gì thêm cho đến khi bạn đăng nhập lại, để tài khoản không bị khóa.",
	lockedT: "Máy chủ đang tạm khóa tài khoản.", lockedX: "Thường là do nhập sai mật khẩu nhiều lần. Hãy chờ khoảng một giờ rồi thử lại.",
	addressT: "Không tìm thấy thư mục.", addressX: "Hãy kiểm tra địa chỉ. Đó là thư mục chứa Books, cũng là thư mục điện thoại đang đồng bộ.",
	hostT: "Trang này không được phép kết nối tới máy chủ đó.", hostX: "Trang chỉ kết nối tới những máy chủ mà chủ trang cho phép. Hãy kiểm tra địa chỉ, hoặc nhờ chủ trang thêm máy chủ này.",
	notWebdavT: "Địa chỉ này không phải là thư mục WebDAV.", notWebdavX: "Hãy kiểm tra địa chỉ. Trang đăng nhập của Wi-Fi công cộng cũng có thể gây ra lỗi này.",
	serverT: "Máy chủ đang gặp lỗi.", serverX: "Thường sẽ sớm hết. Hãy thử lại sau vài phút.", status: "(Lỗi {status})", check: "(Bước thử: {step})",
	serverKept: "Thường sẽ sớm hết. Những gì bạn thay đổi vẫn nằm ở đây và sẽ được tự động gửi lại.",
	readOnlyT: "Máy chủ không cho bạn ghi vào thư mục này.", readOnlyX: "Hãy kiểm tra trong tài khoản trên máy chủ xem thư mục có bị đặt chỉ đọc không, rồi thử lại. Những gì bạn thay đổi vẫn nằm trong trình duyệt này.",
	spaceT: "Trình duyệt đã hết chỗ trống, hoặc không được lưu gì cho trang này.", spaceX: "Hãy xóa bớt sách đã tải về trong Cài đặt, giải phóng dung lượng máy, hoặc thoát cửa sổ ẩn danh.",
	unsafeT: "Trên máy chủ này, hai thiết bị có thể xóa mất thay đổi của nhau.", unsafeX: "Vì vậy ứng dụng không ghi gì lên đó. Những gì bạn thay đổi vẫn nằm trong trình duyệt này.",
	clockT: "Đồng hồ của máy này đang sai.", clockX: "Trên mọi thiết bị, thay đổi mới nhất được giữ lại, nên ứng dụng chưa gửi gì cho đến khi giờ đúng. Hãy chỉnh lại giờ rồi thử lại.",
	oldT: "Một thẻ khác đang mở phiên bản mới hơn của ứng dụng.", oldX: "Hãy tải lại trang này. Những gì bạn thay đổi vẫn được giữ.",
	damagedT: "Một tệp trên máy chủ bị hỏng.", damagedX: "Ứng dụng không đụng tới tệp đó, thay đổi của bạn chờ ở đây. Hãy mở ứng dụng trên điện thoại: nó sẽ thay bằng bản tốt của nó.",
	fullT: "Máy chủ đã hết chỗ trống.", fullX: "Hãy dọn bớt trên máy chủ rồi thử lại. Những gì bạn thay đổi vẫn nằm ở đây.",
	noProfileT: "Trước hết, hãy đồng bộ với điện thoại một lần.", noProfileX: "Chưa có điện thoại nào đồng bộ với thư mục này. Hãy mở ứng dụng trên điện thoại, cho nó đồng bộ với đúng thư mục này, rồi thử lại ở đây. Cho đến lúc đó, những gì bạn thay đổi vẫn chờ trong trình duyệt này.",
	phoneT: "{device} vẫn dùng phiên bản cũ của ứng dụng trên điện thoại.", phoneX: "Khi bạn mở sách trên máy đó, trang cũ của nó có thể thay cho trang bạn đọc ở đây, và bạn mất chỗ đang đọc. Hãy cập nhật ứng dụng trên máy đó trước rồi đọc một trang: sau đó việc gửi sẽ tự bắt đầu.",
	goneT: "Đánh dấu hoặc dấu trang này vừa bị xóa.", goneX: "Vì vậy không thể đưa bản viết trước trở lại.",
	bigT: "Tệp này quá lớn để gửi qua trang này.", bigX: "Cũng có thể do mạng quá chậm. Hãy thêm sách trên điện thoại, hoặc chép tệp vào thư mục Books ngay trên trang của máy chủ.",
	fileT: "Không còn đọc được tệp này.", fileX: "Tệp đã bị chuyển đi, xóa hoặc sửa trên máy này sau khi bạn chọn. Hãy chọn lại tệp.",
	takenT: "Giờ đã có một tệp cùng tên.", takenX: "Một thiết bị khác vừa thêm tệp đó. Hãy thử lại để chọn cách xử lý.",
})

/** Whatever a method of the data side rejected with. */
export const problemOf = (e: unknown): Problem => e instanceof DataError ? e.problem : { kind: "server" }

/** Says briefly that something did not work. */
export const tell = (e: unknown) => void toast(problemWords(problemOf(e))[0])

/** The number of an error, and what is behind it. */
export const numberOf = ({ status, detail }: Problem) => [status, detail].filter(Boolean).join(", ")

/** The same in brackets, to stand behind a sentence. */
export const numbered = (p: Problem) => p.status ? " " + t("status", { status: numberOf(p) }) : ""

/** What happened, and what to do about it. `sending`: it held up what was changed here, not the library. */
export function problemWords(p: Problem, sending = false): [string, string] {
	const { syncedAt, books } = data.get(), n = books.filter(b => b.here).length
	if (p.kind === "offline" && !sending) {
		const today = new Date(syncedAt).toDateString() === new Date().toDateString()
		return [t("offlineT"), syncedAt ? t(n ? "offline" : "offlineNone", { n, at: today ? clock(syncedAt) : when(syncedAt) }) : t("offlineFirst")]
	}
	if (sending && p.kind === "server" && p.status === 403)
		return [t("readOnlyT"), t("readOnlyX") + numbered(p)]
	const more = ["server", "door"].includes(p.kind) ? numbered(p) : p.kind === "unsafe" && p.detail ? " " + t("check", { step: p.detail }) : ""
	return [t(`${p.kind}T`, { device: p.detail ?? "" }), t(sending && p.kind === "server" ? "serverKept" : `${p.kind}X`) + more]
}

/** "3 changes waiting", or "" when all is sent. */
export function waitWords({ waiting, writing }: Snapshot) {
	const n = changes(waiting)
	return n ? t(writing.on ? "waiting" : "only", { n }) : ""
}

/** "1 note changed in two places", or "". */
export const clashWords = ({ clashes }: Snapshot) => clashes.length ? t("two", { n: clashes.length }) : ""

const PLACES: ["library" | "recent" | "bookmarks" | "stats" | "settings", string, LucideIcon][] =
	[["library", "/", Library], ["recent", "/recent", Clock], ["bookmarks", "/bookmarks", Bookmark], ["stats", "/stats", ChartColumn], ["settings", "/settings", Settings]]

// After "back" the browser itself puts the page where it was; any other way in starts at the top.
let popped: unknown, visit = route()
addEventListener("popstate", e => popped = e.state, true)

/** Names the browser tab, and starts a new screen or folder at its heading. Drawn anew in another language it stays where it is. */
export function useScreen(title: string) {
	const heading = useRef<HTMLHeadingElement>(null), here = useRoute(), { screen } = here, folder = here.query.get("in")
	useEffect(() => {
		document.title = title + " · Yggdrasil"
		if (visit === here)
			return
		if (!document.activeElement?.closest(".panel")) // one that is open there
			heading.current?.focus({ preventScroll: true })
		if (popped !== history.state)
			scrollTo(0, 0)
	}, [title, screen, folder])
	useEffect(() => { visit = here }, [here]) // also with a book's panel, which is no new screen
	return heading
}

/** A folder of the library. It has an address, so the back button of a phone leads up again. */
export const folderPath = (folder: string) => folder ? "/?in=" + encodeURIComponent(folder).replaceAll("%2F", "/") : "/"
/** The library, or a folder, with a book's panel, which the back button closes. */
export const panelPath = (key: string, folder = "") => folderPath(folder) + (folder ? "&" : "?") + "book=" + encodeURIComponent(key)

export function Shell({ title, tools, first, panel, children }: { title: string, tools?: ReactNode, first?: ReactNode, panel?: ReactNode, children: ReactNode }) {
	const heading = useScreen(title), { screen } = useRoute()
	return <div className="shell">
		<nav className="rail" aria-label={t("nav")}>
			{PLACES.map(([name, to, Icon]) => <Link key={name} to={to} aria-current={name === screen ? "page" : name === "settings" && screen === "sync" ? "true" : undefined}><span><Icon size={20} strokeWidth={1.75} aria-hidden /></span>{t(name)}</Link>)}
		</nav>
		<main className="screen" data-plain={tools ? undefined : ""}>
			{tools && <div className="tools">{tools}</div>}
			{screen !== "settings" && screen !== "sync" && <SyncState />}
			<Trouble />
			<AtWork />
			{first}
			<h1 ref={heading} tabIndex={-1} lang={langOf(title)}>{title}</h1>
			{children}
		</main>
		{panel}
	</div>
}

/** Draws anew twice a minute, as "2 min ago" grows old. */
export function useAging() {
	const [, tick] = useState(0)
	useEffect(() => {
		const id = setInterval(() => tick(n => n + 1), 30000)
		return () => clearInterval(id)
	}, [])
}

/** The first five of a list, and the rest when `more` is pressed. As that button goes away, the first row it brought takes the focus. */
export function useFive<T>(all: T[]) {
	const [whole, setWhole] = useState(false), list = useRef<HTMLUListElement>(null)
	useEffect(() => {
		const row = whole && list.current?.children[5] as HTMLElement | undefined
		if (row) {
			row.tabIndex = -1
			row.focus()
		}
	}, [whole])
	return { shown: whole ? all : all.slice(0, 5), list, more: () => setWhole(true) }
}

/** While changes wait or cannot be sent, or a note has two texts, it leads to the page about them; else a press compares now. */
function SyncState() {
	const now = useData(), { syncedAt, writing } = now, problem = now.problem ?? writing.problem, away = useDoor(problem?.kind === "door"), busy = now.syncing || writing.sending || away, waits = waitWords(now), two = clashWords(now)
	useAging()
	const good = !busy && !waits && !two && !problem && syncedAt > 0
	const [Icon, words] = busy ? [RefreshCw, t("syncing")] : two ? [StickyNote, two] : waits ? [writing.on ? CloudUpload : HardDrive, waits]
		: good ? [CloudCheck, t("synced")] : problem?.kind === "offline" ? [CloudOff, t("off")] : [CloudAlert, t("failed")]
	const looks = { className: "sync", "data-bad": problem && !busy ? "" : undefined, children: <>
		<Icon size={18} strokeWidth={1.75} className={busy ? "spin" : undefined} aria-hidden />
		<span>{words}{good && <span className="when"> {when(syncedAt)}</span>}</span>
	</> }
	return waits || two || writing.problem ? <Link to="/sync" {...looks} /> : <button type="button" title={t("compare")} onClick={() => void data.sync()} {...looks} />
}

/** Long work of the AI on a book goes on while its book is closed. */
function AtWork() {
	const work = useAtWork()
	return work && <section className="at-work" aria-label={t("work")}>
		<Sparkles size={20} strokeWidth={1.75} aria-hidden />
		<div><p><b>{work.name()}</b> · {work.book.title}{work.at() && " · " + work.at()}</p><Bar label={work.name()} share={work.share} /></div>
		<Link className="btn" to={readPath(work.book.key, work.panel)}>{t("open")}</Link><Button kind="ghost" onClick={work.stop}>{t("stop")}</Button>
	</section>
}

function Trouble() {
	const { problem, syncing } = useData()
	return problem && <Banner problem={problem} words={problemWords(problem)} busy={syncing} onRetry={() => void data.sync()} />
}

/** What went wrong, and the way out of it. `quiet`: a screen reader is told by something else. */
export function Banner({ problem: { kind }, words: [what, todo], busy, quiet, onRetry }: { problem: Problem, words: [string, string], busy: boolean, quiet?: boolean, onRetry: () => void }) {
	const { screen } = useRoute(), away = useDoor(kind === "door")
	return !away && <div className="banner" role={quiet ? undefined : "status"}>
		{kind === "offline" ? <CloudOff size={20} aria-hidden /> : <CloudAlert size={20} aria-hidden />}
		<div><b>{what}</b> {todo}</div>
		{kind === "login" || kind === "address" || kind === "host" ? <Link className="btn" to="/connect">{t(kind === "login" ? "login" : "address")}</Link>
			: kind === "space" ? screen !== "settings" && <Link className="btn" to="/settings">{t("space")}</Link>
			: kind === "door" ? <Unlock />
			: kind === "old" ? <Button onClick={() => location.reload()}>{t("load")}</Button>
			: <Button onClick={onRetry}>{t(busy ? "syncing" : "again")}</Button>}
	</div>
}

/**
 * A question on the spot. It takes the focus; Escape and Cancel give it back. `safe`: other words for Cancel, as
 * the answer to give; `cancel`: other words for it, as the last one. `late`: it may come by itself, and then leaves whoever types or scrolls alone, but not who just used a switch;
 * it waits for an answer, so Escape only gives the focus back.
 */
export function Ask({ title, text, safe, cancel = t("cancel"), late, onCancel, children }: { title: string, text: string, safe?: string, cancel?: string, late?: boolean, onCancel: () => void, children: ReactNode }) {
	const box = useRef<HTMLDivElement>(null), words = useId(), [before] = useState(() => document.activeElement as HTMLElement | null)
	const [takes] = useState(() => !late || !before || before.matches("body, h1, .switch"))
	function leave() {
		const back = before !== document.body && before?.isConnected ? before : document.querySelector("h1") // asked on another screen
		back?.focus({ preventScroll: back !== before })
	}
	useEffect(() => {
		if (takes)
			box.current?.focus({ preventScroll: late })
		return () => {
			if (document.activeElement === document.body)
				leave()
		}
	}, [before, takes, late])
	return <div className="banner ask" role={takes ? "alertdialog" : "alert"} aria-label={title} aria-describedby={words} tabIndex={-1} ref={box} onKeyDown={e => e.key === "Escape" && (late ? leave : onCancel)()}>
		<div><b>{title}</b> <span id={words}>{text}</span></div>
		<div className="buttons">{safe && <Button kind="solid" onClick={onCancel}>{safe}</Button>}{children}{!safe && <Button onClick={onCancel}>{cancel}</Button>}</div>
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

/** Lets the reader keep a file on this device. */
export function download(file: File) {
	const a = document.createElement("a"), url = URL.createObjectURL(file)
	a.href = url
	a.download = file.name
	a.click()
	setTimeout(() => URL.revokeObjectURL(url), 60000)
}

/** Nothing to show, and why. */
export const Empty = ({ title, children }: { title: string, children?: ReactNode }) => <div className="empty"><h2>{title}</h2>{children}</div>
