// Whether this browser writes to the folder: turning that on, what comes of it, and the offer to do so.
import { LoaderCircle } from "lucide-react"
import { useSyncExternalStore } from "react"
import { strings } from "../i18n"
import { DataError, type Problem, type Snapshot } from "../state/contract"
import { data, useData } from "../state/data"
import { setSettings, useSettings } from "../state/settings"
import { Button, toast } from "../ui/kit"
import { stuck } from "./lists"
import { Ask, problemOf, problemWords, Unlock } from "./Shell"

const t = strings({
	trying: "Trying this with your server. It takes a few seconds.", isOn: "What you read and mark here now goes to your folder.",
	offline: "There was no connection, so sending is still off.", offlineX: "Nothing is wrong and nothing is lost. Turn it on again when you are online.", door: "So sending is still off. Unlock it, then turn it on here again.",
	old: "{device} still has an older version of the phone app.", oldX: "When you open a book on it, its old page can win over the page you read here, and you lose your place. Update the app on it first and read a page there.", not: "Leave it off", anyway: "Send anyway",
	offer: "What you read here stays in this browser.", offerX: "Send your places, marks, notes, bookmarks and reading time to your folder too, and your other devices go on where you stopped. Your books are never changed.",
	on: "Send them", later: "Not now", laterX: "You can turn it on in Settings at any time.",
}, {
	trying: "Đang thử với máy chủ của bạn. Việc này mất vài giây.", isOn: "Từ giờ, những gì bạn đọc và đánh dấu ở đây được gửi vào thư mục của bạn.",
	offline: "Lúc bật không có mạng nên việc gửi vẫn đang tắt.", offlineX: "Không có gì hỏng hay bị mất. Hãy bật lại khi có mạng.", door: "Vì vậy việc gửi vẫn đang tắt. Hãy mở khóa rồi bật lại ở đây.",
	old: "{device} vẫn dùng phiên bản cũ của ứng dụng trên điện thoại.", oldX: "Khi bạn mở sách trên máy đó, trang cũ của nó có thể thay cho trang bạn đọc ở đây, và bạn mất chỗ đang đọc. Hãy cập nhật ứng dụng trên máy đó trước rồi đọc một trang.", not: "Không bật", anyway: "Vẫn gửi",
	offer: "Những gì bạn đọc ở đây chỉ nằm trong trình duyệt này.", offerX: "Hãy gửi cả vị trí đọc, đánh dấu, ghi chú, dấu trang và thời gian đọc vào thư mục của bạn, để các thiết bị khác đọc tiếp đúng chỗ bạn dừng. Sách của bạn không bao giờ bị thay đổi.",
	on: "Gửi đi", later: "Để sau", laterX: "Bạn có thể bật trong Cài đặt bất cứ lúc nào.",
})

/** What comes of turning it on or off, for one account. It stands outside, as the trial goes on when the page is left, and is told when it is opened again. */
interface Trial { to?: boolean, old?: string, problem?: Problem, account?: string }
const NONE: Trial = {}, who = ({ account }: Snapshot) => account && account.url + " " + account.user
let trial = NONE
const hearers = new Set<() => void>()
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}
export function setTrial(now: Trial) {
	trial = Object.assign(now, { account: who(data.get()) })
	hearers.forEach(f => f())
}
export function useTrial() {
	const now = useSyncExternalStore(subscribe, () => trial)
	return now.account === who(useData()) ? now : NONE // in another tab somebody else may have signed in
}

/** While no phone was in the folder it is looked at anew before each try: the reader was told to let one sync, then try again. */
export async function lookAgain() {
	if (data.get().profiles.length)
		return
	await data.sync()
	const { profiles, problem } = data.get()
	if (problem && !profiles.length)
		throw new DataError(problem) // not that a phone is missing
}

/** The server is tried first. `sure`: also with a phone that has an older app. */
export async function turn(on: boolean, sure = !on) {
	const mine: Trial = { to: on }, account = who(data.get())
	const end = (now: Trial) => trial === mine && setTrial(who(data.get()) === account ? now : {}) // else somebody signed in meanwhile
	setTrial(mine)
	setSettings({ offer: on })
	try {
		if (on)
			await lookAgain()
		const { old } = sure ? {} : await data.tryWriting()
		if (!old && trial === mine) {
			await data.setWriting(on, () => trial === mine)
			if (on)
				toast(t("isOn"))
		}
		end({ old })
	} catch (e) {
		end((e as Error).name === "AbortError" ? {} : { problem: problemOf(e) })
	}
}

/** That it is being tried, what was in the way, or what to know before it is turned on. `late`: see {@link Ask}. */
export function Tried({ late }: { late?: boolean }) {
	const { to, old, problem } = useTrial()
	const [what, todo] = !problem ? [] : problem.kind === "offline" ? [t("offline"), t("offlineX")] : problem.kind === "door" ? [problemWords(problem)[0], t("door")] : problemWords(problem, true)
	return <>
		<p className="tries" role="status">{to && <><LoaderCircle size={18} className="spin" aria-hidden />{t("trying")}</>}</p>
		{what && <div className="banner" role="alert"><div><b>{what}</b> {todo}</div>{problem?.kind === "door" && <Unlock />}</div>}
		{old && <Ask title={t("old", { device: old })} text={t("oldX")} safe={t("not")} late={late} onCancel={() => setTrial({})}>
			<Button onClick={() => void turn(true, true)}>{t("anyway")}</Button>
		</Ask>}
	</>
}

/** Above the books while this browser keeps to itself what is read in it, until the reader says "not now". */
export function Offer() {
	const { writing, problem, books } = useData(), { offer } = useSettings(), { to, old } = useTrial()
	if (writing.on || stuck(problem) || !offer)
		return null
	const leave = () => document.querySelector("h1")?.focus({ preventScroll: true }) // the buttons go away
	return <section className="offer" aria-label={t("offer")}>
		{!to && !old && books.length > 0 && <div className="banner banner-info">
			<div><b>{t("offer")}</b> {t("offerX")}</div>
			<div className="buttons"><Button kind="solid" onClick={() => {
				leave()
				void turn(true)
			}}>{t("on")}</Button><Button onClick={() => {
				leave()
				setSettings({ offer: false })
				setTrial({})
				toast(t("laterX"))
			}}>{t("later")}</Button></div>
		</div>}
		<Tried late />
	</section>
}
