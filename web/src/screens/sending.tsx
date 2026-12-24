// Whether this browser writes to the folder: turning that on, what is in its way, and the offer to do so.
import { LoaderCircle } from "lucide-react"
import { clock, strings } from "../i18n"
import type { Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { setSettings, useSettings } from "../state/settings"
import { Button, toast } from "../ui/kit"
import { stuck } from "./lists"
import { Ask, Banner, numberOf, problemWords, tell } from "./Shell"

const t = strings({
	trying: "Trying this with your server. It takes a few seconds.", starts: "It starts as soon as the server answers.", stays: "Sending stays on, and the next try is at {at}.", soon: "Sending stays on, and starts by itself some minutes after that.", isOn: "What you read and mark here now goes to your folder.",
	refusedT: "The server did not take these changes.", refusedX: "It answered with error {status}. Nothing is lost: they stay here and are tried again, then less often.",
	bigX: "The marks of a book are more than fits through at once (error {status}). Nothing is lost: they stay here.",
	not: "Turn it off", anyway: "Send anyway",
	offer: "What you read here stays in this browser.", offerX: "Send your places, marks, notes, bookmarks and reading time to your folder too, and your other devices go on where you stopped. Your books are never changed.",
	on: "Send them", later: "Not now", laterX: "You can turn it on in Settings at any time.",
}, {
	trying: "Đang thử với máy chủ của bạn. Việc này mất vài giây.", starts: "Việc gửi sẽ bắt đầu ngay khi máy chủ trả lời.", stays: "Việc gửi vẫn đang bật, lần thử tiếp theo là lúc {at}.", soon: "Việc gửi vẫn đang bật và sẽ tự bắt đầu sau đó vài phút.", isOn: "Từ giờ, những gì bạn đọc và đánh dấu ở đây được gửi vào thư mục của bạn.",
	refusedT: "Máy chủ không nhận những thay đổi này.", refusedX: "Máy chủ báo lỗi {status}. Không có gì bị mất: chúng vẫn ở đây và sẽ được gửi lại, sau đó thưa dần.",
	bigX: "Phần đánh dấu của một cuốn sách quá lớn để gửi trong một lần (lỗi {status}). Không có gì bị mất: chúng vẫn ở đây.",
	not: "Tắt đi", anyway: "Vẫn gửi",
	offer: "Những gì bạn đọc ở đây chỉ nằm trong trình duyệt này.", offerX: "Hãy gửi cả vị trí đọc, đánh dấu, ghi chú, dấu trang và thời gian đọc vào thư mục của bạn, để các thiết bị khác đọc tiếp đúng chỗ bạn dừng. Sách của bạn không bao giờ bị thay đổi.",
	on: "Gửi đi", later: "Để sau", laterX: "Bạn có thể bật trong Cài đặt bất cứ lúc nào.",
})

/** The server was there and turned it down. From 500 on it has trouble of its own. */
export const refused = (status = 0) => status >= 400 && status < 500

/** It stays on whatever the first try brings. `sure`: also with a phone that has an older app. */
export async function turn(on: boolean, sure = false) {
	setSettings({ offer: on })
	try {
		await data.setWriting(on, sure)
		const { writing } = data.get()
		if (on && writing.on && !writing.trying && !writing.problem)
			toast(t("isOn"))
	} catch (e) {
		if ((e as Error).name !== "AbortError") // signed out meanwhile
			tell(e)
	}
}

/** What happened to what was changed here, and what comes next. */
export function sendingWords(problem: Problem, trying?: boolean, next?: number): [string, string] {
	const { kind, status } = problem
	if (!trying)
		return kind === "server" && refused(status) && status !== 403 ? [t("refusedT"), t(status === 413 ? "bigX" : "refusedX", { status: numberOf(problem) })] : problemWords(problem, true)
	const [what, todo] = problemWords(problem, true)
	return [what, [todo, kind === "noProfile" ? t("soon") : next && t("stays", { at: clock(next) })].filter(Boolean).join(" ")]
}

/**
 * That the server is being tried, or what is in the way. Once the trial passed, trouble that the library has too stands
 * above only. A screen reader hears a line that stands here all the time, so that it is not told again at each try.
 */
export function Tried() {
	const { writing: { trying, sending, problem, next }, syncing, problem: other } = useData(), login = other?.kind === "login" // then nothing is tried
	const words = problem && sendingWords(problem, trying, login ? undefined : next), asks = problem?.kind === "phone", shows = words && !asks && (trying || problem.kind !== other?.kind)
	const line = !trying || problem || login ? undefined : other ? t("starts") : <><LoaderCircle size={18} className="spin" aria-hidden />{t("trying")}</>
	return <>
		<p className={line ? "tries" : "sr"} role="status">{line ?? (shows && words[0])}</p>
		{words && asks && <Ask title={words[0]} text={problemWords(problem, true)[1]} safe={t("not")} late onCancel={() => void turn(false).then(() => toast(t("laterX")))}>
			<Button onClick={() => void turn(true, true)}>{t("anyway")}</Button>
		</Ask>}
		{shows && <Banner quiet problem={problem} words={words} busy={sending || !!trying && syncing} onRetry={() => void (trying ? turn(true) : data.send())} />}
	</>
}

/** Above the books while this browser keeps to itself what is read in it, until the reader says "not now", and until sending works. */
export function Offer() {
	const { writing: { on, trying }, problem, books } = useData(), { offer } = useSettings()
	if (stuck(problem) || (on ? !trying || problem : !offer)) // its own trouble stands above
		return null
	const leave = () => document.querySelector("h1")?.focus({ preventScroll: true }) // the buttons go away
	return <section className="offer" aria-label={t("offer")}>
		{!on && books.length > 0 && <div className="banner banner-info">
			<div><b>{t("offer")}</b> {t("offerX")}</div>
			<div className="buttons"><Button kind="solid" onClick={() => {
				leave()
				void turn(true)
			}}>{t("on")}</Button><Button onClick={() => {
				leave()
				setSettings({ offer: false })
				toast(t("laterX"))
			}}>{t("later")}</Button></div>
		</div>}
		<Tried />
	</section>
}
