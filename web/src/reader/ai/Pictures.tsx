// "As a picture": a chapter as steps, a table or a loop, and a small model to try.
import { useMemo, useState } from "react"
import { pictures, simulate, type Picture, type Sim } from "../../core/tools"
import { strings } from "../../i18n"
import type { AiFiles } from "../../types"
import { Button } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Make, type Wanted } from "./making"
import { By, ChapterPick, None, Quote, Tool, useChapter, useJump, type Jump } from "./parts"

const t = strings({
	process: "Steps", table: "Comparison", loop: "Loop", why: "Why it works", point: "The point", empty: "Not said in the text", reinforcing: "It feeds itself", balancing: "It holds itself in check", again: "and round again", holds: "What holds it back",
	try: "Try it", illustration: "Illustration, not the book's numbers", curve: "Curve: {y} by {x}", presets: "Presets", local: "The numbers are worked out in this browser. Nothing is sent.", draw: "Draw this chapter", redraw: "Draw it again",
}, {
	process: "Các bước", table: "So sánh", loop: "Vòng lặp", why: "Vì sao có tác dụng", point: "Điều rút ra", empty: "Sách không nói", reinforcing: "Tự nuôi mình lớn thêm", balancing: "Tự giữ mình cân bằng", again: "rồi lặp lại", holds: "Điều kìm nó lại",
	try: "Thử xem", illustration: "Minh họa, không phải số của sách", curve: "Đường cong: {y} theo {x}", presets: "Mẫu có sẵn", local: "Các con số được tính ngay trong trình duyệt này. Không có gì được gửi đi.", draw: "Vẽ chương này", redraw: "Vẽ lại",
})

export function Pictures(p: PanelProps) {
	const at = useChapter(p, "PICTURE"), { r } = p, data = useMemo(() => pictures(r.aiFiles, at.key), [r.aiFiles, at.key]), jump = useJump(p, at.now?.chapter?.from)
	const make: Wanted = { r, row: "PICTURE", jobs: ["picture"], chapter: at.now }
	return <Tool row="PICTURE" {...p}>
		<ChapterPick of={at} />
		{data ? <>
			{data.pictures.map((x, i) => <section key={i} className="card"><h3 className="label">{t(x.kind)}</h3><b>{x.title}</b><Drawn of={x} />
				{!!x.why?.length && <div><h4 className="label">{x.why_title || t("why")}</h4><dl>{x.why.map((w, n) => <div key={n}><dt>{w.title}</dt><dd>{w.line}</dd></div>)}</dl></div>}
				<Quote text={x.quote} page={x.page} jump={jump} /></section>)}
			{data.sim && <Model key={at.key} of={data.sim} files={r.aiFiles} chapter={at.key} jump={jump} />}
			<By of={data} />
			{at.now?.chapter && <Make {...make} label={t("redraw")} redo />}
		</> : <None row="PICTURE" of={at}><Make {...make} label={t("draw")} /></None>}
	</Tool>
}

function Drawn({ of: x }: { of: Picture }) {
	if (x.kind === "process")
		return <><ol className="steps">{x.steps.map((s, i) => <li key={i}><b>{s.label}</b>{s.note && <p className="quiet">{s.note}</p>}</li>)}</ol>{x.caption && <p className="quiet">{x.caption}</p>}</>
	if (x.kind === "table")
		return <><div className="table"><table><thead><tr><th scope="col">{x.corner}</th>{x.columns.map((c, i) => <th key={i} scope="col">{c}</th>)}</tr></thead>
			<tbody>{x.rows.map((row, i) => <tr key={i}><th scope="row">{row.label}</th>{x.columns.map((_, c) => <td key={c} data-best={row.best.includes(c) || undefined}>{row.cells[c] || <span className="quiet">{t("empty")}</span>}</td>)}</tr>)}</tbody></table></div>
			{x.best_means && <p className="quiet best">{x.best_means}</p>}{x.point && <p><b>{t("point")}:</b> {x.point}</p>}</>
	const { compare, what, note, basis } = x.holds_back, most = Math.max(...compare.map(c => c.number), 0)
	return <><ol className="loop">{x.nodes.map((n, i) => <li key={i}>{n}</li>)}</ol><p className="quiet">{t("again")}{x.loop_type !== 0 && ` · ${t(x.loop_type > 0 ? "reinforcing" : "balancing")}`}{x.label && ` · ${x.label}`}</p>
		{what && <div className="ai-note"><h4 className="label">{t("holds")}</h4><p>{what}</p>{basis && <p className="quiet">{basis}</p>}
			{compare.map((c, i) => <div key={i} className="compare"><p><span>{c.label}</span><small>{c.value}</small></p>{most > 0 && c.number > 0 && <span className="leg" aria-hidden><b style={{ width: c.number / most * 100 + "%" }} /></span>}</div>)}{note && <p className="quiet">{note}</p>}</div>}</>
}

function Model({ of: sim, files, chapter, jump }: { of: Sim, files: AiFiles, chapter: string, jump: Jump }) {
	const [values, setValues] = useState<Record<string, number>>({}), now = useMemo(() => simulate(files, chapter, values), [files, chapter, values])
	const curve = now.curve.map((y, i) => y == null ? undefined : `${i / (now.curve.length - 1) * 300} ${100 - y * 90}`), line = curve.map((at, i) => at && `${curve[i - 1] ? "L" : "M"}${at}`).filter(Boolean).join("")
	return <section className="card sim"><h3 className="label">{t("try")}</h3><b>{sim.title}</b>{sim.statement && <p>{sim.statement}</p>}{sim.illustration && <p className="pills"><span className="pill">{t("illustration")}</span></p>}
		{sim.presets.length > 0 && <div className="pills" role="group" aria-label={t("presets")}>{sim.presets.map((x, i) => <Button key={i} aria-pressed={now.preset === i} className="chip" onClick={() => setValues(x.values)}>{x.label}</Button>)}</div>}
		{sim.inputs.map((x, i) => <label key={x.id} className="input"><span>{x.label}<output>{now.inputs[i]}{x.unit && ` ${x.unit}`}</output></span>{x.kind === "switch" ? <input type="checkbox" role="switch" className="switch" checked={now.values[x.id] > .5} onChange={e => setValues({ ...now.values, [x.id]: e.target.checked ? 1 : 0 })} />
			: <input type="range" min={x.min} max={x.max} step={x.step || "any"} value={now.values[x.id]} onChange={e => setValues({ ...now.values, [x.id]: Number(e.target.value) })} />}</label>)}
		<dl aria-live="polite">{sim.outputs.map((o, i) => <div key={i}><dt>{o.label}</dt><dd><b>{now.outputs[i]}{o.unit && ` ${o.unit}`}</b></dd></div>)}</dl>
		{sim.curve && line && <figure><svg viewBox="-6 0 312 106" role="img" aria-label={t("curve", { y: sim.curve.label, x: sim.inputs.find(i => i.id === sim.curve!.x)?.label ?? sim.curve.x })}><path d="M0 100H300" className="axis" /><path d={line} className="plot" />{now.at != null && now.y != null && <circle cx={now.at * 300} cy={100 - now.y * 90} r={5} />}</svg>
			<figcaption className="quiet">{t("curve", { y: sim.curve.label, x: sim.inputs.find(i => i.id === sim.curve!.x)?.label ?? sim.curve.x })} · {now.low} – {now.high}</figcaption></figure>}
		{sim.note && <p className="quiet">{sim.note}</p>}<Quote text={sim.quote} page={sim.page} jump={jump} /><p className="quiet">{t("local")}</p>
	</section>
}
