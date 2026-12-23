// What can be done with the words selected: the bar near them, the handles of a finger, and the keys.
import { Copy, StickyNote, Strikethrough, Underline } from "lucide-react"
import { useEffect, useEffectEvent, useLayoutEffect, useRef, useState, type MouseEvent, type RefObject } from "react"
import { strings } from "../i18n"
import { setSettings, settings, useSettings } from "../state/settings"
import { IconButton } from "../ui/kit"
import type { CardAsk } from "./MarkCard"
import { inkColour, INKS, isDark, MARKS } from "./pages"
import type { Session, State, View } from "./session"
import { isOn, stretch, type Word } from "./spot"
import { askNote, barAt, copy, firstSeen, lineAt, roomOf, selecting, type Hand } from "./words"

const t = strings({
	words: "Selected words", underline: "Underline", strike: "Strikethrough", note: "Add a note", copy: "Copy", fresh: "Highlight in {colour}",
	yellow: "Yellow", red: "Red", green: "Green", blue: "Blue", black: "Black", own: "The colour it had",
}, {
	words: "Chữ đã chọn", underline: "Gạch chân", strike: "Gạch ngang", note: "Thêm ghi chú", copy: "Sao chép", fresh: "Tô màu {colour}",
	yellow: "Vàng", red: "Đỏ", green: "Xanh lá", blue: "Xanh dương", black: "Đen", own: "Màu ban đầu",
})

/** Colours to choose from, `now` the one in use; `own`: one that need not be among them. `fresh`: a press marks words with it, and there is no mark yet that has one. */
export function Colours({ of, now, own = now, fresh, onPick }: { of: typeof MARKS | typeof INKS, now: string, own?: string, fresh?: boolean, onPick: (col: string, e: MouseEvent) => void }) {
	const all = Object.entries(of) as [keyof typeof MARKS | keyof typeof INKS | "own", string][], dark = isDark(useSettings())
	return [...all, ...all.some(([, c]) => c === own) ? [] : [["own", own] as const]].map(([name, col]) => {
		const label = fresh ? t("fresh", { colour: t(name).toLowerCase() }) : t(name)
		return <button key={name} type="button" className="dot" aria-label={label} title={label} aria-pressed={fresh ? undefined : col === now} data-now={col === now || undefined} onClick={e => onPick(col, e)}><i style={{ background: of === INKS ? inkColour(col, dark) : col }} /></button>
	})
}

/** `quiet`: something else stands over the page. */
export function MarkBar({ session, state: { selection }, view, stage, quiet, onNote }: { session: Session, state: State, view: View, stage: RefObject<HTMLElement | null>, quiet: boolean, onNote: (ask: CardAsk) => void }) {
	const [hand, setHand] = useState<Hand>({ finger: false }), box = useRef<HTMLDivElement>(null), ends = useRef<(HTMLElement | null)[]>([])
	const chosen = selection?.made || quiet ? undefined : selection, shown = chosen && chosen === hand.range, [made, setMade] = useState<string>()
	useEffect(() => selecting(stage.current!, session, setHand), [session, stage])
	useEffect(() => { // the pen may choose the next words, without handles
		if (!selection)
			setHand({ finger: false })
	}, [!selection])
	useEffect(() => { // the button pressed is gone: the focus goes on to the mark it made, as soon as that is found
		const mark = made && stage.current!.querySelector<HTMLElement>(`.mark[data-id="${made}"]`)
		if (!mark)
			return
		setMade(undefined)
		if (document.activeElement === document.body)
			mark.focus({ preventScroll: true })
	})

	useLayoutEffect(() => {
		if (!chosen)
			return
		const el = stage.current!, put = () => {
			const at = el.getBoundingClientRect(), lines = (["from", "to"] as const).map(end => lineAt(el, view, chosen, end)), bar = box.current
			ends.current.forEach((end, i) => end && (end.style.translate = `${lines[i][i ? "right" : "left"] - at.left}px ${lines[i].bottom - at.top}px`))
			if (!bar)
				return
			const { scale } = visualViewport!, place = barAt(lines[0], lines[1], bar.offsetWidth / scale, bar.offsetHeight / scale, roomOf(el), hand.finger ? 40 : 0)
			bar.style.visibility = place ? "" : "hidden"
			bar.style.scale = String(1 / scale) // as large as ever when the page is pinched larger
			if (place)
				bar.style.translate = `${Math.round(place.left - at.left)}px ${Math.round(place.top - at.top)}px`
		}
		put()
		const ended = new AbortController()
		el.addEventListener("scroll", put, { capture: true, passive: true, signal: ended.signal })
		for (const type of ["resize", "scroll"])
			visualViewport!.addEventListener(type, put, { signal: ended.signal })
		return () => ended.abort()
	})

	const copyAll = () => void copy(session.quote().then(w => w?.q))
	/** By keyboard: moves the end of what is selected (`stretched`), or that word alone; with nothing selected it begins at the first word seen. */
	const step = (by: 1 | -1, line: boolean, stretched: boolean) => {
		const el = stage.current!, room = roomOf(el), text = (page: number) => {
			const { words, picture } = view.leaves.get(page)
			return words && picture && view.shown.includes(page) ? { ...words, view: picture.view } : undefined
		}
		const skip = ({ page, word }: Word) => {
			const { lines, ...on } = text(page)!
			return !isOn(on, word, on.view) || line && page === chosen!.to.page && lines[word] === lines[chosen!.to.word]
		}
		const to = chosen ? stretch(stretched ? chosen : { from: { page: 0, word: 0 }, to: chosen.to }, by, page => text(page)?.words.length, skip).to : firstSeen(el, view, room)
		if (!to)
			return
		const range = { from: chosen && stretched ? chosen.from : to, to }, at = lineAt(el, view, range, "to")
		session.select(range)
		setHand({ ...hand, keys: hand.keys || !chosen, range })
		el.querySelector(".scroller")?.scrollBy({ top: Math.min(0, at.top - room.top - 8) || Math.max(0, at.bottom - room.bottom + 8), behavior: "instant" })
	}
	const pressed = useEffectEvent((e: KeyboardEvent) => {
		const at = e.target instanceof Element ? e.target : document.body, key = e.key.toLowerCase(), command = (e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey, bar = shown && hand.keys && box.current
		const by = { arrowright: 1, arrowdown: 1, arrowleft: -1, arrowup: -1 }[key] as 1 | -1 | undefined
		if (e.defaultPrevented || e.isComposing || at.closest("dialog, [popover]"))
			return
		if (key === "escape" && chosen) {
			session.select()
			if (box.current?.style.visibility === "hidden") // of words out of sight: it was meant for something else
				return
		} else if (key === "tab" && !e.shiftKey && bar && at.compareDocumentPosition(bar) & Node.DOCUMENT_POSITION_FOLLOWING)
			bar.querySelector("button")!.focus() // else it would be a long way there
		else if (at.closest("input:not([type=range]), textarea, select, [contenteditable]"))
			return
		else if (command && key === "z")
			session.undo()
		else if (command && key === "c" && chosen && !String(getSelection()))
			copyAll()
		else if (by && !e.ctrlKey && !e.metaKey && !e.altKey && !quiet && (e.shiftKey || chosen && hand.keys && !at.closest(".mark-bar")))
			step(by, key === "arrowdown" || key === "arrowup", e.shiftKey)
		else
			return
		e.preventDefault()
		e.stopPropagation()
	})
	useEffect(() => { // before a panel hears that it should close
		const f = (e: KeyboardEvent) => pressed(e)
		addEventListener("keydown", f, true)
		return () => removeEventListener("keydown", f, true)
	}, [])

	const mark = async (k: "highlight" | "underline" | "strike", col: string, { detail }: MouseEvent) => {
		setHand({ finger: false }) // a second click finds no bar
		const made = await session.mark(k, col)
		if (!detail) // by keyboard
			setMade(made?.id)
	}
	const note = async () => {
		const ask = await askNote(stage.current!, session)
		if (ask)
			onNote(ask)
	}
	return <>
		<span className="sr" role="status">{hand.keys && chosen && view.leaves.get(chosen.to.page).words?.words[chosen.to.word]}</span>
		{chosen && hand.finger && ["from", "to"].map((end, i) => <span key={end} className="handle" data-end={end} ref={el => void (ends.current[i] = el)} />)}
		{shown && <div className="mark-bar" role="toolbar" aria-label={t("words")} ref={box} onKeyDown={e => {
			const all = [...e.currentTarget.children] as HTMLElement[], by = e.shiftKey ? 0 : { ArrowRight: 1, ArrowLeft: -1 }[e.key]
			if (!by)
				return
			e.preventDefault() // else the page turns
			all[(all.indexOf(e.target as HTMLElement) + by + all.length) % all.length].focus()
		}}>
			<Colours of={MARKS} now={settings().markCol} fresh onPick={(markCol, e) => {
				setSettings({ markCol })
				void mark("highlight", markCol, e)
			}} />
			<IconButton icon={Underline} label={t("underline")} onClick={e => void mark("underline", settings().lineCol, e)} />
			<IconButton icon={Strikethrough} label={t("strike")} onClick={e => void mark("strike", settings().lineCol, e)} />
			<IconButton icon={StickyNote} label={t("note")} onClick={() => void note()} />
			<IconButton icon={Copy} label={t("copy")} onClick={() => {
				copyAll()
				session.select()
			}} />
		</div>}
	</>
}
