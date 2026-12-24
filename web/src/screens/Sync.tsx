// What this browser still has to send, why it does not go, and what went and came lately.
import { BookOpen, Bookmark, Clock, CloudDownload, CloudUpload, Download, Highlighter, RefreshCw, Undo2, type LucideIcon } from "lucide-react"
import { useEffect, useRef, useState, type ReactNode } from "react"
import { clock, strings, when } from "../i18n"
import type { Clash, Waiting } from "../state/contract"
import { data, useData } from "../state/data"
import { Button } from "../ui/kit"
import { langOf } from "./lists"
import { lookAgain } from "./sending"
import { Sending } from "./Settings"
import { Banner, download, numberOf, problemWords, Shell, tell, useAging, useFive, waitWords } from "./Shell"

const t = strings({
	sync: "Sync", hint: "What this browser still has to send, and what came in from your other devices.", now: "Sync now", syncing: "Syncing…",
	none: "Nothing is waiting", noneX: "The server has everything you changed here.", noneOff: "What you mark and read in this browser is listed here until it is sent.",
	kept: "Saved in this browser, and sent as soon as the server answers.", next: "Saved in this browser. The next try is at {at}.", stay: "Saved in this browser.",
	off: "Your other devices do not see them, and clearing this site's data removes them. Turn on sending below to change that.",
	safari: "Safari may delete them by itself when you have not opened this page for a while, so send them soon. An app on the home screen is safe from that: press Share, then Add to Home Screen (on a Mac: Add to Dock), and read there from then on.",
	place: "Your place in", marks: "{n} change to your marks in|{n} changes to your marks in", bookmarks: "{n} change to your bookmarks|{n} changes to your bookmarks",
	time: "{n} minute of reading time|{n} minutes of reading time", short: "Less than a minute of reading time", file: "Save them to a file",
	refused: "Not taken", refusedT: "The server did not take these changes.", refusedX: "It answered with error {status}. Nothing is lost: they stay here and are tried again, then less often.",
	bigX: "The marks of a book are more than fits through at once (error {status}). Nothing is lost: they stay here.",
	two: "Changed in two places", twoX: "The same note was changed here and on another device. The later text is the one you see.",
	shown: "Shown now", blank: "No text", page: "Bookmark at", earlier: "Earlier text", here: "this browser", there: "another device", days: "Kept only in this browser, for 30 days at most", use: "Use the earlier text", leave: "Keep it as it is",
	goneMark: "This mark was deleted, so the text cannot be put back. You can still copy it from here.", goneBookmark: "This bookmark was deleted, so the text cannot be put back. You can still copy it from here.",
	back: "This is the earlier text, so there is nothing left to choose.", done: "Take it off this list",
	last: "Last syncs", compared: "Last compared with the server: {at}", sent: "Sent {n} file|Sent {n} files", got: "Read {n} file from the server|Read {n} files from the server", more: "Show {n} more",
}, {
	sync: "Đồng bộ", hint: "Những gì trình duyệt này còn phải gửi, và những gì đã nhận từ các thiết bị khác.", now: "Đồng bộ ngay", syncing: "Đang đồng bộ…",
	none: "Không có gì đang chờ", noneX: "Mọi thay đổi của bạn ở đây đã có trên máy chủ.", noneOff: "Những gì bạn đánh dấu và đọc trong trình duyệt này sẽ hiện ở đây cho đến khi được gửi đi.",
	kept: "Đã lưu trong trình duyệt này, và sẽ được gửi ngay khi máy chủ trả lời.", next: "Đã lưu trong trình duyệt này. Lần thử tiếp theo là lúc {at}.", stay: "Đã lưu trong trình duyệt này.",
	off: "Các thiết bị khác của bạn không thấy chúng, và nếu xóa dữ liệu của trang này thì chúng cũng mất. Hãy bật gửi thay đổi ở bên dưới.",
	safari: "Safari có thể tự xóa chúng nếu lâu ngày bạn không mở trang này, nên hãy gửi sớm. Ứng dụng trên màn hình chính thì không bị như vậy: bấm Chia sẻ, chọn Thêm vào MH chính (trên máy Mac: Thêm vào Dock), rồi từ đó đọc trong ứng dụng.",
	place: "Vị trí đọc trong", marks: "{n} thay đổi về đánh dấu trong", bookmarks: "{n} thay đổi về dấu trang",
	time: "{n} phút đọc sách", short: "Chưa đến một phút đọc sách", file: "Lưu vào tệp",
	refused: "Chưa nhận", refusedT: "Máy chủ không nhận những thay đổi này.", refusedX: "Máy chủ báo lỗi {status}. Không có gì bị mất: chúng vẫn ở đây và sẽ được gửi lại, sau đó thưa dần.",
	bigX: "Phần đánh dấu của một cuốn sách quá lớn để gửi trong một lần (lỗi {status}). Không có gì bị mất: chúng vẫn ở đây.",
	two: "Ghi chú được sửa ở hai nơi", twoX: "Cùng một ghi chú được sửa ở đây và trên thiết bị khác. Bạn đang thấy bản viết sau.",
	shown: "Đang hiện", blank: "Không có chữ nào", page: "Dấu trang ở", earlier: "Bản viết trước", here: "trình duyệt này", there: "thiết bị khác", days: "Chỉ có trong trình duyệt này, nhiều nhất là 30 ngày", use: "Dùng bản viết trước", leave: "Giữ như hiện tại",
	goneMark: "Đánh dấu này đã bị xóa nên không thể đưa bản viết trước trở lại. Bạn vẫn có thể sao chép nó từ đây.", goneBookmark: "Dấu trang này đã bị xóa nên không thể đưa bản viết trước trở lại. Bạn vẫn có thể sao chép nó từ đây.",
	back: "Đây chính là bản viết trước, nên không còn gì phải chọn.", done: "Bỏ khỏi danh sách",
	last: "Các lần đồng bộ gần đây", compared: "Lần đối chiếu gần nhất với máy chủ: {at}", sent: "Đã gửi {n} tệp", got: "Đã nhận {n} tệp từ máy chủ", more: "Xem thêm {n} lần",
})

export function SyncScreen() {
	const { syncing, problem, writing } = useData(), send = () => void lookAgain().catch(() => {}).then(data.send)
	useAging()
	return <Shell title={t("sync")}>
		<div className="lead"><p className="hint">{t("hint")}</p><Button kind="solid" icon={RefreshCw} onClick={() => {
			void data.sync()
			send()
		}}>{t(syncing || writing.sending ? "syncing" : "now")}</Button></div>
		<div className="columns">
			<div>
				<Waits />
				{/* the same trouble with the library already stands above */}
				{writing.problem && writing.problem.kind !== problem?.kind && <Banner problem={writing.problem} busy={writing.sending} onRetry={send}
					words={writing.problem.kind === "server" && refused(writing.problem.status) && writing.problem.status !== 403 ? [t("refusedT"), t(writing.problem.status === 413 ? "bigX" : "refusedX", { status: numberOf(writing.problem) })] : problemWords(writing.problem, true)} />}
				<Sending />
			</div>
			<div><Clashes /><Log /></div>
		</div>
	</Shell>
}

/** The server was there and turned it down. From 500 on it has trouble of its own. */
const refused = (status = 0) => status >= 400 && status < 500

const Line = ({ icon: Icon, at, more, children }: { icon: LucideIcon, at: number, more?: ReactNode, children: ReactNode }) =>
	<li className="event"><Icon size={20} strokeWidth={1.75} aria-hidden /><div>{children}<small>{when(at)}</small></div>{more}</li>

const useTitles = () => {
	const { books } = useData()
	return (key: string) => books.find(b => b.key === key)?.title ?? key
}

const ICONS: Record<Waiting["kind"], LucideIcon> = { place: BookOpen, marks: Highlighter, bookmarks: Bookmark, time: Clock }

/** Whether Safari deletes what it keeps for this page by itself. It spares an installed app, and a site it promised not to. */
function useForgetful() {
	const [is, set] = useState(false)
	useEffect(() => {
		if (navigator.vendor.startsWith("Apple") && /Version\//.test(navigator.userAgent) && !matchMedia("(display-mode: standalone)").matches)
			navigator.storage?.persisted().then(kept => set(!kept), () => {})
	}, [])
	return is
}

function Waits() {
	const now = useData(), { waiting, writing: { on, problem, next } } = now, titleOf = useTitles(), forgetful = useForgetful()
	return <section className="card">
		<h2>{waitWords(now) || t("none")}</h2>
		<p>{!waiting.length ? t(on ? "noneX" : "noneOff") : !on ? t("off") : now.problem?.kind === "login" ? t("stay") : next ? t("next", { at: clock(next) }) : t(problem ? "stay" : "kept")}</p>
		{waiting.length > 0 && <>
			{forgetful && <p>{t("safari")}</p>}
			<ul>{waiting.map(({ kind, book, count, since, status }) => <Line key={kind + book + since} icon={ICONS[kind]} at={since} more={refused(status) && <span className="pill">{t("refused")}</span>}>
				<span>{t(kind === "time" && !count ? "short" : kind, { n: count })} {book && <span lang={langOf(titleOf(book))}>{titleOf(book)}</span>}</span>
			</Line>)}</ul>
			<div className="buttons"><Button icon={Download} onClick={() => void data.copy().then(download, tell)}>{t("file")}</Button></div>
		</>}
	</section>
}

function Clashes() {
	const { clashes } = useData(), titleOf = useTitles(), heading = useRef<HTMLHeadingElement>(null)
	function settle(clash: Clash, use: boolean) {
		(clashes.length > 1 ? heading.current : document.querySelector("h1"))?.focus({ preventScroll: true }) // the buttons go away
		void data.settle(clash, use).catch(tell)
	}
	return clashes.length > 0 && <section className="card">
		<h2 tabIndex={-1} ref={heading}>{t("two")}</h2>
		<p>{t("twoX")}</p>
		{clashes.map(c => <Pair key={c.at} clash={c} title={titleOf(c.book)} onSettle={use => settle(c, use)} />)}
	</section>
}

/** The text there is now, which may be a third by this time, over the one that lost. */
function Pair({ clash: { id, q, mine, shown, now, other }, title, onSettle }: { clash: Clash, title: string, onSettle: (use: boolean) => void }) {
	const bookmark = +id > 0, gone = now === undefined, choice = !gone && now !== other
	return <div className="clash">
		<p><b lang={langOf(title)}>{title}</b>{q && <>{bookmark && t("page") + " "}<q lang={langOf(q)}>{q}</q></>}</p>
		{gone ? <p>{t(bookmark ? "goneBookmark" : "goneMark")}</p>
			: <div data-shown><small>{t("shown")}{now === shown && " · " + t(mine ? "here" : "there")}</small><p lang={langOf(now)}>{now || t("blank")}</p></div>}
		{gone || choice ? <div><small>{t("earlier")} · {t(mine ? "there" : "here")}</small><p lang={langOf(other)}>{other}</p><small>{t("days")}</small></div>
			: <p>{t("back")}</p>}
		<div className="buttons">{choice && <Button icon={Undo2} onClick={() => onSettle(true)}>{t("use")}</Button>}<Button kind={choice ? "ghost" : "plain"} onClick={() => onSettle(false)}>{t(choice ? "leave" : "done")}</Button></div>
	</div>
}

function Log() {
	const { log, syncedAt } = useData(), { shown, list, more } = useFive(log)
	return <section className="card">
		<h2>{t("last")}</h2>
		{syncedAt > 0 && <p className="hint">{t("compared", { at: when(syncedAt) })}</p>}
		<ul ref={list}>{shown.map(({ at, sent, got }) => <Line key={at + " " + sent} icon={sent ? CloudUpload : CloudDownload} at={at}><span>{sent ? t("sent", { n: sent }) : t("got", { n: got })}</span></Line>)}</ul>
		{shown.length < log.length && <div className="buttons"><Button onClick={more}>{t("more", { n: log.length - shown.length })}</Button></div>}
	</section>
}
