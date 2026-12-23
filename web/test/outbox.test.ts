// What two devices changed at one mark is joined field by field, and nothing else is touched.
import { expect, test } from "vitest"
import { apply, change, clashes, left, type Json } from "../src/sync/outbox"

const FILE = "profile.Librera/marks/Emma.epub.json", base = { m1: { t: 10, ct: 1, k: "highlight", col: "#ffd400", note: "first", q: "words" }, m2: { t: 10, col: "#5fb236" } }
/** m1 as one side has it after a change at `t`. */
const m1 = (t: number, more: Json) => ({ ...base, m1: { ...base.m1, t, ...more } })
const here = (value: unknown, now: Json = base, before?: Parameters<typeof change>[0]) => change(before, now, "m1", value, { since: 0 })!

test("a colour chosen here and a note written there both stay, whichever came later", () => {
	for (const [mine, theirs] of [[20, 30], [30, 20], [20, 20]]) {
		const there = m1(theirs, { note: "from the phone" }), now = apply(FILE, here(m1(mine, { col: "#ff6666" }).m1), there)
		expect(now).toEqual({ ...there, m1: { ...base.m1, col: "#ff6666", note: "from the phone", t: Math.max(mine, theirs + 1) } })
	}
	const gone = apply(FILE, here(m1(20, { note: undefined }).m1), m1(30, { col: "#33a1fd" }))
	expect([gone.m1, "note" in (gone.m1 as object)]).toMatchObject([{ col: "#33a1fd", t: 31 }, false])
})

test("of two notes the later one wins, and the other is told of", () => {
	const mine = here(m1(20, { note: "here", col: "#ff6666" }).m1), there = m1(30, { note: "there" }), now = apply(FILE, mine, there)
	expect(now.m1).toMatchObject({ note: "there", col: "#ff6666" })
	expect(clashes(mine, there, now)).toEqual([{ id: "m1", q: "words", mine: false, shown: "there", other: "here" }])
	const later = m1(15, { note: "there" })
	expect(clashes(mine, later, apply(FILE, mine, later))).toEqual([{ id: "m1", q: "words", mine: true, shown: "here", other: "there" }])
})

test("a second change here is one of what is seen by then", () => {
	const there = m1(20, { note: "from the phone" }), first = here(m1(15, { col: "#ff6666" }).m1)
	const seen = apply(FILE, first, there).m1 as Json, second = here({ ...seen, col: "#33a1fd", t: 40 }, there, first), last = m1(35, { note: "and more" })
	const now = apply(FILE, second, last)
	expect([now.m1, clashes(second, last, now)]).toMatchObject([{ note: "and more", col: "#33a1fd" }, []])
})

test("a change taken back is not sent, and one entry made on both sides has what each side changed", () => {
	const there = m1(12, { later: 1 }), back = here(m1(20, {}).m1)
	expect(apply(FILE, back, there)).toEqual(there)
	expect(apply(FILE, here(m1(20, { note: "here" }).m1, {}), m1(30, { col: "#33a1fd", note: undefined })).m1).toMatchObject({ col: "#33a1fd", note: "here" })
})

test("a bookmark keeps the time it is named by", () => {
	const file = "profile.Librera/app-Bookmarks.json", was = { 1000: { text: "one", t: 1000 } }, change1 = change(undefined, was, "1000", { text: "here", t: 1000 }, { since: 0 })!, there = { 1000: { text: "there", t: 1000, p: 1 } }
	const now = apply(file, change1, there)
	expect(now).toEqual({ 1000: { text: "here", t: 1000, p: 1 } })
	expect(clashes(change1, there, now)).toEqual([{ id: "1000", q: undefined, mine: true, shown: "here", other: "there" }])
	// and one that says another time, or none, gets its own when the file is written anyway
	const path = "a/Emma.epub", wrong = { 2000: { path, t: 2001 }, 3000: { path }, 4000: { text: "about no book" }, version: 7 }
	expect(apply(file, change1, { ...there, ...wrong })).toEqual({ ...now, ...wrong, 2000: { path, t: 2000 }, 3000: { path, t: 3000 } })
})

test("what came through without an answer is taken back over it", () => {
	const wait = (made: unknown, back: unknown, now: Json = base) => {
		const sent = here(made, now), server = apply(FILE, sent, now)
		return { server, rest: here(back, now, left(FILE, sent, sent, server, now)) }
	}
	const cases: [made: unknown, back: unknown, now?: Json][] = [
		[m1(20, { col: "#ff6666" }).m1, m1(30, {}).m1], [m1(20, { note: undefined }).m1, m1(30, {}).m1], [undefined, m1(30, {}).m1], [m1(20, {}).m1, undefined, { m2: base.m2 }],
	]
	for (const [made, back, now = base] of cases) {
		const { server, rest } = wait(made, back, now), want = back && { ...back, t: expect.any(Number) }
		expect(server).not.toEqual(now)
		for (const there of [server, now]) // it did, or it did not
			expect(apply(FILE, rest, there)).toEqual({ ...now, m1: want })
	}
	// and what another device wrote in the meantime stays
	const { server, rest } = wait(m1(20, { col: "#ff6666" }).m1, m1(30, {}).m1)
	expect(apply(FILE, rest, { ...server, m1: { ...server.m1 as Json, note: "there", t: 40 } }).m1).toMatchObject({ col: "#ffd400", note: "there" })
})

test("a mark first touched while another is being sent goes on from what was there before", () => {
	const sent = here(m1(20, { col: "#ff6666" }).m1), both = change(sent, base, "m2", { ...base.m2, note: "here", t: 25 }, { since: 0 })!
	const server = { ...apply(FILE, sent, base), m2: { ...base.m2, note: "there", t: 30 } }, rest = left(FILE, both, sent, server)!, now = apply(FILE, rest, server)
	expect([Object.keys(rest.mine), clashes(rest, server, now)]).toMatchObject([["m2"], [{ id: "m2", shown: "there", other: "here" }]])
})

test("what is changed while it is being sent goes on from what the server has then", () => {
	const sent = here(m1(20, { col: "#ff6666" }).m1), again = here({ ...m1(20, { col: "#ff6666" }).m1, k: "underline", t: 25 }, base, sent)
	const server = apply(FILE, sent, m1(22, { note: "from the phone" })), rest = left(FILE, again, sent, server)!
	expect(apply(FILE, rest, server).m1).toMatchObject({ k: "underline", col: "#ff6666", note: "from the phone" })
	expect(left(FILE, sent, sent, server)).toBeUndefined()
})

test("what was tried says nothing any more once a device wrote there since", () => {
	const sent = here(m1(20, { note: undefined }).m1), wait = left(FILE, sent, sent, apply(FILE, sent, base), base)!
	const there = m1(30, { note: "there" }), seen = apply(FILE, wait, there).m1 as Json, rest = here({ ...seen, col: "#ff6666", t: 40 }, there, wait)
	expect([seen.note, apply(FILE, rest, m1(50, { note: undefined })).m1]).toEqual(["there", { ...base.m1, note: undefined, col: "#ff6666", t: 51 }]) // cleared there, not here
})
