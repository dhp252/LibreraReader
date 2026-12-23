// Words of the screens, English and Vietnamese, kept next to the component that shows them.
// Changing the language draws the whole app anew (App.tsx), so t() can be called anywhere.
import { lang } from "./state/settings"

/**
 * const t = strings({ left: "{n} page left|{n} pages left" }, { left: "còn {n} trang" })
 * t("left", { n: 3 }). With "|" the part before it is for n = 1.
 */
export function strings<T extends Record<string, string>>(en: T, vi: Record<keyof T, string>) {
	return (key: keyof T, vars: Record<string, string | number> = {}): string => {
		const [one, more = one] = ((lang() === "vi" ? vi : en)[key] as string).split("|")
		return (vars.n === 1 ? one : more).replace(/\{(\w+)\}/g, (_, name: string) => {
			const v = vars[name] ?? ""
			return typeof v === "number" ? number(v) : v
		})
	}
}

const t = strings({
	now: "just now", minutes: "{n} min ago", hours: "{n} h ago", today: "today, {at}", yesterday: "yesterday, {at}",
}, {
	now: "vừa xong", minutes: "{n} phút trước", hours: "{n} giờ trước", today: "hôm nay, {at}", yesterday: "hôm qua, {at}",
})
export const locale = () => lang() === "vi" ? "vi-VN" : "en-GB"

/** Making one is slow, and a long list writes a date in every row. One made before the clock's zone changed keeps the old one. */
const dates: Record<string, Intl.DateTimeFormat> = {}
const date = (form: Intl.DateTimeFormatOptions) => dates[[locale(), new Date().getTimezoneOffset(), Object.keys(form)].join()] ??= new Intl.DateTimeFormat(locale(), form)

/** "2 min ago", "today, 20:14", "19 Dec", "19 Dec 2025". */
export function when(ms: number, now = Date.now()): string {
	const ago = (now - ms) / 60000, d = new Date(ms), n = new Date(now)
	if (ago < 1)
		return t("now")
	if (ago < 60)
		return t("minutes", { n: Math.floor(ago) })
	const days = Math.round((new Date(n).setHours(0, 0, 0, 0) - new Date(d).setHours(0, 0, 0, 0)) / 86400000)
	if (days <= 1)
		return t(days <= 0 ? "today" : "yesterday", { at: clock(ms) })
	return date({ day: "numeric", month: "short", ...(d.getFullYear() !== n.getFullYear() && { year: "numeric" }) }).format(d)
}
/** "20:14" */
export const clock = (ms: number) => date({ hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).format(ms)

/** "1.8 MB" */
export function size(bytes: number): string {
	const units = ["B", "KB", "MB", "GB"]
	let n = bytes, i = 0
	for (; n >= 1000 && i < 3; i++)
		n /= 1000
	return n.toLocaleString(locale(), { maximumFractionDigits: n < 10 && i > 1 ? 1 : 0 }) + " " + units[i]
}
/** "42%"; what was begun is never 0%, as on the phone. */
export const percent = (share: number) => (share > 0 ? Math.max(1, Math.round(share * 100)) : 0) + "%"
export const number = (n: number) => n.toLocaleString(locale())
