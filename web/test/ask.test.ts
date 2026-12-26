// What the phone app's requests ask of an AI here, and what is made of its answers. The AI is played by this file.
import { describe, expect, it } from "vitest"
import { chapters as chaptersIn } from "../src/core"
import { begin, readText, studied, visible, type Input, type Job, type Question, type Result, type Why } from "../src/core/asking"
import * as tools from "../src/core/tools"
import { join } from "../src/sync/made"
import { aiFilesOf } from "../src/sync/shape"
import type { AiFiles, TocRow } from "../src/types"

const PAGES = 40, T = Date.UTC(2026, 11, 25, 9), toc: TocRow[] = ["The pin factory", "The market", "Money", "Prices"].map((title, i) => ({ title, level: 0, page: i * 10 })), chapters = chaptersIn(toc, PAGES)
const NUMBERS = ["one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"]
/** The n-th sentence of a page. */
const said = (page: number, n: number) => `Workman ${NUMBERS[n]} of shop ${page + 1} draws out the wire and hands it on to his neighbour.`
/** A page of ten lines, one sentence in each, below a running head with its number. */
function page(p: number) {
	const lines = [["The", "Wealth", "of", "Nations", String(p + 1)], ...NUMBERS.map((_, n) => said(p, n).split(" "))], words = lines.flat()
	const boxes = lines.flatMap((l, y) => l.flatMap((_, x) => [0.1 + x * 0.05, y ? 0.1 + y * 0.05 : 0.02, 0.14 + x * 0.05, y ? 0.13 + y * 0.05 : 0.05]))
	return { words, boxes: Float32Array.from(boxes), lines: Int32Array.from(lines.flatMap((l, y) => l.map(() => y))) }
}
const read = (from: number, to: number, words = true, fixed = false) => readText(async p => page(p), { pages: PAGES, fixed, from, to, words })
const text = await read(0, 10), whole = await read(0, PAGES, false)

const of = (more: Partial<Input> = {}): Input => ({
	language: "Vietnamese", model: "a-model", master: "", maxChars: 600_000, now: T, title: "The Wealth of Nations", author: "Adam Smith", pages: PAGES, fixed: false, toc,
	chapter: [0, 10, chapters[0].title, chapters[0].key], text, ai: "", study: "", items: {}, ...more,
})
/** Runs a job with an AI that gives these answers, one after the other. */
function run(job: Job, input: Partial<Input>, ...answers: (string | object)[]) {
	const step = begin(job, of(input)), asked: Question[] = []
	for (let next = step(); ;) {
		if (!next.ask)
			return { asked, done: next.done as Result, fail: next.fail as Why | undefined }
		asked.push(next.ask)
		const answer = answers.shift() ?? "", cut = typeof answer === "string" && answer.endsWith("…")
		next = step({ text: typeof answer === "string" ? answer : "Here it is:\n" + JSON.stringify(answer), cut })
	}
}
let later = T
/** The files of the book once this was kept. */
function kept(done: Result, before: Partial<Record<"ai" | "assist" | "study", string>> = {}): AiFiles {
	const files: Record<keyof AiFiles, any> = { map: undefined, ai: JSON.parse(before.ai || "{}"), assist: JSON.parse(before.assist || "{}"), study: JSON.parse(before.study || "{}") }
	for (const [folder, name, made] of done.save!) {
		const at = folder === "ai" ? "ai" : folder.slice(3) as "assist" | "study"
		files[at] = join(`p/${folder}/A book.epub.json`, { [name]: { ...made, t: ++later } }, files[at])
	}
	return aiFilesOf("A book.epub", files, undefined)
}
const ideas = [
	{ id: 1, category: "main", idea: "Chia việc làm tăng sản lượng", parent: 0, sentences: [said(0, 1)], paragraphs: [] },
	{ id: 2, category: "evidence", idea: "Mỗi người một việc", parent: 1, sentences: [said(3, 4)], paragraphs: [] },
	{ id: 3, category: "caveat", idea: "Không phải nghề nào cũng thế", parent: 1, sentences: ["This is nowhere in the book, not even nearly so."], paragraphs: [] },
	{ id: 4, category: "apply", idea: "Hãy thử ở chỗ làm", parent: 1, sentences: [said(4, 0)], paragraphs: [] },
]
const marked = run("passages", {}, ideas, [{ id: 3, sentences: [said(5, 5)] }]), withIdeas = kept(marked.done)
const key = chapters[0].key

describe("the text", () => {
	it("is the page without its running head and number where pages are fixed", async () => {
		const [fixed] = await read(2, 3, true, true), [flow] = await read(2, 3)
		expect(fixed.plain).toBe(NUMBERS.map((_, n) => said(2, n)).join(" "))
		expect(fixed.words!.slice(0, 2)).toEqual(["Workman", "one"])
		expect(flow.plain).toMatch(/^The Wealth of Nations 3/)
	})
	it("puts words together that were cut at the end of a line", async () => {
		const rows = ["A well-", "marked variety may there\u00AD", "fore be called an incip\u00ADient spe\u00AD", "cies in the first two hundred", "Hosts of them went on and on"].map(l => l.split(" ")), words = rows.flat()
		const cut = { words, boxes: Float32Array.from(rows.flatMap((l, y) => l.flatMap((_, x) => [0.1 + x * 0.1, 0.1 + y * 0.05, 0.19 + x * 0.1, 0.13 + y * 0.05]))), lines: Int32Array.from(rows.flatMap((l, y) => l.map(() => y))) }
		const of = async (fixed: boolean) => (await readText(async () => cut, { pages: 1, fixed, from: 0, to: 1, words: true }))
		const [flow] = await of(false), said = "A well-marked variety may therefore be called an incipient species"
		expect(flow.plain).toMatch(new RegExp(`^${said} in the first`))
		expect((await of(true))[0].plain).toMatch(/^A wellmarked variety may therefore be called an incipient species in the first/) // as on the phone
		const found = run("passages", { pages: 1, chapter: [0, 1, "I", "i#0"], toc: [], text: [flow] }, [{ id: 1, category: "main", idea: "x", parent: 0, sentences: [said], paragraphs: [] }])
		expect(found.done.marked).toBe(1)
		expect(JSON.parse(kept(found.done).ai).highlights[0].quotes[0].text).toBe(said)
	})
	it("tells how far it is", async () => {
		const seen: number[] = []
		await readText(async p => page(p), { pages: PAGES, fixed: true, from: 3, to: 6, words: false }, n => seen.push(n))
		expect(seen).toEqual([0, 0, 0, 1, 2, 3, 3, 3, 3, 3, 3, 3])
	})
})

describe("a chapter", () => {
	it("in short: one question, in the language asked for, after the reader's own words", () => {
		const { asked, done } = run("summary", { master: "Be brief." }, "Chia việc nhỏ ra.\n\n- Nhanh hơn")
		expect(asked).toHaveLength(1)
		expect(asked[0]).toMatchObject({ does: "write", shown: true })
		expect(asked[0].system).toMatch(/Be brief\.[^]*Write in Vietnamese\./)
		expect(asked[0].user).toContain(said(9, 9))
		expect(asked[0].user).not.toContain(said(10, 0))
		expect(done.save).toEqual([["ai", "summary " + key, { title: "The pin factory", text: "Chia việc nhỏ ra.\n\n- Nhanh hơn", model: "a-model" }]])
		expect(tools.stored(kept(done), [key]).IN_SHORT).toEqual([true])
	})
	it("a long one goes in parts, and one that was cut off is only shown", () => {
		const { asked, done } = run("summary", { maxChars: 4000 }, "a", "b", "all")
		expect(asked.map(a => [a.does, a.n, a.of])).toEqual([["part", 1, 2], ["part", 2, 2], ["write", undefined, undefined]])
		expect(run("summary", {}, "half…").done).toEqual({ cut: true, text: "half…" })
		expect(done.save).toHaveLength(1)
	})
	it("key passages: found in the book, looked for again when they are not, and no advice without a goal", () => {
		expect(marked.asked.map(a => [a.does, a.ideas])).toEqual([["ideas", undefined], ["again", 1]])
		expect(marked.done).toMatchObject({ marked: 3, lost: 0, cut: false })
		const { highlights } = JSON.parse(withIdeas.ai)
		expect(highlights[0].quotes.map((q: { text: string, page: number }) => [q.text, q.page])).toEqual([[said(0, 1), 0], [said(3, 4), 3], [said(5, 5), 5]])
		expect(tools.stored(withIdeas, [key]).MARK_CHAPTER).toEqual([true])
		const goal = run("passages", { ai: JSON.stringify({ version: 2, goal: "Lead a team" }) }, ideas, [])
		expect(goal.asked[0].user).toContain("The reader's goal: Lead a team")
		expect(goal.done).toMatchObject({ marked: 3, lost: 1 })
	})
	it("key passages: side matter and pages without words are not asked about", () => {
		const index = run("passages", { chapter: [0, 10, "Index", "index#0"] }), blank = run("passages", { text: [] })
		expect([index.asked.length, index.done.side, blank.asked.length, blank.done.empty]).toEqual([0, true, 0, true])
		expect(index.done.save).toEqual([["ai", "passages index#0", { none: true }]])
		expect(run("summary", { text: [] }).fail).toBe("empty")
	})
	it("a nothing found is kept, an answer cut off before the first idea is not", () => {
		expect(run("passages", {}, "[]").done.save).toEqual([["ai", "passages " + key, { none: true }]])
		expect(run("passages", {}, "[{…").done).toEqual({ cut: true })
	})
	it("the levels of a chapter in short", () => {
		const { asked, done } = run("zoom", { items: { "zoom:goal": { kind: "work", text: "my team" } } }, {
			line: "Chia nhỏ việc.", sections: [{ title: "Xưởng kim", line: "Mười người.", question: "Bao nhiêu?", start: said(0, 0).split(" ").slice(0, 10).join(" "), lean: [{ kept: "", sentences: [{ text: "Mỗi người một việc.", quote: said(1, 1), end: "" }] }, { folded: "cách kéo dây", quote: said(2, 2) }] }],
			claims: [{ kind: "claim", text: "Chia việc thì nhanh", example: "kim", quote: said(1, 1) }], kept: ["xưởng kim"], squeezed: [],
		})
		expect(asked[0].system + asked[0].user).toContain("my team")
		const z = tools.zoom(kept(done), key)!
		expect([z.line, z.goal, z.sections[0].blocks.length, z.claims[0].quote, z.claims[0].page, z.model]).toEqual(["Chia nhỏ việc.", "work|my team", 2, said(1, 1), 1, "a-model"])
		expect(run("zoom", {}, "I cannot").fail).toBe("unreadable")
		expect(run("zoom", { text: text.slice(0, 1).map(t => ({ ...t, plain: "Few words." })) }).fail).toBe("short")
	})
	it("X-ray: needs the key passages, and rates them", () => {
		expect(run("xray", {}).fail).toBe("passages")
		const { done, asked } = run("xray", { ai: withIdeas.ai }, { ratings: [{ id: 1, rating: "strong", label: "Đếm", why: "số liệu" }, { id: 2, rating: "weak", label: "Một chuyện", why: "ví dụ" }], weakest: { id: 2, title: "Chỉ một xưởng", explanation: "Không nói đến nơi khác." } })
		expect(asked[0].user).toContain("Mỗi người một việc")
		const x = tools.xray(kept(done, { ai: withIdeas.ai }), key)!
		expect([x.rated, x.stale, x.weakest?.title, x.nodes.map(n => [n.depth, n.strength])]).toEqual([true, false, "Chỉ một xưởng", [[0, "strong"], [1, "weak"], [1, expect.anything()]]])
	})
	it("pictures: of the ideas when there are some, else of the text", () => {
		const answer = { pictures: [{ kind: "process", title: "Kéo dây", quote: said(0, 1), steps: [{ label: "Kéo", note: "" }, { label: "Cắt", note: "" }, { label: "Mài", note: "" }], caption: "Ba bước" }] }
		const own = run("picture", {}, answer), many = NUMBERS.map((_, n) => ({ id: n + 1, category: "main", idea: "Ý " + n, parent: 0, sentences: [said(n % 8, n), said(n % 8 + 1, 9 - n)], paragraphs: [] }))
		const from = run("picture", { ai: kept(run("passages", {}, many).done).ai }, answer)
		expect(own.asked[0].user).toContain(said(9, 9))
		expect(from.asked[0].user).not.toContain(said(9, 9))
		expect(tools.pictures(kept(own.done), key)!.pictures[0]).toMatchObject({ kind: "process", quote: said(0, 1), page: 0 })
	})
	it("since it was written: notes stand at the book's own words, terms only for a reader with a lens", () => {
		const note = { kind: "newer", quote: said(2, 3), title: "Máy móc", body: "Nay máy làm việc này.", settled: "debated", settled_note: "", source: null, terms: "Như một pipeline." }
		const { done } = run("updated", {}, { first_published: 1776, notes: [note], objection: null }), u = tools.updated(kept(done), key)!
		expect(u.notes.map(n => [n.quote, n.page, n.terms ?? ""])).toEqual([[said(2, 3), 2, ""]])
		expect([u.at, u.first_published]).toEqual([T, 1776])
		const lens = run("updated", { items: { "lens:profile": { fields: ["Software engineering"], own: "" } } }, { first_published: null, notes: [note], objection: null })
		expect(tools.updated(kept(lens.done), key)!.notes[0].terms).toBe("Như một pipeline.")
	})
	it("in the reader's own terms, and one row of it deeper", () => {
		expect(run("lens", {}).fail).toBe("lens")
		const items = { "lens:profile": { fields: ["Software engineering"], own: "chess" }, "lens:level": { level: "expert" } }
		const { done, asked } = run("lens", { items }, { pairs: [{ author: "Chia việc", quote: said(1, 2), yours: "Như từng bước của một pipeline." }, { author: "Khéo tay", quote: "not in the book at all", yours: "Như code nóng." }], breaks: "Phần mềm chép được." })
		expect(asked[0].system).toContain("Software engineering")
		const files = kept(done), l = tools.lens(files, key)!
		expect([l.lensName, l.rows.map(r => [r.quote, r.page])]).toEqual(["Software +1", [[said(1, 2), 1], ["", -1]]])
		const deeper = run("ladder", { items: { ...items, ...files.assist }, row: 1 }, { principle: "Một", mechanism: "Hai", example: "Ba", world: "Bốn" })
		expect(tools.lens(kept(deeper.done, { assist: JSON.stringify(files.assist) }), key)!.rows.map(r => r.ladder?.world)).toEqual([undefined, "Bốn"])
	})
	it("recall: against the key ideas when there are some, else against the text", () => {
		const known = run("recall", { ai: withIdeas.ai, said: "They split the work.", expected: 60 }, { ideas: [{ id: 1, state: "remembered" }, { id: 2, state: "missed" }], question: "Vì sao?" })
		expect(known.asked[0].user).toContain("They split the work.")
		expect(known.asked[0].user).not.toContain(said(9, 9))
		const r = tools.recall(kept(known.done, { ai: withIdeas.ai }), key)!
		expect([r.expected, r.words, r.question, r.date, r.ideas[0].state, r.ideas[0].quote]).toEqual([60, "They split the work.", "Vì sao?", T, "remembered", said(0, 1)])
		const from = run("recall", { said: "Pins.", expected: 20 }, { ideas: [{ idea: "Chia việc", quote: said(6, 6), state: "missed" }], question: "" })
		expect(from.asked[0].user).toContain(said(9, 9))
		const files = kept(from.done), again = run("recall", { said: "More.", expected: 50, items: files.assist }, { ideas: [{ id: 1, state: "remembered" }], question: "" })
		expect(tools.recall(files, key)!.ideas).toEqual([expect.objectContaining({ idea: "Chia việc", quote: said(6, 6), page: 6, state: "missed" })])
		expect(tools.recall(kept(again.done), key)!.history.map(h => h.expected)).toEqual([20, 50])
	})
})

describe("the whole book", () => {
	const plan = { thesis: "Chia việc làm giàu.", chapters: chapters.map((_, n) => ({ n, line: "Chương " + (n + 1), label: ["read", "skim", "skip", "read"][n], reason: "vì thế", questions: ["Câu một?", "Câu hai?"] })) }
	const at = { toc, pages: PAGES, page: 3, chapter: chapters[0], title: "A book", flow: true }
	it("skeleton", () => {
		const { asked, done } = run("skeleton", { chapter: undefined, text: whole }, { line: "Chia việc.", paragraph: "Chia việc và trao đổi.", parts: chapters.map((_, n) => ({ n: n + 1, line: "Phần " + (n + 1), optional: n === 2 })), conclusion: 4, conclusion_note: "Ở cuối.", chapters: chapters.map((_, n) => ({ n: n + 1, line: "Chương " + (n + 1), optional: n === 2 })) })
		expect(asked).toHaveLength(1)
		const s = tools.skeleton(kept(done), at)!
		expect([s.line, s.model, s.time, s.parts.length]).toEqual(["Chia việc.", "a-model", T, 4])
		expect(run("skeleton", { chapter: undefined, text: [] }).fail).toBe("empty")
	})
	const preview = run("preview", { chapter: undefined, text: whole }, plan), planned = kept(preview.done)
	it("study: a preview, with a question or two for each chapter", () => {
		const s = tools.study(planned)!
		expect([s.on, s.thesis, s.chapters.map(c => c.label), s.chapters[1].q]).toEqual([true, "Chia việc làm giàu.", ["read", "skim", "skip", "read"], ["Câu một?", "Câu hai?"]])
		expect(studied(planned.study, toc, PAGES)).toEqual(chapters.map(c => [c.from, c.to, c.title, c.key]))
	})
	it("study: a new preview keeps the labels and answers of the reader", () => {
		const mine = JSON.parse(planned.study)
		mine[key] = { ...mine[key], label: "skip", mine: true, a: ["Pins"], q: ["Mine?"] }
		const again = tools.study(kept(run("preview", { chapter: undefined, text: whole, study: JSON.stringify(mine) }, { ...plan, thesis: "Khác." }).done, { study: JSON.stringify(mine) }))!
		expect([again.thesis, again.chapters[0].label, again.chapters[0].q, again.chapters[0].a]).toEqual(["Khác.", "skip", ["Mine?"], ["Pins"]])
	})
	it("study: the answers of a chapter checked, and its branch of the outline", () => {
		const answer = `## Feedback\n1. right - Đúng rồi.\n> ${said(1, 1)}\n2. missed - Chưa nói đến.\n\n## Recall\nCòn thiếu máy móc.\n\n## Map\n\`\`\`json\n[{"text": "Chia việc", "cat": "main", "quote": "${said(2, 2)}", "kids": [{"text": "Kim", "cat": "example", "quote": "", "kids": []}]}]\n\`\`\``
		const { asked, done } = run("check", { study: planned.study, answers: ["They split it.", ""], said: "Wire.", marks: [`"${said(0, 0)}" (note: funny)`] }, answer)
		expect(asked[0]).toMatchObject({ does: "check", shown: true })
		expect(asked[0].user).toMatch(/funny[^]*They split it\./)
		expect(visible(answer.slice(0, answer.indexOf("json") + 9))).toBe(visible(answer))
		expect(visible(answer)).not.toContain("json")
		const c = tools.study(kept(done, { study: planned.study }))!.chapters[0]
		expect(c.fb!.items.map(i => [i.q, i.v, i.quote, i.p])).toEqual([[0, "right", said(1, 1), 1], [1, "missed", "", -1]])
		expect(c.fb!.recall).toBe("Còn thiếu máy móc.")
		expect([c.a, c.recall, c.checked, c.branch![0].text, c.branch![0].p]).toEqual([["They split it.", ""], "Wire.", T, "Chia việc", 2])
		expect(run("check", { study: planned.study, answers: ["", ""], said: "", marks: [] }, "").fail).toBe("unreadable")
	})
	it("study: what is left of the book is told, and not kept", () => {
		expect(run("back", { chapter: undefined, text: [], study: planned.study, said: "Pins." }, "Bạn nhớ tốt.").done).toEqual({ text: "Bạn nhớ tốt." })
	})
})
