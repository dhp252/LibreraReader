// What the AI tools of the phone could have made for a book, as its files in the WebDAV folder hold it.
import type { Chapter } from "../src/types"
import { aiFilesOf } from "../src/sync/shape"

export const T = Date.UTC(2026, 11, 20, 13)
/** words(chapter, n) is the n-th run of words of a chapter, as the book has them. */
export function made(chapters: Pick<Chapter, "key" | "title">[], words: (chapter: number, n: number) => string) {
	const [one, two, three] = chapters, q = (n: number) => words(0, n), by = { model: "a-model", time: T }, own = { model: "a-model", t: T }
	const ai = {
		version: 2, updated: T, goal: "Understand why work makes a nation rich", chapterKeys: chapters.map(c => c.key),
		summaries: [{ key: "@book", title: "", text: "The whole book in **short**.", ...by }, { key: one.key, title: one.title, text: "Most of the gain comes from dividing the work.\n\n- Skill\n- Time\n- Machines", ...by }],
		highlights: [
			{ key: one.key, title: one.title, ...by,
				quotes: [[0, "main", 1], [1, "example", 2], [2, "evidence", 3], [3, "caveat", 4], [4, "main", 5]].map(([n, category, idea]) => ({ text: q(+n), page: 0, category, idea })),
				ideas: [[1, "Dividing work makes it productive", "main", -1], [2, "One pin takes eighteen steps", "example", 1], [3, "Ten men make thousands", "evidence", 1], [4, "The workshop was poor", "caveat", 1], [5, "Three reasons why", "main", -1]]
					.map(([id, text, category, parent]) => ({ id, text, category, parent, marked: true, page: 0 })) },
			{ key: two.key, title: two.title, ...by, quotes: [{ text: words(1, 0), page: 0, category: "concept", idea: 1 }], ideas: [{ id: 1, text: "Trade divides the work", category: "concept", parent: -1, marked: true, page: 0 }] },
		],
	}
	const assist = {
		"skeleton:book": {
			...own, made: T, line: "A nation grows rich through the divided and freely exchanged work of its people.", paragraph: "Not gold but work makes a nation rich. So let trade be free, and keep the state to defence, justice and public works.",
			conclusion: chapters.at(-1)!.key, note: "The conclusion is in the last chapter.", parts: {}, chapters: Object.fromEntries(chapters.map((c, i) => [c.key, `What chapter ${i + 1} says in one line.`])), optional: [two.key],
		},
		["zoom:" + one.key]: {
			...own, title: one.title, line: "Splitting work into steps makes the same people produce far more.", chars: 9000, fullChars: 18000, pages: 12, goal: "why", kept: ["the pin factory"], squeezed: ["the history of nails"],
			sections: [
				{ title: "The pin factory", line: "Ten men make forty-eight thousand pins a day.", question: "How much does it help?", start: q(0), para: 0, paraTo: 3, page: 0, blocks: [{ label: "Example", sentences: [{ text: "Alone a man makes hardly one pin.", quote: q(1), para: 1, words: 9, page: 0 }, { text: "Ten together make thousands.", quote: q(2), para: 2, words: 9, page: 0 }] }, { label: "how nails are made", fold: true, quote: q(3), para: 3, words: 300, percent: 12, page: 0 }] },
				{ title: "Three reasons", line: "Skill, time saved, and machines.", question: "", start: q(4), para: 4, paraTo: 6, page: 0, blocks: [] },
			],
			claims: [{ kind: "claim", text: "Dividing work raises output", example: "pins", quote: q(0), para: 0, page: 0 }, { kind: "evidence", text: "Forty-eight thousand pins", example: "", quote: q(2), para: 2, page: 0 }, { kind: "caveat", text: "Farming cannot be divided as far", example: "", quote: q(3), para: 3, page: 0 }],
		},
		["xray:" + one.key]: { ...own, ideas: T, ratings: [{ id: 1, rating: "strong", label: "Two sources", why: "Counted by the author himself." }, { id: 5, rating: "weak", label: "Examples only", why: "No numbers are given." }], weakest: { id: 5, title: "Three reasons, no measure", explanation: "Which of the three matters most is not said." } },
		["lens:bridge:" + one.key]: {
			...own, title: one.title, lens: "software", lensName: "Software", fromIdeas: true, ideasTime: T, breaks: "A program can be copied for nothing, a pin cannot.",
			rows: [{ idea: "Division of labour", yours: "Like a pipeline where each stage does one job.", quote: q(0), page: 0, id: 1, ladder: { principle: "Do one thing", mechanism: "No switching", example: "A build server", world: "Your release train" } }, { idea: "Skill grows with repetition", yours: "Like a hot code path.", quote: q(4), page: 0, id: 5 }],
		},
		["picture:" + one.key]: {
			...own, title: one.title, at: T, from_ideas: true, left_out: 0, numbers_out: 0,
			pictures: [
				{ kind: "process", title: "How a pin is made", quote: q(1), page: 0, steps: [{ label: "Draw the wire", note: "one man" }, { label: "Straighten it", note: "" }, { label: "Cut it", note: "a third" }], caption: "Eighteen steps in all", why: [{ title: "Skill", line: "One task, done often" }], why_title: "Why it works" },
				{ kind: "table", title: "Alone or together", quote: q(2), page: 0, corner: "", columns: ["Alone", "Ten men"], rows: [{ label: "Pins a day", cells: ["1", "48,000"], best: [1] }, { label: "Tasks each", cells: ["18", ""], best: [] }], best_means: "Made more", point: "The same hands, a different order" },
				{ kind: "loop", title: "Markets and work", quote: q(4), page: 0, nodes: ["Bigger market", "More division", "Cheaper goods"], loop_type: 1, label: "growth", holds_back: { what: "The size of the market", basis: "said in the text", note: "", compare: [{ label: "Village", value: "200", number: 200 }, { label: "City", value: "9,000", number: 9000 }] } },
			],
			sim: { title: "Pins in a day", statement: "Pins grow with people and with skill.", quote: q(2), page: 0, note: "", illustration: true, inputs: [{ id: "men", label: "People", unit: "", start: 10, min: 1, max: 20, step: 1 }, { id: "split", label: "Work is divided", unit: "", start: 1, kind: "switch", off: "No", on: "Yes" }], outputs: [{ label: "Pins a day", unit: "pins", formula: "men * (20 + split * 4780)" }], presets: [{ label: "Alone", values: { men: 1, split: 0 } }, { label: "The factory", values: { men: 10, split: 1 } }], curve: { x: "men", formula: "men * (20 + split * 4780)", label: "Pins a day" } },
		},
		["updated:" + one.key]: {
			...own, title: one.title, layout: "", at: T, first_published: 1776, author: "Adam Smith",
			notes: [{ kind: "source", quote: q(1), title: "The pins came from an encyclopedia", body: "The number of steps is in the French Encyclopédie of 1755.", settled: "well established", settled_note: "The text survives.", source: { work: "Encyclopédie", author: "Deleyre", year: "1755" }, page: 0, last: 0 }, { kind: "newer", quote: q(4), title: "Learning by doing", body: "Later work measured how cost falls with practice.", settled: "debated", settled_note: "", page: 0, last: 0 }],
			objection: { claim: "Dividing work helps everyone.", objection: "Dull work dulls people.", strength: "strong", twist: { head: "Smith says so himself", quote: words(2, 0), note: "He wants schools for that reason.", in_chapter: false, page: -1 }, pushed: { who: "Karl Marx", work: "Capital", year: "1867", text: "He called it alienation." }, disagree: { author: "Output comes first", other: "People come first", text: "What counts as gain." } },
		},
		["recall:" + one.key]: { t: T, state: "done", title: one.title, date: T, expected: 70, got: 50, words: "Pins.\nMany people, one task each.", spoken: false, seconds: 40, ideas: [{ id: 1, idea: "Dividing work raises output", state: "remembered", quote: q(0), page: 0 }, { id: 5, idea: "Three reasons why", state: "missed", quote: q(4), page: 0 }], fromPassages: true, question: "", history: [{ date: T - 864e5, expected: 40, got: 30 }] },
		["recall:" + three.key]: { t: T, state: "declined" },
		["xray:" + two.key]: { del: true, t: T },
		["zoom:Another edition#0"]: { ...own, title: "Another edition", line: "A chapter this copy does not have.", chars: 10, fullChars: 10, pages: 1, sections: [], claims: [] },
	}
	const study = {
		"@book": { on: true, thesis: "Work, not gold, makes nations rich.", goal: "Why work makes rich", previewed: T, ...own },
		...Object.fromEntries(chapters.slice(0, 3).map((c, i) => [c.key, { title: c.title, i, from: i * 10, to: i * 10 + 10, chars: 30000, line: `Chapter ${i + 1} in a line.`, label: ["read", "skim", "skip"][i], mine: false, reason: "It carries the argument.", q: ["What does dividing work change?", "Why?"], before: T, after: i ? 0 : T, a: i ? [] : ["The amount people make.", ""], recall: i ? "" : "The pin factory.", checked: i ? 0 : T, t: T, ...(i === 0 && { fb: { items: [{ q: 0, v: "right", note: "Yes, by a factor of hundreds.", quote: q(0), p: 0 }, { q: 1, v: "missed", note: "Skill, time and machines.", quote: q(4), p: 0 }], text: "A good start.", recall: "The three reasons.", ...by }, branch: [{ text: "Division of labour", cat: "main", quote: q(0), p: 0, kids: [{ text: "Pins", cat: "example", quote: q(1), p: 0, kids: [] }] }] }) }])),
	}
	const moment = (c: number, n: number, kind: string, label: string, threads: string[]) => ({ kind, label, quote: words(c, n), page: 0, at: n / 5, threads })
	const map = {
		"@book": { ...own, premise: "How work, markets and prices make a nation rich.", key: [], chapters: chapters.slice(0, 5).map(c => c.key), arcs: [{ from: "1.1", to: "3.2", type: "pays_off", why: "The market sets how far work can be divided." }, { from: "1.1", to: "2.1", type: "supports", why: "One leads the other." }], lanes: [{ id: "a", name: "Labour", what: "How work is divided", merged: ["labour"] }, { id: "b", name: "Markets", what: "Where goods change hands", merged: ["markets"] }, { id: "c", name: "Prices", what: "What things cost", merged: ["prices"] }] },
		...Object.fromEntries(chapters.slice(0, 5).map((c, i) => [c.key, { n: i + 1, title: c.title, from: i * 10, to: i * 10 + 10, chars: 30000, ...own, threads: [{ name: "labour", aliases: [] }, { name: "markets", aliases: [] }, { name: "prices", aliases: [] }], moments: [moment(i, 0, i ? "develop" : "introduce", `Work is divided (${i + 1})`, ["labour"]), moment(i, 1, i > 3 ? "resolve" : "turn", `Work meets the market (${i + 1})`, ["labour", "markets"]), moment(i, 2, "develop", `A price is set (${i + 1})`, i ? ["prices"] : ["weights"])] }])),
	}
	return { ai, assist, study, map }
}

/** Who's who and the time line of a story, made when the reader was at the end of the fourth of these chapters. */
export function told(chapters: Pick<Chapter, "key" | "title" | "to">[], pages: number, words: (chapter: number, n: number) => string) {
	const [one, two, three, four] = chapters, own = { v: 1, model: "a-model", t: T, end: four.to, pages, share: four.to / pages, ch: 3, key: four.key, chapters: chapters.length }
	const at = (n: number) => ({ ch: n, key: chapters[n].key })
	return {
		"fiction:cast": {
			...own, people: [
				{ id: "elizabeth", name: "Elizabeth Bennet", aliases: ["Lizzy", "Eliza"], g: "f", role: "The second daughter, quick to judge", first: 0, firstKey: one.key, asOf: "Dislikes a proud guest", now: "Walks home", group: "The Bennets", minor: false, moments: [{ ...at(0), line: "Hears of a new neighbour." }, { ...at(2), line: "Is called tolerable." }] },
				{ id: "jane", name: "Jane Bennet", aliases: [], g: "f", role: "The eldest daughter", first: 0, firstKey: one.key, asOf: "", now: "", group: "The Bennets", minor: false, moments: [{ ...at(2), line: "Dances twice." }] },
				{ id: "darcy", name: "Mr. Darcy", aliases: ["Fitzwilliam"], g: "m", role: "A rich friend of the neighbour", first: 2, firstKey: three.key, asOf: "", now: "", group: "The visitors", minor: false, moments: [{ ...at(2), line: "Will not dance." }] },
				{ id: "hill", name: "Mrs. Hill", aliases: [], g: "f", role: "The housekeeper", first: 1, firstKey: two.key, asOf: "", now: "", group: "", minor: true, moments: [] },
				{ id: "collins", name: "Mr. Collins", aliases: [], g: "m", role: "A cousin", first: 3, firstKey: four.key, asOf: "", now: "", group: "The Bennets", minor: false, moments: [{ ...at(3), line: "Comes to stay." }] },
			],
			relations: [{ a: "elizabeth", b: "jane", label: "sisters", ...at(0) }, { a: "darcy", b: "elizabeth", label: "slights her", ...at(2) }, { a: "collins", b: "elizabeth", label: "cousin of", ...at(3) }],
		},
		"fiction:timeline": {
			...own, here: "Longbourn", hereTime: "the same night", next: "A visit is due.",
			moments: [{ ...at(0), time: "autumn", place: "Longbourn", line: "A rich man takes the house nearby.", quote: words(0, 0), page: 0 }, { ...at(2), time: "a ball", place: "Meryton", line: "Darcy refuses to dance.", quote: words(2, 0), page: three.to - 1 }, { ...at(3), time: "later", place: "Longbourn", line: "A cousin comes to stay.", quote: words(3, 0), page: three.to + 1 }],
			plan: { what: "Miles to London", unit: "miles", total: 24, now: 9, status: "Under way", note: "By carriage.", source: "said at dinner", sourceCh: 0, sourceKey: one.key, legs: [{ from: "Longbourn", to: "Meryton", plan: 1, actual: 1, state: "done", note: "on foot" }, { from: "Meryton", to: "London", plan: 23, actual: 8, state: "here", note: "" }, { from: "London", to: "Brighton", plan: 50, actual: -1, state: "ahead", note: "" }] },
			places: [{ name: "Longbourn", ...at(0), real: false, quote: words(0, 1), page: 0 }, { name: "Meryton", ...at(2), real: false, quote: words(2, 1), page: three.to - 1 }], stops: [],
		},
	}
}

/** The same as the app gives it to its screens. */
export const filesOf = (all: { ai?: object, assist?: object, study?: object, map?: object }, cleared?: unknown) => aiFilesOf("A book.epub", { ai: all.ai, assist: all.assist, study: all.study, map: all.map }, cleared)
