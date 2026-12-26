// The open book: its bars, the page area and the panel beside it.
import { ArrowLeft, Bookmark, EllipsisVertical, Info, List, Maximize, Minimize, Pencil, Search, SlidersHorizontal, Sparkles, StickyNote, Undo2, X, type LucideIcon } from "lucide-react"
import { useEffect, useEffectEvent, useMemo, useRef, useState, useSyncExternalStore, type RefObject } from "react"
import { drop, interrupted, isRunning, known, useAtWork, wish } from "../ai/long"
import { engine } from "../engine/client"
import { number, percent, strings } from "../i18n"
import { back, go, Link, readPath, useRoute } from "../router"
import { data, useData } from "../state/data"
import { paperOf, useSettings } from "../state/settings"
import type { Book, Chapter } from "../types"
import { Button, IconButton, toast } from "../ui/kit"
import { nameOf, OPENS } from "./ai/rows"
import { TOOLS, type NoteAsk, type PanelName, type Reading, type ToolName } from "./contract"
import { Failed, Missing, Opening, Password } from "./Opening"
import { MarkBar } from "./MarkBar"
import { MarkCard, type CardAsk } from "./MarkCard"
import { chapterAt, firstOf, isDark, lookOf } from "./pages"
import { glide, Paged, Scrolled } from "./PageView"
import { NotePopover, panelOf } from "./panels"
import { Pen } from "./PenBar"
import "./reader.css"
import { Session, type State, type View } from "./session"
import { askNote } from "./words"

const t = strings({
	back: "Back", contents: "Contents", search: "Search in the book", notes: "Notes and marks", ai: "AI tools", info: "About the book", style: "Reading style", pen: "Pen", bookmark: "Bookmark",
	full: "Full screen", window: "Leave full screen", more: "More", place: "Place in the book", at: "Page {n} of {of}", backTo: "Back to p. {n}", hide: "Hide",
	left: "{n} page left in the chapter|{n} pages left in the chapter", last: "Last page of the chapter",
	stopped: "{name} stopped at {done} of {of} chapters", stoppedLast: "{name} stopped before its last step", goOn: "Go on", atWork: "The AI is at work on a book",
}, {
	back: "Quay lại", contents: "Mục lục", search: "Tìm trong sách", notes: "Ghi chú và đánh dấu", ai: "Công cụ AI", info: "Thông tin sách", style: "Kiểu đọc", pen: "Bút", bookmark: "Dấu trang",
	full: "Toàn màn hình", window: "Thoát toàn màn hình", more: "Thêm", place: "Vị trí trong sách", at: "Trang {n} trên {of}", backTo: "Về tr. {n}", hide: "Ẩn",
	left: "Còn {n} trang trong chương", last: "Trang cuối của chương",
	stopped: "{name} dừng ở {done} trên {of} chương", stoppedLast: "{name} dừng trước bước cuối", goOn: "Làm tiếp", atWork: "AI đang làm việc với một cuốn sách",
})

/** Those with a button in the bar. */
type Shown = Exclude<PanelName, ToolName>
const ICONS: Record<Shown, LucideIcon> = { contents: List, search: Search, style: SlidersHorizontal, notes: StickyNote, ai: Sparkles, info: Info }
/** On a phone these stay in the bar, the others go into the menu. */
const FIRST: Shown[] = ["contents", "ai", "style"]
const ALL: Shown[] = ["contents", "search", "notes", "ai", "info", "style"]

export default function Reader({ bookKey }: { bookKey: string }) {
	const { books, syncing, profile } = useData(), found = books.find(b => b.key === bookKey)
	const [book, setBook] = useState(found)
	if (found && found !== book)
		setBook(found)
	// a book taken off the server while it is read stays open
	// each profile has its own place and marks: when another is chosen, in another tab, the book opens anew
	return book ? <OpenBook key={profile} book={found ?? book} /> : <Missing looking={syncing} />
}

function OpenBook({ book }: { book: Book }) {
	const { query } = useRoute(), s = useSettings(), stage = useRef<HTMLDivElement>(null)
	const [session] = useState(() => new Session(book.key, { engine, data, toast }))
	const [mark] = useState(() => Number(query.get("mark")) || undefined)
	const state = useSyncExternalStore(session.subscribe, session.get), { view, opened, phase } = state
	const [bars, setBars] = useState(true), [note, setNote] = useState<NoteAsk>(), [card, setCard] = useState<CardAsk>(), [pen, setPen] = useState(false), fixed = !!opened && !opened.flow
	const { panel, about, openPanel } = usePanel(book.key)

	useEffect(() => {
		if (mark && phase === "open")
			go(readPath(book.key), { replace: true })
	}, [mark, phase, book.key])
	useEffect(() => {
		if (!book.readable)
			return
		void session.open({ mark })
		return () => session.leave()
	}, [session, mark, book.key, book.readable])
	useInterrupted(book.key, phase === "open" ? view?.laid.chapters : undefined, openPanel)
	useArrange(session, state, stage)
	useSaving(session)
	useTitle(book.title)
	const turned = useEffectEvent(() => {
		setNote(undefined)
		const seen = (page = -1) => session.get().view?.shown.includes(page) // scrolled pages have told it by now, after this was drawn
		// what was searched for stays coloured until the reader goes on without the search
		if (state.find && panel !== "search" && !seen(state.hit?.page))
			session.setFind("")
		if (state.led && !seen(state.led.page))
			session.lead()
	})
	useEffect(() => turned(), [view?.on, view?.look])
	const r = view && opened && readingOf(session, state, view, book, { panel, about, openPanel })
	useKeys({ session, view, panel, openPanel, stage, setBars, pen, setPen })

	const Panel = r && panel && panelOf(panel), beside = Panel && <Panel key={panel} r={r} onClose={() => openPanel()} />
	return <div className="reader" data-theme={isDark(s) ? "dark" : "light"} data-scroll={s.mode === "scroll" || undefined} data-bars={bars ? "shown" : "hidden"} style={{ background: paperOf(s).paper }}>
		<Header book={book} r={r} chapter={r?.chapter?.title} panel={panel} openPanel={openPanel} pen={pen} setPen={fixed ? setPen : undefined} />
		<div className="reader-row">
			{panel === "contents" && beside}
			<main className="stage" ref={stage} tabIndex={-1} style={{ outline: 0 }} data-laying={state.laying && view ? "" : undefined}>
				{view ? <PagesOf key={String(view.look.scroll)} session={session} state={state} view={view} lang={book.meta?.lang} onTap={() => setBars(!bars)} onNote={setNote} onMark={({ id, at }) => setCard({ on: state.marks.find(m => m.mark.id === id)!.mark, at })} />
					: phase === "password" ? <Password book={book} wrong={!!state.wrong} onOpen={password => void session.open({ password, mark })} />
					: phase === "failed" || !book.readable ? <Failed book={book} fault={state.fault} onRetry={() => void session.open({ mark })} />
					: <Opening book={book} loading={state.loading} onStop={() => data.stop(book.key)} />}
				{view && fixed && <Pen stage={stage} session={session} steps={state.steps} open={pen} setOpen={setPen} onNote={() => void askNote(stage.current!, session).then(setCard)} />}
				{r?.backTo != null && <div className="way-back">
					<Button kind="ghost" icon={Undo2} onClick={r.back}>{t("backTo", { n: number(r.backTo + 1) })}</Button>
					<IconButton icon={X} label={t("hide")} onClick={session.forgetBack} />
				</div>}
				{/* after the pen, which takes what it writes with before words are selected with it */}
				{view && <MarkBar session={session} state={state} view={view} stage={stage} quiet={!!card} onNote={setCard} />}
			</main>
			{panel !== "contents" && beside}
		</div>
		{note && r && <NotePopover key={note.link.uri} ask={note} r={r} onClose={() => setNote(undefined)} />}
		{card && <MarkCard ask={card} session={session} openPanel={openPanel} onClose={() => {
			setCard(undefined)
			if (pen)
				session.select()
		}} />}
		<footer className="reader-foot">{r && view && <Footer r={r} cols={view.look.cols} />}</footer>
	</div>
}
const PagesOf = (p: Parameters<typeof Paged>[0]) => p.view.look.scroll ? <Scrolled {...p} /> : <Paged {...p} />

function readingOf(session: Session, state: State, view: View, book: Book, panel: Pick<Reading, "panel" | "about" | "openPanel">): Reading {
	const { laid, page, look } = view, last = Math.min(page + look.cols, laid.pages) - 1, { backTo } = state
	return {
		book, opened: state.opened!, laid, page, shown: view.shown, room: look.room, chapter: chapterAt(laid.chapters, last),
		go: session.go, back: session.back, backTo: backTo == null || firstOf(backTo, look.cols) === page ? undefined : backTo,
		marks: state.marks, chosen: state.chosen, bookmarks: state.bookmarks, steps: state.steps,
		change: session.change, add: session.add, erase: session.erase, removeMark: session.removeMark, undo: session.undo, bookmark: () => void session.bookmark(), saveBookmark: session.saveBookmark, removeBookmark: session.removeBookmark,
		ai: state.ai, aiFiles: state.aiFiles, lead: session.lead, read: session.read,
		find: state.find, setFind: session.setFind, hit: state.hit, goHit: session.goHit, ...panel,
	}
}

/** The open panel is part of the address, so the browser's own back button closes it. */
function usePanel(key: string) {
	const { query } = useRoute(), asked = query.get("panel"), panel = [...ALL, ...TOOLS].find(p => p === asked), about = query.get("about") || undefined
	const openPanel = (name?: PanelName, on?: string) => {
		if (name === panel && on === about)
			return
		if (name)
			go(readPath(key, name, on), { replace: !!panel })
		else
			back(readPath(key))
	}
	return { panel, about, openPanel }
}

/** Says when long work of the AI on this book ended with its tab, and offers to go on: nothing is asked before the reader says so. */
function useInterrupted(key: string, chapters: Chapter[] | undefined, openPanel: Reading["openPanel"]) {
	const open = !!chapters, show = useEffectEvent((name: ToolName) => openPanel(name)), tell = useEffectEvent(async (gone: () => boolean) => {
		const found = !await isRunning() && !gone() && interrupted(key)
		if (!found)
			return
		const [what, { row, since, none, ...note }] = found
		let { n, of } = note
		if (n < of) { // or only the last step was left, of which the files do not tell
			const [files, { leftOf, mapped, stagesOf }] = await Promise.all([data.aiFiles(key), import("../core/asking")])
			if (gone())
				return
			const now = leftOf(stagesOf(what, files, chapters!, since, none)), { book, update } = what === "map" ? mapped(files.map, chapters!) : { book: true, update: false }
			if (now.n === now.of && book && !update)
				return drop(what, key) // another device has done the rest
			n = now.n
			of = now.of
		}
		known(what, key)
		toast(t(n < of ? "stopped" : "stoppedLast", { name: nameOf(row), done: n, of }), { label: t("goOn"), run: () => {
			wish(what, key)
			show(OPENS[row]!)
		} }, "ai run")
	})
	useEffect(() => {
		let left = !open
		if (open)
			void tell(() => left)
		return () => void (left = true)
	}, [key, open])
}

/** Lays the book out whenever the room for the pages or a choice of the reader changed. */
function useArrange(session: Session, { view, opened, phase }: State, stage: RefObject<HTMLDivElement | null>) {
	const s = useSettings(), [size, setSize] = useState<DOMRectReadOnly>(), [dpr, setDpr] = useState(devicePixelRatio)
	useEffect(() => {
		const watch = new ResizeObserver(([e]) => {
			setSize(e.contentRect)
			setDpr(devicePixelRatio)
		})
		watch.observe(stage.current!)
		return () => watch.disconnect()
	}, [stage])
	useEffect(() => {
		const media = matchMedia(`(resolution: ${dpr}dppx)`), changed = () => setDpr(devicePixelRatio)
		media.addEventListener("change", changed)
		return () => media.removeEventListener("change", changed)
	}, [dpr])
	const look = useMemo(() => size && opened && lookOf(size.width, size.height, s, opened.flow, dpr), [size, s, opened, dpr])
	const arrange = useEffectEvent(() => look && void session.arrange(look)), key = JSON.stringify(look), first = !view
	useEffect(() => {
		if (phase !== "open")
			return
		const wait = setTimeout(arrange, first ? 0 : 150)
		return () => clearTimeout(wait)
	}, [phase, key])
}

/** What the last second of turning left is remembered when the tab is put away. */
function useSaving(session: Session) {
	useEffect(() => {
		const hidden = () => {
			if (document.hidden)
				session.save()
			session.seen(!document.hidden)
		}
		const shown = (e: PageTransitionEvent) => e.persisted && session.seen(true) // closed, and back again as it was
		document.addEventListener("visibilitychange", hidden)
		addEventListener("pagehide", session.closing)
		addEventListener("pageshow", shown)
		return () => {
			document.removeEventListener("visibilitychange", hidden)
			removeEventListener("pagehide", session.closing)
			removeEventListener("pageshow", shown)
		}
	}, [session])
}
function useTitle(title: string) {
	useEffect(() => {
		const before = document.title
		document.title = title
		return () => {
			document.title = before
		}
	}, [title])
}

const full = {
	/** An iPhone shows no page on its full screen. */
	can: !!globalThis.document?.fullscreenEnabled,
	// the whole document, as the messages stand outside the reader
	toggle: () => void (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()).catch(() => {}),
	subscribe: (f: () => void) => {
		document.addEventListener("fullscreenchange", f)
		return () => document.removeEventListener("fullscreenchange", f)
	},
}
const useFull = () => useSyncExternalStore(full.subscribe, () => !!document.fullscreenElement)

function useKeys({ session, view, panel, openPanel, stage, setBars, pen, setPen }: {
	session: Session, view?: View, panel?: PanelName, openPanel: Reading["openPanel"], stage: RefObject<HTMLDivElement | null>, setBars: (on: boolean) => void, pen: boolean, setPen: (on: boolean) => void,
}) {
	const pressed = useEffectEvent((e: KeyboardEvent) => {
		const at = e.target instanceof Element ? e.target : document.body
		if (e.defaultPrevented || e.isComposing || !view)
			return
		if ((e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === "f") {
			e.preventDefault()
			openPanel("search")
			document.querySelector<HTMLInputElement>(".panel input")?.focus()
			return
		}
		if (e.ctrlKey || e.metaKey || e.altKey)
			return
		if (e.key === "Escape")
			return panel ? openPanel() : pen ? setPen(false) : setBars(true)
		if (stage.current!.inert)
			return // something lies over the pages
		if (e.key === "Tab")
			return setBars(true) // what gets the focus must be seen
		if (at.closest("input:not([type=range]), textarea, select, [contenteditable], .panel, [popover], dialog") || e.key === " " && at.closest("a, button"))
			return
		if (e.key.toLowerCase() === "f" && full.can && !e.repeat)
			return full.toggle()
		if (e.key.toLowerCase() === "b" && !e.repeat)
			return void session.bookmark()
		const step = view.look.scroll ? scrollKey(e, stage.current!.querySelector(".scroller")!) : 0
		if (step === true)
			return e.preventDefault()
		const by = e.key === " " ? e.shiftKey ? -1 : 1 : { ArrowRight: 1, ArrowDown: 1, PageDown: 1, ArrowLeft: -1, ArrowUp: -1, PageUp: -1 }[e.key]
		const to = { Home: 0, End: view.laid.pages - 1 }[e.key]
		if (by == null && to == null)
			return
		e.preventDefault()
		// a key held down waits until the page is drawn, so that every page is seen and none is drawn in vain
		if (e.repeat && !session.settled)
			return
		if (to != null)
			session.go(to)
		else
			session.turn(by as 1 | -1)
	})
	useEffect(() => {
		const f = (e: KeyboardEvent) => pressed(e)
		addEventListener("keydown", f)
		return () => removeEventListener("keydown", f)
	}, [])
}
/** Keys that move the scrolled pages by less than a page or by a screen. */
function scrollKey(e: KeyboardEvent, box: Element) {
	const screen = box.clientHeight - 180, by = e.key === " " ? e.shiftKey ? -screen : screen : { ArrowDown: 60, ArrowUp: -60, PageDown: screen, PageUp: -screen }[e.key]
	if (by)
		glide(box, by, e.repeat)
	return !!by
}

function Header({ book, r, chapter, panel, openPanel, pen, setPen }: { book: Book, r?: Reading, chapter?: string, panel?: PanelName, openPanel: Reading["openPanel"], pen: boolean, setPen?: (on: boolean) => void }) {
	const isFull = useFull(), menu = useRef<HTMLDivElement>(null), work = useAtWork()
	const names = r ? ALL : [], now = TOOLS.some(n => n === panel) ? "ai" : panel, toggle = (name: Shown) => openPanel(now === name ? undefined : name), fullName = t(isFull ? "window" : "full"), FullIcon = isFull ? Minimize : Maximize
	return <header className="reader-head">
		<Link to="/" className="icon-btn" aria-label={t("back")} title={t("back")} onClick={e => {
			if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey)
				return
			e.preventDefault()
			back("/", panel ? 2 : 1)
		}}><ArrowLeft size={20} strokeWidth={1.75} aria-hidden /></Link>
		<div className="reader-title"><h1>{book.title}</h1>{chapter && <p>{chapter}</p>}</div>
		{r && <div className="reader-tools">
			<IconButton className="ribbon" icon={Bookmark} label={t("bookmark")} aria-pressed={r.bookmarks.some(b => r.shown.includes(b.page!))} onClick={r.bookmark} />
			{names.map(n => <IconButton key={n} className={FIRST.includes(n) ? "" : "wide-only"} icon={ICONS[n]} label={n === "ai" && work ? `${t(n)}. ${t("atWork")}` : t(n)} data-work={n === "ai" && work ? "" : undefined} aria-expanded={now === n} onClick={() => toggle(n)} />)}
			{setPen && <IconButton className="wide-only" icon={Pencil} label={t("pen")} aria-pressed={pen} onClick={() => setPen(!pen)} />}
			{full.can && <IconButton className="wide-only" icon={FullIcon} label={fullName} onClick={full.toggle} />}
			<IconButton className="narrow-only" icon={EllipsisVertical} label={t("more")} popoverTarget="reader-more" />
			<div id="reader-more" popover="auto" ref={menu} onClick={() => menu.current!.hidePopover()}>
				{names.filter(n => !FIRST.includes(n)).map(n => <Button key={n} kind="ghost" icon={ICONS[n]} onClick={() => toggle(n)}>{t(n)}</Button>)}
				{setPen && <Button kind="ghost" icon={Pencil} aria-pressed={pen} onClick={() => setPen(!pen)}>{t("pen")}</Button>}
				{full.can && <Button kind="ghost" icon={FullIcon} onClick={full.toggle}>{fullName}</Button>}
			</div>
		</div>}
	</header>
}

function Footer({ r, cols }: { r: Reading, cols: number }) {
	const { page, laid: { pages, chapters } } = r, slider = useRef<HTMLInputElement>(null)
	/** The page under the thumb while it is dragged; only letting go turns to it. */
	const [drag, setDrag] = useState<number>()
	const drop = useEffectEvent(() => {
		r.go(Number(slider.current!.value) - 1)
		setDrag(undefined)
	})
	useEffect(() => {
		const el = slider.current!, let_go = () => drop() // React's onChange is every step, this one is the end of it
		el.addEventListener("change", let_go)
		return () => el.removeEventListener("change", let_go)
	}, [])
	const at = (drag ?? page) + 1, last = Math.min(at - 1 + cols, pages), here = chapterAt(chapters, last - 1)
	// a book without a contents list is only cut into parts of 20 pages, which have no title
	const chapter = here?.title ? here : undefined, left = chapter && Math.max(0, chapter.to - last)
	return <>
		{drag != null && <div className="drag" aria-hidden><b>{number(at)}</b>{chapter && <span>{chapter.title}</span>}</div>}
		<span className="foot-page" aria-hidden>{number(at)}</span>
		<input ref={slider} type="range" min={1} max={firstOf(pages - 1, cols) + 1} step={cols} value={at} aria-label={t("place")} aria-valuetext={t("at", { n: number(at), of: number(pages) })} onChange={e => setDrag(Number(e.target.value) - 1)} />
		<span className="foot-count" aria-hidden><span className="narrow-only">{number(at)} /&nbsp;</span>{number(pages)} · {percent(last / pages)}</span>
		{left != null && <span className="foot-left">{left ? t("left", { n: left }) : t("last")}</span>}
	</>
}
