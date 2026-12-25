// Adding books from this computer: choosing them or dropping them on the library, what to do about names that are taken,
// how far it is, and what did not get there.
import { CloudAlert, LoaderCircle, Plus, Upload, X } from "lucide-react"
import { useEffect, useEffectEvent, useRef, useState, useSyncExternalStore } from "react"
import { strings } from "../i18n"
import { go } from "../router"
import type { Adding as Going, Picked, Problem } from "../state/contract"
import { data, useData } from "../state/data"
import { targets } from "../sync/adding"
import { Bar, Button, IconButton, toast } from "../ui/kit"
import { langOf } from "./lists"
import { Unlock } from "./door"
import { Ask, numberOf, numbered, panelPath, problemWords, tell } from "./Shell"

const t = strings({
	add: "Add books", none: "No books on the server yet", noneX: "Drop EPUB or PDF files here, or choose them. They go to the Books folder on your server, so your phone lists them too.", choose: "Choose files",
	drop: "Drop the files to add them to {folder}", looks: "Looking for books with the same name on your server…", busy: "One moment: the books before these are still on their way.",
	adding: "Adding {i} of {total}", stop: "Stop", added: "{n} book added. Your other devices show it after their next sync.|{n} books added. Your other devices show them after their next sync.",
	refused: "“{name}” was left out: it is empty or not a book.|{n} files were left out: they are empty or not books.",
	show: "Show it", hidden: "“{name}” is on the server, but no device lists it: a phone removed this name from the library. On the phone, choose “Add to Library” for the file.|{n} books are on the server, but no device lists them: a phone removed these names from the library. On the phone, choose “Add to Library” for the files.",
	taken: "This name is already there.|{n} of these names are already there:", isIn: "“{name}” is in {folder}. Replace puts the new file in place of the old one, on the server and on every device. Keep both adds a number to the new name.",
	areIn: "{names}. Replace puts the new files in place of the old ones, on the server and on every device. Keep both adds a number to the new names.", more: "and {n} more", inFolder: "“{name}” (in {folder})",
	both: "Keep both", replace: "Replace", skip: "Skip",
	left: "“{name}” was not added.|{n} books were not added.", again: "Try again", close: "Close",
	door: "This web app is locked. Unlock it, then choose the files again.",
	offline: "There is no connection. Try again when it is back.", readOnly: "The server does not let you write to this folder (error {status}).", full: "The server has no space left. Free some space there, then try again.",
}, {
	add: "Thêm sách", none: "Chưa có sách nào trên máy chủ", noneX: "Hãy thả tệp EPUB hoặc PDF vào đây, hoặc bấm nút để chọn. Sách được lưu vào thư mục Books trên máy chủ của bạn, nên điện thoại cũng thấy.", choose: "Chọn tệp",
	drop: "Thả tệp để thêm vào {folder}", looks: "Đang xem trên máy chủ có sách nào trùng tên không…", busy: "Xin chờ một chút: những cuốn trước vẫn đang được gửi.",
	adding: "Đang thêm {i}/{total}", stop: "Dừng", added: "Đã thêm {n} cuốn. Các thiết bị khác sẽ thấy sách sau lần đồng bộ tới.",
	refused: "Đã bỏ qua “{name}”: tệp trống hoặc không phải là sách.|Đã bỏ qua {n} tệp: tệp trống hoặc không phải là sách.",
	show: "Xem sách", hidden: "“{name}” đã có trên máy chủ nhưng không thiết bị nào hiện sách này, vì điện thoại đã xóa tên đó khỏi thư viện. Trên điện thoại, hãy chọn “Thêm vào thư viện” cho tệp này.|{n} cuốn đã có trên máy chủ nhưng không thiết bị nào hiện, vì điện thoại đã xóa các tên đó khỏi thư viện. Trên điện thoại, hãy chọn “Thêm vào thư viện” cho các tệp này.",
	taken: "Đã có sách trùng tên.|{n} tên trong số này đã có rồi:", isIn: "“{name}” đã có trong {folder}. Thay thế: tệp mới thay cho tệp cũ, trên máy chủ và trên mọi thiết bị. Giữ cả hai: tên mới có thêm một con số.",
	areIn: "{names}. Thay thế: tệp mới thay cho tệp cũ, trên máy chủ và trên mọi thiết bị. Giữ cả hai: tên mới có thêm một con số.", more: "và {n} tên khác", inFolder: "“{name}” (trong {folder})",
	both: "Giữ cả hai", replace: "Thay thế", skip: "Bỏ qua",
	left: "Chưa thêm được “{name}”.|Chưa thêm được {n} cuốn.", again: "Thử lại", close: "Đóng",
	door: "Ứng dụng đang bị khóa. Hãy mở khóa rồi chọn lại các tệp.",
	offline: "Không có mạng. Hãy thử lại khi có mạng.", readOnly: "Máy chủ không cho bạn ghi vào thư mục này (lỗi {status}).", full: "Máy chủ đã hết chỗ trống. Hãy dọn bớt trên máy chủ rồi thử lại.",
})

/** What the file dialog of a computer shows. That of a phone may not know these endings, and would show nothing. */
export const KINDS = ".epub,.pdf,.fb2,.fbd,.mobi,.azw,.azw3,.azw4,.prc,.pdb,.djvu,.xps,.oxps,.cbz,.cbr,.doc,.docx,.odt,.rtf,.txt,.md,.htm,.html,.xhtml,.mht,.mhtml,.zip"

/** The folder of a file below Books, and the name of a folder. */
const folderOf = (path: string) => path.replace(/(^|\/)[^/]*$/, ""), named = (folder: string) => folder.replace(/^.*\//, "") || "Books"
const count = (text: "refused" | "left", names: string[]) => t(text, { n: names.length, name: names[0] })
const toHeading = () => document.querySelector("h1")?.focus({ preventScroll: true }) // the button pressed goes away

/** Title and text of the question about names that are taken. `folder` is the one shown: books in others are named first, and with theirs, for the new file goes there with Replace. */
export function takenWords(taken: Picked[], folder: string): [string, string] {
	const n = taken.length, away = (p: Picked) => folderOf(p.there!.path) !== folder
	const names = [...taken.filter(away), ...taken.filter(p => !away(p))].slice(0, 3).map(p => away(p) ? t("inFolder", { name: p.name, folder: named(folderOf(p.there!.path)) }) : `“${p.name}”`).join(", ")
	return [t("taken", { n }), n === 1 ? t("isIn", { name: taken[0].name, folder: named(folderOf(taken[0].there!.path)) })
		: t("areIn", { names: n > 3 ? names + " " + t("more", { n: n - 3 }) : names })]
}

/** Why books did not get there: what is said about changes that wait here does not go for them. */
export const whyNot = (problem: Problem) => problem.kind === "offline" || problem.kind === "full" ? t(problem.kind) : problem.kind === "door" ? t("door") + numbered(problem)
	: problem.kind === "server" && problem.status === 403 ? t("readOnly", { status: numberOf(problem) }) : problemWords(problem).join(" ")

/** What was dropped; a folder as an empty file, so that it is told of. */
const dropped = (from: DataTransfer) => [...from.items].filter(i => i.kind === "file").flatMap(i => {
	const entry = i.webkitGetAsEntry(), file = entry?.isDirectory ? new File([], entry.name) : i.getAsFile()
	return file ?? []
})

/** The folder below Books of the last pick, for "Try again". */
let into = ""
/** What was picked, while its names are looked up and until the question about them is answered. It outlives the library: the reader may look at a book meanwhile. of: who is signed in. */
interface Pick { of: string, asks?: { picked: Picked[], names: string[], folder: string } }
let picks: Pick | undefined
const hearers = new Set<() => void>(), set = (now?: Pick) => {
	picks = now
	hearers.forEach(f => f())
}
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}

/** `folder`: the one that is shown, where new books go. */
export function useAdding(folder: string) {
	const { adding, account } = useData(), of = JSON.stringify([account?.url, account?.user]), kept = useSyncExternalStore(subscribe, () => picks), now = kept?.of === of ? kept : undefined
	const input = useRef<HTMLInputElement>(null), { asks } = now ?? {}, looks = !!now && !asks, busy = !!now || !!adding?.now
	async function up(picked: Picked[], names: string[], answer: "both" | "replace" | "skip") {
		set()
		const books = targets(picked, answer, into, names)
		if (!books.length)
			return data.stopAdding() // nothing is left of what was tried before
		const added = await data.add(books), hidden = added.filter(data.hides), n = added.length - hidden.length, [{ path }] = books
		if (hidden.length)
			toast(t("hidden", { n: hidden.length, name: hidden[0] }), { label: t("close"), run: () => {} }) // with a button it stays long enough to be read
		if (n)
			toast(t("added", { n }), books.length > 1 ? undefined : { label: t("show"), run: () => go(panelPath(added[0], folderOf(path))) }, "adding")
	}
	async function pick(files: File[], where = folder) {
		if (busy)
			return void toast(t("busy"))
		if (!files.length)
			return
		const mine: Pick = { of }
		into = where
		set(mine)
		try {
			const { picked, refused, names } = await data.pick(files, where)
			if (picks !== mine)
				return // somebody else is signed in, and picked something
			if (refused.length)
				toast(count("refused", refused))
			if (picked.some(p => p.there))
				set({ of, asks: { picked, names, folder: where } })
			else
				void up(picked, names, "skip")
		} catch (e) {
			if (picks === mine)
				set()
			tell(e)
		}
	}
	return { adding, looks, asks, up, pick, busy, input, folder, choose: () => input.current?.click() }
}
type Adds = ReturnType<typeof useAdding>

/** The button in the bar of the library. */
export const AddButton = ({ adds: { busy, choose } }: { adds: Adds }) => <IconButton className="framed" icon={Plus} label={t("add")} disabled={busy} onClick={choose} />

/** In place of the list, while there are no books. */
export const Dropzone = ({ adds: { busy, choose } }: { adds: Adds }) => <section className="dropzone">
	<Upload size={36} strokeWidth={1.5} aria-hidden /><h2>{t("none")}</h2><p>{t("noneX")}</p><Button kind="solid" disabled={busy} onClick={choose}>{t("choose")}</Button>
</section>

/** All there is to see of it. A screen has this once, also while nothing goes on: files can be dropped anywhere on it. */
export function Adding({ adds: { adding, looks, asks, up, pick, input, folder } }: { adds: Adds }) {
	const [over, setOver] = useState(false), drop = useEffectEvent((e: DragEvent) => void pick(dropped(e.dataTransfer!)))
	useEffect(() => {
		let left = 0
		const files = (e: DragEvent) => {
			const is = !!e.dataTransfer?.types.includes("Files")
			if (is)
				e.preventDefault() // the browser would open the file in place of the app
			return is
		}
		const drags = (e: DragEvent) => {
			clearTimeout(left)
			setOver(files(e))
			left = window.setTimeout(setOver, 600, false) // no browser says reliably that it left the window
		}
		const drops = (e: DragEvent) => {
			clearTimeout(left)
			setOver(false)
			if (files(e))
				drop(e)
		}
		addEventListener("dragover", drags)
		addEventListener("drop", drops)
		return () => {
			clearTimeout(left)
			removeEventListener("dragover", drags)
			removeEventListener("drop", drops)
		}
	}, [])
	const taken = asks?.picked.filter(p => p.there) ?? [], [title, text] = taken.length ? takenWords(taken, asks!.folder) : []
	return <>
		<input type="file" multiple hidden ref={input} accept={matchMedia("(pointer: fine)").matches ? KINDS : undefined} onChange={e => {
			void pick([...e.target.files!])
			e.target.value = "" // the same file may be chosen again
		}} />
		{over && <div className="drop" aria-hidden><p><Upload size={28} strokeWidth={1.5} />{t("drop", { folder: named(folder) })}</p></div>}
		{looks && <p className="adding" role="status"><LoaderCircle size={20} className="spin" aria-hidden />{t("looks")}</p>}
		{asks && <Ask title={title!} text={text!} cancel={t("skip")} onCancel={() => void up(asks.picked, asks.names, "skip")}>
			<Button kind="solid" onClick={() => void up(asks.picked, asks.names, "both")}>{t("both")}</Button>
			<Button onClick={() => void up(asks.picked, asks.names, "replace")}>{t("replace")}</Button>
		</Ask>}
		{adding && <Progress adding={adding} again={() => void pick(adding.left, into)} />}
	</>
}

function Progress({ adding: { total, done, now, left, problem }, again }: { adding: Going, again: () => void }) {
	const close = () => {
		toHeading()
		data.stopAdding()
	}
	if (now) {
		const which = t("adding", { i: done + left.length + 1, total })
		return <section className="adding" aria-label={t("add")}>
			<div><p><b>{which}</b> <span lang={langOf(now.name)}>{now.name}</span></p><Bar share={now.share < 1 ? now.share : undefined} label={which} /></div>
			<Button onClick={close}>{t("stop")}</Button>
		</section>
	}
	return !!left.length && problem && <div className="banner" role="status">
		<CloudAlert size={20} aria-hidden /><div><b>{count("left", left.map(f => f.name))}</b> {whyNot(problem)}</div>
		{problem.kind === "door" ? <Unlock /> : <Button onClick={again}>{t("again")}</Button>}<IconButton icon={X} label={t("close")} onClick={close} />
	</div>
}
