import { BookOpen, CircleAlert, CircleCheck, Cloud, CodeXml, Eye, EyeOff, HardDrive, LoaderCircle, LockKeyhole } from "lucide-react"
import { useRef, useState, type ComponentProps, type ReactNode } from "react"
import { clock, strings } from "../i18n"
import { back, go } from "../router"
import type { Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { PROPOSED } from "../sync/dav"
import { Button, IconButton } from "../ui/kit"
import { problemOf, problemWords, Source, useScreen } from "./Shell"
import "./screens.css"

const t = strings({
	page: "Connect", h1: "Your library, open in any browser", h2: "Connect to your WebDAV folder",
	same: "Same books, same place", sameX: "It reads the folder your phone already syncs to. Nothing new to upload.",
	offline: "Works without a connection", offlineX: "Books you open are kept in this browser.",
	keys: "Your password stays here", keysX: "The app password is saved in this browser only. It reaches your server through this site, which stores nothing.",
	reads: "Only reads", readsX: "This version never changes your folder.",
	url: "Folder address", user: "User name", password: "App password", see: "Show the password", hint: "Make a separate one for this browser in Koofr, under Preferences, Password. You can revoke it without touching the others.",
	keep: "Keep me signed in on this browser", connect: "Connect", connecting: "Connecting…", test: "Test only", testing: "Testing…", cancel: "Cancel",
	works: "This works.", books: "{n} book|{n} books", profiles: "{n} profile|{n} profiles",
	refused: "{who} refused this login.", server: "The server",
	koofr: "Yggdrasil will not try again by itself: Koofr locks an account for about an hour after repeated wrong passwords, and that would stop your phone too. Check the app password, then press Connect.",
	other: "Yggdrasil will not try again by itself, because many servers lock an account after repeated wrong passwords. Check the user name and the password, then press Connect.",
	at: "Refused at {at}. Not sent again.", noNet: "Check that this device is online, then try again.",
}, {
	page: "Kết nối", h1: "Thư viện của bạn, mở trên mọi trình duyệt", h2: "Kết nối với thư mục WebDAV",
	same: "Cùng sách, cùng trang đang đọc", sameX: "Đọc ngay thư mục mà điện thoại đang đồng bộ, không phải tải gì lên.",
	offline: "Đọc được khi không có mạng", offlineX: "Sách bạn mở được giữ trong trình duyệt này.",
	keys: "Mật khẩu chỉ lưu ở đây", keysX: "Mật khẩu ứng dụng chỉ lưu trong trình duyệt này. Nó đi qua trang này đến máy chủ của bạn, và trang không lưu lại gì.",
	reads: "Chỉ đọc", readsX: "Phiên bản này không bao giờ thay đổi thư mục của bạn.",
	url: "Địa chỉ thư mục", user: "Tên đăng nhập", password: "Mật khẩu ứng dụng", see: "Hiện mật khẩu", hint: "Hãy tạo mật khẩu riêng cho trình duyệt này trong Koofr, mục Preferences, Password. Khi cần, bạn có thể thu hồi riêng mật khẩu đó.",
	keep: "Giữ đăng nhập trên trình duyệt này", connect: "Kết nối", connecting: "Đang kết nối…", test: "Thử kết nối", testing: "Đang thử…", cancel: "Hủy",
	works: "Kết nối được.", books: "{n} cuốn sách", profiles: "{n} hồ sơ",
	refused: "{who} từ chối đăng nhập.", server: "Máy chủ",
	koofr: "Yggdrasil sẽ không tự thử lại: Koofr khóa tài khoản khoảng một giờ nếu nhập sai mật khẩu nhiều lần, và khi đó điện thoại cũng không đồng bộ được. Hãy kiểm tra mật khẩu ứng dụng rồi bấm Kết nối.",
	other: "Yggdrasil sẽ không tự thử lại, vì nhiều máy chủ khóa tài khoản nếu nhập sai mật khẩu nhiều lần. Hãy kiểm tra tên đăng nhập và mật khẩu rồi bấm Kết nối.",
	at: "Bị từ chối lúc {at}. Chưa gửi lại.", noNet: "Hãy kiểm tra kết nối mạng của máy rồi thử lại.",
})

const isKoofr = (url: string) => /^https?:\/\/([\w-]+\.)*koofr\.(net|eu)(\/|$)/i.test(url)

interface State { busy?: "test" | "connect", problem?: Problem, at?: number, url: string, found?: { books: number, profiles: number } }

export function Connect() {
	const { account, state, problem: before } = useData(), heading = useScreen(t("page")), form = useRef<HTMLFormElement>(null)
	const [seen, setSeen] = useState(false), [now, setNow] = useState<State>({ url: account?.url ?? PROPOSED, problem: before?.kind === "login" ? before : undefined })
	const refused = now.problem?.kind === "login", wrong = refused && now.at != null // the password in the box, not an older one

	async function run(busy: "test" | "connect") {
		if (now.busy || !form.current!.reportValidity())
			return
		const f = new FormData(form.current!), typed = String(f.get("url")).trim()
		const login = { url: /^\w+:\/\//.test(typed) ? typed : "https://" + typed, user: String(f.get("username")).trim(), password: String(f.get("password")) }
		setNow({ busy, url: login.url })
		try {
			if (busy === "test")
				return setNow({ url: login.url, found: await data.test(login) })
			await data.connect(login, f.has("keep"))
			go("/", { replace: true })
		} catch (e) {
			const problem = problemOf(e)
			setNow({ url: login.url, problem, at: Date.now() })
			if (problem.kind === "login")
				form.current?.querySelector<HTMLInputElement>("[name=password]")?.focus()
		}
	}

	const [what, todo] = !now.problem ? [] : refused ? [t("refused", { who: isKoofr(now.url) ? "Koofr" : t("server") }), t(isKoofr(now.url) ? "koofr" : "other")]
		: now.problem.kind === "offline" ? [problemWords(now.problem)[0], t("noNet")] : problemWords(now.problem)
	const points = [[Cloud, "same"], [HardDrive, "offline"], [LockKeyhole, "keys"], [Eye, "reads"]] as const
	return <main className="connect">
		<header><p><BookOpen size={26} strokeWidth={1.75} aria-hidden />Yggdrasil</p><h1 ref={heading} tabIndex={-1}>{t("h1")}</h1></header>
		<form ref={form} onSubmit={e => {
			e.preventDefault()
			void run("connect")
		}}>
			<h2>{t("h2")}</h2>
			{what && <div className="banner" role="alert"><CircleAlert size={20} aria-hidden /><div><b>{what}</b> {todo}</div></div>}
			<Field name="url" label={t("url")} defaultValue={now.url} inputMode="url" autoComplete="url" />
			<Field name="username" label={t("user")} defaultValue={account?.user} autoComplete="username" />
			<Field name="password" label={t("password")} type={seen ? "text" : "password"} autoComplete="current-password" aria-invalid={wrong || undefined}
				hint={wrong ? t("at", { at: clock(now.at!) }) : isKoofr(now.url) ? t("hint") : undefined} button={<IconButton icon={seen ? EyeOff : Eye} label={t("see")} aria-pressed={seen} onClick={() => setSeen(!seen)} />} />
			<label className="keep"><input type="checkbox" name="keep" defaultChecked />{t("keep")}</label>
			<div className="buttons">
				<Button type="submit" kind="solid">{now.busy === "connect" ? <><LoaderCircle size={18} className="spin" aria-hidden />{t("connecting")}</> : t("connect")}</Button>
				<Button onClick={() => void run("test")}>{now.busy === "test" ? <><LoaderCircle size={18} className="spin" aria-hidden />{t("testing")}</> : t("test")}</Button>
				{state === "ready" && <Button kind="ghost" onClick={() => back("/")}>{t("cancel")}</Button>}
			</div>
			<p className="works" role="status">{now.found && <><CircleCheck size={20} aria-hidden /><span>{t("works")} {t("books", { n: now.found.books })}, {t("profiles", { n: now.found.profiles })}</span></>}</p>
		</form>
		<ul>{points.map(([Icon, name]) => <li key={name}><Icon size={22} strokeWidth={1.75} aria-hidden /><div><b>{t(name)}</b><p>{t(`${name}X`)}</p></div></li>)}
			<li><CodeXml size={22} strokeWidth={1.75} aria-hidden /><Source /></li>
		</ul>
	</main>
}

function Field({ name, label, hint, button, ...rest }: { name: string, label: string, hint?: string, button?: ReactNode } & ComponentProps<"input">) {
	return <div className="field">
		<label htmlFor={name}>{label}</label>
		<span><input id={name} name={name} required autoCapitalize="none" spellCheck={false} aria-describedby={hint && name + "-hint"} {...rest} />{button}</span>
		{hint && <small id={name + "-hint"}>{hint}</small>}
	</div>
}
