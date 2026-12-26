// In a book's panel: how it was read, on all devices. Nothing shows until a minute was read.
import { number, strings } from "../i18n"
import { useFive } from "../screens/Shell"
import type { Book } from "../types"
import { Button } from "../ui/kit"
import { Rows } from "./charts"
import { useBookReport } from "./client"
import { dayAhead, duration, share } from "./words"
import "./stats.css"

const t = strings({
	reading: "Reading", time: "Time read", over: "{time} over {days}", days: "{n} day|{n} days", left: "To its end", about: "about {time}", until: "about {time}, done around {day}",
	speed: "Speed", wpm: "{n} words a minute", cpm: "{n} characters a minute", usual: "{speed}, {usual} on average", sessions: "Sessions", opened: "{n}, opened {opens}", times: "once|{n} times", finished: "Finished",
	listened: "Listened", looking: "Looking at the page", marks: "Marks", highlights: "{n} highlight|{n} highlights", notes: "{n} note|{n} notes", lookups: "Lookups", skimmed: "Skimmed", ofPages: "{n} of the pages",
	chapters: "Time by chapter", slow: "slower than the rest", nameless: "No chapter name", show: "Show {n} more|Show {n} more",
}, {
	reading: "Việc đọc", time: "Đã đọc", over: "{time} trong {days}", days: "{n} ngày", left: "Đến hết sách", about: "khoảng {time}", until: "khoảng {time}, xong vào khoảng {day}",
	speed: "Tốc độ", wpm: "{n} từ mỗi phút", cpm: "{n} chữ mỗi phút", usual: "{speed}, trung bình là {usual}", sessions: "Số lần ngồi đọc", opened: "{n}, mở sách {opens}", times: "{n} lần", finished: "Đọc xong",
	listened: "Đã nghe", looking: "Nhìn vào trang", marks: "Đánh dấu", highlights: "{n} đoạn đánh dấu", notes: "{n} ghi chú", lookups: "Tra từ", skimmed: "Đọc lướt", ofPages: "{n} số trang",
	chapters: "Thời gian theo chương", slow: "chậm hơn các chương khác", nameless: "Không có tên chương", show: "Xem thêm {n} chương",
})

export function Reading({ book }: { book: Book }) {
	const b = useBookReport(book), { shown, list, more } = useFive(b?.chapters ?? [])
	if (!b)
		return null
	const speed = b.wpm > 0 && t(b.cjk ? "cpm" : "wpm", { n: b.wpm }), marks = [b.highlights > 0 && t("highlights", { n: b.highlights }), b.notes > 0 && t("notes", { n: b.notes })].filter(Boolean).join(", ")
	const facts: [string, string | false][] = [
		[t("time"), t("over", { time: duration(b.ms), days: t("days", { n: b.days }) })],
		[t("left"), b.left > 0 && t(b.until > 0 ? "until" : "about", { time: duration(b.left * 60_000), day: b.until > 0 ? dayAhead(b.until) : "" })],
		[t("speed"), speed && (b.usual > 0 ? t("usual", { speed, usual: b.usual }) : speed)],
		[t("sessions"), t("opened", { n: b.sessions, opens: t("times", { n: b.opens }) })],
		[t("finished"), b.finishes > 0 && t("times", { n: b.finishes })],
		[t("listened"), b.listened > 0 && duration(b.listened)],
		[t("looking"), b.looking >= 0 && share(b.looking)],
		[t("marks"), marks], [t("lookups"), b.lookups > 0 && number(b.lookups)], [t("skimmed"), b.skimmed >= 0.005 && t("ofPages", { n: share(b.skimmed) })],
	]
	return <section className="reading"><h3 className="label">{t("reading")}</h3>
		<dl>{facts.map(([name, value]) => value && <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}</dl>
		{b.chapters.length > 1 && <><h4>{t("chapters")}</h4>
			<Rows list={list} rows={shown.map(c => ({ name: c.title || t("nameless"), value: c.ms, text: duration(c.ms), mark: c.slow ? t("slow") : undefined }))} most={Math.max(...b.chapters.map(c => c.ms))} />
			{shown.length < b.chapters.length && <Button onClick={more}>{t("show", { n: b.chapters.length - shown.length })}</Button>}</>}
	</section>
}
