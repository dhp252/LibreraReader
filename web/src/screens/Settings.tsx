import { useEffect, useRef, useState, type ReactNode } from "react"
import { version } from "../../package.json"
import { size, strings } from "../i18n"
import { Link } from "../router"
import { data, useData } from "../state/data"
import { setSettings, useSettings } from "../state/settings"
import { Bar, Button, Segments, toast } from "../ui/kit"
import { langOf } from "./lists"
import { Choice, problemOf, problemWords, Shell, Source } from "./Shell"

const t = strings({
	settings: "Settings", hint: "These belong to this browser. Your phone keeps its own.",
	account: "Account", folder: "WebDAV folder", user: "User name", profile: "Profile", change: "Change", out: "Sign out", cancel: "Cancel",
	outAsk: "Sign out of this browser?", outX: "You can keep the books here for the next time you sign in, or remove everything. The places you read to in this browser are kept only here, so removing everything loses them.",
	keep: "Sign out, keep the books", all: "Sign out, remove everything",
	look: "Look", theme: "Theme", system: "System", light: "Light", dark: "Dark", language: "Language",
	storage: "Storage in this browser", used: "{size} used", quota: "limit {size}", stays: "Books you open stay here, so they open without a connection. Removing one here does not touch the server.",
	n: "{n} book kept here|{n} books kept here", none: "No books are kept here yet.", remove: "Remove", removed: "Removed. It is still on the server.", more: "Show {n} more|Show {n} more",
	removeAll: "Remove all books", removeAsk: "Remove the one book kept here?|Remove all {n} books kept here?", removeX: "They stay on the server and can be downloaded again.", removedAll: "All books are removed from this browser.",
	about: "About", version: "Version", reads: "This version only reads. It never changes your folder.", licence: "Licence",
}, {
	settings: "Cài đặt", hint: "Chỉ áp dụng cho trình duyệt này. Điện thoại có cài đặt riêng.",
	account: "Tài khoản", folder: "Thư mục WebDAV", user: "Tên đăng nhập", profile: "Hồ sơ", change: "Thay đổi", out: "Đăng xuất", cancel: "Hủy",
	outAsk: "Đăng xuất khỏi trình duyệt này?", outX: "Bạn có thể giữ sách lại cho lần đăng nhập sau, hoặc xóa hết. Vị trí đọc trong trình duyệt này chỉ được lưu ở đây, nên xóa hết thì sẽ mất.",
	keep: "Đăng xuất, giữ sách", all: "Đăng xuất, xóa hết",
	look: "Giao diện", theme: "Chế độ màu", system: "Theo máy", light: "Sáng", dark: "Tối", language: "Ngôn ngữ",
	storage: "Dung lượng đã dùng trong trình duyệt", used: "Đã dùng {size}", quota: "tối đa {size}", stays: "Sách đã mở được giữ ở đây nên đọc được cả khi không có mạng. Xóa ở đây không ảnh hưởng đến máy chủ.",
	n: "Đang giữ {n} cuốn", none: "Chưa có cuốn nào được giữ ở đây.", remove: "Xóa", removed: "Đã xóa. Sách vẫn còn trên máy chủ.", more: "Xem thêm {n} cuốn",
	removeAll: "Xóa tất cả sách", removeAsk: "Xóa cả {n} cuốn đang giữ ở đây?", removeX: "Sách vẫn còn trên máy chủ và có thể tải lại.", removedAll: "Đã xóa tất cả sách khỏi trình duyệt này.",
	about: "Giới thiệu", version: "Phiên bản", reads: "Phiên bản này chỉ đọc, không bao giờ thay đổi thư mục của bạn.", licence: "Giấy phép",
})

export function SettingsScreen() {
	return <Shell title={t("settings")}>
		<p className="hint">{t("hint")}</p>
		<div className="columns"><div><Account /><Look /></div><div><Storage /><About /></div></div>
	</Shell>
}

const Line = ({ name, children }: { name: string, children: ReactNode }) => <div className="setting"><span>{name}</span>{children}</div>

/** A question on the spot. It takes the focus; Escape and Cancel give it back. */
function Ask({ title, text, onCancel, children }: { title: string, text: string, onCancel: () => void, children: ReactNode }) {
	const box = useRef<HTMLDivElement>(null), [before] = useState(() => document.activeElement as HTMLElement | null)
	useEffect(() => {
		box.current?.focus()
		return () => document.activeElement === document.body ? before?.focus() : undefined
	}, [before])
	return <div className="banner ask" role="alertdialog" aria-label={title} tabIndex={-1} ref={box} onKeyDown={e => e.key === "Escape" && onCancel()}>
		<div><b>{title}</b> {text}</div>
		<div className="buttons">{children}<Button onClick={onCancel}>{t("cancel")}</Button></div>
	</div>
}

function Account() {
	const { account, profile, profiles } = useData(), [asks, setAsks] = useState(false)
	const name = (p: string) => p.replace(/^profile\./, "")
	return <section className="card">
		<h2>{t("account")}</h2>
		<Line name={t("folder")}><span>{account?.url.replace(/^https?:\/\/|\/$/g, "")}</span></Line>
		<Line name={t("user")}><span>{account?.user}</span><Link className="btn" to="/connect">{t("change")}</Link></Line>
		<Line name={t("profile")}>{profiles.length > 1 ? <Choice label={t("profile")} value={profile} options={profiles.map(p => [p, name(p)])} onChange={p => void data.useProfile(p).catch(e => toast(problemWords(problemOf(e))[0]))} /> : <span>{name(profile)}</span>}</Line>
		<div className="buttons"><Button aria-expanded={asks} onClick={() => setAsks(!asks)}>{t("out")}</Button></div>
		{asks && <Ask title={t("outAsk")} text={t("outX")} onCancel={() => setAsks(false)}>
			<Button kind="solid" onClick={() => void data.signOut(false)}>{t("keep")}</Button>
			<Button onClick={() => void data.signOut(true)}>{t("all")}</Button>
		</Ask>}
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
	const { books } = useData(), here = books.filter(b => b.here).sort((a, b) => b.size - a.size), n = here.length
	const [usage, setUsage] = useState<{ books: number, other: number, quota: number }>(), [asks, setAsks] = useState(false), [all, setAll] = useState(false), heading = useRef<HTMLHeadingElement>(null)
	useEffect(() => {
		data.usage().then(setUsage, () => {})
	}, [n])
	const used = usage && usage.books + usage.other, shown = all ? here : here.slice(0, 5)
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
		<p className="hint">{n ? t("n", { n }) + ". " + t("stays") : t("none") + " " + t("stays")}</p>
		<ul>{shown.map(b => <li className="setting" key={b.key}>
			<span lang={langOf(b.title)}>{b.title}</span><span>{size(b.size)}</span>
			<Button aria-label={`${t("remove")}: ${b.title}`} onClick={() => void remove([b.key], t("removed"))}>{t("remove")}</Button>
		</li>)}</ul>
		<div className="buttons">
			{shown.length < n && <Button onClick={() => setAll(true)}>{t("more", { n: n - shown.length })}</Button>}
			{n > 1 && <Button kind="danger" aria-expanded={asks} onClick={() => setAsks(!asks)}>{t("removeAll")}</Button>}
		</div>
		{asks && <Ask title={t("removeAsk", { n })} text={t("removeX")} onCancel={() => setAsks(false)}>
			<Button kind="solid" onClick={() => void remove(here.map(b => b.key), t("removedAll"))}>{t("removeAll")}</Button>
		</Ask>}
	</section>
}

const About = () => <section className="card">
	<h2>{t("about")}</h2>
	<p>{t("reads")}</p>
	<Line name={t("version")}><span>{version}</span></Line>
	<Line name={t("licence")}><Source /></Line>
</section>
