// New books from this computer: which can go into the folder, and under which names. The rules are those of the phone's
// Upload button (WebDavUploadPlan.java), but a name counts as taken wherever in the library it is, not in one folder
// only: places, marks and tags go by the file name, so two books of one name would share them.
import type { NewBook, Picked } from "../state/contract"
import type { Entry } from "./dav"
import { isBook } from "./may"

/** Names are the same however their letters are put together (a Mac parts "ế"), and in small ones too: a phone's storage does not tell them apart. */
const like = (name: string) => name.normalize().toLowerCase()

const parts = (name: string) => /^([^]*?)(\.[^.]*)?$/.exec(name)!
/** Bytes. The storage of a phone takes names of 255, and as much as is left here is put to one there (".covers/….json.part") and by free(). */
const LONGEST = 235
/** A file's name as every device can have it; "" when nothing is left. */
export function clean(name: string) {
	const whole = name.normalize().replace(/^[^]*[\\/]/, "").replace(/[\0-\x1f:*?"<>|]/g, "_").trim(), [, base, ext = ""] = parts(whole)
	const letters = [...base], fits = () => new TextEncoder().encode(letters.join("") + ext).length <= LONGEST
	if (fits())
		return whole
	while (letters.length && !fits())
		letters.pop()
	return letters.join("").trimEnd() + ext
}

/**
 * `there`: the books of the server, in all folders, the newest last. Of those with one name it is about the one in the
 * `folder` shown, for that is the one the reader sees; else about the one written the same. What is no book, hidden or
 * empty is `refused`.
 */
export function plan(files: File[], there: Entry[], folder: string): { picked: Picked[], refused: string[] } {
	const byName = new Map<string, Entry[]>(), picked: Picked[] = [], refused: string[] = []
	for (const e of there)
		byName.set(like(e.name), [...byName.get(like(e.name)) ?? [], e])
	for (const file of files) {
		const name = clean(file.name), near = (e: Entry) => (e.path === (folder ? `Books/${folder}/` : "Books/") + e.name ? 2 : 0) + (e.name === name ? 1 : 0)
		const e = byName.get(like(name))?.reduce((a, b) => near(a) > near(b) ? a : b)
		if (!isBook(name) || name.startsWith(".") || !file.size)
			refused.push(file.name)
		else
			picked.push({ file, name, there: e && { path: e.path.slice("Books/".length), tag: e.tag } })
	}
	return { picked, refused }
}

/** "Book.pdf" becomes "Book (2).pdf", or has the first number no file has yet. */
function free(name: string, taken: Set<string>) {
	const [, base, ext = ""] = parts(name)
	for (let n = 2; ; n++)
		if (!taken.has(like(`${base} (${n})${ext}`)))
			return `${base} (${n})${ext}`
}

/** What goes up, into a folder below Books or into Books itself (""), once the reader said what is to be done with the names that are taken. Two files of one name never take each other's place. */
export function targets(picked: Picked[], answer: "both" | "replace" | "skip", folder: string, names: string[]): NewBook[] {
	const taken = new Set(names.map(like)), given = new Set<string>(), into = folder && folder + "/"
	return picked.flatMap(({ file, name, there }): NewBook[] => {
		const again = given.has(like(name))
		if (there && !again && answer === "skip")
			return []
		const over = there && !again && answer === "replace", now = over || !again && !there ? name : free(name, taken)
		taken.add(like(now))
		given.add(like(name)).add(like(now))
		return [over ? { file, path: there.path, over: there.tag } : { file, path: into + now }]
	})
}
