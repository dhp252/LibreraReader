// What may be written to the folder: the one list, for the app and for the relay in front of the server.
// Nothing is ever deleted, moved or renamed, and no other profile file, book or setting is touched.

/** Where the browser goes to log in when a login stands in front of /dav/: the relay sends it back to the app. */
export const DOOR = "/dav/door"
/** The relay puts it on every answer: one without it comes from what stands in front. */
export const RELAY = "x-relay"
/** It repeats a file's tag (ETag) there: whoever packs an answer smaller on its way makes a weak tag of the first. */
export const TAG = "x-tag"
/** What stands behind a status the relay gave itself, in a few words. */
export const WHY = "x-why"

/** Below the folder's root. Places, bookmarks, favourites, the books read last, tags, marks, what an AI made and what was cleared of it, this browser's own reading log, and a file to try the server with. */
const FILE = /^(profile\.[^/]+\/(app-(Progress|Bookmarks|Favorite|Recent|Tags2)\.json|ai-cleared\.json|(marks|ai|ai\/(assist|study))\/[^/]+\.json|stats\/[\da-f]{8}\/\d{4}-\d\d\.jsonl)|\.web-check)$/
/** The word for the other devices that something changed. It alone is written over without a look at what is there. */
const WORD = /^profile\.[^/]+\/\.changed$/
/** Folders made when they are missing. */
const FOLDER = /^profile\.[^/]+\/(marks|ai(\/(assist|study))?|stats(\/[\da-f]{8})?)$/

/** Whether a file is written only while it is as it was last seen. */
export const isGuarded = (path: string) => FILE.test(path)
export const mayMake = (path: string) => FOLDER.test(path)
/** Whether a file may be written: `match` and `none` are the If-Match and If-None-Match it comes with. */
export const mayWrite = (path: string, match: string | null, none: string | null) =>
	WORD.test(path) || FILE.test(path) && (none === "*" ? match === null : none === null && !!match && /^"[^"]*"$/.test(match))
