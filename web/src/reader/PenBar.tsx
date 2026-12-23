// Writing on fixed pages with a stylus or the mouse: what its touches do, and the bar with its tools.
import { Check, Eraser, Highlighter, Pencil, StickyNote, Strikethrough, Underline, Undo2, type LucideIcon } from "lucide-react"
import { useEffect, useEffectEvent, useRef, useState, type ReactNode, type RefObject } from "react"
import { isPalm } from "../core"
import { strings } from "../i18n"
import { setSettings, settings, useSettings } from "../state/settings"
import { IconButton, toast } from "../ui/kit"
import { INKS, inkColour, isDark, MARKS, polyline } from "./pages"
import { inHand, inkOf, met, nearInk, thin, WIDTHS, type Dot, type Ink, type Tool } from "./pen"
import "./pen.css"
import type { Session } from "./session"
import { range, spotAt, standing, wordAt, type Word } from "./spot"

const t = strings({
	tools: "Pen tools", pen: "Pen", highlight: "Highlighter", eraser: "Eraser", underline: "Underline", strike: "Strikethrough", note: "Note",
	yellow: "Yellow", red: "Red", green: "Green", blue: "Blue", black: "Black", 0: "Thin line", 1: "Medium line", 2: "Thick line",
	undo: "Undo", done: "Done", finger: "A finger turns or scrolls the pages and does not draw.",
}, {
	tools: "Bộ bút", pen: "Bút viết", highlight: "Bút tô", eraser: "Tẩy", underline: "Gạch chân", strike: "Gạch ngang", note: "Ghi chú",
	yellow: "Vàng", red: "Đỏ", green: "Xanh lá", blue: "Xanh dương", black: "Đen", 0: "Nét mảnh", 1: "Nét vừa", 2: "Nét dày",
	undo: "Hoàn tác", done: "Xong", finger: "Ngón tay chỉ lật hoặc cuộn trang, không vẽ.",
})

const TOOLS: Record<Tool, LucideIcon> = { pen: Pencil, highlight: Highlighter, eraser: Eraser, underline: Underline, strike: Strikethrough, note: StickyNote }
/** Where the colour of a tool is remembered, and what there is to choose from. */
const COLOURS = { pen: ["penCol", INKS], highlight: ["markCol", MARKS], underline: ["lineCol", MARKS], strike: ["lineCol", MARKS] } as const
/** Less than this many CSS pixels are a tap. */
const TAP = 4
/** A tap so soon after a stroke, and near it, is the dot of an i, not a click; ms. */
const WRITING = 1000

interface Props {
	/** The page area. */
	stage: RefObject<HTMLElement | null>
	session: Session
	/** How many changes can be taken back. */
	steps: number
	/** Whether the bar is there. A pen that begins to write opens it by itself. */
	open: boolean
	setOpen: (open: boolean) => void
	/** The reader chose words to write a note on; they are the selection of the session. */
	onNote: () => void
}

export function Pen({ stage, session, steps, open, setOpen, onNote }: Props) {
	const [tool, setTool] = useState<Tool>("pen"), live = useRef<SVGSVGElement>(null), s = useSettings()
	if (!open && tool === "eraser")
		setTool("pen") // a pen that comes back later should write, not take away
	const now = useEffectEvent(() => ({ tool, open, setOpen, onNote }))
	useEffect(() => listen(stage.current!, live.current!, session, () => now()), [stage, session])
	useEffect(() => open ? () => {
		const page = stage.current
		if (document.activeElement === document.body) // a button of the bar had the focus
			page?.focus({ preventScroll: true })
	} : undefined, [open, stage])
	const choices = tool in COLOURS ? COLOURS[tool as keyof typeof COLOURS] : undefined, ink = tool === "pen", dark = isDark(s)
	// it stands beside the page where that leaves room for it in a tall window
	const low = session.get().view!.look.left < 48 || !matchMedia("(min-width: 761px) and (min-height: 820px)").matches
	return <>
		<svg className="pen-live" ref={live} aria-hidden />
		{open && <div className="pen-bar" data-low={low || undefined} role="group" aria-label={t("tools")}>
			<div>{(Object.keys(TOOLS) as Tool[]).map(k => <IconButton key={k} icon={TOOLS[k]} label={t(k)} aria-pressed={k === tool} onClick={() => setTool(k)} />)}</div>
			<div className="pen-choices">
				{choices && Object.entries(choices[1]).map(([name, col]) => <Choice key={name} label={t(name as keyof typeof MARKS)} chosen={s[choices[0]] === col} onChoose={() => setSettings({ [choices[0]]: col })}><i className="pen-colour" style={{ background: ink ? inkColour(col, dark) : col }} /></Choice>)}
				{ink && ([0, 1, 2] as const).map(i => <Choice key={i} label={t(i)} chosen={s.penWidth === i} onChoose={() => setSettings({ penWidth: i })}><i className="pen-width" style={{ height: WIDTHS[i] }} /></Choice>)}
			</div>
			<div>
				<IconButton icon={Undo2} label={t("undo")} aria-disabled={!steps} onClick={session.undo} />
				<IconButton icon={Check} label={t("done")} className="pen-done" onClick={() => setOpen(false)} />
			</div>
		</div>}
	</>
}
const Choice = ({ label, chosen, onChoose, children }: { label: string, chosen: boolean, onChoose: () => void, children: ReactNode }) =>
	<button type="button" className="icon-btn" aria-label={label} title={label} aria-pressed={chosen} onClick={onChoose}>{children}</button>

/** What is under way while the pen is down. */
interface Stroke {
	tool: Tool
	/** Its beginning. */
	from: PointerEvent
	/** It went far enough to be no tap. */
	real: boolean
	/** Words were selected, and it let go of them. */
	freed: boolean
	/** Points not looked at yet. */
	held: PointerEvent[]
	/** Of the pen: the line so far, and the pages it runs over as they stand in the window. */
	dots: Dot[]
	pages: Map<number, { left: number, top: number, width: number, height: number, points: [number, number] }>
	/** Of the eraser: where it was. */
	was?: PointerEvent
	/** Of the tools for words: the first and the last one met. */
	first?: Word
	last?: Word
}

/** The reader was told that a finger does not draw. */
let told = false

/**
 * Takes the pen, and with the bar open the mouse, before the pages see it; fingers go on scrolling
 * and turning. The line under the pen is drawn outside React, which is too slow for every point.
 */
export function listen(stage: HTMLElement, live: SVGSVGElement, session: Session, now: () => Pick<Props, "open" | "setOpen" | "onNote"> & { tool: Tool }) {
	const ended = new AbortController(), leaf = (page: number) => session.get().view!.leaves.get(page)
	const spot = ({ clientX, clientY }: Pick<PointerEvent, "clientX" | "clientY">, page?: number) => spotAt(stage, session.get().view!.leaves, clientX, clientY, page)
	/** taken: the last touch was not for the page. finger: one that is on the page. seen: when the pen was last near. wrote: the last line, and when it was left. */
	let stroke: Stroke | undefined, taken = false, finger: number | undefined, seen = 0, wrote = { at: -Infinity, ink: [] as Ink }
	const hear = <K extends keyof HTMLElementEventMap>(type: K, f: (e: HTMLElementEventMap[K]) => void) => stage.addEventListener(type, f, { capture: true, passive: false, signal: ended.signal })
	const stop = (e: Event) => {
		e.stopImmediatePropagation() // words are selected with what is heard on the stage too
		e.preventDefault()
	}

	hear("pointerdown", e => {
		const { tool, open } = now(), pen = e.pointerType === "pen", touch = e.pointerType === "touch", palm = touch && isPalm(!!stroke, seen, e.timeStamp)
		const page = (e.target as Element).closest(".paged, .scroller"), scrolls = e.target === page && e.offsetX >= page!.clientWidth // on its scroll bar
		taken = palm || !!page && !scrolls && (pen || open && (touch ? !settings().fingers : !e.button))
		if (pen)
			seen = e.timeStamp
		if (taken) {
			stop(e)
			if (!palm && !stroke)
				begin(e, page!, inHand(tool, e, settings().penButton))
		} else if (touch) {
			finger = e.pointerId
			stage.removeAttribute("data-pen-near")
			if (page && open && !told) {
				told = true
				toast(t("finger"))
			}
		}
	})
	const begin = (e: PointerEvent, page: Element, tool: Tool) => {
		if (finger != null) // the hand came down before its pen: the page lets go of it
			page.dispatchEvent(new PointerEvent("pointercancel", { bubbles: true, pointerId: finger, pointerType: "touch" }))
		;(document.activeElement as HTMLElement | null)?.blur() // as by any press on the page: the keys are for the page now
		const { selection } = session.get()
		if (selection)
			session.select()
		stage.setPointerCapture(e.pointerId)
		stroke = { tool, from: e, real: tool === "eraser", freed: !!selection && !selection.made, held: [], dots: [], pages: new Map() }
		follow(stroke, [e])
	}
	hear("pointermove", e => {
		if (e.pointerType === "pen") {
			seen = e.timeStamp
			stage.setAttribute("data-pen-near", "")
		}
		if (!stroke)
			return
		e.stopPropagation()
		const all = e.getCoalescedEvents?.() ?? []
		if (e.pointerId === stroke.from.pointerId)
			follow(stroke, all.length ? all : [e])
	})
	const follow = (s: Stroke, events: PointerEvent[]) => {
		const { clientX, clientY } = events.at(-1)!, { open, setOpen } = now()
		s.held.push(...events)
		s.real ||= Math.hypot(clientX - s.from.clientX, clientY - s.from.clientY) >= TAP
		if (!s.real)
			return
		if (!open)
			setOpen(true)
		if (s.tool === "pen")
			draw(s)
		else if (s.tool === "eraser")
			rub(s)
		else
			choose(s)
		s.held = []
	}

	/** Adds what is held to the line. Where it leaves a page it ends at the edge of that page. */
	const line = (s: Stroke) => {
		for (const e of s.held) {
			const at = spot(e), last = s.dots.at(-1), press = e.pointerType === "pen" ? e.pressure : .5
			if (at && !at.off) {
				const { page, x, y, width, height } = at
				s.dots.push({ page, x, y, press })
				s.pages.set(page, { left: e.clientX - x * width, top: e.clientY - y * height, width, height, points: leaf(page).picture!.points })
			} else if (last && last.page >= 0) {
				const edge = spot(e, last.page)
				if (edge) {
					const [x0, y0, x1, y1] = leaf(last.page).picture!.view
					s.dots.push({ page: last.page, x: Math.max(x0, Math.min(x1, edge.x)), y: Math.max(y0, Math.min(y1, edge.y)), press })
				}
				s.dots.push({ page: -1, x: 0, y: 0, press })
			}
		}
	}
	const inkOfStroke = ({ dots, pages }: Stroke) => inkOf(dots, page => pages.get(page)!.points, WIDTHS[settings().penWidth])
	const draw = (s: Stroke) => {
		line(s)
		live.style.stroke = inkColour(settings().penCol, session.get().view!.look.dark)
		live.replaceChildren(...inkOfStroke(s).map(({ pg, w, p }) => {
			const drawn = document.createElementNS("http://www.w3.org/2000/svg", "polyline"), { left, top, width, height } = s.pages.get(pg)!
			drawn.setAttribute("points", polyline(p, width, height, left, top))
			drawn.setAttribute("stroke-width", String(Math.max(1, w * width)))
			return drawn
		}))
	}
	const rub = (s: Stroke) => {
		for (const e of s.held) {
			const { clientX: x, clientY: y } = s.was ?? e, n = Math.ceil(Math.hypot(e.clientX - x, e.clientY - y) / 8) || 1
			for (let i = 1; i <= n; i++) { // a quick sweep has its points far apart
				const at = spot({ clientX: x + (e.clientX - x) * i / n, clientY: y + (e.clientY - y) * i / n })
				if (at && !at.off)
					met(standing(at.page, session.get().marks, undefined, false), at).forEach(({ mark }) => session.erase(mark.id))
			}
			s.was = e
		}
	}
	const choose = (s: Stroke) => {
		const before = s.last
		for (const e of s.held) {
			const at = spot(e), words = at && leaf(at.page).words, word = words && wordAt(words, at, 12)
			if (word != null && (word !== s.last?.word || at!.page !== s.last.page)) {
				s.last = { page: at!.page, word }
				s.first ??= s.last
			}
		}
		if (s.last !== before)
			session.select(range(s.first!, s.last!))
	}

	const up = (e: PointerEvent) => {
		const s = stroke
		if (e.pointerId === finger)
			finger = undefined
		if (e.pointerType === "pen")
			seen = e.timeStamp
		if (e.pointerId !== s?.from.pointerId)
			return
		stop(e)
		stroke = undefined
		live.replaceChildren() // the mark stands in its place before the screen is drawn again
		if (e.type === "pointercancel")
			return s.first && session.select()
		if (s.freed && !s.real)
			return // a tap beside the words selected only lets go of them
		const at = !s.real && s.tool === "pen" && e.timeStamp - wrote.at < WRITING && spot(e)
		if (at && nearInk(wrote.ink, at)) {
			line(s)
			if (s.dots.length)
				s.dots.push({ ...s.dots.at(-1)!, x: s.dots.at(-1)!.x + 1e-4 })
		}
		if (s.dots.length) {
			const ink = inkOfStroke(s).map(l => ({ ...l, p: thin(l.p, s.pages.get(l.pg)!.points) }))
			if (s.real) // a row of taps is no writing
				wrote = { at: e.timeStamp, ink }
			if (ink.length)
				session.draw(ink, settings().penCol)
		} else if (!s.real) {
			s.from.target!.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, detail: 1, clientX: e.clientX, clientY: e.clientY }))
		} else if (s.tool !== "pen" && s.tool !== "eraser") {
			mark(s.tool, s)
		}
	}
	const mark = (tool: "highlight" | "underline" | "strike" | "note", { first, last }: Stroke) => {
		const { markCol, lineCol } = settings()
		// of no words at all the session says that there is nothing to mark
		session.select(first ? range(first, last!) : { from: { page: 0, word: 0 }, to: { page: 0, word: -1 } })
		if (tool === "note" && first)
			now().onNote()
		else
			void session.mark(tool === "note" ? "highlight" : tool, tool === "highlight" ? markCol : lineCol)
	}
	hear("pointerup", up)
	hear("pointercancel", up)
	hear("pointerleave", e => e.target === stage && e.pointerType === "pen" && stage.removeAttribute("data-pen-near"))
	// only this keeps the page from scrolling under a pen, as touch-action cannot tell it from a finger; it takes the click away too
	hear("touchstart", e => taken && e.preventDefault())
	// where the browser still sends the click of what was taken: the pages got their own above
	hear("click", e => taken && e.isTrusted && e.detail && stop(e))
	hear("dblclick", e => taken && stop(e))
	hear("contextmenu", e => isPalm(!!stroke, seen, e.timeStamp) && stop(e)) // the button at the side of the pen
	return () => ended.abort()
}
