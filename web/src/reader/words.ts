// Selecting words by hand. The pages are pictures, so the browser's own selection does not exist.
import { isPalm } from "../core"
import type { LaidOut, Range } from "../engine/api"
import { strings } from "../i18n"
import { settings } from "../state/settings"
import { toast } from "../ui/kit"
import type { CardAsk } from "./MarkCard"
import { actionAt } from "./pages"
import { inHand, met } from "./pen"
import type { Session, View } from "./session"
import { beside, boxAt, isOn, linesOf, range, spotAt, standing, wordAt, type Rect, type Word } from "./spot"

const t = strings({ copied: "Copied", failed: "The browser did not allow copying." }, { copied: "Đã sao chép", failed: "Trình duyệt không cho sao chép." })

/** How long a finger is held still, ms, and how near the edge the scrolled pages move, CSS pixels: the bars and a little more. */
const HOLD = 450, EDGE = 84
const PAGES = ".paged, .scroller"

/** `finger`: it needs handles. `keys`: the arrows move what is selected. `range`: what was selected when it was let go. */
export interface Hand { finger: boolean, keys?: boolean, range?: Range }

interface Grip {
	id: number
	kind: string
	/** The end that stays; not known before a mouse has moved. */
	from?: Word
	to?: Word
	laid: LaidOut
	/** Where it began, where it is, and how far beside the word a handle was taken. */
	x0: number
	y0: number
	x: number
	y: number
	dx: number
	dy: number
	/** A handle is moved. */
	handle: boolean
	/** It is the other end of the pen, which erases. */
	rubs: boolean
	/** Words are being selected; before that it may still be a click, a swipe or scrolling. */
	on: boolean
}

/**
 * Hears the pointers before the pages do. A mouse drags over words, a finger is held first, and a pen marks
 * at once in a flowing book; on fixed pages the pen writes, which is not done here.
 */
export function selecting(stage: HTMLElement, session: Session, tell: (hand: Hand) => void) {
	let grip: Grip | undefined, hold: ReturnType<typeof setTimeout> | undefined, frame = 0, kind = ""
	/** Pointers that did something, or were only the hand beside the pen; swallow: the click that comes now is of such a one. */
	const busy = new Set<number>()
	let swallow = false
	/** What the first click of two did. link: the mouse was pressed on one. */
	let first: "used" | "cleared" | undefined, link = false
	/** palm: the last touch was the hand beside the pen. finger: one that is on the page. seen: when the pen was last near. */
	let palm = false, finger: number | undefined, seen = 0
	const find = (x: number, y: number, most?: number): Word | undefined => {
		const leaves = session.get().view?.leaves, spot = leaves && spotAt(stage, leaves, x, y), words = spot && leaves!.get(spot.page).words, word = words && wordAt(words, spot, most, leaves!.get(spot.page).picture?.view)
		return word == null ? undefined : { page: spot!.page, word }
	}
	const chosen = () => {
		const { selection } = session.get()
		return selection?.made ? undefined : selection
	}
	const letGo = () => {
		clearTimeout(hold)
		cancelAnimationFrame(frame)
		grip = undefined
	}
	const reach = (g: Grip) => {
		const { view } = session.get(), to = find(g.x + g.dx, g.y + g.dy)
		// laid out anew the words have other numbers, and of pages turned the one it began on may be far away by now
		if (view?.laid !== g.laid || g.from && !view.look.scroll && !view.shown.includes(g.from.page))
			letGo()
		else if (to && (to.page !== g.to?.page || to.word !== g.to.word))
			session.select(range(g.from ??= to, g.to = to))
	}
	const start = (g: Grip) => {
		g.on = true
		busy.add(g.id)
		g.from ??= find(g.x0, g.y0) // a mouse may begin beside the words, however far
		// not on the stage: the pages would not hear that the finger was lifted
		stage.querySelector(PAGES)!.setPointerCapture(g.id)
		tell({ finger: g.handle || g.kind === "touch" })
		reach(g)
		creep(performance.now())
	}
	/** Scrolls slowly while the pointer is held near an edge it was moved to. */
	const creep = (before: number) => void (frame = requestAnimationFrame(now => {
		const { top, bottom } = stage.getBoundingClientRect(), box = stage.querySelector(".scroller"), g = grip!
		const by = g.y < g.y0 - 8 ? Math.min(0, g.y - top - EDGE) : g.y > g.y0 + 8 ? Math.max(0, g.y - bottom + EDGE) : 0
		if (box && by) {
			box.scrollBy({ top: Math.sign(by) * Math.max(1, Math.min(EDGE, Math.abs(by)) * Math.min(50, now - before) / 200), behavior: "instant" })
			reach(g)
		}
		if (box && grip)
			creep(now)
	}))

	/** Erases the marks the pen is on, and offers to undo it, as there is no bar of the pen here. */
	const rub = (e: PointerEvent) => {
		const { view, marks } = session.get(), { leaves } = view!
		for (const { clientX, clientY } of [...e.getCoalescedEvents?.() ?? [], e]) { // a quick sweep has its points far apart
			const at = spotAt(stage, leaves, clientX, clientY)
			if (at && !at.off)
				met(standing(at.page, marks, leaves.get(at.page).over, true), at).forEach(({ mark }) => session.removeMark(mark.id))
		}
	}

	const down = (e: PointerEvent) => {
		const { view, opened } = session.get(), at = e.target as Element, handle = at.closest<HTMLElement>(".handle"), page = at.closest(PAGES), was = chosen()
		kind = e.pointerType
		link = kind === "mouse" && !!at.closest(".link")
		palm = kind === "touch" && isPalm(grip?.kind === "pen", seen, e.timeStamp)
		busy.delete(e.pointerId)
		swallow = false
		if (palm || grip?.on && grip.id !== e.pointerId && !(kind === "pen" && grip.kind === "touch")) {
			busy.add(e.pointerId)
			return e.stopPropagation()
		}
		if (kind === "pen") {
			seen = e.timeStamp
			const hand = finger
			if (hand != null) { // it came down before its pen: the page lets go of it
				stage.querySelector(PAGES)?.dispatchEvent(new PointerEvent("pointercancel", { bubbles: true, pointerId: hand, pointerType: "touch" }))
				busy.add(hand)
			}
		} else if (kind === "touch" && e.isPrimary) {
			finger = e.pointerId
			stage.removeAttribute("data-pen-near")
		}
		letGo() // a second finger pinches
		const rubs = kind === "pen" && !!opened?.flow && inHand("highlight", e, false) === "eraser", side = kind === "pen" && e.button === 2 // it marks too
		if (!view || !e.isPrimary || e.button && !rubs && !side || kind === "pen" && !opened?.flow && !handle)
			return
		// a link is pressed, and the scroll bar pulled
		if (!handle && (!page || at.closest(".link") && !rubs || at === page && e.offsetX >= page.clientWidth))
			return
		const end = handle?.dataset.end as "from" | "to" | undefined
		const from = end && was ? was[end === "from" ? "to" : "from"] : kind === "mouse" || rubs ? undefined : find(e.clientX, e.clientY, kind === "touch" ? 14 : 6)
		if (!from && kind !== "mouse" && !rubs)
			return
		const g: Grip = grip = { id: e.pointerId, kind, from, laid: view.laid, x0: e.clientX, y0: e.clientY, x: e.clientX, y: e.clientY, dx: 0, dy: 0, handle: !!end, rubs, on: rubs }
		if (rubs) {
			busy.add(g.id)
			stage.querySelector(PAGES)!.setPointerCapture(g.id)
			e.stopPropagation()
			rub(e)
		} else if (end && was) {
			const line = lineAt(stage, view, was, end)
			g.dx = (end === "from" ? line.left + 1 : line.right - 1) - g.x
			g.dy = (line.top + line.bottom) / 2 - g.y
			start(g)
		} else if (kind === "touch")
			hold = setTimeout(start, HOLD, g)
	}
	const move = (e: PointerEvent) => {
		const g = grip
		if (e.pointerType === "pen") {
			seen = e.timeStamp
			if (!e.buttons && session.get().opened?.flow) // where it would mark, it must not scroll
				stage.toggleAttribute("data-pen-near", !!find(e.clientX, e.clientY, 6))
		}
		if (!g || e.pointerId !== g.id)
			return
		if (!e.buttons)
			return letGo() // it was let go outside the window
		if (!g.on) {
			if (Math.hypot(e.clientX - g.x0, e.clientY - g.y0) <= (g.kind === "mouse" ? 4 : 8))
				return
			if (g.kind === "touch")
				return letGo()
		}
		e.stopPropagation() // else the page is swiped
		g.x = e.clientX
		g.y = e.clientY
		if (g.rubs)
			rub(e)
		else if (g.on)
			reach(g)
		else
			start(g)
	}
	const up = (e: PointerEvent) => {
		const g = grip, range = chosen()
		if (e.pointerId === finger)
			finger = undefined
		if (e.pointerType === "pen")
			seen = e.timeStamp
		swallow = busy.delete(e.pointerId)
		if (!g || e.pointerId !== g.id)
			return
		letGo()
		if (!g.on || g.rubs || !range)
			return
		if (g.kind !== "pen" || g.handle)
			tell({ finger: g.handle || g.kind === "touch", range })
		else if (e.type === "pointerup")
			void session.mark("highlight", settings().markCol)
		else
			session.select()
	}
	const click = (e: MouseEvent) => {
		const at = e.target as Element, page = !!at.closest(PAGES), { view } = session.get(), was = page && chosen()
		// what the pen sends itself for its tap (not trusted) follows nothing heard here
		const done = e.isTrusted && (swallow || link && !at.closest(".link"))
		if (!e.detail) // by keyboard
			return
		swallow = false
		const clear = was && view && !!inSight(lineAt(stage, view, was, "from"), lineAt(stage, view, was, "to"), roomOf(stage))
		if (was && !clear && !done)
			session.select()
		if (e.detail === 1)
			first = !page ? "used" : clear && !done ? "cleared" : undefined
		// one that ends a drag does nothing, one beside the words selected only lets go of them, and the second of two
		// must not reach the page under a button that is gone. The third keeps the word that two have selected
		if (page && (done || clear || first && e.detail > 1)) {
			e.preventDefault()
			e.stopPropagation()
			if (!done && e.detail < 3)
				session.select()
		}
	}
	const twice = (e: MouseEvent) => {
		const at = e.target as Element, paged = at.closest(".paged")?.getBoundingClientRect()
		// at the sides the first click has turned the page
		if (kind !== "mouse" || first === "used" || !at.closest(PAGES) || at.closest(".link") || paged && actionAt(e.clientX - paged.left, paged.width) !== "bars")
			return
		const word = find(e.clientX, e.clientY, 6), range = word && { from: word, to: word }
		if (range) {
			session.select(range)
			tell({ finger: false, range })
		}
	}
	/** The browser's own menu for a finger held still; that of a link is of use. */
	const menu = (e: MouseEvent) => (kind === "touch" || kind === "pen") && !(e.target as Element).closest(".link") && e.preventDefault()
	/** Keeps the browser from scrolling with the finger that selects. */
	const still = (e: TouchEvent) => (grip?.on || grip?.kind === "pen") && e.cancelable && e.preventDefault()
	/** The hand beside the pen neither scrolls nor clicks. */
	const touch = (e: TouchEvent) => palm && e.cancelable && e.preventDefault()
	const leave = (e: PointerEvent) => e.target === stage && e.pointerType === "pen" && stage.removeAttribute("data-pen-near")

	const all = { pointerdown: down, pointermove: move, pointerup: up, pointercancel: up, pointerleave: leave, click, dblclick: twice, contextmenu: menu, touchstart: touch, touchmove: still }
	for (const [name, f] of Object.entries(all))
		stage.addEventListener(name, f as EventListener, { capture: true, passive: false })
	return () => {
		letGo()
		for (const [name, f] of Object.entries(all))
			stage.removeEventListener(name, f as EventListener, { capture: true })
	}
}

const FAR = 1e6
/** The first or the last line selected as it stands on the screen; far above or below when its page is not there. */
export function lineAt(stage: Element, { leaves, shown }: Pick<View, "leaves" | "shown">, selection: Range, end: "from" | "to"): Rect {
	const { page } = selection[end], words = leaves.get(page).words, lines = words ? linesOf(selection, page, words) : [], far = page < shown[0] ? -FAR : FAR
	return boxAt(stage, leaves, page, end === "from" ? lines.slice(0, 4) : lines.slice(-4)) ?? { left: 0, right: 0, top: far, bottom: far }
}

/** Where words are seen: between the bars of the reader, as scrolled pages go on under them, and of a page pinched larger what is looked at. */
export function roomOf(stage: Element): Rect {
	const { left, right } = stage.getBoundingClientRect(), [head, foot] = [".reader-head", ".reader-foot"].map(s => document.querySelector(s)!.getBoundingClientRect())
	const { offsetLeft: x, offsetTop: y, width, height } = visualViewport!
	return { left: Math.max(left, x), top: Math.max(head.bottom, y), right: Math.min(right, x + width), bottom: Math.min(foot.top, y + height) }
}
const inSight = (first: Rect, last: Rect, room: Rect) => last.bottom > room.top && first.top < room.bottom

/** The first word that is seen as a whole line, or undefined: there selecting by keyboard begins. */
export function firstSeen(stage: Element, { leaves, shown }: Pick<View, "leaves" | "shown">, room: Rect): Word | undefined {
	for (const page of shown) {
		const { words, picture } = leaves.get(page)
		for (let i = 0; picture && words && i < words.words.length; i++) {
			const at = isOn(words, i, picture.view) && boxAt(stage, leaves, page, [...words.boxes.subarray(i * 4, i * 4 + 4)])
			if (at && at.top >= room.top && at.bottom <= room.bottom && at.right > room.left && at.left < room.right)
				return { page, word: i }
		}
	}
	return
}

/**
 * Where a bar stands: above the first line selected, else below the last one and what hangs there (`under`), else
 * between them; always inside the room. undefined: the words are out of sight.
 */
export function barAt(first: Rect, last: Rect, width: number, height: number, room: Rect, under = 0) {
	if (!inSight(first, last, room))
		return
	const above = first.top - height - 8, below = last.bottom + under + 8, over = above >= room.top, fits = below + height <= room.bottom
	const { left, right } = over ? first : fits ? last : room
	return {
		left: Math.max(room.left + 8, Math.min(room.right - 8 - width, (left + right - width) / 2)),
		top: over ? above : fits ? below : (Math.max(first.top, room.top) + Math.min(last.bottom, room.bottom) - height) / 2,
	}
}

/** What the card for a note on the words selected needs. */
export async function askNote(stage: Element, session: Session): Promise<CardAsk | undefined> {
	const { view, selection } = session.get(), ends = view && selection && (["from", "to"] as const).map(end => lineAt(stage, view, selection, end)), words = await session.quote()
	return ends && words && { on: { k: "highlight", col: settings().markCol, ...words }, at: beside(ends, ends[1], innerHeight) }
}

/** Safari lets a page copy only during the click itself, so it is handed what is still being fetched. */
export async function copy(words: Promise<string | undefined>) {
	try {
		await navigator.clipboard.write([new ClipboardItem({ "text/plain": words.then(s => s ? new Blob([s], { type: "text/plain" }) : Promise.reject(new Error("nothing"))) })])
		toast(t("copied"))
	} catch {
		if (await words) // that there are none was said already
			toast(t("failed"))
	}
}
