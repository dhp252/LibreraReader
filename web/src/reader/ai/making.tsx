// Asking an AI from the screens: the button that starts a job, how far it is, and what came of it. The job
// itself (src/ai/tasks.ts) goes on when its screen is closed; it then says so in a message when it ends.
import { RotateCcw, Sparkles } from "lucide-react"
import { useEffect, useState, useSyncExternalStore, type ReactNode } from "react"
import { isReady, ask } from "../../ai/client"
import { isLocal, serviceName } from "../../ai/choices"
import { Setup } from "../../ai/Setup"
import { serviceOf, Tasks, type Order, type Task } from "../../ai/tasks"
import { visible, type Job } from "../../core/asking"
import type { Row } from "../../core/tools"
import { strings } from "../../i18n"
import { go, readPath } from "../../router"
import { tell } from "../../screens/Shell"
import { data, useData } from "../../state/data"
import { useSettings } from "../../state/settings"
import { Bar, Button, toast } from "../../ui/kit"
import type { Reading } from "../contract"
import { Markdown } from "../panels/Markdown"
import { nameOf, OPENS } from "./rows"

const t = strings({
	setUp: "Set up AI here", setUpX: "Choose an AI service and give its key, once. The key stays in this browser.", stop: "Stop", again: "Try again", redo: "Make it again", redoAsk: "Make it again?", redoX: "The AI is asked once more, and the new result takes the place of this one.", keep: "Keep this one", changeKey: "Change the key", close: "Close", open: "Open",
	sends: "Sends the text of this chapter to {service} with your key.", sendsBook: "Sends text from the whole book to {service} with your key.", sendsWords: "Sends your words and the ideas of the chapter to {service} with your key.", sendsIdeas: "Sends the ideas of the chapter to {service} with your key.",
	synced: "The result goes to your other devices.", local: "The result stays in this browser, as changes made here are not sent to your folder.",
	doing: "Being made: {name}", doingOf: "Being made: {name}, {chapter}", one: "One thing at a time.", goesOn: "You can read on, or close this panel. Keep this tab open.",
	read: "Reading the pages…", part: "Summarizing part {n} of {of}…", join: "Joining the parts…", write: "Writing…", ideas: "Finding the argument…", ideasOf: "Finding the argument, part {n} of {of}…", repair: "Looking for {ideas} passages once more…", skim: "Skimming the book…", check: "Checking…",
	busy: "The service is busy. It is asked again in a moment.", broken: "The answer broke off. It is asked for again in a moment.", lost: "The service cannot be reached. It is asked again in a moment.", offline: "No connection. It goes on when there is one.",
	fKey: "The service did not take the key.", fDeclined: "The model declined this request.", fRefused: "The service said no: {detail}", fBusy: "The service is too busy now. Try again later.", fBroken: "The answer broke off each time. Try again later.", fLost: "The service could not be reached.", fLocal: "The server on this computer could not be reached. Is it running, does it let this page ask it, and did you allow the browser to reach it?",
	fEmpty: "There is no text the AI can read on these pages. Is it a scanned book?", fShort: "There is too little text here to work with.", fCut: "The answer was cut off, so it was not kept. A model that can write longer answers may help.", fUnreadable: "The answer of the AI could not be read. Try again.", fPassages: "This chapter has no key passages yet. Mark them first.", fLens: "Set up your lens first.", fUnkept: "The result could not be kept in this browser. Is there room left? Trying again does not ask the AI once more.", fOther: "It did not work: {detail}",
	marked: "{n} idea marked in the book.|{n} ideas marked in the book.", lostIdeas: "{n} idea could not be found in the text.|{n} ideas could not be found in the text.", cutIdeas: "The answer was cut off: make it again for the ideas after the cut.", side: "This is a page such as a contents list, an index or a copyright notice: there is nothing to mark.", cutText: "The answer was cut off, so it was not kept:",
	ended: "Ready: {name}", failed: "It did not work: {name}",
}, {
	setUp: "Thiết lập AI ở đây", setUpX: "Chọn dịch vụ AI và nhập khóa một lần. Khóa chỉ nằm trong trình duyệt này.", stop: "Dừng", again: "Thử lại", redo: "Làm lại", redoAsk: "Làm lại phần này?", redoX: "AI sẽ được hỏi thêm một lần, và kết quả mới thay cho kết quả này.", keep: "Giữ kết quả này", changeKey: "Đổi khóa", close: "Đóng", open: "Mở",
	sends: "Gửi chữ của chương này tới {service} bằng khóa của bạn.", sendsBook: "Gửi chữ lấy từ cả cuốn sách tới {service} bằng khóa của bạn.", sendsWords: "Gửi lời của bạn và các ý của chương tới {service} bằng khóa của bạn.", sendsIdeas: "Gửi các ý của chương tới {service} bằng khóa của bạn.",
	synced: "Kết quả sẽ có trên các thiết bị khác của bạn.", local: "Kết quả chỉ ở lại trình duyệt này, vì những thay đổi ở đây không được gửi vào thư mục của bạn.",
	doing: "Đang làm: {name}", doingOf: "Đang làm: {name}, {chapter}", one: "Mỗi lần chỉ làm một việc.", goesOn: "Bạn có thể đọc tiếp hoặc đóng bảng này. Hãy để thẻ này mở.",
	read: "Đang đọc các trang…", part: "Đang tóm tắt phần {n} trên {of}…", join: "Đang ghép các phần…", write: "Đang viết…", ideas: "Đang tìm mạch lập luận…", ideasOf: "Đang tìm mạch lập luận, phần {n} trên {of}…", repair: "Đang tìm lại {ideas} đoạn…", skim: "Đang đọc lướt cuốn sách…", check: "Đang kiểm tra…",
	busy: "Dịch vụ đang bận. Lát nữa sẽ tự hỏi lại.", broken: "Câu trả lời bị đứt giữa chừng. Lát nữa sẽ tự hỏi lại.", lost: "Không tới được dịch vụ. Lát nữa sẽ tự hỏi lại.", offline: "Không có mạng. Việc này sẽ tiếp tục khi có mạng.",
	fKey: "Dịch vụ không chấp nhận khóa này.", fDeclined: "Mô hình từ chối yêu cầu này.", fRefused: "Dịch vụ từ chối: {detail}", fBusy: "Dịch vụ đang quá bận. Hãy thử lại sau.", fBroken: "Lần nào câu trả lời cũng bị đứt giữa chừng. Hãy thử lại sau.", fLost: "Không tới được dịch vụ.", fLocal: "Không tới được máy chủ trên máy này. Nó có đang chạy và có cho phép trang này hỏi nó không? Bạn đã cho phép trình duyệt truy cập nó chưa?",
	fEmpty: "Các trang này không có chữ mà AI đọc được. Có phải sách quét ảnh không?", fShort: "Ở đây có quá ít chữ để làm.", fCut: "Câu trả lời bị cắt ngang nên không được lưu. Hãy thử một mô hình viết được câu trả lời dài hơn.", fUnreadable: "Không đọc được câu trả lời của AI. Hãy thử lại.", fPassages: "Chương này chưa có đoạn quan trọng nào. Hãy đánh dấu chúng trước.", fLens: "Hãy chọn lĩnh vực của bạn trước.", fUnkept: "Không lưu được kết quả vào trình duyệt này. Có còn chỗ trống không? Thử lại sẽ không hỏi AI thêm lần nữa.", fOther: "Không làm được: {detail}",
	marked: "Đã đánh dấu {n} ý trong sách.", lostIdeas: "Không tìm thấy {n} ý trong sách.", cutIdeas: "Câu trả lời bị cắt ngang: hãy làm lại để có các ý phía sau.", side: "Đây là trang như mục lục, bảng tra cứu hay thông tin bản quyền: không có gì để đánh dấu.", cutText: "Câu trả lời bị cắt ngang nên không được lưu:",
	ended: "Đã xong: {name}", failed: "Không làm được: {name}",
})
const FAILURES = {
	key: "fKey", declined: "fDeclined", refused: "fRefused", busy: "fBusy", broken: "fBroken", lost: "fLost", empty: "fEmpty", short: "fShort", cut: "fCut", unreadable: "fUnreadable", passages: "fPassages", lens: "fLens", unkept: "fUnkept", other: "fOther",
} as const satisfies Record<NonNullable<Task["failure"]>, string>

/** The same place on screen: a tool, its chapter, and within "Chapter in short" and a lens the part that is asked for. */
const idOf = ({ row, jobs, book, chapter, more }: Pick<Order, "row" | "jobs" | "book" | "chapter" | "more">) => JSON.stringify([book.key, row, jobs.at(-1), chapter?.key, more?.row])
const shown = new Map<string, number>()

export const tasks = new Tasks({ data, ask, ended: task => {
	const { row, book, chapter } = task.order, name = nameOf(row)
	if (!shown.get(idOf(task.order)))
		toast(t(task.failure ? "failed" : "ended", { name }), { label: t("open"), run: () => go(readPath(book.key, OPENS[row], chapter?.key)) }, "ai task")
} })
export const useTask = () => useSyncExternalStore(tasks.subscribe, tasks.get, tasks.get)

function doing({ does, n, of = 0, ideas = 0, waits }: Task) {
	if (waits)
		return t(waits === "lost" && navigator.onLine === false ? "offline" : waits)
	if (does === "again")
		return t("repair", { ideas })
	return n && of > 1 && does === "ideas" ? t("ideasOf", { n, of }) : t(does ?? "write", { n: n ?? 1, of })
}

/** How far the job is; it can be stopped. `named`: seen from another place than its own. */
export function Running({ task, named }: { task: Task, named?: boolean }) {
	const { does, n, of, waits, text, order } = task, name = nameOf(order.row)
	return <div className="making" data-named={named || undefined}>
		{named && <b>{order.chapter ? t("doingOf", { name, chapter: order.chapter.title }) : t("doing", { name })}</b>}
		<p role="status">{doing(task)}</p>
		<Bar label={doing(task)} share={waits || !n || !of ? undefined : does === "read" ? n / of : of > 1 ? (n - 1) / of : undefined} />
		{text && !named && <div className="so-far"><Markdown text={order.jobs.at(-1) === "check" ? visible(text) : text} /></div>}
		<div className="buttons"><Button onClick={tasks.stop}>{t("stop")}</Button>{!named && <span className="quiet">{t("goesOn")}</span>}</div>
	</div>
}

export interface Wanted {
	r: Reading
	row: Row
	jobs: Job[]
	/** Left out for the whole book. */
	chapter?: { key: string, title: string }
	more?: Order["more"]
	read?: Order["read"]
}
const SENDS = { text: "sends", book: "sendsBook", words: "sendsWords", ideas: "sendsIdeas" } as const
interface Making extends Wanted {
	label: string
	/** What is sent: the text of the chapter when left out. */
	sends?: keyof typeof SENDS
	/** There is a result already: a quiet button that asks before it goes on. */
	redo?: boolean
	/** Only a small button. */
	small?: boolean
	/** Says what is missing before it can start. */
	lacks?: string
	/** Keeps what was chosen above the button, before the job starts. */
	before?: () => Promise<unknown> | undefined
	/** What the reader chooses first. */
	children?: ReactNode
	/** Stands beside the button. What the reader chooses or writes then makes sense without an AI too. */
	beside?: ReactNode
}

/** The button for a result that can be made here, and in its place how that goes. */
export function Make({ label, sends = "text", redo, small, lacks, before, children, beside, ...wanted }: Making) {
	const { r, row, jobs, chapter, more, read = r.read } = wanted, { key, title, author } = r.book, order: Order = { row, jobs, book: { key, title, author }, fixed: !r.opened.flow, chapter: chapter && { key: chapter.key, title: chapter.title }, read, more }
	const task = useTask(), s = useSettings(), { writing } = useData(), [form, setForm] = useState(false), [sure, setSure] = useState(false), [starts, setStarts] = useState(false), id = idOf(order)
	const service = serviceOf(data.aiKey, s), ready = isReady(service), mine = task && idOf(task.order) === id ? task : undefined, busy = !!task?.does
	useEffect(() => {
		shown.set(id, (shown.get(id) ?? 0) + 1)
		return () => void shown.set(id, shown.get(id)! - 1)
	}, [id])
	useEffect(() => setSure(false), [id, !!mine])

	async function start() {
		setStarts(true)
		try {
			await before?.()
			tasks.start(order)
		} catch (e) {
			tell(e)
		}
		setStarts(false)
	}
	if (form)
		return <Setup onCancel={() => setForm(false)} onDone={() => {
			setForm(false)
			if (mine?.failure === "key")
				tasks.again()
		}} />
	if (mine?.does)
		return <Running task={mine} />
	if (mine?.failure)
		return <div className="making" role="alert">
			<p><b>{mine.failure === "lost" && isLocal(service.url) ? t("fLocal") : t(FAILURES[mine.failure], { detail: mine.detail ?? "" })}</b></p>
			<div className="buttons">{mine.failure === "key" ? <Button kind="solid" onClick={() => setForm(true)}>{t("changeKey")}</Button> : <Button kind="solid" onClick={tasks.again}>{t("again")}</Button>}<Button onClick={tasks.stop}>{t("close")}</Button></div>
		</div>
	const came = mine?.result && <Came of={mine.result} />
	if (!ready)
		return redo || small ? null : <div className="make">{beside && children}<div className="buttons"><Button kind="solid" icon={Sparkles} onClick={() => setForm(true)}>{t("setUp")}</Button>{beside}</div><p className="quiet">{t("setUpX")}</p></div>
	if (small || redo && !sure)
		return <>{came}<div className="make"><Button kind="ghost" icon={redo ? RotateCcw : Sparkles} disabled={busy || starts} onClick={() => redo ? setSure(true) : void start()}>{label}</Button></div></>
	return <>
		{came}
		<div className="make" data-asks={redo || undefined}>
			{redo && <p><b>{t("redoAsk")}</b> {t("redoX")}</p>}
			{children}
			<div className="buttons"><Button kind="solid" icon={Sparkles} disabled={busy || starts || !!lacks} onClick={() => void start()}>{redo ? t("redo") : label}</Button>{redo && <Button onClick={() => setSure(false)}>{t("keep")}</Button>}{beside}</div>
			{lacks ? <p className="quiet">{lacks}</p> : <p className="quiet">{t(SENDS[sends], { service: serviceName(service.kind, service.url) })} {t(writing.on ? "synced" : "local")}</p>}
		</div>
		{busy && <><p className="quiet">{t("one")}</p><Running task={task!} named /></>}
	</>
}

/** What there is to say of a job that ended well: the result itself shows by itself. */
function Came({ of: { cut, marked, lost, side, empty, text, save } }: { of: NonNullable<Task["result"]> }) {
	const words = [side && t("side"), empty && t("fEmpty"), !!marked && t("marked", { n: marked }), !!lost && t("lostIdeas", { n: lost }), cut && (text ? t("cutText") : save ? t("cutIdeas") : t("fCut"))].filter(Boolean).join(" ")
	return words || text ? <div className="making" role="status">{words && <p>{words}</p>}{text && <Markdown text={text} />}</div> : null
}
