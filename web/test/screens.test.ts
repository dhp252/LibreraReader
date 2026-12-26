import { describe, expect, test } from "vitest"
import { strings, when } from "../src/i18n"
import { current, dayGroup, everywhere, filters, finder, fits, folders, foundMarks, grouped, idOf, langOf, nearest, opensNow, profileName, readLately, rightIn, sorted, textOf, way, within, tagNames } from "../src/screens/lists"
import { paperOf, setSettings, usual } from "../src/state/settings"
import type { Book, Bookmark } from "../src/types"

const book = (key: string, more: Partial<Book> = {}): Book => ({
	key, path: key, size: 1, modified: 0, type: key.split(".").pop()!.toUpperCase(), readable: !key.endsWith("docx"), title: key.replace(/\.\w+$/, ""), author: "", cover: false, here: false, favourite: false, tags: [], recent: 0, ...more,
})
const keys = (books: Book[]) => books.map(b => b.key).join()
const at = (p: number, t: number) => ({ place: { p, t, dv: "Pixel 8" } })

describe("search", () => {
	const kieu = book("Truyện Kiều.epub", { author: "Nguyễn Du", tags: ["thơ", "đọc lại"] })
	test.each([["kieu", true], ["KIỀU nguyen", true], ["Kiê\u0300u", true], ["@tho", true], ["@doc", true], ["đu", true], ["tho kieu", true], ["@kieu", false], ["kieu austen", false], ["  ", true]])("%s", (query, is) => {
		expect(finder(query)(textOf(kieu))).toBe(is)
	})
	test("either apostrophe, and names some systems store in pieces", () => {
		expect(finder("alice's")("Alice’s Adventures")).toBe(true)
		expect(finder("số đỏ")("Số đỏ.epub".normalize("NFD"))).toBe(true)
	})
	test("bookmarks: by words or book, newest first, nothing found by a missing title", () => {
		const mark = (t: number, of: string, text: string): Bookmark => ({ t, book: of, text, p: 0, floating: false })
		const marks = [mark(1, "Truyện Kiều.epub", "Trăm năm"), mark(3, "Truyện Kiều.epub", "Cảo thơm"), mark(2, "Virgil.epub", "Arma virumque")], byKey = new Map([[kieu.key, kieu]])
		expect(foundMarks(marks, byKey, "nguyen du").map(m => m.t)).toEqual([3, 1])
		expect(foundMarks(marks, byKey, "ARMA").map(m => m.t)).toEqual([2])
		expect(foundMarks(marks, byKey, "undefined")).toEqual([])
	})
})

test("order", () => {
	const books = [book("Tập 10.epub"), book("Tập 2.epub", { author: "Đỗ", modified: 5 }), book("b.epub", { author: "Austen", recent: 7 }), book("A.epub", { recent: 3, ...at(.5, 9) })]
	expect(keys(sorted(books, "read", "vi"))).toBe("A.epub,b.epub,Tập 2.epub,Tập 10.epub")
	expect(keys(sorted(books, "title", "vi"))).toBe("A.epub,b.epub,Tập 2.epub,Tập 10.epub")
	expect(keys(sorted(books, "author", "vi"))).toBe("b.epub,Tập 2.epub,A.epub,Tập 10.epub")
	expect(keys(sorted(books, "new", "vi"))).toBe("Tập 2.epub,A.epub,b.epub,Tập 10.epub")
	expect(books[0].key).toBe("Tập 10.epub")
})

test("filters: only those with books, the chosen one stays", () => {
	const books = [book("a.epub", { ...at(.4, 1), tags: ["all"] }), book("b.pdf", at(.995, 2)), book("c.docx")]
	expect(filters(books, "here")).toEqual([["all", 3], ["here", 0], ["reading", 1], ["epub", 1], ["pdf", 1], ["@all", 1]])
	expect(fits(books[1], "@all")).toBe(false)
})

test("folders are those of the server, by name, with all the books below them", () => {
	const at = (path: string) => book(path.split("/").pop()!, { path })
	const books = ["Emma.epub", "Truyện 10/a.pdf", "Truyện 2/b.pdf", "Novels/Austen/Persuasion.epub", "Novels/Flatland.epub", "Novels/Austen/Early/Lady Susan.epub", "Novels 2/c.epub"].map(at)
	expect(folders(books, "", "vi")).toEqual([
		{ path: "Novels", name: "Novels", books: 3 }, { path: "Novels 2", name: "Novels 2", books: 1 }, { path: "Truyện 2", name: "Truyện 2", books: 1 }, { path: "Truyện 10", name: "Truyện 10", books: 1 }])
	expect(folders(books, "Novels", "vi")).toEqual([{ path: "Novels/Austen", name: "Austen", books: 2 }])
	expect(folders(books, "Novels/Austen/Early", "vi")).toEqual([])
	expect([keys(books.filter(rightIn(""))), keys(books.filter(rightIn("Novels"))), keys(books.filter(within("Novels")))]).toEqual(["Emma.epub", "Flatland.epub", "Persuasion.epub,Flatland.epub,Lady Susan.epub"])
	expect(way("Novels/Austen")).toEqual([{ name: "Novels", path: "Novels" }, { name: "Austen", path: "Novels/Austen" }])
	expect(way("")).toEqual([])
	expect(filters(books, "all")).toEqual([["folders", 4], ["all", 7], ["epub", 5], ["pdf", 2]])
	// one that is gone leads to the nearest above it
	expect(["Novels/Austen/Late", "Novels/Shelley/Early", "Poems", ""].map(f => nearest(books, f))).toEqual(["Novels/Austen", "Novels", "", ""])
	expect(nearest([], "Novels")).toBe("")
})

test("a file with the name of another shows in its own folder, and opens only if it is the same", () => {
	const main = book("1.pdf", { path: "Doraemon/1.pdf", size: 5, here: true, author: "Fujiko", ...at(.4, 9) }), file = (path: string, size: number) => ({ key: "1.pdf", path, size, modified: 0 })
	const all = everywhere([main, book("a.epub")], [file("Conan/1.pdf", 7), file("Copy/1.pdf", 5), { ...file("x/2.pdf", 1), key: "2.pdf" }])
	expect(folders(all, "", "en").map(f => f.name + f.books)).toEqual(["Conan1", "Copy1", "Doraemon1"])
	expect(all.map(b => [idOf(b), b.readable, b.here, b.place?.p, b.author])).toEqual([["1.pdf", true, true, .4, "Fujiko"], ["a.epub", true, false, undefined, ""], ["/Conan/1.pdf", false, false, undefined, ""], ["/Copy/1.pdf", true, true, .4, "Fujiko"]])
	expect(all[2].instead).toBe("Doraemon/1.pdf")
	expect(filters(all, "all")).toEqual([["folders", 3], ["all", 3], ["here", 1], ["reading", 1], ["epub", 1], ["pdf", 2]]) // the copy counts once
})

test("without a connection only what is here opens, also from the first card", () => {
	const far = book("far.epub", { recent: 9, ...at(.2, 9) }), near = book("near.epub", { here: true, recent: 5, ...at(.2, 5) }), done = book("done.epub", { here: true, recent: 20, ...at(1, 20) }), word = book("w.docx", { here: true, recent: 30, ...at(.2, 30) })
	const all = [far, near, done, word, book("forgotten.epub", { recent: 0, ...at(.2, 40) })]
	expect(current(all)?.key).toBe("far.epub")
	expect(current(all, { kind: "offline" })?.key).toBe("near.epub")
	expect(all.filter(b => opensNow(b, { kind: "login" })).map(b => b.key)).toEqual(["near.epub", "done.epub"])
	expect(opensNow(far, { kind: "space" })).toBe(true)
})

test("reading by day: the week begins on Monday, older days go by month", () => {
	const now = new Date(2026, 11, 24, 0, 30).getTime(), of = (...d: [number, number, number, number]) => dayGroup(new Date(...d).getTime(), now) // a Thursday
	expect([of(2026, 11, 24, 0), of(2026, 11, 23, 23), of(2026, 11, 22, 1), of(2026, 11, 21, 0), of(2026, 11, 20, 23), of(2025, 11, 24, 9)]).toEqual(["today", "yesterday", "week", "week", "2026-12", "2025-12"])
	expect(dayGroup(now + 3600e3, now)).toBe("today")
	const list = readLately([book("new.epub"), book("forgotten.epub", at(.1, 6)), book("a.epub", { recent: 1, ...at(.1, 5) }), book("b.epub", { recent: 2 })], [{ key: "phone.epub", recent: 3 }])
	expect(list.map(r => [r.key, r.at, !!r.book])).toEqual([["a.epub", 5, true], ["phone.epub", 3, false], ["b.epub", 2, true]])
	expect(grouped([3, 1, 4, 2], n => n % 2 ? "odd" : "even")).toEqual([["odd", [3, 1]], ["even", [4, 2]]])
})

test("typed tags: parted by commas, without the @, and one there is already keeps its capitals", () => {
	expect(tagNames(" Summer,@work ,, for  later, WORK ", ["Work", "thơ"])).toEqual(["Summer", "Work", "for later"])
	expect([tagNames("THƠ".normalize("NFD"), ["Work", "thơ"]), tagNames("tho", ["thơ"]), tagNames(" @ , ", [])]).toEqual([["thơ"], ["tho"], []])
})

test("Vietnamese words are told from others", () => {
	expect([langOf("Số đỏ"), langOf("Truyện Kiều".normalize("NFD")), langOf("Café Müller"), langOf("Walden")]).toEqual(["vi", "vi", undefined, undefined])
})

test("numbers in a text are written as the language does, and one is still one", () => {
	const t = strings({ left: "{n} page left|{n} pages left" }, { left: "Còn {n} trang" }), say = () => [1, 1005].map(n => t("left", { n }))
	expect(say()).toEqual(["1 page left", "1,005 pages left"])
	setSettings({ lang: "vi" })
	expect(say()).toEqual(["Còn 1 trang", "Còn 1.005 trang"])
	setSettings({ lang: "auto" })
	const now = new Date(2026, 11, 22, 20, 30).getTime(), of = (...d: [number, number, number, number]) => when(new Date(...d).getTime(), now)
	expect([of(2026, 11, 22, 9), of(2026, 11, 21, 23), of(2026, 11, 1, 9), of(2025, 11, 1, 9)]).toEqual(["today, 09:00", "yesterday, 23:00", "1 Dec", "1 Dec 2025"])
})

test("the paper follows the colours around the books until one is chosen", () => {
	const paper = (theme: "auto" | "light" | "dark", paper = "") => paperOf({ ...usual, theme, paper }).id
	expect([paper("auto"), paper("light"), paper("dark"), paper("dark", "sepia"), paper("light", "grey"), paper("dark", "gone")]).toEqual(["cream", "cream", "night", "sepia", "grey", "cream"])
})

test("a profile has the name the phone shows", () => {
	const names = (...all: string[]) => all.map(p => profileName("profile." + p, all.map(p => "profile." + p)))
	expect(names("Librera")).toEqual(["Yggdrasil"])
	expect(names("Librera", "Yggdrasil", "Work")).toEqual(["Yggdrasil", "Yggdrasil 2", "Work"])
	expect(names("Yggdrasil", "Work")).toEqual(["Yggdrasil", "Work"])
})
