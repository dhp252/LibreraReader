import { LoaderCircle } from "lucide-react"
import { useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from "react"
import { version } from "../../package.json"
import { size, strings, when } from "../i18n"
import { Link } from "../router"
import type { Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { setSettings, useSettings } from "../state/settings"
import { Bar, Button, Segments, Switch, toast } from "../ui/kit"
import { changes, langOf, profileName } from "./lists"
import { Ask, Choice, clashWords, download, problemOf, problemWords, Shell, Source, tell, Unlock, useFive, waitWords } from "./Shell"

const t = strings({
	settings: "Settings", hint: "These belong to this browser. Your phone keeps its own.",
	account: "Account", folder: "WebDAV folder", user: "User name", profile: "Profile", change: "Change", out: "Sign out",
	outAsk: "Sign out of this browser?", outX: "You can keep the books here for the next time you sign in, or remove everything.",
	outWait: "Sign out? {n} change is not on the server yet.|Sign out? {n} changes are not on the server yet.", outWaitX: "If you keep the books, what waits is kept too and can go after you sign in here again. If you remove everything, it is lost.", first: "Send them first",
	refused: "You need not sign out: sign in again, and your books and changes stay.", again: "Sign in again", copiesGo: "Removing everything also deletes the safety copies. Save one to a file first.", twoGo: "The earlier texts of notes changed in two places go too. Look at them under Sync first.",
	keep: "Sign out, keep the books", all: "Sign out, remove everything",
	mine: "Changes made here", send: "Send my changes to the folder", sendX: "Your marks, notes, bookmarks, places and reading time go into your profile folder, where your other devices find them; the books are never changed.",
	trying: "Trying this with your server. It takes a few seconds.", nothing: "Nothing is waiting", sync: "Sync",
	offline: "There was no connection, so sending is still off.", offlineX: "Nothing is wrong and nothing is lost. Turn it on again when you are online.", door: "So sending is still off. Unlock it, then turn it on here again.",
	old: "{device} still has an older version of the phone app.", oldX: "When you open a book on it, its old page can win over the page you read here, and you lose your place. Update the app on it first and read a page there.", not: "Leave it off", anyway: "Send anyway",
	copies: "Safety copy", copiesX: "What the server had before this browser wrote anything to it, then once a week. The last four stay.", file: "Save to a file",
	pen: "Pen", fingers: "Fingers scroll, the pen draws", fingersX: "Turn off to draw with a finger", penButton: "Pen button switches to the highlighter", penButtonX: "Windows pens only",
	look: "Look", theme: "Theme", system: "System", light: "Light", dark: "Dark", language: "Language",
	storage: "Storage in this browser", used: "{size} used", quota: "limit {size}", stays: "Books you open stay here, so they open without a connection. Removing one here does not touch the server.", goes: "If you only close this page, the books you opened are deleted the next time the app is opened here, not at once. Not your computer? Choose “Sign out, remove everything” when you are done. Removing a book here does not touch the server.",
	n: "{n} book kept here|{n} books kept here", none: "No books are kept here yet.", remove: "Remove", removed: "Removed. It is still on the server.", more: "Show {n} more|Show {n} more",
	removeAll: "Remove all books", removeAsk: "Remove the one book kept here?|Remove all {n} books kept here?", removeX: "They stay on the server and can be downloaded again.", removedAll: "All books are removed from this browser.",
	about: "About", version: "Version", writes: "This app writes only marks, notes, bookmarks, places and reading time, into your profile folder, and only if you allow it. It never changes your books.", licence: "Licence",
}, {
	settings: "Cài đặt", hint: "Chỉ áp dụng cho trình duyệt này. Điện thoại có cài đặt riêng.",
	account: "Tài khoản", folder: "Thư mục WebDAV", user: "Tên đăng nhập", profile: "Hồ sơ", change: "Thay đổi", out: "Đăng xuất",
	outAsk: "Đăng xuất khỏi trình duyệt này?", outX: "Bạn có thể giữ sách lại cho lần đăng nhập sau, hoặc xóa hết.",
	outWait: "Đăng xuất? {n} thay đổi chưa có trên máy chủ.", outWaitX: "Nếu giữ sách, những gì đang chờ cũng được giữ và có thể gửi sau khi bạn đăng nhập lại ở đây. Nếu xóa hết, chúng sẽ mất.", first: "Gửi trước đã",
	refused: "Bạn không cần đăng xuất: chỉ cần đăng nhập lại, sách và thay đổi của bạn vẫn còn.", again: "Đăng nhập lại", copiesGo: "Xóa hết thì các bản sao an toàn cũng mất. Hãy lưu một bản vào tệp trước.", twoGo: "Bản viết trước của các ghi chú được sửa ở hai nơi cũng mất theo. Hãy xem chúng trong mục Đồng bộ trước.",
	keep: "Đăng xuất, giữ sách", all: "Đăng xuất, xóa hết",
	mine: "Những thay đổi ở đây", send: "Gửi thay đổi của tôi vào thư mục", sendX: "Đánh dấu, ghi chú, dấu trang, vị trí đọc và thời gian đọc được ghi vào thư mục hồ sơ để các thiết bị khác của bạn cùng thấy; sách không bao giờ bị thay đổi.",
	trying: "Đang thử với máy chủ của bạn. Việc này mất vài giây.", nothing: "Không có gì đang chờ", sync: "Đồng bộ",
	offline: "Lúc bật không có mạng nên việc gửi vẫn đang tắt.", offlineX: "Không có gì hỏng hay bị mất. Hãy bật lại khi có mạng.", door: "Vì vậy việc gửi vẫn đang tắt. Hãy mở khóa rồi bật lại ở đây.",
	old: "{device} vẫn dùng phiên bản cũ của ứng dụng trên điện thoại.", oldX: "Khi bạn mở sách trên máy đó, trang cũ của nó có thể thay cho trang bạn đọc ở đây, và bạn mất chỗ đang đọc. Hãy cập nhật ứng dụng trên máy đó trước rồi đọc một trang.", not: "Không bật", anyway: "Vẫn gửi",
	copies: "Bản sao an toàn", copiesX: "Những gì có trên máy chủ trước khi trình duyệt này ghi vào đó, sau đó mỗi tuần một lần. Bốn bản gần nhất được giữ lại.", file: "Lưu vào tệp",
	pen: "Bút", fingers: "Ngón tay cuộn trang, bút để vẽ", fingersX: "Tắt để vẽ bằng ngón tay", penButton: "Nút trên bút chuyển sang bút tô", penButtonX: "Chỉ với bút trên Windows",
	look: "Giao diện", theme: "Chế độ màu", system: "Theo máy", light: "Sáng", dark: "Tối", language: "Ngôn ngữ",
	storage: "Dung lượng đã dùng trong trình duyệt", used: "Đã dùng {size}", quota: "tối đa {size}", stays: "Sách đã mở được giữ ở đây nên đọc được cả khi không có mạng. Xóa ở đây không ảnh hưởng đến máy chủ.", goes: "Nếu chỉ đóng trang này, sách đã mở chưa bị xóa ngay mà chỉ bị xóa khi ứng dụng được mở lại ở đây. Đây không phải máy của bạn? Khi đọc xong, hãy chọn “Đăng xuất, xóa hết”. Xóa sách ở đây không ảnh hưởng đến máy chủ.",
	n: "Đang giữ {n} cuốn", none: "Chưa có cuốn nào được giữ ở đây.", remove: "Xóa", removed: "Đã xóa. Sách vẫn còn trên máy chủ.", more: "Xem thêm {n} cuốn",
	removeAll: "Xóa tất cả sách", removeAsk: "Xóa cả {n} cuốn đang giữ ở đây?", removeX: "Sách vẫn còn trên máy chủ và có thể tải lại.", removedAll: "Đã xóa tất cả sách khỏi trình duyệt này.",
	about: "Giới thiệu", version: "Phiên bản", writes: "Ứng dụng chỉ ghi đánh dấu, ghi chú, dấu trang, vị trí đọc và thời gian đọc vào thư mục hồ sơ của bạn, và chỉ khi bạn cho phép. Sách của bạn không bao giờ bị thay đổi.", licence: "Giấy phép",
})

type Copy = Awaited<ReturnType<typeof data.copies>>[number]

export function SettingsScreen() {
	const now = useData(), [copies, setCopies] = useState<Copy[]>([])
	useEffect(() => {
		data.copies().then(setCopies, () => {})
	}, [now.writing.on])
	return <Shell title={t("settings")}>
		<p className="hint">{t("hint")}</p>
		<div className="columns">
			<div>
				<Account copies={copies} />
				<Sending><Line name={[waitWords(now), clashWords(now)].filter(Boolean).join(", ") || t("nothing")}><Link className="btn" to="/sync">{t("sync")}</Link></Line></Sending>
				<Look />
			</div>
			<div><Storage /><Copies copies={copies} /><Pen /><About /></div>
		</div>
	</Shell>
}

const Line = ({ name, children }: { name: string, children: ReactNode }) => <div className="setting"><span>{name}</span>{children}</div>

function Account({ copies }: { copies: Copy[] }) {
	const { account, profile, profiles, waiting, clashes, problem } = useData(), [asks, setAsks] = useState(false), n = changes(waiting), refused = problem?.kind === "login"
	const name = (p: string) => profileName(p, profiles)
	return <section className="card">
		<h2>{t("account")}</h2>
		<Line name={t("folder")}><span>{account?.url.replace(/^https?:\/\/|\/$/g, "")}</span></Line>
		<Line name={t("user")}><span>{account?.user}</span><Link className="btn" to="/connect">{t("change")}</Link></Line>
		<Line name={t("profile")}>{profiles.length > 1 ? <Choice label={t("profile")} value={profile} options={profiles.map(p => [p, name(p)])} onChange={p => void data.useProfile(p).catch(tell)} /> : <span>{name(profile)}</span>}</Line>
		<div className="buttons"><Button aria-expanded={asks} onClick={() => setAsks(!asks)}>{t("out")}</Button></div>
		{asks && <Ask title={n ? t("outWait", { n }) : t("outAsk")} text={[refused && t("refused"), t(n ? "outWaitX" : "outX"), copies.length > 0 && t("copiesGo"), clashes.length > 0 && t("twoGo")].filter(Boolean).join(" ")} onCancel={() => setAsks(false)}>
			{refused ? <Link className="btn btn-solid" to="/connect">{t("again")}</Link> : n > 0 && <Link className="btn btn-solid" to="/sync" onClick={() => void data.send()}>{t("first")}</Link>}
			<Button kind={n || refused ? "plain" : "solid"} onClick={() => void data.signOut(false)}>{t("keep")}</Button>
			<Button onClick={() => void data.signOut(true)}>{t("all")}</Button>
		</Ask>}
	</section>
}

/** What comes of turning the switch on. It stands outside, as the trial goes on when the page is left, and is told when it is opened again. */
interface Trial { to?: boolean, old?: string, problem?: Problem }
let trial: Trial = {}
const hearers = new Set<() => void>()
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}
export function setTrial(now: Trial) {
	trial = now
	hearers.forEach(f => f())
}
/** While no phone was in the folder it is looked at anew before each try: the reader was told to let one sync, then try again. */
export const lookAgain = async () => data.get().profiles.length ? undefined : data.sync()
async function turn(on: boolean, sure = !on) {
	const mine: Trial = { to: on }, end = (now: Trial) => trial === mine && setTrial(now) // else somebody signed in meanwhile
	setTrial(mine)
	try {
		if (on)
			await lookAgain()
		const { old } = sure ? {} : await data.tryWriting()
		if (!old && trial === mine)
			await data.setWriting(on)
		end({ old })
	} catch (e) {
		end({ problem: problemOf(e) })
	}
}

/** The switch that lets this browser write to the folder. The server is tried first. */
export function Sending({ children }: { children?: ReactNode }) {
	const { writing } = useData(), { to, old, problem } = useSyncExternalStore(subscribe, () => trial)
	useEffect(() => { // turned on in another tab: what came of trying it here is over
		if (writing.on && to === undefined)
			setTrial({})
	}, [writing.on])
	const [what, todo] = !problem ? [] : problem.kind === "offline" ? [t("offline"), t("offlineX")] : problem.kind === "door" ? [problemWords(problem)[0], t("door")] : problemWords(problem, true)
	return <section className="card">
		<h2>{t("mine")}</h2>
		<Switch label={t("send")} hint={t("sendX")} checked={to ?? writing.on} onChange={on => to === undefined && void turn(on)} />
		<p className="tries" role="status">{to && <><LoaderCircle size={18} className="spin" aria-hidden />{t("trying")}</>}</p>
		{what && <div className="banner" role="alert"><div><b>{what}</b> {todo}</div>{problem?.kind === "door" && <Unlock />}</div>}
		{old && <Ask title={t("old", { device: old })} text={t("oldX")} safe={t("not")} onCancel={() => setTrial({})}>
			<Button onClick={() => void turn(true, true)}>{t("anyway")}</Button>
		</Ask>}
		{children}
	</section>
}

function Copies({ copies }: { copies: Copy[] }) {
	return copies.length > 0 && <section className="card">
		<h2>{t("copies")}</h2>
		<p className="hint">{t("copiesX")}</p>
		<ul>{copies.map(c => <li className="setting" key={c.at}>
			<span>{when(c.at)}</span><span>{size(c.size)}</span>
			<Button aria-label={`${t("file")}: ${when(c.at)}`} onClick={() => void data.copy(c.at).then(download, tell)}>{t("file")}</Button>
		</li>)}</ul>
	</section>
}

function Pen() {
	const { fingers, penButton } = useSettings()
	return <section className="card">
		<h2>{t("pen")}</h2>
		<Switch label={t("fingers")} hint={t("fingersX")} checked={fingers} onChange={fingers => setSettings({ fingers })} />
		<Switch label={t("penButton")} hint={t("penButtonX")} checked={penButton} onChange={penButton => setSettings({ penButton })} />
	</section>
}

/** Another language draws all screens anew; the choice made keeps the focus. */
let chose = false

function Look() {
	const { theme, lang } = useSettings(), box = useRef<HTMLDivElement>(null)
	useEffect(() => {
		if (chose)
			box.current?.querySelector<HTMLElement>("[aria-checked=true]")?.focus({ preventScroll: true })
		return () => void setTimeout(() => chose = false)
	}, [])
	return <section className="card">
		<h2>{t("look")}</h2>
		<Line name={t("theme")}><Segments label={t("theme")} value={theme} options={[{ value: "auto", label: t("system") }, { value: "light", label: t("light") }, { value: "dark", label: t("dark") }]} onChange={theme => setSettings({ theme })} /></Line>
		<Line name={t("language")}><div ref={box}><Segments label={t("language")} value={lang} options={[{ value: "auto", label: t("system") }, { value: "en", label: "English" }, { value: "vi", label: "Tiếng Việt" }]} onChange={lang => {
			chose = true
			setSettings({ lang })
		}} /></div></Line>
	</section>
}

function Storage() {
	const { account, books } = useData(), here = books.filter(b => b.here).sort((a, b) => b.size - a.size), n = here.length
	const [usage, setUsage] = useState<{ books: number, other: number, quota: number }>(), [asks, setAsks] = useState(false), { shown, list, more } = useFive(here), heading = useRef<HTMLHeadingElement>(null)
	useEffect(() => {
		data.usage().then(setUsage, () => {})
	}, [n])
	const used = usage && usage.books + usage.other
	async function remove(keys: string[], words: string) {
		heading.current?.focus() // the button goes away
		setAsks(false)
		for (const key of keys)
			await data.remove(key)
		toast(words)
	}
	return <section className="card">
		<h2 tabIndex={-1} ref={heading}>{t("storage")}</h2>
		{usage && <>
			<div className="used"><b>{t("used", { size: size(used!) })}</b>{usage.quota > 0 && <b>{t("quota", { size: size(usage.quota) })}</b>}</div>
			{usage.quota > 0 && <Bar share={used! / usage.quota} label={t("used", { size: size(used!) })} />}
		</>}
		<p className="hint">{n ? t("n", { n }) + "." : t("none")} {t(account?.kept ? "stays" : "goes")}</p>
		<ul ref={list}>{shown.map(b => <li className="setting" key={b.key}>
			<span lang={langOf(b.title)}>{b.title}</span><span>{size(b.size)}</span>
			<Button aria-label={`${t("remove")}: ${b.title}`} onClick={() => void remove([b.key], t("removed"))}>{t("remove")}</Button>
		</li>)}</ul>
		<div className="buttons">
			{shown.length < n && <Button onClick={more}>{t("more", { n: n - shown.length })}</Button>}
			{n > 1 && <Button kind="danger" aria-expanded={asks} onClick={() => setAsks(!asks)}>{t("removeAll")}</Button>}
		</div>
		{asks && <Ask title={t("removeAsk", { n })} text={t("removeX")} onCancel={() => setAsks(false)}>
			<Button kind="solid" onClick={() => void remove(here.map(b => b.key), t("removedAll"))}>{t("removeAll")}</Button>
		</Ask>}
	</section>
}

const About = () => <section className="card">
	<h2>{t("about")}</h2>
	<p>{t("writes")}</p>
	<Line name={t("version")}><span>{version}</span></Line>
	<Line name={t("licence")}><Source /></Line>
</section>
