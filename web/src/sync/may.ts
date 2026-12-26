// What may be written to the folder: the one list, for the app and for the relay in front of the server.
// No other profile file and no setting is touched. A new book goes up under a hidden name of its own (PART), which no
// phone looks at, and gets its real one when all of it is there; nothing else is ever moved, renamed or deleted.

/** Where the browser goes to log in when a login stands in front of /dav/: the relay sends it back to the app. */
export const DOOR = "/dav/door"
/** The relay puts it on every answer: one without it comes from what stands in front. */
export const RELAY = "x-relay"
/** It repeats a file's tag (ETag) there: whoever packs an answer smaller on its way makes a weak tag of the first. */
export const TAG = "x-tag"
/** Where a new book goes that is too big for the relay (BIG bytes): in front of its path. Only where there is such a way past it. */
export const WIDE = "x-wide"
export const BIG = 4_000_000
/** What stands behind a status the relay gave itself, in a few words. */
export const WHY = "x-why"

/** Below the folder's root. Places, bookmarks, favourites, the books read last, tags, marks, what an AI made and what was cleared of it, this browser's own reading log, and a file to try the server with. */
const FILE = /^(profile\.[^/]+\/(app-(Progress|Bookmarks|Favorite|Recent|Tags2)\.json|ai-cleared\.json|(marks|ai|ai\/(assist|study|map))\/[^/]+\.json|stats\/[\da-f]{8}\/\d{4}-\d\d\.jsonl)|\.web-check)$/
/** The word for the other devices that something changed. It alone is written over without a look at what is there. */
const WORD = /^profile\.[^/]+\/\.changed$/
/** Folders made when they are missing. */
const FOLDER = /^(Books|profile\.[^/]+\/(marks|ai(\/(assist|study|map))?|stats(\/[\da-f]{8})?))$/
/** A new book on its way. The digits are made up for it, so no two are ever the same file. */
const PART = /^Books\/\.web-[\da-f]{16}\.part$/
export const partOf = (id: string) => `Books/.web-${id}.part`

/**
 * The book formats of the phone (BookType and ExtUtils.updateSearchExts), without those that are
 * mostly not books in a library folder: .json, .xml, .log, .ini, .playlist and pictures.
 */
const BOOK = /\.(epub|pdf|fb2|fbd|mobi|azw|azw3|azw4|prc|pdb|djvu|xps|oxps|cbz|cbr|docx?|odt|rtf|txt|md|x?html?|mht|mhtml|shtml|zip|okular)$/i
export const isBook = (name: string) => BOOK.test(name)

/** Whether a file is written only while it is as it was last seen. */
export const isGuarded = (path: string) => FILE.test(path)
export const mayMake = (path: string) => FOLDER.test(path)
/** Whether a file may be written: `match` and `none` are the If-Match and If-None-Match it comes with. */
export const mayWrite = (path: string, match: string | null, none: string | null) =>
	WORD.test(path) || PART.test(path) || FILE.test(path) && (none === "*" ? match === null : none === null && !!match && /^"[^"]*"$/.test(match))
/** Whether what was sent under one name may get another: a new book that of a book, in a folder that is not hidden. */
export const mayMove = (from: string, to: string) => PART.test(from) && /^Books(\/[^/.][^/]*)+$/.test(to) && isBook(to)
/** Whether a file may be deleted: only a new book that did not get there. */
export const mayDrop = (path: string) => PART.test(path)
