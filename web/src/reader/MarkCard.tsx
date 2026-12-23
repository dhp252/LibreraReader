// One mark next to its words: its colour, its note, and what else can be done with it.
import { Copy, Trash2, X } from "lucide-react"
import { useEffect, useId, useLayoutEffect, useRef, useState } from "react"
import { strings } from "../i18n"
import { setSettings } from "../state/settings"
import { Button, IconButton } from "../ui/kit"
import type { Reading } from "./contract"
import { Colours } from "./MarkBar"
import { colour, INKS, MARKS } from "./pages"
import { useStand } from "./panels/NotePopover"
import { Field, keepNote } from "./panels/Notes"
import type { NewMark, Session } from "./session"
import type { Rect } from "./spot"
import { copy } from "./words"

const t = strings({
	highlight: "Highlight", underline: "Underline", strike: "Strikethrough", ink: "Drawing", new: "Add a note",
	close: "Close", colour: "Colour", copy: "Copy", remove: "Delete", show: "Show in the notes",
}, {
	highlight: "Tô sáng", underline: "Gạch chân", strike: "Gạch ngang", ink: "Nét vẽ", new: "Thêm ghi chú",
	close: "Đóng", colour: "Màu", copy: "Sao chép", remove: "Xóa", show: "Xem trong ghi chú",
})

/** What the card is about, and where that stands on the screen. Without an id the mark is made when there is a note. */
export interface CardAsk { on: NewMark, at: Rect }

export function MarkCard({ ask: { on, at }, session, openPanel, onClose }: { ask: CardAsk, session: Session, openPanel: Reading["openPanel"], onClose: () => void }) {
	const box = useRef<HTMLDialogElement>(null), pressed = useRef<EventTarget>(null), opened = useRef(0), next = useRef<HTMLElement>(null), id = useId()
	/** The mark as it was last: another device may change it, or erase it while its note is written. */
	const [mark, setMark] = useState(on), there = session.get().marks.find(m => m.mark.id === mark.id)?.mark, gone = !!mark.id && !there, { q } = mark, ink = mark.k === "ink"
	if (there && there !== mark)
		setMark(there)

	useLayoutEffect(() => {
		const dialog = box.current!, from = document.activeElement as HTMLElement
		if (!from.matches(":focus-visible"))
			from.blur() // a mark that was clicked does not get the focus back, or Space would open it again
		dialog.showModal()
		opened.current = performance.now()
		if (on.id)
			dialog.focus({ preventScroll: true }) // a phone's keyboard comes only when a note is wanted
		else
			dialog.querySelector("textarea")!.focus()
		return () => {
			dialog.close()
			next.current?.focus({ preventScroll: true })
		}
	}, [])
	useEffect(() => { // nobody is writing in it
		if (gone && document.activeElement?.tagName !== "TEXTAREA")
			onClose()
	}, [gone])

	const keep = (note: string, goesOn: boolean, saw?: string) => {
		const made = keepNote(session, mark, note, goesOn, saw)
		if (!made)
			return
		setMark(made)
		session.select()
	}
	const close = () => {
		if (there && !on.id && !mark.note)
			session.erase(mark.id!) // made for a note that was taken back
		onClose()
	}
	return <dialog ref={box} className="note mark-card" tabIndex={-1} aria-labelledby={id} style={useStand(at, 340)}
		onKeyDown={e => e.stopPropagation()} onPointerDown={e => void (pressed.current = e.target)} onClick={e => {
			// beside the card, but not with the second click of the two that opened it
			if (e.target === e.currentTarget && pressed.current === e.target && e.detail < 2 && e.timeStamp > opened.current + 300)
				close()
		}}
		onCancel={e => {
			e.preventDefault()
			close()
		}} onClose={() => box.current && !box.current.open && onClose()}>
		<div>
			<header><b id={id}>{t(on.id ? mark.k : "new")}</b><IconButton icon={X} label={t("close")} onClick={close} /></header>
			{!ink && q && <p className="words">{q}</p>}
			<div className="dots" role="group" aria-label={t("colour")}>
				<Colours of={ink ? INKS : MARKS} now={colour(mark.col).toLowerCase()} own={colour(on.col).toLowerCase()} onPick={col => {
					if (there)
						session.change(mark.id!, { col })
					else
						setMark({ ...mark, col })
					if (!ink && Object.values(MARKS).includes(col)) // the next one gets it too
						setSettings({ [mark.k === "highlight" ? "markCol" : "lineCol"]: col })
				}} />
			</div>
			<Field note={mark.note?.trim() ?? ""} onKeep={keep} />
			{(there || q) && <footer>
				{there && <Button kind="ghost" onClick={() => {
					onClose()
					session.choose(mark.id!)
					openPanel("notes")
				}}>{t("show")}</Button>}
				{!ink && q && <IconButton icon={Copy} label={t("copy")} onClick={() => {
					void copy(Promise.resolve(q))
					close()
				}} />}
				{there && <IconButton className="danger" icon={Trash2} label={t("remove")} onClick={e => {
					const marks = [...document.querySelectorAll<HTMLElement>(".mark")].filter(m => !m.closest("[inert]"))
					if (!e.detail) // by keyboard: the reader goes on at the next one on the page
						next.current = marks[marks.findLastIndex(m => m.dataset.id === mark.id) + 1] ?? document.querySelector(".stage")
					session.removeMark(mark.id!)
					onClose()
				}} />}
			</footer>}
		</div>
	</dialog>
}
