// The text of a note next to its sign on the page; on a narrow screen a sheet from below.
import { LoaderCircle, X } from "lucide-react"
import { useEffect, useLayoutEffect, useReducer, useRef, useState, type CSSProperties } from "react"
import { engine } from "../../engine/client"
import { strings } from "../../i18n"
import { Button, IconButton } from "../../ui/kit"
import type { NoteAsk, Reading } from "../contract"
import type { Rect } from "../spot"

const t = strings({
	title: "Note {sign}", go: "Go to the note", close: "Close", loading: "Loading", empty: "This note is empty.", failed: "The note could not be read.",
}, {
	title: "Chú thích {sign}", go: "Đến chú thích", close: "Đóng", loading: "Đang tải", empty: "Chú thích này trống.", failed: "Không đọc được chú thích.",
})

const GAP = 8, EDGE = 12, LEAST = 180

/** Below the sign, or above it where there is more room; `room` is enough of it. It hangs on the edge next to the sign, so it stays there as it grows. */
export function placed(at: Rect, w: number, h: number, room = 260) {
	const { left, right } = at
	// after the window was turned the words are elsewhere, but the card has to stay on the screen
	const [top, end] = [at.top, at.bottom].map(y => Math.max(60, Math.min(h - 60, y)))
	// a mark as long as the screen has room neither above nor below: its last lines are covered then
	const bottom = Math.max(top, h - end) < LEAST ? Math.max(EDGE - GAP, h - room) : end
	const width = Math.min(380, w - 2 * EDGE), below = h - bottom, under = below >= room || below >= top
	return {
		width, left: Math.max(EDGE, Math.min(w - EDGE - width, (left + right - width) / 2)),
		top: under ? bottom + GAP : undefined, bottom: under ? undefined : h - top + GAP,
		height: Math.min(400, (under ? below : top) - GAP - EDGE),
	}
}

/**
 * The style of a card next to `at`, or of a sheet from below. While the page is pinched larger, the window is not
 * what the reader sees: the card is laid out on the part that is in view, in its usual size, and goes along with it.
 */
export function useStand(at: Rect, room?: number): CSSProperties {
	const [, again] = useReducer(n => n + 1, 0), view = visualViewport, by = view?.scale ?? 1
	useEffect(() => {
		view?.addEventListener("resize", again)
		view?.addEventListener("scroll", again)
		return () => {
			view?.removeEventListener("resize", again)
			view?.removeEventListener("scroll", again)
		}
	}, [])
	if (!view || by < 1.01)
		return Object.fromEntries(Object.entries(placed(at, innerWidth, innerHeight, room)).map(([k, v]) => ["--" + k, v == null ? "auto" : v + "px"]))
	const w = view.width * by, h = view.height * by, x = (n: number) => (n - view.offsetLeft) * by, y = (n: number) => (n - view.offsetTop) * by
	const { left, top, bottom = 0, width, height } = matchMedia("(max-width: 760px)").matches ? { left: 0, width: w, height: h * .88 }
		: placed({ left: x(at.left), right: x(at.right), top: y(at.top), bottom: y(at.bottom) }, w, h, room)
	return {
		inset: `${view.offsetTop + (top ?? h - bottom) / by}px auto auto ${view.offsetLeft + left / by}px`, width, maxHeight: height,
		transform: `scale(${1 / by})` + (top == null ? " translateY(-100%)" : ""), transformOrigin: "0 0", animation: "none",
	}
}

export function NotePopover({ ask: { link, at }, r, onClose }: { ask: NoteAsk, r: Reading, onClose: () => void }) {
	const box = useRef<HTMLDialogElement>(null), [note, setNote] = useState<{ text: string, page: number } | "failed">()
	// a modal dialog keeps the focus inside and hands it back, and a click beside it does not turn the page
	useLayoutEffect(() => {
		const dialog = box.current!
		dialog.showModal()
		dialog.querySelector<HTMLElement>(".words")!.focus()
		return () => dialog.close()
	}, [])
	useEffect(() => {
		let gone = false
		const show = (n: typeof note) => gone || setNote(n)
		setNote(undefined)
		engine.note(link.uri).then(show, () => show("failed"))
		return () => void (gone = true)
	}, [link.uri])

	// a paragraph that goes on over the page comes in two lines
	const text = note === "failed" ? t("failed") : note && (note.text.trim().replace(/\n(?=[("“‘]?\p{Ll})/gu, " ") || t("empty"))
	return <dialog ref={box} className="note" aria-labelledby="note-title" style={useStand(at)}
		onKeyDown={e => e.stopPropagation()} onClick={e => e.target === e.currentTarget && e.detail < 2 && onClose()} onCancel={e => {
			e.preventDefault()
			onClose()
		}}>
		<div>
			<header>
				<b id="note-title">{t("title", { sign: link.text.replace(/[^\p{L}\p{N}*†‡§¶#]/gu, "") }).trim()}</b>
				<Button kind="ghost" onClick={() => {
					onClose()
					r.go(note && note !== "failed" && note.page >= 0 ? note.page : link.page)
				}}>{t("go")}</Button>
				<IconButton icon={X} label={t("close")} onClick={onClose} />
			</header>
			<div className="words" tabIndex={0} role="group" aria-labelledby="note-title" aria-busy={!note}>{text ?? <LoaderCircle className="spin" size={18} aria-label={t("loading")} />}</div>
		</div>
	</dialog>
}
