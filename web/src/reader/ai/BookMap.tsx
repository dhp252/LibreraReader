// The book map: the threads of the book as lines from top to bottom, like a metro plan, with the moments
// where one begins, develops, turns or resolves. After the phone's page (assets/bookmap/map.html).
import { ArrowRight, Check, Circle, RefreshCw } from "lucide-react"
import { useEffect, useMemo, useRef, useState, type CSSProperties } from "react"
import { useUnfinished } from "../../ai/long"
import { mapped, marks } from "../../core/asking"
import { bookMap, type BookMap as Data } from "../../core/tools"
import { number, percent, strings } from "../../i18n"
import { setSettings, useSettings } from "../../state/settings"
import { Button, Segments, Switch } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Make, useRun, type Wanted } from "./making"
import { By, placeOf, Tool, useJump, type Jump } from "./parts"
import { Chapters, LeftOut } from "./whole"

const t = strings({
	detail: "Detail", key: "Key moments", every: "Every moment", far: "How far", upTo: "Up to chapter {n}", whole: "Whole book", threads: "Threads", threadHint: "Choose a thread to follow it, or a moment to read its words and its links.",
	facts: "{chapters} chapters · {moments} moments · {links} links", some: "Up to chapter {chapter} · {moments} moments", introduce: "introduced", develop: "develops", turn: "turns", resolve: "resolves", more: "+{n} more", less: "Key moments only",
	here: "You are here · chapter {n}", where: "Chapter {chapter} · about {share} of the way in · {kind}", also: "also {names}", links: "{n} link|{n} links", hidden: "A link goes past chapter {n}. It stays hidden until you get there.", go: "Go to these words", empty: "Nothing to show up to this chapter yet.",
	none: "{n} chapter, not read yet.|{n} chapters, none read yet.", noneX: "The AI reads one chapter after the other and notes its moments and threads. In a last step it finds what runs through the whole book. Each chapter is kept as soon as it is done.", read: "{n} of {of} chapters are read.", all: "All {of} chapters are read.", soFar: "{n} moment so far.|{n} moments so far.", missing: "{n} chapter is not on the map yet.|{n} chapters are not on the map yet.", changed: "Chapters have come since the map was drawn.",
	draw: "Draw the book map", goOn: "Go on with the {n} left", goOnMap: "Go on: {n} chapter missing|Go on: {n} chapters missing", drawLast: "Draw the map", update: "Update the map", rebuild: "Build it again", rebuildX: "The AI goes once more through the moments of the chapters, which are kept, and draws a new map.",
	sends: "Sends the text of this {n} chapter to {service} with your key.|Sends the text of these {n} chapters to {service} with your key.", sendsSome: "Sends the text of these {n} chapters to {service} with your key, but only the marked ideas of {k} of them.", sendsLast: "Sends the moments of the chapters, not their text, to {service} with your key. It takes one request.", side: "The contents, the index and the copyright page are left out.",
	fromIdeas: "Use the ideas already marked", fromIdeasX: "Where a chapter has key passages, the AI gets these instead of the whole text. It is faster and costs less, and finds less.",
	steps: "Steps", step1: "1. Every chapter: its moments and threads", step2: "2. The whole book: which threads run through it", at: "{n} of {of}", request: "one request", soon: "The map shows when the last step is done. If something stops it before, the chapters read so far stay, and “Go on” reads only the rest.",
	pays_off0: "Paid off in", pays_off1: "Pays off", leads_to0: "Leads to", leads_to1: "Follows from", supports0: "Supports", supports1: "Supported by", contradicts0: "Contradicted by", contradicts1: "Contradicts", needs0: "Needed by", needs1: "Builds on", rel: "{how} · chapter {n}", chapter: "Chapter {n}",
}, {
	detail: "Độ chi tiết", key: "Mốc chính", every: "Mọi mốc", far: "Đến đâu", upTo: "Đến chương {n}", whole: "Cả cuốn", threads: "Các mạch", threadHint: "Chọn một mạch để đi theo nó, hoặc một mốc để đọc lời sách và các liên kết.",
	facts: "{chapters} chương · {moments} mốc · {links} liên kết", some: "Đến chương {chapter} · {moments} mốc", introduce: "mở ra", develop: "phát triển", turn: "chuyển hướng", resolve: "khép lại", more: "thêm {n}", less: "Chỉ mốc chính",
	here: "Bạn đang ở đây · chương {n}", where: "Chương {chapter} · khoảng {share} của chương · {kind}", also: "cả {names}", links: "{n} liên kết", hidden: "Một liên kết đi quá chương {n}. Nó được giấu cho đến khi bạn đọc tới.", go: "Tới chỗ này trong sách", empty: "Đến chương này chưa có gì để hiện.",
	none: "{n} chương, chưa chương nào được đọc.", noneX: "AI đọc lần lượt từng chương và ghi lại các mốc, các mạch của nó. Ở bước cuối, AI tìm những gì chạy xuyên suốt cuốn sách. Chương nào xong là được lưu ngay.", read: "Đã đọc {n} trên {of} chương.", all: "Cả {of} chương đã được đọc.", soFar: "Đến giờ có {n} mốc.", missing: "Còn {n} chương chưa có trên bản đồ.", changed: "Từ khi vẽ bản đồ đã có thêm chương mới.",
	draw: "Vẽ bản đồ sách", goOn: "Làm tiếp {n} chương còn lại", goOnMap: "Làm tiếp: thiếu {n} chương", drawLast: "Vẽ bản đồ", update: "Cập nhật bản đồ", rebuild: "Vẽ lại", rebuildX: "AI sẽ xem lại các mốc đã lưu của từng chương và vẽ một bản đồ mới.",
	sends: "Gửi chữ của {n} chương này tới {service} bằng khóa của bạn.", sendsSome: "Gửi chữ của {n} chương này tới {service} bằng khóa của bạn, riêng {k} chương chỉ gửi các ý đã đánh dấu.", sendsLast: "Gửi các mốc của từng chương, không gửi chữ của sách, tới {service} bằng khóa của bạn. Chỉ cần một lần hỏi.", side: "Mục lục, bảng tra cứu và trang bản quyền được bỏ qua.",
	fromIdeas: "Dùng các ý đã đánh dấu", fromIdeasX: "Chương nào có đoạn quan trọng thì AI chỉ nhận các đoạn đó thay cho toàn bộ chữ. Nhanh hơn và rẻ hơn, nhưng tìm được ít hơn.",
	steps: "Các bước", step1: "1. Từng chương: các mốc và các mạch của nó", step2: "2. Cả cuốn: những mạch nào chạy xuyên suốt", at: "{n} trên {of}", request: "một lần hỏi", soon: "Bản đồ hiện ra khi bước cuối xong. Nếu bị dừng trước đó, các chương đã đọc vẫn còn, và “Làm tiếp” chỉ đọc phần còn lại.",
	pays_off0: "Được đáp lại ở", pays_off1: "Đáp lại", leads_to0: "Dẫn tới", leads_to1: "Bắt nguồn từ", supports0: "Củng cố", supports1: "Được củng cố bởi", contradicts0: "Bị phản bác bởi", contradicts1: "Phản bác", needs0: "Cần cho", needs1: "Dựa trên", rel: "{how} · chương {n}", chapter: "Chương {n}",
})
type Moment = Data["moments"][number]
const KINDS = ["introduce", "develop", "turn", "resolve"] as const

/** The place of each lane, side by side, so that lanes which meet stand close together. */
export function laneOrder(lanes: string[], moments: Pick<Moment, "lanes">[]): Record<string, number> {
	const meet = moments.filter(m => m.lanes.length > 1).map(m => m.lanes.map(l => lanes.indexOf(l)))
	let best = lanes.map((_, i) => i), least = Infinity
	const cost = (at: number[]) => meet.reduce((sum, ls) => sum + Math.max(...ls.map(l => at[l])) - Math.min(...ls.map(l => at[l])), 0)
	const walk = (at: number[], place: number) => {
		if (place === lanes.length) {
			const c = cost(at)
			if (c < least)
				[best, least] = [[...at], c]
			return
		}
		for (let i = 0; i < lanes.length; i++)
			if (at[i] < 0) {
				at[i] = place
				walk(at, place + 1)
				at[i] = -1
			}
	}
	if (lanes.length < 8 && meet.length)
		walk(lanes.map(() => -1), 0)
	return Object.fromEntries(lanes.map((l, i) => [l, best[i]]))
}

export type MapRow = { chapter: Data["chapters"][number], all: number, shown: number } | { moment: Moment } | "here"
/** The rows of the map from top to bottom: each chapter and those of its moments that are shown. */
export function mapRows({ chapters, moments, key, reader, whole }: Data, every: boolean, opened: number[]): MapRow[] {
	const end = whole || !reader ? Infinity : reader, rows: MapRow[] = []
	for (const chapter of chapters.filter(c => c.n <= end)) {
		const all = moments.filter(m => m.ch === chapter.n), shown = all.filter(m => every || opened.includes(chapter.n) || key.includes(m.id))
		rows.push({ chapter, all: all.length, shown: shown.length }, ...shown.map(moment => ({ moment })))
	}
	return end < Infinity ? [...rows, "here"] : rows
}

export function BookMap(p: PanelProps) {
	const { r } = p, { aiFiles, laid } = r, [whole, setWhole] = useState<boolean>(), at = placeOf(r), now = useMemo(() => mapped(aiFiles.map, laid.chapters), [aiFiles.map, laid])
	// before the last step there are moments, and nothing yet that runs through them
	const data = useMemo(() => now.book ? bookMap(aiFiles, at, whole) : undefined, [aiFiles, laid, now, at.page, whole])
	return <Tool row="BOOK_MAP" {...p}><Build {...p} now={now} there={!!data} />{data && <Plan data={data} setWhole={setWhole} {...p} />}</Tool>
}

/** Makes the map here, and goes on with one that has gaps. `there`: a map shows below. */
function Build({ r, now, there }: PanelProps & { now: ReturnType<typeof mapped>, there: boolean }) {
	const { chapters } = r.laid, { key } = r.book, { ai } = r.aiFiles, { aiMapIdeas: fromIdeas } = useSettings(), run = useRun("map", key), left = useUnfinished("map", key)?.left
	const ideas = useMemo(() => marks(ai, chapters), [ai, chapters]), todo = chapters.filter((_, i) => now.chapters[i][0] === "todo"), of = now.chapters.filter(([s]) => s !== "side").length, n = of - todo.length
	const marked = todo.filter(c => ideas[chapters.indexOf(c)][0] === "done").length, last = !todo.length
	const make = { r, row: "BOOK_MAP", jobs: [], whole: { what: "map", last, fromIdeas, left } } satisfies Wanted
	const says = last ? t("sendsLast", { service: "{service}" }) : [t(fromIdeas && marked ? "sendsSome" : "sends", { n: todo.length, k: marked, service: "{service}" }), of < chapters.length && t("side")].filter(Boolean).join(" ")
	if (there && last && !now.update && !run)
		return <Make {...make} label={t("rebuild")} says={says} redo={t("rebuildX")} />
	const step = run?.far && !run.far.key && run.does !== "read" ? 2 : 1, Now = [RefreshCw, Check], Next = [Circle, RefreshCw]
	const steps = ([[Now[step - 1], t("step1"), t("at", { n: run?.far ? run.far.n : n, of }), step === 1], [Next[step - 1], t("step2"), t("request"), step === 2]] as const)
	return <div className="build">
		{!run && <p>{!n ? <><b>{t("none", { n: of })}</b> {t("noneX")}</> : there ? <b>{last ? t("changed") : t("missing", { n: todo.length })}</b> : <><b>{t(last ? "all" : "read", { n, of })}</b> {t("soFar", { n: now.moments })}</>}</p>}
		<Make {...make} says={says} label={last ? t(there ? "update" : "drawLast") : there ? t("goOnMap", { n: todo.length }) : n ? t("goOn", { n: todo.length }) : t("draw")}>
			{marked > 0 && <div><Switch label={t("fromIdeas")} checked={fromIdeas} onChange={v => setSettings({ aiMapIdeas: v })} /><p className="quiet">{t("fromIdeasX")}</p></div>}
		</Make>
		{!run && <LeftOut what="map" book={key} todo={todo} />}
		{run?.far && <>
			<section><h3 className="label">{t("steps")}</h3><ul className="run">{steps.map(([Sign, words, state, on]) => <li key={words} data-state={on ? "now" : Sign === Check ? "done" : "todo"}><Sign size={18} aria-hidden /><span>{words}</span><small>{state}</small></li>)}</ul></section>
			<p className="quiet">{t("soon")}</p>
			<Chapters task={run} chapters={chapters} stages={now.chapters} />
		</>}
	</div>
}

function Plan({ data, setWhole, ...p }: PanelProps & { data: Data, setWhole: (whole: boolean) => void }) {
	const { lanes, moments, arcs, chapters, reader } = data, all = data.whole || !reader
	const [every, setEvery] = useState(false), [opened, setOpened] = useState<number[]>([]), [lane, setLane] = useState(""), [chosen, setChosen] = useState(""), to = useRef("")
	const order = useMemo(() => laneOrder(lanes.map(l => l.id), moments), [lanes, moments]), rows = mapRows(data, every, opened), jump = useJump(p), box = useRef<HTMLOListElement>(null)
	const seen = all ? moments : moments.filter(m => m.ch <= reader)
	/** From the first to the last row each lane runs through. */
	const runs = Object.fromEntries(lanes.map(l => {
		const on = rows.flatMap((row, i) => row !== "here" && "moment" in row && row.moment.lanes.includes(l.id) ? [i] : [])
		return [l.id, [on[0], on.at(-1)]]
	}))
	useEffect(() => {
		if (to.current)
			box.current?.querySelector(`[data-id="${CSS.escape(to.current)}"]`)?.scrollIntoView({ block: "center" })
		to.current = ""
	}, [chosen])
	const show = (m: Moment) => {
		if (!every && !data.key.includes(m.id))
			setOpened([...opened, m.ch])
		to.current = m.id
		setChosen(m.id)
	}
	const colour = (id: string) => ({ "--lane": `var(--lane-${lanes.findIndex(l => l.id === id) % 7 + 1})` }) as CSSProperties
	/** From the left to the middle of a lane, `by` pixels further. */
	const x = (place: number, by = 0) => `calc(${4 + by}px + ${place + .5} * var(--lane-width))`
	const lines = (i: number) => lanes.map(({ id }) => {
		const [from, till] = runs[id]
		return from != null && from !== till && i >= from && i <= till! && <i key={id} className="line" data-end={i === from ? "from" : i === till ? "to" : undefined} data-dim={lane && lane !== id || undefined} style={{ ...colour(id), left: x(order[id]) }} />
	})
	return <>
		{all && data.premise && <p className="words big">{data.premise}</p>}
		<p className="quiet">{all ? t("facts", { chapters: chapters.length, moments: moments.length, links: arcs.length }) : t("some", { chapter: reader, moments: seen.length })}</p>
		<div className="map-choices">
			<Segments label={t("detail")} value={every ? "every" : "key"} options={(["key", "every"] as const).map(value => ({ value, label: t(value) }))} onChange={v => setEvery(v === "every")} />
			{reader > 0 && <Segments label={t("far")} value={all ? "whole" : "upTo"} options={[{ value: "upTo", label: t("upTo", { n: reader }) }, { value: "whole", label: t("whole") }]} onChange={v => setWhole(v === "whole")} />}
		</div>
		<div className="lanes-pick" role="group" aria-label={t("threads")}>{lanes.map(l => {
			const n = seen.filter(m => m.lanes.includes(l.id)).length
			return !!n && <button key={l.id} type="button" className="chip" aria-pressed={lane === l.id} style={colour(l.id)} onClick={() => setLane(lane === l.id ? "" : l.id)}><i />{l.name}<small>{number(n)}</small></button>
		})}</div>
		<p className="quiet">{all && lanes.find(l => l.id === lane)?.what || t("threadHint")}</p>
		<p className="legend quiet">{KINDS.map(k => <span key={k}><Sign kind={k} />{t(k)}</span>)}</p>
		{rows.some(row => row !== "here") ? <ol className="map" ref={box} style={{ "--lanes": `calc(8px + ${lanes.length} * var(--lane-width))` } as CSSProperties}>{rows.map((row, i) => row === "here" ? <li key="here" className="map-here">{t("here", { n: reader })}</li>
			: "chapter" in row ? <li key={"c" + row.chapter.n} className="map-chapter"><span className="lanes" aria-hidden>{lines(i)}</span><div><h3>{row.chapter.title || t("chapter", { n: row.chapter.n })}</h3>
				{!every && (row.shown < row.all || opened.includes(row.chapter.n)) && <button type="button" onClick={() => setOpened(opened.includes(row.chapter.n) ? opened.filter(n => n !== row.chapter.n) : [...opened, row.chapter.n])}>{opened.includes(row.chapter.n) ? t("less") : t("more", { n: row.all - row.shown })}</button>}</div></li>
			: <MomentRow key={row.moment.id} of={row.moment} lines={lines(i)} x={x} order={order} colour={colour} dim={!!lane && !row.moment.lanes.includes(lane)} open={chosen === row.moment.id} onOpen={() => setChosen(chosen === row.moment.id ? "" : row.moment.id)} data={data} show={show} jump={jump} from={p.r.laid.chapters.find(c => c.key === chapters.find(o => o.n === row.moment.ch)?.key)?.from} />)}</ol>
			: <p>{t("empty")}</p>}
		<By of={data} />
	</>
}

const Sign = ({ kind }: { kind: Moment["kind"] }) => <svg className="glyph" viewBox="0 0 14 14" width={14} height={14} aria-hidden>
	{kind === "introduce" ? <circle cx={7} cy={7} r={4.6} fill="var(--bg)" stroke="currentColor" strokeWidth={2.4} /> : kind === "turn" ? <path d="M7 1.4 13 12.6H1z" /> : kind === "resolve" ? <path d="M2 2h10v10H2z" /> : <circle cx={7} cy={7} r={5.4} />}
</svg>

function MomentRow({ of: m, lines, x, order, colour, dim, open, onOpen, data: { arcs, moments, lanes, reader, whole }, show, jump, from }: {
	of: Moment, lines: React.ReactNode, x: (place: number, by?: number) => string, order: Record<string, number>, colour: (lane: string) => CSSProperties, dim: boolean, open: boolean, onOpen: () => void, data: Data, show: (m: Moment) => void, jump: Jump, from?: number,
}) {
	const on = m.lanes.filter(l => lanes.some(({ id }) => id === l)), far = [Math.min(...on.map(l => order[l])), Math.max(...on.map(l => order[l]))], end = whole || !reader ? Infinity : reader
	const links = arcs.flatMap(a => a.from === m.id ? [{ other: moments.find(o => o.id === a.to)!, how: a.type + "0", why: a.why }] : a.to === m.id ? [{ other: moments.find(o => o.id === a.from)!, how: a.type + "1", why: a.why }] : []).sort((a, b) => moments.indexOf(a.other) - moments.indexOf(b.other))
	const near = links.filter(l => l.other.ch <= end)
	return <li className="map-moment" data-id={m.id} data-dim={dim || undefined} data-open={open || undefined}>
		<span className="lanes" aria-hidden>{lines}{on.length > 1 && <i className="meet" style={{ left: x(far[0], -8), width: `calc(${far[1] - far[0]} * var(--lane-width) + 16px)` }} />}{on.map(l => <span key={l} className="at" style={{ ...colour(l), left: x(order[l]) }}><Sign kind={m.kind} /></span>)}</span>
		<div><button type="button" className="moment" aria-expanded={open} onClick={onOpen}><span>{m.label}</span><span className="sr">, {t(m.kind)}</span>{!!near.length && <small>{t("links", { n: near.length })}</small>}</button>
			{open && <div className="card">
				{m.quote && <p className="words">“{m.quote.replace(/^[“"]|[”"]$/g, "")}”</p>}
				<p className="quiet">{t("where", { chapter: m.ch, share: percent(m.at), kind: t(m.kind) })}</p>
				<p className="pills">{on.map(l => <span key={l} className="pill" style={colour(l)}><i className="colour" />{lanes.find(o => o.id === l)!.name}</span>)}{!!m.others.length && <span className="quiet">{t("also", { names: m.others.join(", ") })}</span>}</p>
				{!!near.length && <ul className="map-links">{near.map(({ other, how, why }) => <li key={other.id + how}><button type="button" onClick={() => show(other)}><small>{t("rel", { how: t(how as "needs0"), n: other.ch })}</small><span>{other.label}</span>{why && <span className="quiet">{why}</span>}</button></li>)}</ul>}
				{near.length < links.length && <p className="quiet">{t("hidden", { n: reader })}</p>}
				{m.quote && <Button icon={ArrowRight} aria-busy={jump.busy === m.quote} onClick={() => void jump.to(m.quote, m.page, from ?? 0)}>{t("go")}</Button>}
			</div>}
		</div>
	</li>
}
