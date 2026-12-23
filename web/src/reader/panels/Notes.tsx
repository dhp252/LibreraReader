// The marks, notes and bookmarks of the book, from every device. Each leads to its page, and can be changed here.
import { Bookmark as Ribbon, Check, EllipsisVertical, Pencil, Trash2 } from "lucide-react"
import { memo, useEffect, useEffectEvent, useLayoutEffect, useMemo, useRef, useState, type Dispatch, type SetStateAction } from "react"
import { flushSync } from "react-dom"
import type { PanelProps } from "."
import { strings, when } from "../../i18n"
import type { Bookmark, Mark } from "../../types"
import { Button, IconButton, Panel, Segments } from "../../ui/kit"
import type { Reading } from "../contract"
import { noteOf, type NewMark } from "../session"
import { closeSheet, pageNo } from "./parts"

const t = strings({
	title: "Notes and marks", show: "Show",
	all: "All {n}", marks: "Marks {n}", notes: "Notes {n}", bookmarks: "Bookmarks {n}",
	highlight: "Highlight", underline: "Underline", strike: "Strikethrough", ink: "Drawing", bookmark: "Bookmark",
	lost: "Not found in this copy of the book", none: "This book has none.",
	empty: "Nothing here yet", how: "Select words in the book to mark them or to add a note. The ribbon at the top sets a bookmark. What you make on your phone shows up here too.",
	more: "Change: {what}", edit: "Edit the note", add: "Add a note", done: "Done", remove: "Delete", note: "Note",
}, {
	title: "Ghi chú và đánh dấu", show: "Hiện",
	all: "Tất cả {n}", marks: "Đánh dấu {n}", notes: "Ghi chú {n}", bookmarks: "Dấu trang {n}",
	highlight: "Tô sáng", underline: "Gạch chân", strike: "Gạch ngang", ink: "Nét vẽ", bookmark: "Dấu trang",
	lost: "Không tìm thấy trong bản sách này", none: "Không có mục nào.",
	empty: "Chưa có gì", how: "Hãy chọn chữ trong sách để đánh dấu hoặc thêm ghi chú. Bấm hình dải ruy băng ở trên cùng để đặt dấu trang. Những gì bạn tạo trên điện thoại cũng hiện ở đây.",
	more: "Thay đổi: {what}", edit: "Sửa ghi chú", add: "Thêm ghi chú", done: "Xong", remove: "Xóa", note: "Ghi chú",
})

export interface Item { id: string, kind: Mark["k"] | "bookmark", page?: number, t: number, words?: string, note: string, colour?: string, mark?: Mark, bookmark?: Bookmark }

const FILTERS = {
	all: () => true,
	marks: (i: Item) => i.kind !== "bookmark",
	notes: (i: Item) => !!i.note,
	bookmarks: (i: Item) => i.kind === "bookmark",
}

const at = ({ page = -1 }: Item) => page < 0 ? Number.MAX_VALUE : page
const byPage = (a: Item, b: Item) => at(a) - at(b)
/** One list in the order of the book; what has no page here stands at the end. */
export function inOrder({ marks, bookmarks }: Pick<Reading, "marks" | "bookmarks">): Item[] {
	return [
		...marks.map(({ mark: m, page }): Item => ({ id: m.id, kind: m.k, page, t: m.t, words: m.q, note: m.note?.trim() ?? "", colour: m.col, mark: m })),
		...bookmarks.map(({ bookmark: b, page }): Item => ({ id: "b" + b.t, kind: "bookmark", page, t: b.t, words: b.pt || (noteOf(b) ? "" : b.text), note: noteOf(b), bookmark: b })),
	].sort(byPage)
}

/** Keeps a note with its mark. One that is not made yet, or that another device erased meanwhile, is added for it: that one is given, as it has a new id. */
export function keepNote({ change, add }: Pick<Reading, "change" | "add">, mark: NewMark, note: string, goesOn: boolean, saw?: string) {
	const there = !!mark.id && change(mark.id, { note }, goesOn, saw)
	return there || !note ? undefined : add({ ...mark, note })
}

/** The entry whose actions are shown, and whether its note is being written. `was`: as it was seen last then; `as`: its first id, when its mark was added again. */
interface Used { id: string, writes?: boolean, was?: Item, as?: string }

export function Notes({ r, onClose }: PanelProps) {
	const { chosen } = r, all = useMemo(() => inOrder(r), [r.marks, r.bookmarks]), list = useRef<HTMLDivElement>(null)
	const [filter, setFilter] = useState<keyof typeof FILTERS>("all"), [used, setUsed] = useState<Used>(), [met, setMet] = useState<Reading["chosen"]>()
	const now = used?.writes ? all.find(i => i.id === used.id) : undefined
	if (used && now?.page != null && now !== used.was)
		setUsed({ ...used, was: now })
	// one whose note is being written stays where it is, also when another device erased it, until its page is known again
	const items = used?.was && now?.page == null ? [...all.filter(i => i !== now), { ...used.was, ...now, page: used.was.page }].sort(byPage) : all
	if (chosen !== met) {
		setMet(chosen)
		if (chosen) {
			setUsed(chosen)
			if (!items.some(i => i.id === chosen.id && FILTERS[filter](i)))
				setFilter("all")
		}
	}
	// a note being written stays in the list, also while it is empty
	const shown = items.filter(i => FILTERS[filter](i) || used?.writes && i.id === used.id), lost = shown.filter(i => i.page === -1)
	const here = shown.filter(i => r.shown.includes(i.page!)).map(i => i.id).join()
	const found = shown.filter(i => i.page != null).map(i => i.id).sort().join(), was = useRef({ filter, found: "" })
	useEffect(() => {
		// an entry that came or went does not move the list, and nothing does while a note is being written
		const still = used?.writes || was.current.found && was.current.filter === filter && was.current.found !== found
		was.current = { filter, found }
		if (still)
			return
		// the mark that was clicked, else what stands on the page
		const clicked = list.current?.querySelector("[data-chosen]")
		if (clicked)
			clicked.scrollIntoView({ block: "center" })
		else
			list.current?.querySelector("[aria-current]")?.scrollIntoView({ block: "nearest" })
	}, [chosen, here, found])
	const latest = useRef({ r, onClose })
	latest.current = { r, onClose }
	const draw = (some: Item[]) => <ul>{some.map(i => {
		const mine = used?.id === i.id ? used : undefined
		return <Entry key={mine?.as ?? i.id} i={i} chosen={i.id === chosen?.id} here={r.shown.includes(i.page!)} used={mine} gone={!!mine?.writes && !now} onUse={setUsed} latest={latest} />
	})}</ul>

	return <Panel title={t("title")} onClose={onClose}>
		{items.length ? <>
			<div className="chips panel-top"><Segments label={t("show")} value={filter} onChange={setFilter} options={(Object.keys(FILTERS) as (keyof typeof FILTERS)[]).map(value => ({ value, label: t(value, { n: items.filter(FILTERS[value]).length }) }))} /></div>
			{!shown.length && <p className="quiet">{t("none")}</p>}
			<div className="items" ref={list}>
				{draw(shown.filter(i => i.page !== -1))}
				{!!lost.length && <section><h3>{t("lost")}</h3>{draw(lost)}</section>}
			</div>
		</> : <div className="nothing"><Ribbon size={28} strokeWidth={1.5} aria-hidden /><b>{t("empty")}</b><p>{t("how")}</p></div>}
	</Panel>
}

interface EntryProps { i: Item, chosen: boolean, here: boolean, used?: Used, gone: boolean, onUse: Dispatch<SetStateAction<Used | undefined>>, latest: { current: PanelProps } }
/** `gone`: another device erased it while its note is written. */
const Entry = memo(function Entry({ i, chosen, here, used, gone, onUse, latest }: EntryProps) {
	const box = useRef<HTMLLIElement>(null), writes = !!used?.writes, text = <Text i={writes ? { ...i, note: "" } : i} />
	const shut = () => {
		onUse(undefined)
		const stays = !gone && (used?.as ?? i.id) === i.id // else it leaves the list now, or goes on there as another
		;(stays ? box.current!.querySelector<HTMLElement>(".item-more") : box.current!.closest<HTMLElement>(".panel"))!.focus({ preventScroll: true })
	}
	useEffect(() => { // nobody is writing in it
		if (gone && !box.current!.contains(document.activeElement))
			onUse(undefined)
	}, [gone])
	useEffect(() => { // at the lower edge they would open out of sight
		if (used)
			box.current!.querySelector(".item-acts")!.scrollIntoView({ block: "nearest" })
	}, [!used])
	const remove = () => {
		const panel = box.current!.closest<HTMLElement>(".panel")!, all = [...panel.querySelectorAll<HTMLElement>(".item-more")], at = all.findIndex(b => box.current!.contains(b))
		if (i.bookmark)
			latest.current.r.removeBookmark(i.bookmark)
		else
			latest.current.r.removeMark(i.id)
		onUse(undefined)
		;(all[at + 1] ?? all[at - 1] ?? panel).focus({ preventScroll: true })
	}
	const keep: Keep = (note, goesOn, saw) => {
		if (gone && !note)
			return
		if (i.bookmark)
			return latest.current.r.saveBookmark({ ...i.bookmark, text: note || i.bookmark.pt || "p. " + ((i.page ?? 0) + 1) }, saw)
		const made = keepNote(latest.current.r, i.mark!, note, goesOn, saw)
		if (made)
			onUse(used => used && { ...used, id: made.id, as: used.as ?? used.id })
	}

	return <li className="item" ref={box} data-chosen={chosen || undefined} onKeyDown={e => {
		if (!used || e.nativeEvent.isComposing || e.key !== "Escape" && !(writes && e.key === "Enter" && (e.ctrlKey || e.metaKey)))
			return
		e.preventDefault()
		e.stopPropagation()
		shut()
	}}>
		{i.page === -1 ? <div className="entry">{text}</div> : <button type="button" className="entry" disabled={i.page == null} aria-current={here ? "true" : undefined} onClick={() => {
			latest.current.r.go(i.page!)
			closeSheet(latest.current.onClose)
		}}>{text}</button>}
		<IconButton className="item-more" icon={EllipsisVertical} label={t("more", { what: nameOf(i) })} aria-expanded={!!used} onClick={() => onUse(used ? undefined : { id: i.id })} />
		{writes && <Field className="item-note" note={i.note} onKeep={keep} />}
		{used && <div className="item-acts">
			{writes ? <Button kind="ghost" icon={Check} onClick={shut}>{t("done")}</Button> : <>
				<Button kind="ghost" icon={Pencil} onClick={() => onUse({ id: i.id, writes: true })}>{t(i.note ? "edit" : "add")}</Button>
				<Button kind="danger" icon={Trash2} onClick={remove}>{t("remove")}</Button>
			</>}
		</div>}
	</li>
}, sameEntry)
/** All items are new objects whenever one mark is kept, and a book can have hundreds; what an entry shows and does is in their fields. */
function sameEntry(a: EntryProps, b: EntryProps) {
	return (["chosen", "here", "used", "gone"] as const).every(k => a[k] === b[k]) && (["id", "kind", "page", "t", "words", "note", "colour"] as const).every(k => a.i[k] === b.i[k])
}

const placeOf = ({ page = -1 }: Item) => page < 0 ? "" : pageNo(page)
const nameOf = (i: Item) => [t(i.kind), placeOf(i)].filter(Boolean).join(", ")
const Text = ({ i }: { i: Item }) => <>
	<small>
		{i.kind === "bookmark" ? <Ribbon size={14} aria-hidden /> : <i className="colour" style={{ backgroundColor: i.colour }} />}
		{placeOf(i) && placeOf(i) + " · "}{t(i.kind)}<time>{when(i.t)}</time>
	</small>
	{i.words && <span className="words">{i.words}</span>}
	{i.note && <span className="written">{i.note}</span>}
</>

/** `saw`: what the reader wrote over, when another device has changed that since. */
type Keep = (note: string, goesOn: boolean, saw?: string) => void
/** A note being written. It is kept with every pause and whenever the field goes, so there is nothing to save or to lose. */
export function Field({ note, onKeep, className }: { note: string, onKeep: Keep, className?: string }) {
	const box = useRef<HTMLTextAreaElement>(null), [text, setText] = useState(note), typed = text.trim()
	/** The note as it is kept, and whether it was typed here: what is typed next goes on with that change. `saw`: the one written over, when it is another by now. */
	const [kept, setKept] = useState<{ note: string, mine: boolean, saw?: string }>({ note, mine: false })
	if (note !== kept.note) {
		setKept({ note, mine: note === typed, saw: note === typed || typed === kept.note ? undefined : kept.saw ?? kept.note })
		if (typed === kept.note)
			setText(note) // changed on another device, and not here
	}
	const keep = () => typed !== kept.note && onKeep(typed, kept.mine, kept.saw), leave = useEffectEvent(keep)
	useEffect(() => { // soon, as a tab that is closed has no time left to keep anything
		const wait = setTimeout(leave, 200)
		return () => clearTimeout(wait)
	}, [typed])
	// not a plain effect: those of the book, which forgets its marks when it is left, end before those of its panel
	useLayoutEffect(() => {
		// at once, as a tab that is closed tells both, and a new note would be added twice
		const away = () => flushSync(leave), hidden = () => document.hidden && away(), { value } = box.current!
		box.current!.focus({ preventScroll: true })
		box.current!.setSelectionRange(value.length, value.length)
		box.current!.scrollIntoView({ block: "nearest" }) // all of it, not only the line written in
		document.addEventListener("visibilitychange", hidden)
		addEventListener("beforeunload", away) // what is written only in pagehide is lost now and then, as the page goes with it
		addEventListener("pagehide", away) // the one that phones and tablets have
		return () => {
			document.removeEventListener("visibilitychange", hidden)
			removeEventListener("beforeunload", away)
			removeEventListener("pagehide", away)
			leave()
		}
	}, [])
	return <label className={className}>{t("note")}<textarea ref={box} rows={3} value={text} onChange={e => setText(e.target.value)} onBlur={keep} /></label>
}
