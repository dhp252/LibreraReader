// Times, days and counts as the statistics write them. Days are counted from 1 January 1970.
import { locale, number, strings } from "../i18n"

const t = strings({
	short: "< 1 min", min: "{m} min", hours: "{h} h", hourMin: "{h} h {m} min", mon: "{name}", inMon: "{name}",
}, {
	short: "< 1 phút", min: "{m} phút", hours: "{h} giờ", hourMin: "{h} giờ {m} phút", mon: "T{n}", inMon: "tháng {n}",
})
const MINUTE = 60_000, DAY = 86_400_000

export const minutes = (ms: number) => Math.floor(ms / MINUTE)
/** "< 1 min", "12 min", "4 h 10 min", as on the phone. */
export function duration(ms: number) {
	const all = minutes(ms), h = Math.floor(all / 60), m = all % 60
	return ms <= 0 ? t("min", { m: 0 }) : all < 1 ? t("short") : !h ? t("min", { m }) : m ? t("hourMin", { h, m }) : t("hours", { h })
}
/** Above a bar, where there is little room: "74", and "23 h" for a month. */
export const brief = (ms: number, months: boolean) => months ? ms < 60 * MINUTE ? t("min", { m: minutes(ms) }) : t("hours", { h: Math.round(ms / 60 / MINUTE) }) : number(minutes(ms))
export const compact = (n: number) => n.toLocaleString(locale(), { notation: "compact", maximumFractionDigits: 1 })
export const decimal = (n: number) => n.toLocaleString(locale(), { maximumFractionDigits: 1 })
export const share = (part: number) => Math.round(part * 100) + "%"

/** A day in words, by the parts wanted of it. */
export const day = (n: number, form: Intl.DateTimeFormatOptions = { day: "numeric", month: "short" }) => new Date(n * DAY).toLocaleDateString(locale(), { ...form, timeZone: "UTC" })
/** The same of one to come, with its year when that is another. */
export const dayAhead = (n: number) => day(n, { day: "numeric", month: "short", ...new Date(n * DAY).getUTCFullYear() !== new Date().getFullYear() && { year: "numeric" } })
export const weekday = (n: number, form: "short" | "long" = "short") => day(n, { weekday: form })
/** Monday to Sunday: 5 January 1970 was a Monday. */
export const weekdays = (form: "short" | "long" = "short") => [0, 1, 2, 3, 4, 5, 6].map(i => weekday(4 + i, form))
/** "Mar", and in Vietnamese "T3", as twelve of them stand below a chart. */
export const month = (n: number) => t("mon", { name: day(n, { month: "short" }), n: new Date(n * DAY).getUTCMonth() + 1 })
/** "December", as it stands in a sentence. */
export const monthName = (n: number) => t("inMon", { name: day(n, { month: "long" }), n: new Date(n * DAY).getUTCMonth() + 1 })
export const isJanuary = (n: number) => new Date(n * DAY).getUTCMonth() === 0
/** The first days of so many months. */
export function months(first: number, count: number) {
	const at = new Date(first * DAY)
	return Array.from({ length: count }, (_, i) => Date.UTC(at.getUTCFullYear(), at.getUTCMonth() + i, 1) / DAY)
}
/** "21:00" */
export const hour = (h: number) => String(h % 24).padStart(2, "0") + ":00"
