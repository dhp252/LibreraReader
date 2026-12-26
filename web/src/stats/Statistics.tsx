// Statistics: the four pages of the phone app's screen, by the same rules, from the reading logs of all devices.
import { MonitorSmartphone } from "lucide-react"
import { useEffect, useId, useRef, useState, type FormEvent, type ReactNode } from "react"
import { number, percent, strings } from "../i18n"
import { Link, useRoute } from "../router"
import { useData } from "../state/data"
import { setSettings, useSettings } from "../state/settings"
import type { Book } from "../types"
import { Bar, Button, Cover, Segments } from "../ui/kit"
import { languageName } from "../screens/BookPanel"
import { langOf } from "../screens/lists"
import { Banner, Choice, Empty, panelPath, problemWords, Shell, useAging, useFive } from "../screens/Shell"
import { Calendar, Card, Columns, Heat, Line, Ring, Rows, type Column } from "./charts"
import { retry, useReport } from "./client"
import type { Part, Period, Report } from "./report"
import { brief, compact, day, decimal, duration, hour, isJanuary, month, monthName, months, share, weekday, weekdays } from "./words"
import "./stats.css"

const t = strings({
	title: "Statistics", pages: "Statistics pages", overview: "Overview", habits: "Habits", books: "Books", library: "Library",
	period: "Period", DAY: "Day", WEEK: "Week", MONTH: "Month", YEAR: "Year", ALL: "All", device: "Device", all: "All devices", mine: "This browser", only: "Only {device}",
	inDAY: "today", inWEEK: "this week", inMONTH: "this month", inYEAR: "this year", inALL: "so far", lastDAY: "yesterday", lastWEEK: "last week", lastMONTH: "last month", lastYEAR: "last year",
	getting: "Getting the reading logs…", none: "No reading times here yet", noneX: "They are on your server and come once it can be reached.", newer: "Looking for newer ones…", old: "The newest reading times did not come.", empty: "Nothing to count yet", emptyX: "The statistics fill in as you read, here or on your phone.", nothing: "Nothing read {period}.",
	read: "Read", average: "{time} a day on average", words: "Words", wpm: "{n} a minute", unit: "{n} words a minute", cpm: "{n} characters a minute", faster: "{wpm}, {n}% faster than {before}", slower: "{wpm}, {n}% slower than {before}",
	today: "Today", ofGoal: "Today, of {n} min", ahead: "{time} ahead of your goal this week", behind: "{time} behind your goal this week", right: "Right on your goal this week", noGoal: "{n} min, no daily goal", setGoal: "Set a goal", change: "Change goal",
	goal: "goal: {n} min", goalIs: "The goal is {n}.", minutesDay: "Minutes a day", zero: "0 for no goal. Only this browser changes.", save: "Save", asPhone: "As on the phone: {n} min", asPhone0: "As on the phone: no goal",
	streak: "Streak", days: "{n} day|{n} days", longest: "longest {n}",
	barsDAY: "The last 7 days", barsWEEK: "This week", barsMONTH: "This month", barsYEAR: "This year", barsALL: "All months", by: "Count by", minutes: "Minutes", pagesRead: "Pages", timeRead: "Time", dayCol: "Day", monthCol: "Month",
	trend: "Speed, last 26 weeks", trendX: "Words a minute. A gap is a week with no speed measured.", weekOf: "week of {day}", week: "Week", speed: "Words a minute",
	more: "More numbers", listened: "Listened", sessions: "Sessions", looking: "Looking at the page, with Eye mode on the phone", characters: "Characters a minute", devices: "Devices", devicesX: "Read and listened. Each device writes only its own log, so the counts never clash.",
	year: "This year", finishedYear: "{n} book finished.|{n} books finished.", pace: "At your pace: {n} book by the end of the year.|At your pace: {n} books by the end of the year.",
	when: "When you read", whenX: "Most reading: {day}, {from} to {to}.", at: "{day}, {from} to {to}", best: "Best reading time: {from} to {to}", bestX: "at {n} words a minute.", hourCol: "Hour",
	through: "Speed through a session", throughX: "Words a minute, by ten minutes.", span: "{from} to {to} min", min: "{n} min", parts: "Speed by time of day", perMinute: "Words a minute.", night: "Night", morning: "Morning", afternoon: "Afternoon", evening: "Evening", languages: "Speed by language", languagesX: "Words a minute; characters for Chinese, Japanese and Korean.",
	streakNow: "{n} day now|{n} days now", streakX: "longest {longest}. {days} read in {month}.",
	perDay: "On a day with reading", averageTime: "Average length", longestTime: "Longest", bounces: "Opened and left within seconds",
	reading: "In progress", nBooks: "{n} book|{n} books", switches: "{n} switch between books {period}|{n} switches between books {period}", started: "Started", finished: "Finished", left: "about {time} left",
	stopped: "Stopped", stoppedX: "Not opened for 30 days.", ago: "at {at} · {n} day ago|at {at} · {n} days ago", inDays: "in {n} day · {time}|in {n} days · {time}", noneReading: "No book in progress.", noneFinished: "No book finished {period}.", show: "Show {n} more|Show {n} more",
	marks: "Marks and lookups", highlights: "Highlights", notes: "Notes", marksPer: "Highlights and notes per 1,000 words", bookmarks: "Bookmarks", searches: "Searches", lookups: "Lookups", hard: "How hard it was", lookupsPer: "Lookups per 1,000 words", backPer: "Going back per 1,000 words", skims: "Skimmed pages",
	unread: "Not started yet", ofLibrary: "of {n} in the library", added: "Added", length: "Average length", nPages: "{n} page|{n} pages", nWords: "{n} word|{n} words", ofFinished: "of finished books", ofBoth: "of finished books, {n} of stopped ones", ofStopped: "of stopped books",
	genre: "By genre", author: "By author", language: "By language", byLength: "By length", unknown: "Not known", under100: "Under 100 pages", to300: "100 to 300 pages", to600: "300 to 600 pages", over600: "Over 600 pages",
	foot: "Time read {period}. Books are counted from the library on your server.",
}, {
	title: "Thống kê", pages: "Các trang thống kê", overview: "Tổng quan", habits: "Thói quen", books: "Sách", library: "Thư viện",
	period: "Khoảng thời gian", DAY: "Ngày", WEEK: "Tuần", MONTH: "Tháng", YEAR: "Năm", ALL: "Tất cả", device: "Thiết bị", all: "Mọi thiết bị", mine: "Trình duyệt này", only: "Chỉ tính {device}",
	inDAY: "hôm nay", inWEEK: "tuần này", inMONTH: "tháng này", inYEAR: "năm nay", inALL: "từ trước đến nay", lastDAY: "hôm qua", lastWEEK: "tuần trước", lastMONTH: "tháng trước", lastYEAR: "năm ngoái",
	getting: "Đang tải nhật ký đọc…", none: "Chưa có thời gian đọc ở đây", noneX: "Số liệu nằm trên máy chủ, kết nối được là tải về ngay.", newer: "Đang tìm số liệu mới hơn…", old: "Chưa lấy được thời gian đọc mới nhất.", empty: "Chưa có gì để thống kê", emptyX: "Số liệu sẽ có dần khi bạn đọc, ở đây hoặc trên điện thoại.", nothing: "Chưa đọc gì {period}.",
	read: "Đã đọc", average: "trung bình {time} mỗi ngày", words: "Số từ", wpm: "{n} từ mỗi phút", unit: "{n} từ mỗi phút", cpm: "{n} chữ mỗi phút", faster: "{wpm}, nhanh hơn {before} {n}%", slower: "{wpm}, chậm hơn {before} {n}%",
	today: "Hôm nay", ofGoal: "Hôm nay, trên {n} phút", ahead: "Tuần này vượt mục tiêu {time}", behind: "Tuần này còn thiếu {time}", right: "Tuần này vừa đúng mục tiêu", noGoal: "{n} phút, chưa đặt mục tiêu", setGoal: "Đặt mục tiêu", change: "Đổi mục tiêu",
	goal: "mục tiêu: {n} phút", goalIs: "Mục tiêu là {n}.", minutesDay: "Số phút mỗi ngày", zero: "0 là không đặt mục tiêu. Chỉ trình duyệt này đổi theo.", save: "Lưu", asPhone: "Theo điện thoại: {n} phút", asPhone0: "Theo điện thoại: không đặt",
	streak: "Chuỗi ngày đọc", days: "{n} ngày", longest: "dài nhất {n}",
	barsDAY: "7 ngày qua", barsWEEK: "Tuần này", barsMONTH: "Tháng này", barsYEAR: "Năm nay", barsALL: "Tất cả các tháng", by: "Tính theo", minutes: "Phút", pagesRead: "Trang", timeRead: "Thời gian", dayCol: "Ngày", monthCol: "Tháng",
	trend: "Tốc độ, 26 tuần qua", trendX: "Số từ mỗi phút. Chỗ đứt quãng là tuần không đo được tốc độ.", weekOf: "tuần từ {day}", week: "Tuần", speed: "Từ mỗi phút",
	more: "Số liệu khác", listened: "Đã nghe", sessions: "Số lần ngồi đọc", looking: "Nhìn vào trang, theo chế độ mắt trên điện thoại", characters: "Chữ mỗi phút", devices: "Thiết bị", devicesX: "Cả đọc và nghe. Mỗi thiết bị chỉ ghi nhật ký của riêng nó nên không bị tính trùng.",
	year: "Năm nay", finishedYear: "Đã đọc xong {n} cuốn.", pace: "Với đà này, đến hết năm sẽ được {n} cuốn.",
	when: "Bạn đọc khi nào", whenX: "Đọc nhiều nhất: {day}, từ {from} đến {to}.", at: "{day}, từ {from} đến {to}", best: "Giờ đọc tốt nhất: từ {from} đến {to}", bestX: "với {n} từ mỗi phút.", hourCol: "Giờ",
	through: "Tốc độ trong một lần đọc", throughX: "Số từ mỗi phút, theo từng 10 phút.", span: "phút {from} đến {to}", min: "{n} phút", parts: "Tốc độ theo buổi", perMinute: "Số từ mỗi phút.", night: "Đêm", morning: "Sáng", afternoon: "Chiều", evening: "Tối", languages: "Tốc độ theo ngôn ngữ", languagesX: "Số từ mỗi phút; với tiếng Trung, Nhật, Hàn là số chữ.",
	streakNow: "Đang được {n} ngày", streakX: "dài nhất {longest}. Đã đọc {days} trong {month}.",
	perDay: "Mỗi ngày có đọc", averageTime: "Thời gian trung bình", longestTime: "Lần lâu nhất", bounces: "Mở ra rồi đóng ngay",
	reading: "Đang đọc", nBooks: "{n} cuốn", switches: "đổi qua lại giữa các cuốn {n} lần {period}", started: "Bắt đầu đọc", finished: "Đọc xong", left: "còn khoảng {time}",
	stopped: "Bỏ dở", stoppedX: "Không mở trong 30 ngày.", ago: "dừng ở {at} · {n} ngày trước", inDays: "trong {n} ngày · {time}", noneReading: "Không có cuốn nào đang đọc.", noneFinished: "Chưa đọc xong cuốn nào {period}.", show: "Xem thêm {n} cuốn",
	marks: "Đánh dấu và tra cứu", highlights: "Đoạn đánh dấu", notes: "Ghi chú", marksPer: "Đánh dấu và ghi chú trên 1.000 từ", bookmarks: "Dấu trang", searches: "Lần tìm kiếm", lookups: "Lần tra từ", hard: "Độ khó", lookupsPer: "Lần tra từ trên 1.000 từ", backPer: "Lần quay lại trên 1.000 từ", skims: "Trang đọc lướt",
	unread: "Chưa đọc", ofLibrary: "trên {n} cuốn trong thư viện", added: "Mới thêm", length: "Độ dài trung bình", nPages: "{n} trang", nWords: "{n} từ", ofFinished: "của sách đọc xong", ofBoth: "của sách đọc xong, sách bỏ dở là {n}", ofStopped: "của sách bỏ dở",
	genre: "Theo thể loại", author: "Theo tác giả", language: "Theo ngôn ngữ", byLength: "Theo độ dài", unknown: "Không rõ", under100: "Dưới 100 trang", to300: "100 đến 300 trang", to600: "300 đến 600 trang", over600: "Trên 600 trang",
	foot: "Thời gian đọc {period}. Sách được đếm theo thư viện trên máy chủ của bạn.",
})

const PAGES = ["overview", "habits", "books", "library"] as const, PERIODS: Period[] = ["DAY", "WEEK", "MONTH", "YEAR", "ALL"]
/** What was chosen last, until the app is closed. */
let chosen: { period: Period, device: string } = { period: "WEEK", device: "" }

interface Shown { r: Report, period: Period, goal: number, phoneGoal: number, mine: string, books: Map<string, Book> }
const inPeriod = (p: Period) => t(`in${p}`)

export function Statistics() {
	const { query } = useRoute(), page = PAGES.find(p => p === query.get("page")) ?? PAGES[0], [{ period, device }, setChoice] = useState(chosen), now = useData()
	const { report, goal, phoneGoal, mine, busy, problem } = useReport(period, device), waits = busy || !now.profile && now.syncing
	useAging() // past midnight it is another day
	const shown = report && !(report.empty && waits) && { r: report, period, goal, phoneGoal, mine, books: new Map(now.books.map(b => [b.key, b])) }
	const choose = (c: Partial<typeof chosen>) => setChoice(chosen = { period, device, ...c }), names = report ? namesOf(report.devices, mine) : []
	const lost = !!device && !!report && !waits && !report.devices.some(d => d.id === device) // of another profile, or its logs are gone
	useEffect(() => {
		if (lost)
			choose({ device: "" })
	}, [lost])
	return <Shell title={t("title")} tools={<div className="stats-tools">
		<Segments label={t("period")} value={period} options={PERIODS.map(value => ({ value, label: t(value) }))} onChange={v => choose({ period: v })} />
		{(names.length > 1 || device) && <Choice label={t("device")} icon={MonitorSmartphone} value={names.some(([id]) => id === device) ? device : ""} options={[["", t("all")], ...names]} onChange={v => choose({ device: v })} />}
	</div>}>
		<div className="tabs">
			<nav aria-label={t("pages")}>{PAGES.map(p => <Link key={p} to={p === PAGES[0] ? "/stats" : "/stats?page=" + p} aria-current={p === page ? "page" : undefined}>{t(p)}</Link>)}</nav>
			<span className="hint" role="status">{busy && shown && t("newer")}</span>
		</div>
		{problem && !now.problem && <Banner problem={problem} words={[t("old"), problemWords(problem)[0]]} busy={busy} onRetry={retry} />}
		{shown && device && !lost && <p className="hint of-device">{t("only", { device: names.find(([id]) => id === device)?.[1] ?? "" })}</p>}
		{!shown || shown.r.empty ? waits || !report && !problem ? <div className="stats-wait" role="status"><p>{t("getting")}</p><Bar label={t("getting")} /></div>
			: <Empty title={t(problem ? "none" : "empty")}><p>{t(problem ? "noneX" : "emptyX")}</p></Empty>
			: page === "habits" ? <Habits {...shown} /> : page === "books" ? <Books {...shown} /> : page === "library" ? <Library {...shown} /> : <Overview {...shown} all={!device} />}
	</Shell>
}

/** The devices with their names; two of one name can be told apart. */
export function namesOf(devices: Report["devices"], mine: string): [id: string, name: string][] {
	const names = devices.map(d => d.id === mine ? t("mine") : d.name || d.id)
	return devices.map((d, i) => [d.id, names.indexOf(names[i]) === names.lastIndexOf(names[i]) ? names[i] : `${names[i]} (${d.id.slice(0, 4)})`])
}

const Tile = ({ name, value, children }: { name: string, value: string, children?: ReactNode }) => <div className="tile"><span>{name}</span><b>{value}</b><span>{children}</span></div>
const Facts = ({ rows }: { rows: [string, string | number | false | undefined][] }) => <dl className="facts">{rows.map(([name, value]) => value !== false && value !== undefined && <div key={name}><dt>{name}</dt><dd>{typeof value === "number" ? number(value) : value}</dd></div>)}</dl>

/** "232 a minute, 4% faster than last week" */
function speedWords({ wpm, cpm, wpmBefore }: Report, period: Period) {
	if (!wpm)
		return cpm ? t("cpm", { n: cpm }) : ""
	const by = wpmBefore && period !== "ALL" ? Math.round(Math.abs(wpm - wpmBefore) * 100 / wpmBefore) : 0, said = t("wpm", { n: wpm })
	return by ? t(wpm > wpmBefore ? "faster" : "slower", { wpm: said, n: by, before: t(`last${period as Exclude<Period, "ALL">}`) }) : said
}

function Overview({ r, period, goal, phoneGoal, mine, all }: Shown & { all: boolean }) {
	const elapsed = Math.min(r.to, r.day) - Math.max(r.from, r.first) + 1, known = r.weeks.wpm.filter(n => n > 0), names = new Map(namesOf(r.devices, mine)), week = (i: number) => day(r.weeks.first + 7 * i)
	return <>
		<div className="tiles">
			<Tile name={t("read")} value={duration(r.read)}>{elapsed > 1 && t("average", { time: duration(r.read / elapsed) })}</Tile>
			<Tile name={t("words")} value={number(r.words)}>{speedWords(r, period)}</Tile>
			<Goal {...{ r, goal, phoneGoal }} />
			<Tile name={t("streak")} value={t("days", { n: r.streak.now })}>{t("longest", { n: r.streak.longest })}</Tile>
		</div>
		<div className="columns">
			<div>
				<Bars {...{ r, period, goal }} />
				{known.length > 1 && <Card title={t("trend")} sub={t("trendX")} table={() => ({ head: [t("week"), t("speed")], rows: r.weeks.wpm.map((n, i) => [week(i), n || "–"]) })}>
					<Line label={`${t("trend")}. ${t("trendX")}`} values={r.weeks.wpm} name={i => t("weekOf", { day: week(i) })} unit={n => t("unit", { n })} ends={[week(0), week(r.weeks.wpm.length - 1)]} />
				</Card>}
			</div>
			<div>
				<Card title={t("more")}><Facts rows={[[t("listened"), duration(r.listened)], [t("pagesRead"), Math.round(r.pages)], [t("sessions"), r.sessions], [t("characters"), r.wpm > 0 && r.cpm > 0 && r.cpm], [t("looking"), r.looking >= 0 && share(r.looking)]]} /></Card>
				{all && r.devices.length > 1 && r.devices.some(d => d.ms > 0) && <Card title={t("devices")} sub={t("devicesX")}><Rows rows={r.devices.filter(d => d.ms > 0).sort((a, b) => b.ms - a.ms).map(d => ({ name: names.get(d.id)!, value: d.ms, text: duration(d.ms) }))} /></Card>}
				<Card title={t("year")}><p>{t("finishedYear", { n: r.finishedThisYear })}{r.projected > r.finishedThisYear && <b> {t("pace", { n: r.projected })}</b>}</p></Card>
			</div>
		</div>
	</>
}

function Goal({ r, goal, phoneGoal }: Pick<Shown, "r" | "goal" | "phoneGoal">) {
	const id = useId(), [asks, setAsks] = useState(false), own = useSettings().goal >= 0, asked = useRef(false), button = useRef<HTMLButtonElement>(null), set = (n: number) => {
		setSettings({ goal: n })
		setAsks(false)
	}
	useEffect(() => { // the form is gone, and the focus with it
		if (asked.current && !asks)
			button.current?.focus()
		asked.current = asks
	}, [asks])
	const save = (e: FormEvent<HTMLFormElement>) => {
		e.preventDefault()
		set(Math.min(24 * 60, Math.max(0, Math.round(Number(new FormData(e.currentTarget).get("goal"))) || 0)))
	}
	if (asks)
		return <form className="tile goal-form" onSubmit={save} onKeyDown={e => e.key === "Escape" && setAsks(false)}>
			<div className="field"><label htmlFor={id}>{t("minutesDay")}</label><input id={id} name="goal" type="number" inputMode="numeric" min={0} max={24 * 60} defaultValue={goal} aria-describedby={id + "x"} autoFocus onFocus={e => e.target.select()} /><small id={id + "x"}>{t("zero")}</small></div>
			<div className="buttons"><Button kind="solid" type="submit">{t("save")}</Button>{own && <Button onClick={() => set(-1)}>{phoneGoal ? t("asPhone", { n: phoneGoal }) : t("asPhone0")}</Button>}</div>
		</form>
	return <div className="tile goal">
		<Ring part={goal ? r.today / goal : 0}>{number(r.today)}</Ring>
		<div>
			<span>{goal ? <><span className="sr">{r.today} </span>{t("ofGoal", { n: goal })}</> : t("today")}</span>
			<span>{!goal ? t("noGoal", { n: r.today }) : r.ahead ? t(r.ahead > 0 ? "ahead" : "behind", { time: duration(Math.abs(r.ahead) * 60_000) }) : t("right")}</span>
			<button type="button" className="link" ref={button} onClick={() => setAsks(true)}>{t(goal ? "change" : "setGoal")}</button>
		</div>
	</div>
}

/** What each day of the period holds, or each month. */
function Bars({ r: { bars, day: today }, period, goal }: Pick<Shown, "r" | "period" | "goal">) {
	const [by, setBy] = useState<"ms" | "words" | "pages">("ms"), n = bars.ms.length, at = bars.months ? months(bars.first, n) : bars.ms.map((_, i) => bars.first + i)
	const name = (d: number, i: number) => bars.months ? n <= 12 ? month(d) : isJanuary(d) || !i && !at.slice(1, 1 + Math.ceil(n / 8)).some(isJanuary) ? day(d, { year: "numeric" }) : "" : n <= 7 ? d === today ? t("today") : weekday(d) : (i + 1) % 5 && i ? "" : String(i + 1)
	const full = (d: number) => bars.months ? day(d, { month: "long", year: "numeric" }) : day(d, { weekday: "long", day: "numeric", month: "short" })
	const is = (d: number, i: number) => bars.months ? d <= today && (at[i + 1] ?? Infinity) > today : d === today
	const columns = at.map((d, i): Column => {
		const value = by === "pages" ? Math.round(bars.pages[i]) : bars[by][i]
		return { name: name(d, i), full: full(d), value, now: is(d, i), text: by === "ms" ? duration(value) : by === "words" ? t("nWords", { n: value }) : t("nPages", { n: value }), brief: by === "ms" ? brief(value, bars.months) : compact(value) }
	})
	const line = by === "ms" && goal > 0 && !bars.months ? goal * 60_000 : undefined, title = t(`bars${period}`)
	return <Card title={title} table={() => ({ head: [t(bars.months ? "monthCol" : "dayCol"), t("timeRead"), t("words"), t("pagesRead")], rows: at.map((d, i) => [full(d), duration(bars.ms[i]), number(bars.words[i]), number(Math.round(bars.pages[i]))]) })}>
		<div className="by"><div className="chips" role="group" aria-label={t("by")}>{([["ms", t("minutes")], ["words", t("words")], ["pages", t("pagesRead")]] as const).map(([v, words]) => <button key={v} type="button" aria-pressed={v === by} onClick={() => setBy(v)}>{words}</button>)}</div>{line && <span aria-hidden><i className="goal-line" />{t("goal", { n: goal })}</span>}</div>
		<Columns label={[title, line && t("goalIs", { n: goal })].filter(Boolean).join(". ")} columns={columns} goal={line} />
	</Card>
}

function Habits({ r, period }: Shown) {
	const { streak, heat } = r, cells = heat.flat(), most = Math.max(...cells), peak = cells.indexOf(most), read = new Set(streak.days.filter(d => streak.first + d - 1 <= streak.last)), days = weekdays("long")
	const at = (h: number) => ({ from: hour(h), to: hour(h + 1) }), parts = ([["night", 0], ["morning", 1], ["afternoon", 2], ["evening", 3]] as const).filter(([, i]) => r.parts[i] > 0), full = Array.from({ length: 24 }, (_, h) => h).filter(h => heat.some(row => row[h] > 0))
	return <div className="columns">
		<div>
			<Card title={t("when")} table={most > 0 ? () => ({ head: [t("hourCol"), ...weekdays()], rows: full.map(h => [hour(h), ...heat.map(row => row[h] > 0 ? duration(row[h]) : "")]) }) : undefined}>
				{most > 0 ? <Heat label={`${t("when")}. ${t("whenX", { day: days[Math.floor(peak / 24)], ...at(peak % 24) })}`} cells={heat} days={weekdays()} names={hour} told={(d, h) => [duration(heat[d][h]), t("at", { day: days[d], ...at(h) })]} /> : <p className="hint">{t("nothing", { period: inPeriod(period) })}</p>}
				{r.best >= 0 && <p><b>{t("best", at(r.best))}</b>, {t("bestX", { n: r.bestWpm })}</p>}
			</Card>
			{r.through.filter(n => n > 0).length > 1 && <Card title={t("through")} sub={t("throughX")} table={() => ({ head: [t("minutes"), t("speed")], rows: r.through.map((n, i) => [t("span", { from: i * 10, to: i * 10 + 10 }), n || "–"]) })}>
				<Line label={`${t("through")}. ${t("throughX")}`} values={r.through} name={i => t("span", { from: i * 10, to: i * 10 + 10 })} unit={n => t("unit", { n })} ends={[t("min", { n: 0 }), t("min", { n: r.through.length * 10 })]} />
			</Card>}
			{parts.length > 0 && <Card title={t("parts")} sub={t("perMinute")}><Rows rows={parts.map(([name, i]) => ({ name: t(name), value: r.parts[i], text: number(r.parts[i]) }))} /></Card>}
		</div>
		<div>
			<Card title={t("streak")}>
				<p><b>{t("streakNow", { n: streak.now })}</b>, {t("streakX", { longest: streak.longest, days: t("days", { n: read.size }), month: monthName(streak.first) })}</p>
				<Calendar label={`${monthName(streak.first)}: ${[...read].join(", ")}`} before={(streak.first + 3) % 7} count={streak.last - streak.first + 1} read={read} today={r.day - streak.first + 1} days={weekdays()} />
			</Card>
			<Card title={t("sessions")}><Facts rows={[[t("perDay"), decimal(r.perDay)], [t("averageTime"), duration(r.average)], [t("longestTime"), duration(r.longest)], [t("bounces"), r.bounces]]} /></Card>
			{r.languages.length > 1 && <Card title={t("languages")} sub={t("languagesX")}><Rows rows={r.languages.map(([code, wpm]) => ({ name: languageOf(code || "?"), value: wpm, text: number(wpm) }))} /></Card>}
		</div>
	</div>
}

const languageOf = (code: string) => {
	const name = code === "?" ? t("unknown") : languageName(code)
	return name[0].toUpperCase() + name.slice(1)
}

function Books({ r, period, books }: Shown) {
	const during = { period: inPeriod(period) }
	return <>
		<div className="tiles">
			<Tile name={t("reading")} value={t("nBooks", { n: r.reading.length })}>{t("switches", { n: r.switches, ...during })}</Tile>
			<Tile name={t("started")} value={number(r.starts)}>{during.period}</Tile>
			<Tile name={t("finished")} value={number(r.finishes)}>{during.period}</Tile>
		</div>
		<div className="columns">
			<div>
				<List title={t("reading")} none={t("noneReading")} books={books} rows={r.reading.map(b => ({ ...b, said: [percent(b.progress), duration(b.ms), b.left > 0 && t("left", { time: duration(b.left * 60_000) })] }))} />
				{r.stopped.length > 0 && <List title={t("stopped")} sub={t("stoppedX")} books={books} rows={r.stopped.map(({ progress, ...b }) => ({ ...b, said: [t("ago", { at: percent(progress), n: b.ago })] }))} />}
			</div>
			<div>
				<List title={t("finished")} none={t("noneFinished", during)} books={books} rows={r.finished.map(b => ({ ...b, said: [t("inDays", { n: b.days, time: duration(b.ms) })] }))} />
				<Card title={t("marks")}><Facts rows={[[t("highlights"), r.highlights], [t("notes"), r.notes], [t("marksPer"), decimal(r.marksPer)], [t("bookmarks"), r.bookmarks], [t("searches"), r.searches], [t("lookups"), r.lookups]]} /></Card>
				<Card title={t("hard")}><Facts rows={[[t("lookupsPer"), decimal(r.lookupsPer)], [t("backPer"), decimal(r.backPer)], [t("skims"), r.skims]]} /></Card>
			</div>
		</div>
	</>
}

interface Row { key: string, title: string, progress?: number, said: (string | false)[] }
/** Books in a box; one that is in the library leads to what is told about it there. */
function List({ title, sub, none, books, rows }: { title: string, sub?: string, none?: string, books: Map<string, Book>, rows: Row[] }) {
	const { shown, list, more } = useFive(rows)
	return <Card title={title} sub={sub}>
		{rows.length ? <ul className="read-books" ref={list}>{shown.map((r, i) => {
			const book = books.get(r.key), name = book?.title ?? r.title
			const row = <><Cover book={book ?? { key: r.key, title: name, cover: false }} small /><span className="names"><b lang={langOf(name)}>{name}</b><span>{r.said.filter(Boolean).join(" · ")}</span>{r.progress != null && <span className="done"><i style={{ width: r.progress * 100 + "%" }} /></span>}</span></>
			return <li key={i}>{book ? <Link to={panelPath(r.key)}>{row}</Link> : <div>{row}</div>}</li>
		})}</ul> : <p className="hint">{none}</p>}
		{shown.length < rows.length && <Button onClick={more}>{t("show", { n: rows.length - shown.length })}</Button>}
	</Card>
}

/** The phone's names for how long a book is. */
const LENGTHS = { "< 100": "under100", "100-300": "to300", "300-600": "to600", "600+": "over600", "?": "unknown" } as const

function Library({ r, period, books }: Shown) {
	const { library: l } = r, during = { period: inPeriod(period) }, orUnknown = (name: string) => name === "?" ? t("unknown") : name, bands = Object.keys(LENGTHS)
	const card = (title: string, parts: Part[], name = orUnknown) => parts.length > 0 && <Card title={title}><Rows rows={parts.slice(0, 8).map(([n, ms]) => ({ name: name(n), lang: langOf(n), value: ms, text: duration(ms) }))} /></Card>
	const pages = l.finishedPages || l.stoppedPages
	return <>
		<div className="tiles">
			<Tile name={t("unread")} value={t("nBooks", { n: l.unread })}>{t("ofLibrary", { n: books.size })}</Tile>
			<Tile name={t("added")} value={number(l.added)}>{during.period}</Tile>
			<Tile name={t("finished")} value={number(r.finishes)}>{during.period}</Tile>
			{pages > 0 && <Tile name={t("length")} value={t("nPages", { n: pages })}>{!l.finishedPages ? t("ofStopped") : l.stoppedPages ? t("ofBoth", { n: l.stoppedPages }) : t("ofFinished")}</Tile>}
		</div>
		{l.genre.length > 0 ? <div className="columns">
			<div>{card(t("genre"), l.genre)}{card(t("language"), l.language, languageOf)}</div>
			<div>{card(t("author"), l.author)}{card(t("byLength"), l.length.toSorted(([a], [b]) => bands.indexOf(a) - bands.indexOf(b)), n => t(LENGTHS[n as keyof typeof LENGTHS]))}</div>
		</div> : <p className="hint">{t("nothing", during)}</p>}
		<p className="hint">{t("foot", during)}</p>
	</>
}
