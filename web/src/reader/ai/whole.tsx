// Long work of an AI on a whole book as the screens show it: how far it is, the chapters it goes through, and
// what it left out. What is at work, and what can go on later, is in src/ai/long.ts; the button is in making.tsx.
import { Check, Circle, Info, Minus, RefreshCw, TriangleAlert } from "lucide-react"
import { useEffect, useRef, type ReactNode } from "react"
import { useUnfinished } from "../../ai/long"
import type { Far, Task, Whole } from "../../ai/tasks"
import type { Stage } from "../../core/asking"
import { strings } from "../../i18n"
import type { Chapter } from "../../types"
import { Bar } from "../../ui/kit"
import { chapterTitle } from "../panels/parts"

const t = strings({
	chapter: "Chapter {n} of {of}", atChapter: "chapter {n} of {of}", part: "Part {n} of {of}", atPart: "part {n} of {of}", pages: "Reading the pages", last: "The last step", atLast: "the last step", one: "Up to your page",
	marks: "Marking the key passages.", marksOf: "Marking the key passages, part {n} of {of}.", map: "Reading the chapter.", mapOf: "Reading the chapter, part {n} of {of}.", draw: "Finding the threads that run through the book.", people: "Meeting the people in {where}.", story: "Following the story in {where}.",
	ideas: "{n} idea marked so far.|{n} ideas marked so far.", moments: "{n} moment so far.|{n} moments so far.", kept: "{n} chapter is kept already.|{n} chapters are kept already.",
	stay: "Stay in this book until its pages are read.", stayX: "Then you can close it or open another one. Keep this tab open.",
	go: "You can read on, close the book or open another one.", goX: "Keep this tab open: a browser stops the work when the tab closes. What is done stays, and you can go on later.",
	chapters: "Chapters", nIdeas: "{n} idea|{n} ideas", nMoments: "{n} moment|{n} moments", nothing: "nothing in it", waits: "waiting", now: "now", nowOf: "part {n} of {of}", left: "left out",
	leftOut: "{n} chapter was left out.|{n} chapters were left out.", declined: "“{title}”: the model declined it.", cut: "“{title}”: the answer was cut off.", unreadable: "“{title}”: the answer could not be read.", retry: "Going on asks for it once more.|Going on asks for them once more.",
	marked: "{n} idea marked in the book.|{n} ideas marked in the book.", placed: "{n} moment found in the book.|{n} moments found in the book.", lostIdeas: "{n} idea could not be found in the text.|{n} ideas could not be found in the text.", lostMoments: "{n} moment could not be found in the text.|{n} moments could not be found in the text.", cuts: "The answer for {n} chapter was cut off, so ideas from its end may be missing.|The answers for {n} chapters were cut off, so ideas from their ends may be missing.", noText: "{n} chapter has no text the AI can read.|{n} chapters have no text the AI can read.",
	opening: "the opening pages", page: "p. ",
}, {
	chapter: "Chương {n} trên {of}", atChapter: "chương {n} trên {of}", part: "Phần {n} trên {of}", atPart: "phần {n} trên {of}", pages: "Đang đọc các trang", last: "Bước cuối", atLast: "bước cuối", one: "Đến trang của bạn",
	marks: "Đang đánh dấu các đoạn quan trọng.", marksOf: "Đang đánh dấu các đoạn quan trọng, phần {n} trên {of}.", map: "Đang đọc chương này.", mapOf: "Đang đọc chương này, phần {n} trên {of}.", draw: "Đang tìm các mạch chạy xuyên suốt cuốn sách.", people: "Đang làm quen với nhân vật trong {where}.", story: "Đang theo dõi câu chuyện trong {where}.",
	ideas: "Đến giờ đã đánh dấu {n} ý.", moments: "Đến giờ có {n} mốc.", kept: "Đã lưu xong {n} chương.",
	stay: "Hãy ở lại cuốn sách này cho đến khi các trang được đọc xong.", stayX: "Sau đó bạn có thể đóng sách hoặc mở cuốn khác. Hãy để thẻ này mở.",
	go: "Bạn có thể đọc tiếp, đóng sách hoặc mở cuốn khác.", goX: "Hãy để thẻ này mở: khi thẻ đóng, trình duyệt sẽ dừng việc này. Phần đã xong vẫn còn, và bạn có thể làm tiếp sau.",
	chapters: "Các chương", nIdeas: "{n} ý", nMoments: "{n} mốc", nothing: "không có gì", waits: "đang chờ", now: "đang làm", nowOf: "phần {n} trên {of}", left: "bỏ qua",
	leftOut: "{n} chương bị bỏ qua.", declined: "“{title}”: mô hình từ chối.", cut: "“{title}”: câu trả lời bị cắt ngang.", unreadable: "“{title}”: không đọc được câu trả lời.", retry: "Làm tiếp sẽ hỏi lại phần này một lần nữa.",
	marked: "Đã đánh dấu {n} ý trong sách.", placed: "Đã tìm thấy {n} mốc trong sách.", lostIdeas: "Không tìm thấy {n} ý trong sách.", lostMoments: "Không tìm thấy {n} mốc trong sách.", cuts: "Câu trả lời cho {n} chương bị cắt ngang, nên có thể thiếu vài ý ở cuối.", noText: "{n} chương không có chữ mà AI đọc được.",
	opening: "những trang đầu", page: "tr. ",
})
type What = Whole["what"]
/** "Ch. 12", "p. 3", "p. 1–40" and "the opening pages – Ch. 2" come from the phone's code, which writes English. */
export const place = (where = "") => where.replace("the opening pages", t("opening")).replace(/(^|– )p\. (?=\d)/g, "$1" + t("page"))

/** Where it is, in a heading and in a sentence, and how much of all is done, from 0 to 1. */
export function standOf({ does, n = 0, of = 0, far }: Task): { head: string, at: string, share?: number } {
	const part = does !== "read" && n && of > 1 ? (n - 1) / of : 0
	if (does === "read")
		return { head: t("pages"), at: "", share: n && of ? n / of : undefined }
	if (far)
		return far.key ? { head: t("chapter", { n: far.n, of: far.of }), at: t("atChapter", { n: far.n, of: far.of }), share: (far.n - 1 + part) / far.of } : { head: t("last"), at: t("atLast"), share: 1 }
	return of > 1 ? { head: t("part", { n, of }), at: t("atPart", { n, of }), share: part } : { head: t("one"), at: "" }
}
/** What the AI does now; undefined for what the short tasks have words for. */
export function stepOf({ order: { whole }, does, n = 0, of = 0, where, waits }: Task) {
	if (waits)
		return
	const marks = does === "ideas" && whole?.what === "marks"
	return marks || does === "map" ? t(`${marks ? "marks" : "map"}${of > 1 ? "Of" : ""}`, { n, of }) : does === "draw" ? t("draw") : does === "people" || does === "story" ? t(does, { where: place(where) }) : undefined
}

export const Told = ({ warn, children }: { warn?: boolean, children: ReactNode }) => <div className="told" data-warn={warn || undefined}>{warn ? <TriangleAlert size={20} aria-hidden /> : <Info size={20} aria-hidden />}<p>{children}</p></div>

/** `doing`: what happens now, in words. */
export function Long({ task, doing, title, children }: { task: Task, doing: string, title?: string, children: ReactNode }) {
	const { does, far, order: { whole } } = task, { head, at, share } = standOf(task), kept = far ? far.n - +!!far.key - far.left.length : 0
	const words = [doing, does !== "read" && far && far.marked > 0 && t(whole!.what === "map" ? "moments" : "ideas", { n: far.marked })].filter(Boolean).join(" ")
	return <>
		<div className="making">
			{title ? <p><b>{title}</b>{at && " · " + at}</p> : <b>{head}</b>}
			<Bar label={head} share={share} />
			<p role="status">{words}</p>
			<div className="buttons">{children}{!title && kept > 0 && <span className="quiet">{t("kept", { n: kept })}</span>}</div>
		</div>
		{!title && <Told><b>{t(does === "read" ? "stay" : "go")}</b> {t(does === "read" ? "stayX" : "goX")}</Told>}
	</>
}

const SIGNS = { done: Check, none: Minus, now: RefreshCw, todo: Circle, left: TriangleAlert }
/** The chapters it goes through, the one it is at in view. `stages`: of each, with how many ideas or moments it has. */
export function Chapters({ task: { far, n = 0, of = 0, order }, chapters, stages }: { task: Task, chapters: Chapter[], stages: (readonly [Stage, number, ...unknown[]])[] }) {
	const now = useRef<HTMLLIElement>(null), key = far?.key
	useEffect(() => {
		const row = now.current, box = row?.parentElement
		if (box)
			box.scrollTop = row.offsetTop - box.clientHeight / 3 // the list is what its rows are placed in
	}, [key])
	return <section><h3 className="label">{t("chapters")}</h3><ul className="run" tabIndex={0}>{chapters.map((c, i) => {
		const [stage, count] = stages[i], state = c.key === key ? "now" : far?.left.some(l => l.key === c.key) ? "left" : stage, Sign = SIGNS[state as "done"]
		return stage !== "side" && <li key={c.key} ref={state === "now" ? now : undefined} data-state={state}><Sign size={18} aria-hidden /><span>{chapterTitle(c)}</span>
			<small>{state === "now" ? of > 1 ? t("nowOf", { n, of }) : t("now") : state === "done" ? t(order.whole!.what === "map" ? "nMoments" : "nIdeas", { n: count }) : t(state === "none" ? "nothing" : state === "left" ? "left" : "waits")}</small></li>
	})}</ul></section>
}

/** The chapters it could not do, and why. `todo`: those that are not made by now. */
export function LeftOut({ what, book, todo }: { what: What, book: string, todo: Chapter[] }) {
	const why = new Map(useUnfinished(what, book)?.left.map(l => [l.key, l.why])), left = todo.filter(c => why.has(c.key))
	return left.length ? <Told warn><b>{t("leftOut", { n: left.length })}</b> {left.map(c => <span key={c.key} data-row={left.length > 1 || undefined}>{t(why.get(c.key) === "declined" ? "declined" : why.get(c.key) === "cut" ? "cut" : "unreadable", { title: chapterTitle(c) })} </span>)}{t("retry", { n: left.length })}</Told> : null
}

/** What came of the chapters of this run. */
export const cameOf = ({ marked, lost, cut, empty }: Far, what: What) => [marked && t(what === "map" ? "placed" : "marked", { n: marked }), lost && t(what === "map" ? "lostMoments" : "lostIdeas", { n: lost }), cut && t("cuts", { n: cut }), empty && t("noText", { n: empty })].filter(Boolean).join(" ")
