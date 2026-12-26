// The phone's statistics as the web app asks them: the rules of F-007 on made-up logs, and what goes in and out of the
// Java part. The phone tests the rules themselves (app/src/test/java/com/foobnix/stats).
import { afterEach, beforeEach, expect, test, vi } from "vitest"
import type { Ask, LibBook, Report } from "../src/stats/report"

const DAY = 86_400_000, HOUR = 3_600_000, MIN = 60_000
const of = (...date: [number, number, number]) => Date.UTC(date[0], date[1] - 1, date[2]) / DAY
/** Monday, 12 October 2026, eight in the morning. */
const MONDAY = of(2026, 10, 12), T0 = MONDAY * DAY + 8 * HOUR

type Event = Record<string, unknown>
const open = (ts: number, b: string, more: Event = {}) => ({ ts, tz: 0, e: "open", b, title: "Title " + b, lang: "en", ext: "epub", pgs: 100, p: 0, ...more })
const page = (ts: number, b: string, pg: number, w: number, raw: number, more: Event = {}) => ({ ts, tz: 0, e: "page", b, pgs: 100, pg, w, raw, m: "read", ch: pg <= 50 ? "One" : "Two", ...more })
const name = (id: string, name: string) => ({ ts: 1, tz: 0, e: "dev", id, name })
const log = (...events: Event[]) => events.map(e => JSON.stringify(e) + "\n").join("")
/** A page of two minutes and 250 words at eight on each of these days. */
const readOn = (...days: number[]) => log(...days.flatMap(d => [open(d * DAY + 8 * HOUR, "b.epub"), page(d * DAY + 8 * HOUR + 2 * MIN, "b.epub", 10, 250, 2 * MIN)]))

let stats: typeof import("../src/stats/report"), java: typeof import("../src/core/stats.js")
/** Speeds are kept by fives. */
const near = (wpm: number) => expect.closeTo(wpm, -0.7)
const feed = (logs: Record<string, string>, cleared = 0) => stats.feed({ devices: new Map(Object.entries(logs)), cleared })
const ask = (change: Partial<Ask> = {}) => stats.report({ period: "WEEK", device: "", goal: 0, library: [], ...change })
const at = (ts: number, ahead = 0) => {
	vi.setSystemTime(ts)
	vi.spyOn(Date.prototype, "getTimezoneOffset").mockReturnValue(-ahead)
}
beforeEach(async () => {
	vi.resetModules()
	java = await import("../src/core/stats.js")
	stats = await import("../src/stats/report")
	java.start(0)
	vi.useFakeTimers({ toFake: ["Date"] })
	at(T0 + HOUR)
})
afterEach(() => {
	vi.useRealTimers()
	vi.restoreAllMocks()
})

test("counts days as the calendar does", () => {
	const wrong = []
	for (let day = -30_000; day < 60_000; day += 17) {
		const d = new Date(day * DAY), y = d.getUTCFullYear(), m = d.getUTCMonth()
		if (java.calendar(day).join() !== [y, m + 1, d.getUTCDate(), day, day - (d.getUTCDay() + 6) % 7, of(y, m + 1, 1), of(y, m + 2, 1) - 1, of(y, 1, 1), of(y, 12, 31)].join())
			wrong.push(day)
	}
	expect(wrong).toEqual([])
})

test("a page read counts with its time, words and speed, and one left open only for a while", () => {
	feed({ a: log(open(T0, "b.epub"), page(T0 + MIN, "b.epub", 1, 250, MIN), page(T0 + 21 * MIN, "b.epub", 2, 250, 20 * MIN), { ts: T0 + 21 * MIN, tz: 0, e: "close", b: "b.epub" }) })
	expect(ask({ period: "DAY" })).toMatchObject({ empty: false, from: MONDAY, to: MONDAY, day: MONDAY, read: 6 * MIN, words: 500, pages: 2, wpm: near(250), listened: 0, bounces: 0, today: 6 })
})

test("nothing was read yet", () => {
	expect(ask()).toMatchObject({ empty: true, read: 0, devices: [], reading: [], library: { genre: [] } })
	expect(stats.book("b.epub")).toBeUndefined()
	feed({ a: log(name("a", "Pixel 8")) })
	expect(ask()).toMatchObject({ empty: true, devices: [{ id: "a", name: "Pixel 8", ms: 0 }] })
})

test("each period has its days, and its bars", () => {
	at(of(2026, 10, 14) * DAY + 9 * HOUR)
	feed({ a: readOn(of(2026, 9, 30), MONDAY + 1) })
	const shown = (r: Report) => [r.from, r.to, r.bars.months, r.bars.ms.length, r.bars.first, r.bars.ms.findIndex(n => n > 0)]
	expect((["DAY", "WEEK", "MONTH", "YEAR", "ALL"] as const).map(period => shown(ask({ period })))).toEqual([
		[MONDAY + 2, MONDAY + 2, false, 7, MONDAY - 4, 5],
		[MONDAY, MONDAY + 6, false, 7, MONDAY, 1],
		[of(2026, 10, 1), of(2026, 10, 31), false, 31, of(2026, 10, 1), 12],
		[of(2026, 1, 1), of(2026, 12, 31), true, 12, of(2026, 1, 1), 8],
		[of(2026, 9, 30), MONDAY + 2, true, 2, of(2026, 9, 1), 0],
	])
	const { weeks } = ask()
	expect([weeks.first, weeks.wpm.length, weeks.wpm.slice(-3)]).toEqual([MONDAY - 25 * 7, 26, [near(125), 0, near(125)]])
})

test("the streak goes on until today is over, and the goal is of the days so far", () => {
	at((MONDAY + 3) * DAY + 9 * HOUR)
	feed({ a: readOn(MONDAY - 2, MONDAY, MONDAY + 1, MONDAY + 2) })
	expect(ask({ goal: 1 })).toMatchObject({ streak: { now: 3, longest: 3, first: of(2026, 10, 1), last: of(2026, 10, 31), days: [10, 12, 13, 14] }, today: 0, ahead: 2 })
	expect(ask().ahead).toBe(0)
})

test("the hours are those of the reader's clock where they read, and the day is that of this computer", () => {
	at(MONDAY * DAY + 18 * HOUR, 420) // one in the morning of Tuesday in Hanoi
	feed({ a: log(open(T0 + 9 * HOUR, "b.epub", { tz: 420 }), page(T0 + 9 * HOUR + 2 * MIN, "b.epub", 10, 250, 2 * MIN, { tz: 420 })) })
	const { heat, day, streak, bars } = ask()
	expect([day, streak.now, bars.ms[1], heat.length, heat.every(h => h.length === 24), heat[1][0]]).toEqual([MONDAY + 1, 1, 2 * MIN, 7, true, 2 * MIN])
})

test("what is new at the end of the logs is added, and anything else has them read again", () => {
	const [first, second, third] = [readOn(MONDAY - 1), readOn(MONDAY), log(name("b", "Tab"), open(T0, "c.epub"), page(T0 + MIN, "c.epub", 1, 100, MIN))], fed = vi.spyOn(java, "feed"), started = vi.spyOn(java, "start")
	const read = () => ask({ period: "ALL" }).read / MIN
	feed({ a: first })
	expect(read()).toBe(2)
	feed({ a: first + second, b: third })
	expect(read()).toBe(5)
	feed({ a: first + second, b: third })
	expect([read(), started.mock.calls.length]).toEqual([5, 1])
	expect(fed.mock.calls).toEqual([["a", first], ["a", second], ["b", third]])
	feed({ a: second, b: third })
	expect([read(), started.mock.calls.length]).toEqual([3, 2])
	feed({ b: third })
	expect([read(), started.mock.calls.length, ask().devices.map(d => d.name)]).toEqual([1, 3, ["Tab"]])
	feed({ b: third }, T0 + 1)
	expect([read(), started.mock.calls.length]).toEqual([1, 4])
	feed({ b: third }, T0 + HOUR)
	expect([ask({ period: "ALL" }).empty, ask().devices.map(d => d.name)]).toEqual([true, ["Tab"]])
})

test("a damaged line is left out", () => {
	feed({ a: readOn(MONDAY) + "{\"ts\":17\n\n\ufffd\nnull\n[]\n{\"e\":\"later\",\"ts\":5}\n" + readOn(MONDAY).replaceAll("\n", "\r\n") })
	expect(ask().read).toBe(4 * MIN)
})

test("two devices add up, and each can be asked for", () => {
	feed({ a: log(name("a", "Pixel 8")) + readOn(MONDAY), b: log(name("b", "Web"), open(T0, "c.epub"), page(T0 + MIN, "c.epub", 1, 100, MIN)) })
	expect(ask()).toMatchObject({ read: 3 * MIN, devices: [{ id: "a", name: "Pixel 8", ms: 2 * MIN }, { id: "b", name: "Web", ms: MIN }] })
	expect([ask({ device: "b" }).read, ask({ device: "a" }).read, ask({ device: "gone" })]).toMatchObject([MIN, 2 * MIN, { empty: true }])
})

test("a book tells its time, its speed, its chapters and when it will be read", () => {
	const pages = Array.from({ length: 12 }, (_, i) => page(T0 + (i + 1) * 2 * MIN, "b.epub", 43 + i, i < 8 ? 500 : 250, i === 11 ? 1000 : 2 * MIN))
	feed({ a: log(open(T0, "b.epub"), ...pages, { ts: T0 + 25 * MIN, tz: 0, e: "hl", b: "b.epub" }, { ts: T0 + 25 * MIN, tz: 0, e: "close", b: "b.epub" }) })
	const b = stats.book("b.epub")!
	expect(b).toMatchObject({ ms: 22 * MIN + 1000, days: 1, opens: 1, sessions: 1, cjk: false, highlights: 1, notes: 0, looking: -1, finishes: 0, skimmed: expect.closeTo(1 / 12, 3) })
	expect(b.chapters.map(c => [c.title, c.ms, c.slow])).toEqual([["One", 16 * MIN, false], ["Two", 6 * MIN + 1000, true]])
	expect([b.wpm, b.left > 0, b.until >= MONDAY]).toEqual([near(250), true, true])
	expect(stats.book("other.epub")).toBeUndefined()
	feed({ a: log(open(T0, "b.epub"), page(T0 + MIN / 2, "b.epub", 1, 100, MIN / 2)) })
	expect(stats.book("b.epub")).toBeUndefined() // less than a minute says nothing
})

test("the library is counted from what the app knows of the books, whatever their names", () => {
	const odd = `"Thơ" \\ 'n' <b>.epub`, library: LibBook[] = [["b.epub", "Ann", "Essays", "en", 250, T0, 0.1], ["c.epub", "Bob", "Novel", "en", 700, T0 - 400 * DAY, 0], [odd, "Nguyễn Du 你好 📚", "", "vi", 0, T0, 0.5]]
	feed({ a: readOn(MONDAY) + log(open(T0 + HOUR, odd, { lang: "vi", pgs: 0 }), page(T0 + HOUR + MIN, odd, 1, 100, MIN)) })
	expect(ask({ library }).library).toMatchObject({ unread: 1, added: 2, genre: [["Essays", 2 * MIN], ["?", MIN]], author: [["Ann", 2 * MIN], ["Nguyễn Du 你好 📚", MIN]], language: [["en", 2 * MIN], ["vi", MIN]] })
	expect(ask({ library }).reading.map(b => [b.key, b.title]).sort()).toEqual([[odd, "Title " + odd], ["b.epub", "Title b.epub"]].sort())
})

test("a Chinese book is measured in characters, beside other such books and not beside those with words", () => {
	const pages = (b: string, from: number, w: number, lang: string) => [open(from, b, { lang }), ...Array.from({ length: 25 }, (_, i) => page(from + (i + 1) * MIN, b, i + 1, w, MIN))]
	feed({ a: log(...pages("en.epub", T0 - 5 * HOUR, 250, "en"), ...pages("zh.epub", T0 - 3 * HOUR, 450, "zh"), ...pages("ja.epub", T0 - 2 * HOUR, 450, "ja")) })
	expect(stats.book("zh.epub")).toMatchObject({ cjk: true, wpm: near(450), usual: near(450) })
	expect(stats.book("en.epub")).toMatchObject({ cjk: false, wpm: near(250), usual: near(250) })
})

test("a book read on two devices is one book: begun once, finished once, and its rest is not mixed from two screens", () => {
	const phone = Array.from({ length: 48 }, (_, i) => page(T0 - 40 * DAY + (i + 1) * MIN, "b.epub", i + 1, 80, MIN / 3))
	feed({ a: log(open(T0 - 40 * DAY, "b.epub"), ...phone), b: log(open(T0, "b.epub", { pgs: 25 }), page(T0 + MIN, "b.epub", 8, 320, MIN, { pgs: 25 })) })
	expect(ask({ period: "MONTH" })).toMatchObject({ starts: 0, first: MONDAY - 40 })
	expect(ask({ period: "ALL" })).toMatchObject({ starts: 1, reading: [{ key: "b.epub", left: 23 }] }) // 17 pages of 320 words, at 240 a minute
	feed({ a: log(open(T0 - 40 * DAY, "b.epub"), ...phone, page(T0 + HOUR / 4, "b.epub", 100, 80, MIN)), b: log(open(T0 + HOUR / 2, "b.epub"), page(T0 + HOUR / 2 + MIN, "b.epub", 100, 320, MIN)) })
	expect(ask({ period: "ALL" })).toMatchObject({ finishes: 1, finishedThisYear: 1, finished: [{ key: "b.epub" }] })
	expect(stats.book("b.epub")).toMatchObject({ finishes: 1 })
})
