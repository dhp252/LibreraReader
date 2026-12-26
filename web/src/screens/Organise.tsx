// What puts a book in order: the star, its tags, and whether it is on the list of those read last. All of it is the phone's too.
import { ChevronDown, ChevronUp, History, Plus, Star, Tag } from "lucide-react"
import { useId, useState, type FormEvent } from "react"
import { strings } from "../i18n"
import { data, useData } from "../state/data"
import type { Book } from "../types"
import { Button, toast } from "../ui/kit"
import { langOf, tagNames } from "./lists"
import { tell } from "./Shell"

const t = strings({
	favourite: "Favourite", tags: "Tags", none: "None", of: "Tags of this book", new: "New tag", eg: "Such as: summer, for work", add: "Add",
	forget: "Take off the Recent list", forgotten: "Taken off the Recent list. Your place in it stays.", gone: "Taken off the Recent list.", undo: "Undo",
}, {
	favourite: "Yêu thích", tags: "Thẻ", none: "Chưa có", of: "Thẻ của cuốn này", new: "Thẻ mới", eg: "Ví dụ: mùa hè, công việc", add: "Thêm",
	forget: "Bỏ khỏi danh sách Gần đây", forgotten: "Đã bỏ khỏi danh sách Gần đây. Vị trí đọc vẫn còn.", gone: "Đã bỏ khỏi danh sách Gần đây.", undo: "Hoàn tác",
})

/** Takes a book off the list of those read last, and offers the way back. */
export const forget = (key: string, placed: boolean) =>
	data.forget(key).then(undo => void toast(t(placed ? "forgotten" : "gone"), { label: t("undo"), run: () => void undo().catch(tell) }, "recent"), tell)

export function Organise({ book }: { book: Book }) {
	const { key, favourite, tags, recent, place } = book, [open, setOpen] = useState(false), id = useId()
	return <div>
		<button type="button" className="line" aria-pressed={favourite} onClick={() => void data.setFavourite(key, !favourite).catch(tell)}>
			<Star size={20} strokeWidth={1.75} fill={favourite ? "currentColor" : "none"} aria-hidden /><span>{t("favourite")}</span>
		</button>
		<button type="button" className="line" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
			<Tag size={20} strokeWidth={1.75} aria-hidden /><span>{t("tags")}</span><small lang={langOf(tags.join())}>{tags.join(", ") || t("none")}</small>{open ? <ChevronUp size={18} aria-hidden /> : <ChevronDown size={18} aria-hidden />}
		</button>
		<div id={id}>{open && <Tags book={book} />}</div>
		{recent > 0 && <button type="button" className="line" onClick={e => {
			(e.currentTarget.parentElement!.firstChild as HTMLElement).focus() // this button goes away
			void forget(key, !!place)
		}}><History size={20} strokeWidth={1.75} aria-hidden /><span>{t("forget")}</span></button>}
	</div>
}

/** All tags there are, those of the book pressed, and a line for new ones. */
function Tags({ book: { key, tags } }: { book: Book }) {
	const all = useData().tags.toSorted((a, b) => a.localeCompare(b)), [typed, setTyped] = useState(""), id = useId()
	const set = (tag: string, on: boolean) => data.setTag(key, tag, on)
	async function add(e: FormEvent) {
		e.preventDefault()
		try {
			for (const tag of tagNames(typed, all))
				await set(tag, true)
			setTyped("")
		} catch (e) {
			tell(e)
		}
	}
	return <div className="book-tags">
		{all.length > 0 && <div className="chips" role="group" aria-label={t("of")}>
			{all.map(tag => <button key={tag} type="button" aria-pressed={tags.includes(tag)} onClick={() => void set(tag, !tags.includes(tag)).catch(tell)}><span lang={langOf(tag)}>{tag}</span></button>)}
		</div>}
		<form onSubmit={e => void add(e)}>
			<div className="field"><label htmlFor={id}>{t("new")}</label><input id={id} value={typed} maxLength={80} placeholder={t("eg")} autoComplete="off" enterKeyHint="done" onChange={e => setTyped(e.target.value)} /></div>
			<Button type="submit" icon={Plus} disabled={!tagNames(typed, all).length}>{t("add")}</Button>
		</form>
	</div>
}
