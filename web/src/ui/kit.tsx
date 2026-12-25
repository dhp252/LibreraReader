// The shared pieces of the screens. Icons come from lucide-react.
import { Minus, Plus, X, type LucideIcon } from "lucide-react"
import { useEffect, useId, useRef, useState, useSyncExternalStore, type ButtonHTMLAttributes, type ReactNode } from "react"
import { strings } from "../i18n"
import { data } from "../state/data"
import type { Book } from "../types"

const t = strings({ close: "Close", less: "{what}: less", more: "{what}: more" }, { close: "Đóng", less: "{what}: giảm", more: "{what}: tăng" })

export function Button({ kind = "plain", icon: Icon, children, ...rest }: { kind?: "solid" | "plain" | "ghost" | "danger", icon?: LucideIcon } & ButtonHTMLAttributes<HTMLButtonElement>) {
	return <button type="button" {...rest} className={`btn btn-${kind} ${rest.className ?? ""}`}>{Icon && <Icon size={18} aria-hidden />}{children}</button>
}

/** An icon needs its name in words; it shows as a hint too. Give aria-pressed or aria-expanded for a toggle. */
export function IconButton({ label, icon: Icon, ...rest }: { label: string, icon: LucideIcon } & ButtonHTMLAttributes<HTMLButtonElement>) {
	return <button type="button" aria-label={label} title={label} {...rest} className={`icon-btn ${rest.className ?? ""}`}><Icon size={20} strokeWidth={1.75} aria-hidden /></button>
}

export function Segments<T extends string>({ label, value, options, onChange }: { label: string, value: T, options: { value: T, label: string }[], onChange: (v: T) => void }) {
	const box = useRef<HTMLDivElement>(null)
	const move = (by: number) => {
		const i = (options.findIndex(o => o.value === value) + by + options.length) % options.length
		onChange(options[i].value)
		;(box.current?.children[i] as HTMLElement).focus()
	}
	return <div className="segments" role="radiogroup" aria-label={label} ref={box} onKeyDown={e => {
		const by = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key]
		if (by) {
			e.preventDefault()
			e.stopPropagation()
			move(by)
		}
	}}>
		{options.map(o => <button key={o.value} type="button" role="radio" aria-checked={o.value === value} tabIndex={o.value === value ? 0 : -1} onClick={() => onChange(o.value)}>{o.label}</button>)}
	</div>
}

/** At an end its button stays one that can have the focus, or the keys would go to the page behind. */
export function Stepper({ label, value, show = String(value), min, max, step, onChange }: { label: string, value: number, show?: string, min: number, max: number, step: number, onChange: (v: number) => void }) {
	const to = (by: number) => onChange(Math.min(max, Math.max(min, Math.round((value + by) * 100) / 100)))
	return <div className="row"><span>{label}</span><span className="stepper" role="group" aria-label={label}>
		<IconButton icon={Minus} label={t("less", { what: label })} aria-disabled={value <= min} onClick={() => to(-step)} />
		<output aria-live="polite">{show}</output>
		<IconButton icon={Plus} label={t("more", { what: label })} aria-disabled={value >= max} onClick={() => to(step)} />
	</span></div>
}

export function Switch({ label, hint, checked, onChange }: { label: string, hint?: string, checked: boolean, onChange: (v: boolean) => void }) {
	const id = useId()
	return <div className="row"><label htmlFor={id}>{label}{hint && <small style={{ display: "block", color: "var(--muted)", fontSize: 13 }}>{hint}</small>}</label><input id={id} type="checkbox" role="switch" className="switch" checked={checked} onChange={e => onChange(e.target.checked)} /></div>
}

/** share undefined or negative: the end is not known. */
export function Bar({ share, label }: { share?: number, label: string }) {
	const known = share != null && share >= 0
	return <div className="bar" role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={100} aria-valuenow={known ? Math.round(share * 100) : undefined} data-unknown={known ? undefined : ""}><div style={known ? { width: share * 100 + "%" } : undefined} /></div>
}

/** What a sheet covers. */
const BEHIND = ".rail, .screen, .reader-head, .stage, .reader-foot"
function setBehind(covered: string) {
	document.querySelectorAll<HTMLElement>(BEHIND).forEach(e => e.inert = !!covered && e.matches(covered))
	document.documentElement.style.overflow = covered ? "hidden" : "" // the page would scroll under the finger
}

/**
 * Beside the page, or a sheet from below on a narrow screen. Takes the focus when it opens and
 * gives it back when it goes; Escape closes it. "over" hangs from the bar of the open book and
 * "cover" lies over its pages, both without taking room from these.
 */
export function Panel({ title, side = "right", shape, before: start, onClose, children }: { title: string, side?: "left" | "right", shape?: "over" | "cover", before?: ReactNode, onClose: () => void, children: ReactNode }) {
	const box = useRef<HTMLElement>(null), scrim = useRef<HTMLButtonElement>(null), id = useId()
	useEffect(() => {
		const before = document.activeElement as HTMLElement | null
		if (!box.current?.contains(before))
			box.current?.focus({ preventScroll: true })
		// a sheet is all there is to reach; turned sideways it may become a panel beside the page
		const cover = () => setBehind(getComputedStyle(scrim.current!).display !== "none" ? BEHIND : shape === "cover" ? ".stage, .reader-foot" : "")
		cover()
		addEventListener("resize", cover)
		return () => {
			removeEventListener("resize", cover)
			setBehind("")
			if (before?.isConnected)
				before.focus({ preventScroll: true })
		}
	}, [])
	return <>
		<button type="button" className="scrim" data-shape={shape} ref={scrim} tabIndex={-1} aria-hidden onClick={onClose} />
		<aside className="panel" data-side={side} data-shape={shape} ref={box} tabIndex={-1} aria-labelledby={id} style={{ outline: 0 }} onKeyDown={e => {
			if (e.key === "Escape") {
				e.stopPropagation()
				onClose()
			}
		}}>
			<header>{start}<h2 id={id}>{title}</h2><IconButton icon={X} label={t("close")} onClick={onClose} /></header>
			<div className="panel-body">{children}</div>
		</aside>
	</>
}

const COLOURS = ["#6D7A2A", "#8C4A3A", "#4F6272", "#6B6175", "#7A6432", "#234F7B", "#566B4A", "#5A4A63", "#3F6B60", "#7B6B5C", "#8F3A3A", "#5B6272"]
/** One colour per book, the same on every visit. */
export const colourOf = (key: string) => COLOURS[[...key].reduce((h, c) => (Math.imul(h, 31) + c.codePointAt(0)!) >>> 0, 7) % COLOURS.length]

/** The book's cover, or its title on a colour. Decoration: the title stands next to it as text. */
export function Cover({ book, small }: { book: Pick<Book, "key" | "title" | "cover">, small?: boolean }) {
	const [url, setUrl] = useState<string>(), box = useRef<HTMLSpanElement>(null)
	useEffect(() => {
		let gone = false, made: string | undefined
		setUrl(undefined)
		if (!book.cover)
			return
		// a library of a thousand books loads only the covers near the screen
		const near = new IntersectionObserver(([e]) => {
			if (!e.isIntersecting)
				return
			near.disconnect()
			data.cover(book.key).then(b => {
				if (b && !gone)
					setUrl(made = URL.createObjectURL(b))
			}, () => {})
		}, { rootMargin: "400px" })
		near.observe(box.current!)
		return () => {
			gone = true
			near.disconnect()
			if (made)
				URL.revokeObjectURL(made)
		}
	}, [book.key, book.cover])
	return <span className="cover" aria-hidden ref={box} style={{ background: colourOf(book.key) }}>{url ? <img src={url} alt="" decoding="async" draggable={false} onError={() => setUrl(undefined)} /> : !small && <span>{book.title}</span>}</span>
}

interface ToastText { id: number, text: string, action?: { label: string, run: () => void }, about: string }
let toasts: ToastText[] = [], next = 0
const hearers = new Set<() => void>()
const show = (list: ToastText[]) => {
	toasts = list
	hearers.forEach(f => f())
}
/** A short message at the bottom; with an action it stays 10 seconds, else 5. It takes the place of one `about` the same. Returns a function that takes it away. */
export function toast(text: string, action?: ToastText["action"], about = text) {
	const id = ++next, drop = () => show(toasts.filter(x => x.id !== id))
	show([...toasts.filter(x => x.about !== about).slice(-1), { id, text, action, about }])
	setTimeout(drop, action ? 10000 : 5000)
	return drop
}
export function Toasts() {
	const list = useSyncExternalStore(f => {
		hearers.add(f)
		return () => void hearers.delete(f)
	}, () => toasts)
	return <div className="toasts" role="status">{list.map(x => <div className="toast" key={x.id}><span>{x.text}</span>{x.action && <button type="button" onClick={() => {
		x.action!.run()
		show(toasts.filter(y => y.id !== x.id))
	}}>{x.action.label}</button>}</div>)}</div>
}
