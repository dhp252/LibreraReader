// "Who's who": the people of a story and what has happened, never further than the reader has read.
import { useMemo, useState } from "react"
import { unread } from "../../core/asking"
import { cast, timeline, type Cast, type Person, type Timeline } from "../../core/tools"
import { number, strings } from "../../i18n"
import { Segments } from "../../ui/kit"
import type { PanelProps } from "../panels"
import { Make, runs, useTask, type Wanted } from "./making"
import { By, placeOf, Quote, Tool, useJump, type Jump } from "./parts"
import { place as label } from "./whole"

const t = strings({
	view: "What to show", people: "People", story: "The story so far", at: "As of {built}, your page.", past: "As of {built}. You have read on to {reader}: what you see is behind your page.", before: "You are back in {reader}. People you met after it, and what was written about the others since, are hidden.",
	met: "First met in {place}", aliases: "Also called {names}", now: "Right now", then: "At the end of {place}", soFar: "Story so far", ties: "How they are tied", tie: "{a} and {b}: {how}", also: "Also met", ahead: "More people may come. Names stay hidden until you meet them.",
	foot: "Built only from the book's text up to your page. The descriptions are the AI's reading of it.", here: "You are here", next: "Next", places: "Places so far", plan: "Plan and what became of it", days: "{count} of {total}", planned: "planned", actual: "actual", moments: "Key moments so far", hidden: "{n} later moment is hidden.|{n} later moments are hidden.",
	storyFoot: "Quotes are the book's own words; the rest is the AI's reading of it.",
	noPeople: "The AI reads the book up to your page and notes who is in it, how they are tied and what they have done.", noStory: "The AI reads the book up to your page and notes what has happened, where and when.",
	findPeople: "Find the people", tellStory: "Tell the story so far", update: "Update to your page", again: "Build it again from the start", againX: "The AI reads the book once more from its first page up to yours, and the new result takes the place of this one.",
	sends: "Sends page {to} to {service} with your key, and never anything after your page.", sendsMore: "Sends pages {from} to {to} to {service} with your key, and never anything after your page.",
}, {
	view: "Hiện gì", people: "Nhân vật", story: "Chuyện đến giờ", at: "Tính đến {built}, trang bạn đang đọc.", past: "Tính đến {built}. Bạn đã đọc tới {reader}: những gì ở đây đi sau trang của bạn.", before: "Bạn đang quay lại {reader}. Những người bạn gặp sau đó và những gì viết thêm về người khác đang được giấu.",
	met: "Gặp lần đầu ở {place}", aliases: "Còn gọi là {names}", now: "Lúc này", then: "Ở cuối {place}", soFar: "Chuyện đến giờ", ties: "Họ liên hệ với nhau ra sao", tie: "{a} và {b}: {how}", also: "Cũng đã gặp", ahead: "Có thể còn người mới. Tên được giấu cho đến khi bạn gặp họ.",
	foot: "Chỉ dựa trên phần sách đến trang của bạn. Phần mô tả là cách AI hiểu.", here: "Bạn đang ở đây", next: "Tiếp theo", places: "Các nơi đã qua", plan: "Kế hoạch và thực tế", days: "{count} trên {total}", planned: "kế hoạch", actual: "thực tế", moments: "Các mốc đến giờ", hidden: "{n} mốc về sau đang được giấu.",
	storyFoot: "Phần trích là chính lời của sách; phần còn lại là cách AI hiểu.",
	noPeople: "AI đọc sách đến trang của bạn, ghi lại có những ai, họ liên hệ với nhau ra sao và đã làm gì.", noStory: "AI đọc sách đến trang của bạn, ghi lại chuyện gì đã xảy ra, ở đâu và khi nào.",
	findPeople: "Tìm các nhân vật", tellStory: "Kể chuyện đến giờ", update: "Cập nhật đến trang của bạn", again: "Làm lại từ đầu", againX: "AI sẽ đọc lại từ trang đầu đến trang của bạn, và kết quả mới thay cho kết quả này.",
	sends: "Gửi trang {to} tới {service} bằng khóa của bạn, không bao giờ gửi gì sau trang bạn đang đọc.", sendsMore: "Gửi các trang từ {from} đến {to} tới {service} bằng khóa của bạn, không bao giờ gửi gì sau trang bạn đang đọc.",
})
const Upto = ({ of: { state, built, reader } }: { of: Pick<Cast, "state" | "built" | "reader"> }) => <p className="quiet">{t(state, { built: label(built), reader: label(reader) })}</p>

export function People(p: PanelProps) {
	// as on the phone the reader's page is the first on screen: what the next one brings may still be unread, also where the pages are scrolled
	const { r } = p, { pages } = r.laid, page = Math.min(r.page, ...r.shown), [people, story] = useMemo(() => {
		const at = { ...placeOf(r), page }
		return [cast(r.aiFiles, at), timeline(r.aiFiles, at)]
	}, [r.aiFiles, r.laid, page])
	// what was asked for last shows first, also once it has ended, well or not
	const { order } = useTask(runs) ?? {}, asked = order?.book.key === r.book.key ? order.whole!.what : undefined
	const [chosen, setView] = useState<"people" | "story">(), view = chosen ?? (asked === "timeline" || asked !== "cast" && !people && story ? "story" : "people"), jump = useJump(p), what = view === "people" ? "cast" : "timeline", made = view === "people" ? people : story
	const make = { r, row: "WHOS_WHO", jobs: [], whole: { what, upTo: [page, pages] } } satisfies Wanted, [from, end] = useMemo(() => unread(r.aiFiles.assist["fiction:" + what], pages, [page, pages]), [r.aiFiles, what, page, pages])
	const says = (from: number, to: number) => t(from + 1 < to ? "sendsMore" : "sends", { from: number(from + 1), to: number(to), service: "{service}" }), behind = !made || end > from
	return <Tool row="WHOS_WHO" {...p}>
		<Segments label={t("view")} value={view} options={(["people", "story"] as const).map(value => ({ value, label: t(value) }))} onChange={setView} />
		{made ? <Upto of={made} /> : <p>{t(view === "people" ? "noPeople" : "noStory")}</p>}
		{behind && <Make key={what} {...make} label={t(made ? "update" : view === "people" ? "findPeople" : "tellStory")} says={says(from, Math.max(end, page + 1))} />}
		{view === "people" ? people && <Everyone of={people} /> : story && <Story of={story} jump={jump} />}
		{made && <Make key={what + "again"} {...make} label={t("again")} says={says(0, page + 1)} redo={t("againX")} fresh second={behind} />}
	</Tool>
}

const Everyone = ({ of }: { of: Cast }) => <>
	{of.groups.map((g, i) => <section key={i}>{g.name && <h3 className="label">{g.name}</h3>}<ul className="stored">{g.people.map(p => <One key={p.name} of={p} built={of.built} state={of.state} />)}</ul></section>)}
	{!!of.also.length && <section><h3 className="label">{t("also")}</h3><ul className="stored">{of.also.map(p => <One key={p.name} of={p} built={of.built} state={of.state} />)}</ul></section>}
	{!!of.ties.length && <section><h3 className="label">{t("ties")}</h3><ul className="plain">{of.ties.map(([a, how, b], i) => <li key={i}>{t("tie", { a, b, how })}</li>)}</ul></section>}
	{of.ahead > 0 && <p className="quiet">{t("ahead")}</p>}
	<p className="quiet">{t("foot")}</p><By of={of} />
</>

const One = ({ of: { name, initials, line, met, aliases, now, moments }, built, state }: { of: Person, built: string, state: Cast["state"] }) => <li><details>
	<summary><i className="initials" aria-hidden>{initials}</i><span>{name}{line && <small>{line}</small>}</span></summary>
	<div className="person">
		<p className="quiet">{[met && t("met", { place: label(met) }), aliases.length && t("aliases", { names: aliases.join(", ") })].filter(Boolean).join(". ")}</p>
		{now && <><h4 className="label">{state === "at" ? t("now") : t("then", { place: label(built) })}</h4><p>{now}</p></>}
		{!!moments.length && <><h4 className="label">{t("soFar")}</h4><dl>{moments.map(([where, what], i) => <div key={i}><dt>{label(where)}</dt><dd>{what}</dd></div>)}</dl></>}
	</div>
</details></li>

const Story = ({ of, jump }: { of: Timeline, jump: Jump }) => <>
	{of.here && <div className="goal"><h3 className="label">{t("here")}</h3><p>{[of.hereTime, of.here].filter(Boolean).join(" · ")}</p>{of.next && <p className="quiet">{t("next")}: {of.next}</p>}</div>}
	{of.plan && <section><h3 className="label">{t("plan")}</h3><p><b>{of.plan.what}</b>{of.plan.total && ` · ${t("days", { count: of.plan.count, total: of.plan.total })}`}{of.plan.status && ` · ${of.plan.status}`}</p>{of.plan.note && <p className="quiet">{of.plan.note}</p>}
		<ul className="legs">{of.plan.legs.map((l, i) => <li key={i} data-state={l.state}><p><span>{l.from} → {l.to}</span><small>{l.text}</small></p><span className="leg" aria-hidden><i style={{ width: l.plan * 100 + "%" }} /><b style={{ width: l.actual * 100 + "%" }} /></span>{l.note && <p className="quiet">{l.note}</p>}</li>)}</ul></section>}
	{!!of.moments.length && <section><h3 className="label">{t("moments")}</h3><ul className="cards">{of.moments.map((m, i) => <li key={i} className="card"><small className="quiet">{[label(m.chapter), m.time, m.place].filter(Boolean).join(" · ")}</small><p>{m.line}</p><Quote text={m.quote} page={m.page} jump={jump} /></li>)}</ul></section>}
	{!!of.places.length && <section><h3 className="label">{t("places")}</h3><p className="pills">{of.places.map(x => x.quote ? <button key={x.name} type="button" className="chip" aria-busy={jump.busy === x.quote} onClick={() => void jump.to(x.quote, x.page)}>{x.name}</button> : <span key={x.name} className="pill">{x.name}</span>)}</p></section>}
	{of.hidden > 0 && <p className="quiet">{t("hidden", { n: of.hidden })}</p>}
	<p className="quiet">{t("storyFoot")}</p><By of={of} />
</>
