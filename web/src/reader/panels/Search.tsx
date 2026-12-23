// Searching the open book: every place with the words around it, by chapter.
import { ChevronDown, ChevronUp, Search as Glass, X } from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"
import type { PanelProps } from "."
import type { Hit, LaidOut, Opened } from "../../engine/api"
import { engine } from "../../engine/client"
import { fold } from "../../engine/words"
import { number, strings } from "../../i18n"
import type { Chapter } from "../../types"
import { Button, IconButton, Panel } from "../../ui/kit"
import type { Reading } from "../contract"
import { chapterTitle, closeSheet, pageNo } from "./parts"

const t = strings({
	title: "Search", label: "Search in this book", clear: "Clear", before: "Previous place", next: "Next place",
	places: "{n} place|{n} places", nth: "{i} of {n} places", first: "The first {n} places", going: "{places} · page {at} of {of}", none: "Nothing found.",
	hint: "Capitals, accents and line breaks do not matter.", failed: "The search stopped.", again: "Try again",
}, {
	title: "Tìm kiếm", label: "Tìm trong sách này", clear: "Xóa", before: "Chỗ trước", next: "Chỗ sau",
	places: "{n} chỗ", nth: "{i} trên {n} chỗ", first: "{n} chỗ đầu tiên", going: "{places} · trang {at} trên {of}", none: "Không tìm thấy.",
	hint: "Không phân biệt chữ hoa, dấu và chỗ xuống dòng.", failed: "Việc tìm kiếm bị ngắt.", again: "Thử lại",
})

const MOST = 1000

export interface Found {
	/** Hits belong to a layout: in another one they stand on other pages. */
	laid: LaidOut
	query: string
	hits: Hit[]
	/** Pages looked at so far. */
	page: number
	done: boolean
	failed?: boolean
}
/** The last search in the open book, so that the panel can close and open again without a new one. */
const last = new WeakMap<Opened, Found>()

/** Looks for the query as soon as the typing pauses; "" for nothing. */
function useFound(r: Reading, query: string) {
	const { opened, laid } = r, [found, setFound] = useState(() => last.get(opened)), [again, setAgain] = useState(0)
	useEffect(() => {
		const kept = last.get(opened), known = kept?.done && kept.laid === laid && kept.query === query
		const stop = new AbortController()
		const timer = setTimeout(async () => {
			let now: Found = known ? kept : { laid, query, hits: [], page: 0, done: !query }
			const show = (change: Partial<Found>) => {
				last.set(opened, now = { ...now, ...change })
				setFound(now)
			}
			if (r.find !== query)
				r.setFind(query)
			show({})
			if (now.done)
				return
			try {
				for await (const { hits, page } of engine.find(query, stop.signal, MOST))
					show({ hits: [...now.hits, ...hits], page })
				if (!stop.signal.aborted)
					show({ done: true })
			} catch {
				if (!stop.signal.aborted)
					show({ failed: true })
			}
		}, query && kept?.query !== query ? 300 : 0)
		return () => {
			clearTimeout(timer)
			stop.abort()
		}
	}, [query, laid, again])
	return { found: found?.laid === laid ? found : undefined, retry: () => setAgain(again + 1) }
}

/** The hit after or before the chosen one, else the one nearest to the page; undefined while the search is not that far. */
export function step({ hits, done, page: seen }: Found, by: 1 | -1, page: number, chosen?: Hit): Hit | undefined {
	const at = chosen ? hits.indexOf(chosen) : -1
	if (at < 0 && by < 0 && !done && seen < page)
		return
	const to = at >= 0 ? at + by : by > 0 ? hits.findIndex(h => h.page >= page) : hits.findLastIndex(h => h.page < page)
	return hits[to] ?? (done ? hits.at(by > 0 ? 0 : -1) : undefined)
}

export function byChapter(hits: Hit[], chapters: Chapter[]) {
	const out: { chapter: Chapter, hits: Hit[] }[] = []
	let i = 0
	for (const hit of hits) {
		while (i + 1 < chapters.length && hit.page >= chapters[i].to)
			i++
		if (out.at(-1)?.chapter !== chapters[i])
			out.push({ chapter: chapters[i], hits: [] })
		out.at(-1)!.hits.push(hit)
	}
	return out
}

export function Search({ r, onClose }: PanelProps) {
	const [text, setText] = useState(() => r.find || last.get(r.opened)?.query || "")
	const query = fold(text).replaceAll(" ", "").length > 1 ? text.trim() : ""
	const { found, retry } = useFound(r, query), box = useRef<HTMLInputElement>(null), list = useRef<HTMLDivElement>(null)
	const [wanted, setWanted] = useState<1 | -1>()
	const chosen = r.hit && r.shown.includes(r.hit.page) ? r.hit : undefined, nth = chosen ? found?.hits.indexOf(chosen) ?? -1 : -1

	useEffect(() => box.current?.select(), [])
	useEffect(() => {
		list.current?.querySelector("[aria-current]")?.scrollIntoView({ block: "nearest" })
	}, [r.hit])
	// Enter can come before the search does: it then waits for the first place it can go to
	useEffect(() => {
		if (!wanted || found?.query !== query)
			return
		const hit = step(found, wanted, r.page, chosen)
		if (hit)
			r.goHit(hit)
		if (hit || found.done || found.failed)
			setWanted(undefined)
	}, [wanted, found])

	const latest = useRef({ r, onClose })
	latest.current = { r, onClose }
	// up to a thousand places, not to be drawn again with every page turned
	const places = useMemo(() => found && byChapter(found.hits, found.laid.chapters).map(({ chapter, hits }) => <section key={chapter.key}>
		<h3>{chapterTitle(chapter)}</h3>
		<ul>{hits.map(hit => <li key={hit.page + "." + hit.nth}><button type="button" className="entry" aria-current={hit === r.hit ? "true" : undefined} onClick={() => {
			latest.current.r.goHit(hit)
			closeSheet(latest.current.onClose)
		}}>
			<small>{pageNo(hit.page)}</small>
			<span className="words">{hit.before} <mark>{hit.hit}</mark> {hit.after}</span>
		</button></li>)}</ul>
	</section>), [found, r.hit])

	return <Panel title={t("title")} onClose={onClose}>
		<div className="find panel-top">
			<div className="search">
				<Glass size={18} aria-hidden />
				<input ref={box} type="search" enterKeyHint="search" autoComplete="off" spellCheck={false} aria-label={t("label")} placeholder={t("label")} value={text} onChange={e => setText(e.target.value)} onKeyDown={e => {
					if (e.key === "Enter" && !e.nativeEvent.isComposing)
						setWanted(e.shiftKey ? -1 : 1)
					if (e.key === "Escape")
						e.preventDefault() // it closes the panel; the browser would also empty the box
				}} />
				{text && <IconButton icon={X} label={t("clear")} onClick={() => {
					setText("")
					box.current?.focus()
				}} />}
			</div>
			<div className="find-state">
				<p className="quiet" role="status" aria-busy={found && !found.done}>{found?.query ? state(found, nth) : t("hint")}</p>
				{!!found?.hits.length && <>
					<IconButton icon={ChevronUp} label={t("before")} onClick={() => setWanted(-1)} />
					<IconButton icon={ChevronDown} label={t("next")} onClick={() => setWanted(1)} />
				</>}
			</div>
			{found?.failed && <Button onClick={retry}>{t("again")}</Button>}
		</div>
		<div className="places" ref={list}>{places}</div>
	</Panel>
}

function state({ laid, hits, page, done, failed }: Found, nth: number) {
	const n = hits.length
	return failed ? t("failed")
		: !done ? t("going", { places: t("places", { n }), at: number(page), of: number(laid.pages) })
		: !n ? t("none") + " " + t("hint")
		: nth >= 0 ? t("nth", { i: nth + 1, n })
		: t(n < MOST ? "places" : "first", { n })
}
