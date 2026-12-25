// The pages on the screen: the drawn pictures, the marks and links over them, and turning by hand.
import { memo, useEffect, useLayoutEffect, useMemo, useRef, useSyncExternalStore, type CSSProperties, type PointerEvent, type ReactNode, type UIEvent } from "react"
import type { PageLink } from "../engine/api"
import { number, strings } from "../i18n"
import { settings } from "../state/settings"
import type { Mark } from "../types"
import type { MarkAsk, NoteAsk } from "./contract"
import type { Leaf } from "./leaves"
import { actionAt, bars, CATEGORIES, categoryOf, colour, GAP, inkColour, LED, paragraphs, path, place, polyline, safeLink, spread, stack, stillWheel, strike, underline, wheel, type Look } from "./pages"
import type { Session, State, View } from "./session"
import { beside, linesOf, smallest, standing, type Standing } from "./spot"

const t = strings({
	page: "Page {n}", broken: "This page cannot be shown.", highlight: "Highlight: {q}", underline: "Underlined: {q}", strike: "Strikethrough: {q}", ink: "Drawing", link: "Link to p. {n}",
}, {
	page: "Trang {n}", broken: "Không hiện được trang này.", highlight: "Đoạn tô: {q}", underline: "Đoạn gạch chân: {q}", strike: "Đoạn gạch ngang: {q}", ink: "Nét vẽ", link: "Liên kết đến tr. {n}",
})

/** Whether the reader asked the system for little movement. */
const quiet = () => matchMedia("(prefers-reduced-motion: reduce)").matches
/** Pinched larger: the fingers move the page then, not turn it. */
const zoomed = () => (visualViewport?.scale ?? 1) > 1.01
const onZoom = (f: () => void) => {
	visualViewport?.addEventListener("resize", f)
	return () => visualViewport?.removeEventListener("resize", f)
}
const px = (n: number) => `translateX(${n}px)`

interface Props {
	session: Session
	state: State
	view: View
	/** The language of the book, for a screen reader. */
	lang?: string
	onTap: () => void
	onNote: (ask: NoteAsk) => void
	onMark: (ask: MarkAsk) => void
}

const Picture = memo(function Picture({ bitmap }: { bitmap: ImageBitmap }) {
	const ref = useRef<HTMLCanvasElement>(null)
	useLayoutEffect(() => {
		const canvas = ref.current!
		canvas.width = bitmap.width
		canvas.height = bitmap.height
		canvas.getContext("2d")!.drawImage(bitmap, 0, 0)
		return () => {
			canvas.width = canvas.height = 0 // Safari keeps the memory of a canvas that is gone
		}
	}, [bitmap])
	return <canvas ref={ref} aria-hidden />
})

/** One page. Only a page on the screen (`live`) has words and links to reach. */
function Sheet({ page, live, session, state, view: { look, leaves }, lang, onNote, onMark }: { page: number, live: boolean } & Omit<Props, "onTap">) {
	const leaf = leaves.get(page), pic = leaf.picture
	// a very tall page has fewer pixels than its room asks for: it is stretched over it
	const { over, words } = leaf, marks = standing(page, state.marks, over, !!state.opened?.flow), chosen = state.selection && words ? linesOf(state.selection, page, words) : []
	const wide = look.ask.fit === "width", width = pic && !wide ? pic.width / look.dpr : look.width, height = !pic ? look.height : wide ? look.width * pic.height / pic.width : pic.height / look.dpr
	return <div className="sheet" data-page={page} role="group" aria-label={t("page", { n: number(page + 1) })} data-printed={pic && look.printed || undefined}
		style={{ width, height, marginLeft: Math.floor((look.width - width) / 2), marginTop: look.scroll ? 0 : Math.max(0, Math.floor((look.height - height) / 2)) }}>
		{pic && <Picture bitmap={pic.picture} />}
		{leaf.broken && <p className="sheet-broken">{t("broken")}</p>}
		{pic && (over || marks.length > 0 || chosen.length > 0) && <Drawings leaf={leaf} marks={marks} selected={chosen} made={state.selection?.made} dark={look.dark} chosen={state.hit?.page === page ? state.hit.nth : -1} width={width} height={height} />}
		{pic && live && <Targets leaf={leaf} marks={marks} width={width} height={height} go={session.go} onNote={onNote} onMark={onMark} />}
		{live && leaf.words && <Words words={leaf.words} lang={lang} />}
	</div>
}

const Words = memo(function Words({ words, lang }: { words: NonNullable<Leaf["words"]>, lang?: string }) {
	return <div className="sr" lang={lang}>{paragraphs(words).map((p, i) => <p key={i}>{p}</p>)}</div>
})

const nothingOver: NonNullable<Leaf["over"]> = { page: 0, marks: [], quotes: [], find: [], passages: [] }

/** What is drawn over a page counts in CSS pixels of the whole page; the crop is the part looked at. */
function canvasOf(leaf: Leaf, width: number, height: number) {
	const [x0, y0, x1, y1] = leaf.picture!.view, w = width / (x1 - x0), h = height / (y1 - y0)
	return { w, h, viewBox: `${x0 * w} ${y0 * h} ${width} ${height}` }
}

/** Marks, quotes, hits and the words selected as drawings over the page. */
function Drawings({ leaf, marks, selected, made, dark, chosen, width, height }: { leaf: Leaf, marks: Standing[], selected: number[], made?: Mark, dark: boolean, chosen: number, width: number, height: number }) {
	const { w, h, viewBox } = canvasOf(leaf, width, height), over = leaf.over ?? nothingOver, box = { viewBox, "aria-hidden": true }
	// the mark just made on the words selected stands there until the engine found it
	const all = made && selected.length && !marks.some(m => m.mark.id === made.id) ? [...marks, { mark: made, boxes: selected }] : marks
	const found = all.map(({ mark, ...o }: Standing) => ({ ...o, id: mark.id, kind: mark.k, fill: mark.k === "ink" ? inkColour(mark.col, dark) : colour(mark.col) }))
	const led = over.quotes.filter(q => over.passages[q.quote].category === LED), quotes = over.quotes.filter(q => !led.includes(q))
	const passages = (whole: boolean) => quotes.filter(q => !!over.passages[q.quote].whole === whole).map(q => [CATEGORIES[categoryOf(over.passages[q.quote]) ?? "example"], q.boxes] as const)
	return <>
		<svg {...box} className="fills" data-dark={dark || undefined}>
			{passages(false).map(([fill, boxes], i) => <path key={"q" + i} className="fill-quote" fill={fill} d={path(boxes, w, h)} />)}
			{found.filter(m => m.kind === "highlight").map(m => <path key={m.id} className="fill-mark" fill={m.fill} d={path(m.boxes, w, h)} />)}
			{!made && selected.length > 0 && <path className="fill-selected" d={path(selected, w, h)} />}
			{led.map(q => <path key={"l" + q.quote} className="fill-find fill-led" data-chosen d={path(q.boxes, w, h)} />)}
			{over.find.map((boxes, i) => <path key={"f" + i} className="fill-find" data-chosen={i === chosen || undefined} d={path(boxes, w, h)} />)}
		</svg>
		<svg {...box} className="bars">{passages(true).map(([fill, boxes], i) => <path key={i} fill={fill} d={path(bars(boxes), w, h)} />)}</svg>
		<svg {...box}>
			{found.map(m => m.kind === "underline" || m.kind === "strike" ? <path key={m.id} fill={m.fill} d={path(m.boxes, w, h, m.kind === "strike" ? strike : underline)} />
				: m.ink?.map((s, i) => <polyline key={m.id + i} fill="none" stroke={m.fill} strokeWidth={Math.max(1, s.w * w)} strokeLinecap="round" strokeLinejoin="round" points={polyline(s.p, w, h)} />))}
			{chosen >= 0 && over.find[chosen] && <path className="line-chosen" d={path(over.find[chosen], w, h)} />}
		</svg>
	</>
}

/** What can be clicked on the page: marks and links, as real buttons and links over their boxes. A drawing is one near its line only, as words and links lie under it. */
function Targets({ leaf, marks, width, height, go, onNote, onMark }: { leaf: Leaf, marks: Standing[], width: number, height: number, go: (page: number) => void, onNote: (ask: NoteAsk) => void, onMark: (ask: MarkAsk) => void }) {
	const part = leaf.picture!.view, { w, h, viewBox } = canvasOf(leaf, width, height), at = (box: number[]) => place(box as PageLink["box"], part)
	const nameOf = ({ k, q = "" }: Mark) => t(k in { highlight: 1, underline: 1, strike: 1 } ? k : "ink", { q })
	return <>
		{marks.map(({ mark, boxes, ink }) => <button key={mark.id} type="button" className="mark" data-id={mark.id} aria-label={nameOf(mark)} onClick={e => {
			// the lines clicked, of all marks there; by keyboard the first
			const lines = e.detail ? document.elementsFromPoint(e.clientX, e.clientY).filter(s => s.matches(".mark :is(span, polyline)")) : [...e.currentTarget.querySelectorAll("span, polyline")].slice(0, 1)
			const idOf = (s: Element) => s.closest<HTMLElement>(".mark")!.dataset.id, id = smallest(marks.filter(m => lines.some(s => idOf(s) === m.mark.id)))?.mark.id
			const line = lines.find(s => idOf(s) === id)
			if (id && line)
				onMark({ id, at: beside([...line.closest(".mark")!.querySelectorAll("span, polyline")].map(s => s.getBoundingClientRect()), line.getBoundingClientRect(), innerHeight) })
		}}>
			{Array.from({ length: boxes.length / 4 }, (_, i) => at(boxes.slice(i * 4, i * 4 + 4))).map((style, i) => style && <span key={i} style={style} />)}
			{ink && <svg viewBox={viewBox} aria-hidden>{ink.map((s, i) => <polyline key={i} strokeWidth={s.w * w + 20} points={polyline(s.p, w, h)} />)}</svg>}
		</button>)}
		{leaf.words?.links.map((link, i) => {
			const style = at(link.box), out = link.page < 0 ? safeLink(link.uri) : undefined
			if (!style || link.page < 0 && !out)
				return null
			return out ? <a key={i} className="link" style={style} href={out} target="_blank" rel="noopener noreferrer" aria-label={link.text || out} title={out} />
				: <button key={i} type="button" className="link" style={style} aria-label={link.text || t("link", { n: link.page + 1 })} onClick={e => link.note ? onNote({ link, at: e.currentTarget.getBoundingClientRect() }) : go(link.page)} />
		})}
	</>
}

/** One page or a pair, turned by keys, clicks, the wheel or a finger that takes the page along. */
export function Paged({ onTap, ...props }: Props) {
	const { session, view: { look, laid, leaves, on, page } } = props
	const box = useRef<HTMLDivElement>(null), track = useRef<HTMLDivElement>(null), was = useRef(on), swiped = useRef(false)
	const drag = useRef<{ id: number, x: number, y: number, t: number, on: boolean }>(null)
	const large = useSyncExternalStore(onZoom, zoomed)

	useLayoutEffect(() => {
		const by = on - was.current, el = track.current!, slid = swiped.current
		was.current = on
		swiped.current = false
		el.getAnimations().forEach(a => a.cancel())
		el.style.transform = ""
		if (Math.abs(by) === look.cols && !slid && settings().turn === "slide" && !quiet())
			el.animate([{ transform: px(Math.sign(by) * 40), opacity: .25 }, { transform: "none", opacity: 1 }], { duration: 140, easing: "ease-out" })
	}, [on, look])

	useEffect(() => {
		let now = stillWheel
		const turn = (e: WheelEvent) => {
			if (e.ctrlKey || zoomed())
				return
			e.preventDefault() // sideways it would leave the book
			const most = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY, [next, by] = wheel(now, most * [1, 33, 800][e.deltaMode], e.timeStamp)
			now = next
			if (by)
				session.turn(by)
		}
		const el = box.current!
		el.addEventListener("wheel", turn, { passive: false })
		return () => el.removeEventListener("wheel", turn)
	}, [session])

	const ready = (by: number) => on === page && on + by * look.cols >= 0 && on + by * look.cols < laid.pages && leaves.has(spread(on + by * look.cols, look.cols, laid.pages))
	const slide = (to: number, then?: () => void) => {
		const el = track.current!, a = el.animate([{ transform: el.style.transform || "none" }, { transform: px(to) }], { duration: quiet() ? 0 : 160, easing: "ease-out", fill: "forwards" })
		a.finished.then(() => {
			if (then)
				return then()
			el.style.transform = ""
			a.cancel()
		}, () => {})
	}
	const move = (e: PointerEvent) => {
		const d = drag.current, x = e.clientX - (d?.x ?? 0), y = e.clientY - (d?.y ?? 0)
		if (!d || e.pointerId !== d.id || !d.on && Math.hypot(x, y) < 10)
			return
		if (!d.on && Math.abs(x) < Math.abs(y)) {
			drag.current = null
			return
		}
		if (!d.on)
			box.current!.setPointerCapture(e.pointerId)
		d.on = true
		if (settings().turn === "slide")
			track.current!.style.transform = px(ready(x < 0 ? 1 : -1) ? x : x * .15)
	}
	const drop = (e: PointerEvent) => {
		const d = drag.current, x = e.clientX - (d?.x ?? 0), by = x < 0 ? 1 : -1, width = box.current!.clientWidth
		if (e.pointerId !== d?.id)
			return
		drag.current = null
		if (!d.on)
			return
		const far = e.type === "pointerup" && (Math.abs(x) > width / 5 || Math.abs(x) / (e.timeStamp - d.t) > .4)
		if (!far || settings().turn === "none" || !ready(by)) {
			slide(0)
			return far ? session.turn(by) : undefined
		}
		slide(-by * width, () => {
			swiped.current = true
			session.turn(by)
		})
	}

	return <div className="paged" ref={box} data-late={on !== page || undefined} data-zoomed={large || undefined}
		onClick={e => {
			if ((e.target as Element).closest("a, button"))
				return
			const act = actionAt(e.clientX - box.current!.getBoundingClientRect().left, box.current!.clientWidth)
			if (act === "bars")
				onTap()
			else
				session.turn(act)
		}}
		onPointerDown={e => {
			if (e.pointerType !== "mouse" && e.isPrimary && !e.button && !zoomed())
				drag.current = { id: e.pointerId, x: e.clientX, y: e.clientY, t: e.timeStamp, on: false }
		}}
		onPointerMove={move} onPointerUp={drop} onPointerCancel={drop}>
		<div className="track" ref={track}>
			{[-1, 0, 1].map(by => {
				const first = on + by * look.cols, pages = first < 0 ? [] : spread(first, look.cols, laid.pages)
				return pages.length > 0 && <Spread key={first} look={look} side={by}>{pages.map(p => <div className="slot" key={p} style={{ width: look.width, height: look.height }}>
					<Sheet page={p} live={!by} {...props} />
					<span className="folio" aria-hidden>{number(p + 1)}</span>
				</div>)}</Spread>
			})}
		</div>
	</div>
}
const Spread = ({ look, side, children }: { look: Look, side: number, children: ReactNode }) =>
	<div className="spread" inert={side !== 0} style={{ left: side * 100 + "%", paddingLeft: look.left, paddingTop: look.top, gap: GAP }}>{children}</div>

/** Where the smooth scrolling of a key ends, while it lasts. */
const goals = new WeakMap<Element, { top: number, until: number }>()
const goalOf = (box: Element) => {
	const goal = goals.get(box)
	return goal && goal.until > performance.now() ? goal.top : undefined
}
const glideTo = (box: Element, top: number) => {
	goals.set(box, { top, until: performance.now() + 700 })
	box.scrollTo({ top, behavior: "smooth" })
}
/** Moves the scrolled pages by a key; a second one goes on from where the first ends. */
export function glide(box: Element, by: number, held: boolean) {
	if (!held && !quiet())
		return glideTo(box, Math.max(0, Math.min(box.scrollHeight - box.clientHeight, (goalOf(box) ?? box.scrollTop) + by)))
	goals.delete(box)
	box.scrollBy({ top: by, behavior: "instant" })
}

/** All pages one below the other; only those near the screen are there. */
export function Scrolled({ onTap, ...props }: Props) {
	const { session, state: { hit, sought, led }, view: { look, laid, leaves, page, shown, jump } } = props, flow = look.ask.fit !== "width"
	const box = useRef<HTMLDivElement>(null), inner = useRef<HTMLDivElement>(null)
	/** Where this app itself put the pages: such scrolling is not the reader's. */
	const put = useRef({ top: 0, height: 0 }), seen = useRef(0), known = leaves.shapes.size
	const pile = useMemo(() => {
		const tall = new Map([...leaves.shapes].map(([p, share]) => [p, flow ? look.height : Math.round(share * look.width)]))
		return stack(laid.pages, tall.values().next().value ?? look.height, tall, flow ? 0 : 16)
	}, [leaves, known, laid, look, flow])
	const before = useRef({ pile, look })

	const tell = (mine: boolean) => {
		const el = box.current!, y = el.scrollTop - inner.current!.offsetTop, end = y + el.clientHeight, all: number[] = []
		for (let p = pile.at(y), last = pile.at(end); p <= last; p++)
			all.push(p)
		const at = el.scrollTop + el.clientHeight >= el.scrollHeight - 2 ? laid.pages - 1 : pile.at(y + el.clientHeight / 3)
		session.scrolled(all, mine ? at : undefined)
	}
	const putAt = (top: number) => {
		const el = box.current!
		if (top !== el.scrollTop) // it would end a smooth scroll under way
			el.scrollTo({ top, behavior: "instant" })
		put.current = { top: seen.current = el.scrollTop, height: el.clientHeight }
		before.current = { pile, look }
		tell(false)
	}
	useLayoutEffect(() => putAt(pile.top(page)), [jump])
	useLayoutEffect(() => {
		const { pile: was, look: old } = before.current, el = box.current!, goal = goalOf(el)
		if (was === pile)
			return
		// where the browser has cut the place already, as the pages are lower now, the one before that counts
		const now = el.scrollTop < el.scrollHeight - el.clientHeight - 1 ? el.scrollTop : Math.max(el.scrollTop, seen.current)
		const inside = now - inner.current!.offsetTop - was.top(page), by = pile.top(page) - was.top(page)
		// pages above turned out higher or lower than thought: the words on the screen stay where they are.
		// In another width they stay at their share of the page, and the page the reader is at stays in sight
		putAt(now + by + (look === old ? 0 : Math.max(-el.clientHeight / 3, inside * pile.heightOf(page) / was.heightOf(page)) - inside))
		if (goal != null && look === old)
			glideTo(el, goal + by)
	}, [pile])
	const met = useRef({ led, sought })
	useEffect(() => {
		// a page can be longer than the screen: the place searched for, or that an AI result led to, has to be seen, once
		const el = box.current!, toHit = sought !== met.current.sought && hit && leaves.get(hit.page).over?.find[hit.nth]
		const line = (led && led !== met.current.led ? el.querySelector(".fill-led") : toHit && el.querySelector(".line-chosen") || null)?.getBoundingClientRect()
		if (!line)
			return
		met.current = { led, sought }
		if (line.top < el.clientHeight * .1 || line.bottom > el.clientHeight * .85)
			el.scrollBy({ top: line.top - el.clientHeight / 3, behavior: "instant" })
	})

	const scrolled = (e: UIEvent) => {
		const el = e.currentTarget, { top, height } = put.current
		// a window that changed its size moves the pages too; they are laid out again in a moment
		if (el.clientHeight !== height)
			return
		seen.current = el.scrollTop
		if (Math.abs(el.scrollTop - top) > 2) {
			put.current.top = -9
			tell(true)
		}
	}
	const from = Math.max(0, shown[0] - 1), to = Math.min(laid.pages - 1, shown[shown.length - 1] + 2)
	return <div className="scroller" ref={box} onScroll={scrolled} onClick={e => (e.target as Element).closest("a, button") || onTap()}>
		<div className="pile" ref={inner} style={{ height: pile.height }}>
			{Array.from({ length: to - from + 1 }, (_, i) => from + i).map(p => <div className="slot" key={p} style={{ position: "absolute", top: pile.top(p), left: look.left, width: look.width, height: pile.heightOf(p) } as CSSProperties}>
				<Sheet page={p} live={shown.includes(p)} {...props} />
			</div>)}
		</div>
	</div>
}
