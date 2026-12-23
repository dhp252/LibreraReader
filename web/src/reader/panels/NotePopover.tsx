// The text of a note next to its sign on the page; on a narrow screen a sheet from below.
import { LoaderCircle, X } from "lucide-react"
import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties } from "react"
import { engine } from "../../engine/client"
import { strings } from "../../i18n"
import { Button, IconButton } from "../../ui/kit"
import type { NoteAsk, Reading } from "../contract"

const t = strings({
	title: "Note {sign}", go: "Go to the note", close: "Close", loading: "Loading", empty: "This note is empty.", failed: "The note could not be read.",
}, {
	title: "Chú thích {sign}", go: "Đến chú thích", close: "Đóng", loading: "Đang tải", empty: "Chú thích này trống.", failed: "Không đọc được chú thích.",
})

const GAP = 8, EDGE = 12, ROOM = 260

/** Below the sign, or above it where there is more room. It hangs on the edge next to the sign, so it stays there as it grows. */
export function placed({ left, right, top, bottom }: Pick<DOMRect, "left" | "right" | "top" | "bottom">, w: number, h: number) {
	const width = Math.min(380, w - 2 * EDGE), below = h - bottom, under = below >= ROOM || below >= top
	return {
		width, left: Math.max(EDGE, Math.min(w - EDGE - width, (left + right - width) / 2)),
		top: under ? bottom + GAP : undefined, bottom: under ? undefined : h - top + GAP,
		height: Math.min(400, (under ? below : top) - GAP - EDGE),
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
	const text = note === "failed" ? t("failed") : note && (note.text.trim().replace(/\n(?=[("“‘]?\p{Ll})/gu, " ") || t("empty")), place = placed(at, innerWidth, innerHeight)
	return <dialog ref={box} className="note" aria-labelledby="note-title" style={Object.fromEntries(Object.entries(place).map(([k, v]) => ["--" + k, v == null ? "auto" : v + "px"])) as CSSProperties}
		onKeyDown={e => e.stopPropagation()} onClick={e => e.target === e.currentTarget && onClose()} onCancel={e => {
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
