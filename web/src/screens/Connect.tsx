import { BookOpen, CircleAlert, CircleCheck, Cloud, CodeXml, Download, Eye, EyeOff, HardDrive, LoaderCircle, LockKeyhole, PenLine } from "lucide-react"
import { useEffect, useRef, useState, type ComponentProps, type ReactNode } from "react"
import { clock, strings } from "../i18n"
import { back, go } from "../router"
import type { Login, Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { personal, setSettings, settings } from "../state/settings"
import { address, PROPOSED } from "../sync/dav"
import { Button, IconButton } from "../ui/kit"
import { changes } from "./lists"
import { turn } from "./sending"
import { Unlock, useDoor } from "./door"
import { Ask, download, numbered, problemOf, problemWords, Source, tell, useScreen } from "./Shell"
import "./screens.css"

const t = strings({
	page: "Connect", h1: "Your library, open in any browser", h2: "Connect to your WebDAV folder",
	same: "Same books, same place", sameX: "It reads the folder your phone already syncs to. Nothing new to upload.",
	offline: "Works without a connection", offlineX: "Books you open are kept in this browser.",
	keys: "Your password stays here", keysX: "The app password is saved in this browser only. It reaches your server through this site, which stores nothing.",
	writes: "You decide what is written", writesX: "Marks, notes, bookmarks, places, favourites, tags, reading time and AI results go to your profile folder, if you want that. A book is added or replaced only when you do that yourself.",
	waits: "{n} change made here is not on the server yet. It waits for you to sign in again as {user}. Signing in to another account deletes it.|{n} changes made here are not on the server yet. They wait for you to sign in again as {user}. Signing in to another account deletes them.",
	unsent: "{n} change made here is not on the server yet. Signing in to another account deletes it.|{n} changes made here are not on the server yet. Signing in to another account deletes them.",
	asks: "Sign in to another account?", asksAll: "Everything this browser keeps for {user} is deleted then, with any books and safety copies.", asksX: "{n} change is not on the server yet and would be lost.|{n} changes are not on the server yet and would be lost.", asksTwo: "The earlier texts of notes changed in two places are only here and would be lost.", file: "Save to a file", anyway: "Delete and sign in",
	url: "Folder address", user: "User name", password: "App password", see: "Show the password", hint: "Make a separate one for this browser in Koofr, under Preferences, Password. You can revoke it without touching the others.",
	send: "Send my places, marks and notes to the folder", sendX: "So your phone and other devices go on where you stopped here. You can change this in Settings.",
	keep: "Keep me signed in on this browser", keepX: "Not your computer? When you are done, choose “Sign out, remove everything” in Settings. If you only close this page, your password, books and data are deleted the next time the app is opened here, not at once. Unsent marks, notes and bookmarks, and earlier texts of notes, stay for your next sign-in.", connect: "Connect", connecting: "Connecting…", test: "Test only", testing: "Testing…", cancel: "Cancel",
	works: "This works.", books: "{n} book|{n} books", profiles: "{n} profile|{n} profiles",
	refused: "{who} refused this login.", server: "The server",
	koofr: "Yggdrasil will not try again by itself: Koofr locks an account for about an hour after repeated wrong passwords, and that would stop your phone too. Check the app password, then press Connect.",
	other: "Yggdrasil will not try again by itself, because many servers lock an account after repeated wrong passwords. Check the user name and the password, then press Connect.",
	at: "Refused at {at}. Not sent again.", noNet: "Check that this device is online, then try again.", door: "Unlock it, then it goes on. You do not have to type anything again.",
}, {
	page: "Kết nối", h1: "Thư viện của bạn, mở trên mọi trình duyệt", h2: "Kết nối với thư mục WebDAV",
	same: "Cùng sách, cùng trang đang đọc", sameX: "Đọc ngay thư mục mà điện thoại đang đồng bộ, không phải tải gì lên.",
	offline: "Đọc được khi không có mạng", offlineX: "Sách bạn mở được giữ trong trình duyệt này.",
	keys: "Mật khẩu chỉ lưu ở đây", keysX: "Mật khẩu ứng dụng chỉ lưu trong trình duyệt này. Nó đi qua trang này đến máy chủ của bạn, và trang không lưu lại gì.",
	writes: "Bạn quyết định những gì được ghi", writesX: "Đánh dấu, ghi chú, dấu trang, vị trí đọc, sách yêu thích, thẻ, thời gian đọc và kết quả AI chỉ được ghi vào thư mục hồ sơ nếu bạn muốn. Sách chỉ được thêm hoặc thay thế khi chính bạn làm việc đó.",
	waits: "{n} thay đổi ở đây chưa có trên máy chủ. Chúng chờ bạn đăng nhập lại bằng tên {user}. Đăng nhập tài khoản khác sẽ xóa chúng.",
	unsent: "{n} thay đổi ở đây chưa có trên máy chủ. Đăng nhập tài khoản khác sẽ xóa chúng.",
	asks: "Đăng nhập tài khoản khác?", asksAll: "Khi đó, mọi thứ trình duyệt này đang giữ cho {user} sẽ bị xóa, kể cả sách và các bản sao an toàn (nếu có).", asksX: "{n} thay đổi chưa có trên máy chủ sẽ mất.", asksTwo: "Bản viết trước của các ghi chú được sửa ở hai nơi chỉ có ở đây nên sẽ mất.", file: "Lưu vào tệp", anyway: "Xóa và đăng nhập",
	url: "Địa chỉ thư mục", user: "Tên đăng nhập", password: "Mật khẩu ứng dụng", see: "Hiện mật khẩu", hint: "Hãy tạo mật khẩu riêng cho trình duyệt này trong Koofr, mục Preferences, Password. Khi cần, bạn có thể thu hồi riêng mật khẩu đó.",
	send: "Gửi vị trí đọc, đánh dấu và ghi chú vào thư mục", sendX: "Nhờ vậy, điện thoại và các thiết bị khác đọc tiếp đúng chỗ bạn dừng ở đây. Bạn có thể đổi trong Cài đặt.",
	keep: "Giữ đăng nhập trên trình duyệt này", keepX: "Đây không phải máy của bạn? Khi đọc xong, hãy vào Cài đặt và chọn “Đăng xuất, xóa hết”. Nếu chỉ đóng trang này, mật khẩu, sách và dữ liệu của bạn chưa bị xóa ngay mà chỉ bị xóa khi ứng dụng được mở lại ở đây. Đánh dấu, ghi chú, dấu trang chưa gửi và bản viết trước của ghi chú được giữ cho lần đăng nhập sau.", connect: "Kết nối", connecting: "Đang kết nối…", test: "Thử kết nối", testing: "Đang thử…", cancel: "Hủy",
	works: "Kết nối được.", books: "{n} cuốn sách", profiles: "{n} hồ sơ",
	refused: "{who} từ chối đăng nhập.", server: "Máy chủ",
	koofr: "Yggdrasil sẽ không tự thử lại: Koofr khóa tài khoản khoảng một giờ nếu nhập sai mật khẩu nhiều lần, và khi đó điện thoại cũng không đồng bộ được. Hãy kiểm tra mật khẩu ứng dụng rồi bấm Kết nối.",
	other: "Yggdrasil sẽ không tự thử lại, vì nhiều máy chủ khóa tài khoản nếu nhập sai mật khẩu nhiều lần. Hãy kiểm tra tên đăng nhập và mật khẩu rồi bấm Kết nối.",
	at: "Bị từ chối lúc {at}. Chưa gửi lại.", noNet: "Hãy kiểm tra kết nối mạng của máy rồi thử lại.", door: "Hãy mở khóa, sau đó việc này tự tiếp tục. Bạn không phải nhập lại gì.",
})

/** The data side keeps what waits for one folder and one name, however it is written. */
const isSame = (a: { url: string, user: string }, b: typeof a) => address(a.url).path === address(b.url).path && a.user.toLowerCase() === b.user.toLowerCase()
const isKoofr = (url: string) => /^https?:\/\/([\w-]+\.)*koofr\.(net|eu)(\/|$)/i.test(url)

/** In sessionStorage: the form, while the reader is at the login in front of the app. Taken out as soon as the app is back. */
const FORM = "ygg.form"
interface Typed extends Login { keep: boolean, send: boolean, again?: State["busy"] }
let typed: Typed | undefined = JSON.parse(globalThis.sessionStorage?.getItem(FORM) ?? "null") ?? undefined
globalThis.sessionStorage?.removeItem(FORM)

/** asks: this sign-in would delete what is kept for somebody else. */
interface State { busy?: "test" | "connect", asks?: boolean, problem?: Problem, at?: number, tried?: State["busy"], url: string, found?: { books: number, profiles: number } }

export function Connect() {
	const { account, state, problem: before, waiting, clashes, writing } = useData(), n = changes(waiting), heading = useScreen(t("page")), form = useRef<HTMLFormElement>(null)
	const [seen, setSeen] = useState(false), [was] = useState(typed), [keep, setKeep] = useState(was?.keep ?? true), [now, setNow] = useState<State>({ url: was?.url ?? account?.url ?? PROPOSED, problem: before?.kind === "login" ? before : undefined })
	const refused = now.problem?.kind === "login", wrong = refused && now.at != null // the password in the box, not an older one

	useEffect(() => {
		const again = typed?.again
		typed = undefined // once is enough
		if (again)
			void run(again)
	}, [])
	/** The form as it stands. */
	function read(): Typed {
		const f = new FormData(form.current!), url = String(f.get("url")).trim()
		return { url: /^\w+:\/\//.test(url) ? url : "https://" + url, user: String(f.get("username")).trim(), password: String(f.get("password")), keep: f.has("keep"), send: f.has("send") }
	}
	async function run(busy: "test" | "connect", sure = false) {
		if (now.busy || !form.current!.reportValidity())
			return
		sessionStorage.removeItem(FORM) // a password is sent again only by a press, or once after that login
		const { keep, send, ...login } = read()
		setNow({ busy, url: login.url })
		try {
			if (busy === "test")
				return setNow({ url: login.url, found: await data.test(login) })
			if (account && !sure && !isSame(login, account) && (n || clashes.length || (await data.copies()).length))
				return setNow({ url: login.url, asks: true })
			await data.connect(login, keep)
			setSettings({ ...account && !isSame(login, account) && personal, offer: send })
			if (send !== data.get().writing.on)
				void turn(send)
			go("/", { replace: true })
		} catch (e) {
			const problem = problemOf(e)
			setNow({ url: login.url, problem, at: Date.now(), tried: busy })
			if (problem.kind === "login")
				form.current?.querySelector<HTMLInputElement>("[name=password]")?.focus()
		}
	}

	const away = useDoor(now.problem?.kind === "door", () => sessionStorage.setItem(FORM, JSON.stringify({ ...read(), again: now.tried } satisfies Typed))), busy = away ? now.tried : now.busy
	const [what, todo] = !now.problem || away ? [] : refused ? [t("refused", { who: isKoofr(now.url) ? "Koofr" : t("server") }), t(isKoofr(now.url) ? "koofr" : "other")]
		: now.problem.kind === "offline" ? [problemWords(now.problem)[0], t("noNet")] : now.problem.kind === "door" ? [problemWords(now.problem)[0], t("door") + numbered(now.problem)] : problemWords(now.problem)
	const points = [[Cloud, "same"], [HardDrive, "offline"], [LockKeyhole, "keys"], [PenLine, "writes"]] as const
	return <main className="connect">
		<header><p><BookOpen size={26} strokeWidth={1.75} aria-hidden />Yggdrasil</p><h1 ref={heading} tabIndex={-1}>{t("h1")}</h1></header>
		<form ref={form} inert={away} onSubmit={e => {
			e.preventDefault()
			void run("connect")
		}}>
			<h2>{t("h2")}</h2>
			{what && <div className="banner" role="alert"><CircleAlert size={20} aria-hidden /><div><b>{what}</b> {todo}</div>{now.problem?.kind === "door" && <Unlock />}</div>}
			{n > 0 && <p className="banner banner-info">{t(state === "ready" && before?.kind !== "login" ? "unsent" : "waits", { n, user: account!.user })}</p>}
			<Field name="url" label={t("url")} defaultValue={now.url} inputMode="url" autoComplete="url" />
			<Field name="username" label={t("user")} defaultValue={was?.user ?? account?.user} autoComplete="username" />
			<Field name="password" label={t("password")} type={seen ? "text" : "password"} defaultValue={was?.password} autoComplete="current-password" aria-invalid={wrong || undefined}
				hint={wrong ? t("at", { at: clock(now.at!) }) : isKoofr(now.url) ? t("hint") : undefined} button={<IconButton icon={seen ? EyeOff : Eye} label={t("see")} aria-pressed={seen} onClick={() => setSeen(!seen)} />} />
			<div>
				<label className="keep"><input type="checkbox" name="send" defaultChecked={was?.send ?? (writing.on || settings().offer)} aria-describedby="send-hint" />{t("send")}</label>
				<small id="send-hint">{t("sendX")}</small>
			</div>
			<div>
				<label className="keep"><input type="checkbox" name="keep" defaultChecked={was?.keep ?? true} aria-describedby="keep-hint" onChange={e => setKeep(e.target.checked)} />{t("keep")}</label>
				<small id="keep-hint" role="status">{!keep && t("keepX")}</small>
			</div>
			{now.asks && <Ask title={t("asks")} text={[t("asksAll", { user: account!.user }), n > 0 && t("asksX", { n }), clashes.length > 0 && t("asksTwo")].filter(Boolean).join(" ")} safe={t("cancel")} onCancel={() => setNow({ url: now.url })}>
				{n + clashes.length > 0 && <Button icon={Download} onClick={() => void data.copy().then(download, tell)}>{t("file")}</Button>}
				<Button onClick={() => void run("connect", true)}>{t("anyway")}</Button>
			</Ask>}
			<div className="buttons">
				<Button type="submit" kind="solid">{busy === "connect" ? <><LoaderCircle size={18} className="spin" aria-hidden />{t("connecting")}</> : t("connect")}</Button>
				<Button onClick={() => void run("test")}>{busy === "test" ? <><LoaderCircle size={18} className="spin" aria-hidden />{t("testing")}</> : t("test")}</Button>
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
