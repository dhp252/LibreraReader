// The charts of the statistics. Each shows one thing, in the colour of the app. What a point says shows under
// the pointer, or with the arrow keys once the chart has the focus; the button at the top gives all of it as a table.
import { Table2 } from "lucide-react"
import { useState, type KeyboardEvent, type PointerEvent, type ReactNode, type Ref } from "react"
import { strings } from "../i18n"
import { IconButton } from "../ui/kit"

const t = strings({ table: "Show as a table", less: "less", more: "more" }, { table: "Xem dạng bảng", less: "ít", more: "nhiều" })

export interface Table { head: string[], rows: (string | number)[][] }

/** One of the boxes the pages are made of. With `table`, its chart can be read as one. */
export function Card({ title, sub, table, children }: { title: string, sub?: string, table?: () => Table, children: ReactNode }) {
	const [whole, setWhole] = useState(false), shown = whole && table?.()
	return <section className="card">
		<div className="card-head"><h2>{title}</h2>{table && <IconButton icon={Table2} label={`${title}: ${t("table")}`} title={t("table")} aria-pressed={whole} onClick={() => setWhole(!whole)} />}</div>
		{sub && <p className="hint">{sub}</p>}
		{shown ? <div className="table" tabIndex={0} role="region" aria-label={title}><table>
			<thead><tr>{shown.head.map(h => <th key={h} scope="col">{h}</th>)}</tr></thead>
			<tbody>{shown.rows.map(([name, ...cells], i) => <tr key={i}><th scope="row">{name}</th>{cells.map((c, j) => <td key={j}>{c}</td>)}</tr>)}</tbody>
		</table></div> : children}
	</section>
}

/** What a point says: the value first. */
type Told = [value: string, name: string]

/**
 * A plot of `count` points side by side, in `rows` rows. Tells which one the pointer or the keys are on. A finger
 * leaves it there, so that it can be read; the page still scrolls under it.
 */
function Plot({ label, count, rows = 1, start = count - 1, told, at, className, children }: {
	label: string, count: number, rows?: number, start?: number, told: (i: number) => Told, at: (i: number) => [x: number, y: number], className: string, children: (active: number) => ReactNode
}) {
	const [active, setActive] = useState(-1), over = active >= 0 && active < count * rows ? active : -1
	const point = (e: PointerEvent<HTMLDivElement>) => {
		const box = e.currentTarget.getBoundingClientRect(), of = (part: number, all: number) => Math.min(all - 1, Math.max(0, Math.floor(part * all)))
		setActive(of((e.clientY - box.top) / box.height, rows) * count + of((e.clientX - box.left) / box.width, count))
	}
	const key = (e: KeyboardEvent) => {
		if (e.altKey || e.ctrlKey || e.metaKey) // Alt with an arrow is the browser's way back
			return
		const by = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: rows > 1 ? -count : 0, ArrowDown: rows > 1 ? count : 0 }[e.key], all = count * rows
		const to = e.key === "Home" ? 0 : e.key === "End" ? all - 1 : e.key === "Escape" && over >= 0 ? -1 : by ? over < 0 ? start : over + by : undefined
		if (to === undefined)
			return
		e.preventDefault()
		if (to < all && to >= -1 && !(to === -1 && by))
			setActive(to)
	}
	const [value, name] = over >= 0 ? told(over) : ["", ""], [x, y] = over >= 0 ? at(over) : [0, 0]
	return <div className={"plot " + className} role="group" aria-label={label} tabIndex={0} onKeyDown={key} onBlur={() => setActive(-1)}
		onPointerDown={point} onPointerMove={e => e.pointerType === "mouse" && point(e)} onPointerLeave={e => e.pointerType === "mouse" && setActive(-1)}>
		{children(over)}
		{over >= 0 && <div className="tip" aria-hidden style={{ left: `clamp(56px, ${x * 100}%, calc(100% - 56px))`, top: y * 100 + "%" }}><b>{value}</b><span>{name}</span></div>}
		<span className="sr" aria-live="polite">{over >= 0 && `${name}: ${value}`}</span>
	</div>
}

/** name: below the bar, "" where there is no room for all; full: what the table and the tip call it. */
export interface Column { name: string, full: string, value: number, text: string, brief: string, now?: boolean }

/** Bars side by side. The highest one says how much, and where there is room today's. `goal`: a line across, which the caller names above. */
export function Columns({ label, columns, goal }: { label: string, columns: Column[], goal?: number }) {
	const most = Math.max(...columns.map(c => c.value)), top = Math.max(most, goal ?? 0) || 1, peak = columns.findIndex(c => c.value === most), now = columns.findIndex(c => c.now)
	const says = (i: number) => columns[i].value > 0 && (i === peak || i === now && columns.length < 8)
	const high = (v: number) => v / top * 0.86 // the numbers stand above the bars
	return <div className="columns-chart">
		<Plot className="cols" label={label} count={columns.length} start={now < 0 ? undefined : now} told={i => [columns[i].text, columns[i].full]} at={i => [(i + 0.5) / columns.length, 1 - high(columns[i].value)]}>
			{active => <>
				{goal && <i className="goal-line" style={{ bottom: high(goal) * 100 + "%" }} />}
				{columns.map((c, i) => <div key={i} data-on={active === i ? "" : undefined}>{says(i) && active !== i && <span>{c.brief}</span>}{c.value > 0 && <i style={{ height: `max(2px, ${high(c.value) * 100}%)` }} />}</div>)}
			</>}
		</Plot>
		<div className="names-below" aria-hidden>{columns.map((c, i) => <span key={i} data-now={c.now ? "" : undefined}><span>{c.name}</span></span>)}</div>
	</div>
}

/** A line of numbers, 0 where there is none: there it breaks off. The last number stands beside the scale. */
export function Line({ label, values, name, unit, ends }: { label: string, values: number[], name: (i: number) => string, unit: (n: number) => string, ends: [string, string] }) {
	const known = values.filter(v => v > 0), step = Math.max(...known) - Math.min(...known) > 80 ? 50 : 10
	const low = Math.floor((Math.min(...known) - 1) / step) * step, high = Math.max(low + 2 * step, Math.ceil((Math.max(...known) + 1) / step) * step)
	const x = (i: number) => values.length < 2 ? 0.5 : i / (values.length - 1), y = (v: number) => 1 - (v - low) / (high - low), last = values.findLastIndex(v => v > 0)
	const runs = values.map((v, i) => v > 0 ? `${values[i - 1] > 0 ? "L" : "M"}${x(i) * 100} ${y(v) * 100}` : "").join("")
	const alone = values.flatMap((v, i) => v > 0 && i !== last && !(values[i - 1] > 0) && !(values[i + 1] > 0) ? [i] : [])
	const dot = (i: number, name = "") => <i key={name + i} className="dot" style={{ left: x(i) * 100 + "%", top: y(values[i]) * 100 + "%" }} />
	return <div className="line-chart">
		<div className="grid-lines" aria-hidden>{[high, (low + high) / 2, low].map(v => <span key={v}>{Math.abs(y(v) - y(values[last])) > 0.13 && <span>{Math.round(v)}</span>}</span>)}<b style={{ top: y(values[last]) * 100 + "%" }}>{Math.round(values[last])}</b></div>
		<Plot className="line-plot" label={label} count={values.length} start={last} told={i => [values[i] > 0 ? unit(values[i]) : "–", name(i)]} at={i => [x(i), values[i] > 0 ? y(values[i]) : 0.5]}>
			{active => <>
				<svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden><path d={runs} vectorEffect="non-scaling-stroke" /></svg>
				{alone.map(i => dot(i))}
				{active >= 0 && <i className="cross" style={{ left: x(active) * 100 + "%" }} />}
				{dot(last, "last")}
				{active >= 0 && values[active] > 0 && dot(active, "on")}
			</>}
		</Plot>
		<div className="ends" aria-hidden><span>{ends[0]}</span><span>{ends[1]}</span></div>
	</div>
}

/** A bar for each name, with what it stands for behind it, so it needs no table. */
export const Rows = ({ rows, most = Math.max(...rows.map(r => r.value)), list }: { rows: { name: string, lang?: string, value: number, text: string, mark?: string }[], most?: number, list?: Ref<HTMLUListElement> }) =>
	<ul className="rows" ref={list}>{rows.map((r, i) => <li key={i}>
		<span lang={r.lang} title={r.name}>{r.name}{r.mark && <small>{r.mark}</small>}</span>
		<i style={{ width: `max(2px, ${r.value / (most || 1) * 100}%)` }} />
		<span>{r.text}</span>
	</li>)}</ul>

/** Rows of 24 hours; the darker, the more. */
export function Heat({ label, cells, days, names, told }: { label: string, cells: number[][], days: string[], names: (hour: number) => string, told: (day: number, hour: number) => Told }) {
	const all = cells.flat(), most = Math.max(...all), step = (v: number) => v > 0 ? Math.max(1, Math.ceil(v / most * 4)) : 0
	return <div className="heat">
		<div className="heat-days" aria-hidden>{days.map(d => <span key={d}>{d}</span>)}</div>
		<Plot className="heat-cells" label={label} count={24} rows={7} start={all.indexOf(most)} told={i => told(Math.floor(i / 24), i % 24)} at={i => [(i % 24 + 0.5) / 24, Math.floor(i / 24) / 7]}>
			{active => all.map((v, i) => <i key={i} data-step={step(v)} data-on={active === i ? "" : undefined} />)}
		</Plot>
		<div className="heat-hours" aria-hidden>{[0, 6, 12, 18].map(h => <span key={h}>{names(h)}</span>)}</div>
		<div className="heat-key" aria-hidden>{t("less")}{[0, 1, 2, 3, 4].map(n => <i key={n} data-step={n} />)}{t("more")}</div>
	</div>
}

/** How much of the goal is done, as a ring around the number. */
export const Ring = ({ part, children }: { part: number, children: ReactNode }) => <span className="ring" aria-hidden>
	<svg viewBox="0 0 68 68"><circle cx="34" cy="34" r="29" /><circle cx="34" cy="34" r="29" pathLength="100" strokeDasharray={`${Math.min(1, part) * 100} 200`} data-none={part > 0 ? undefined : ""} /></svg>
	<b>{children}</b>
</span>

/** The days of a month under their weekdays, those with reading filled. `before`: how many weekdays pass until its first. */
export const Calendar = ({ label, before, count, read, today, days }: { label: string, before: number, count: number, read: Set<number>, today: number, days: string[] }) => <div className="calendar" role="img" aria-label={label}>
	{days.map(d => <span key={d}>{d}</span>)}
	{Array.from({ length: count }, (_, i) => <i key={i} data-read={read.has(i + 1) ? "" : undefined} data-now={i + 1 === today ? "" : undefined} style={i ? undefined : { gridColumnStart: before + 1 }}>{i + 1}</i>)}
</div>
