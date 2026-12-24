// Writing to Koofr. Its WebDAV does not mind the conditions of a PUT: told "If-None-Match: *" it wrote over a file that
// was there (201, seen 2026-12-24), so two devices could undo each other. Its own interface can be told what the file
// must still be, by its hash (MD5), and takes the same app password (github.com/koofr/go-koofrclient, client_files.go;
// rclone). So a file is read by WebDAV with that hash as its tag, and written here. That Koofr keeps to it is tried
// first (Dav.trial).
import { createHash } from "node:crypto"

interface Place { id: string, name: string, isPrimary?: boolean }
/** What a WebDAV server would have answered; `why`: what Koofr did, for whoever reads the message. */
interface Answer { status: number, tag?: string, why?: string }

/** The beginning of what Koofr says about a refusal, as it can stand in a header. */
const saying = async (answer: Response) => (await answer.text().catch(() => "")).replace(/["{}]/g, "").replace(/<[^>]*>|[^ -~]+/g, " ").replace(/\s+/g, " ").trim().slice(0, 100)
/** The name of a file however its letters are put together, as a server may give it back. */
const plain = (name: string) => name.normalize("NFC").toLowerCase()

const hash = (bytes: ArrayBuffer) => createHash("md5").update(new Uint8Array(bytes)).digest("hex")
export const tagOf = (bytes: ArrayBuffer) => `"${hash(bytes)}"`

/**
 * Writes a file if it is still the one with the tag `match`, or, without one, if there is none yet.
 * `path` begins with the name of the place (Koofr itself, or a cloud connected to it), as below /dav/.
 */
export async function put(api: string, path: string, body: ArrayBuffer, authorization: string, match: string | null): Promise<Answer> {
	const ask = (way: string, more: RequestInit = {}) =>
		fetch(api + way, { ...more, headers: { authorization, accept: "application/json" }, redirect: "manual", cache: "no-store" }).catch(() => null)
	const why = async (what: string, answer: Response) => `${what} ${answer.status} ${await saying(answer)}`.trim()
	const [top, ...names] = path.split("/"), name = names.pop()!

	// Never 401 from here: WebDAV took the password, and the app would sign the reader out. After "too many" and
	// "not now" the app waits, so they are passed on.
	const all = await ask("/api/v2/mounts")
	if (all?.status !== 200)
		return all ? { status: all.status === 429 || all.status >= 500 ? all.status : 502, why: await why("mounts", all) } : { status: 502, why: "mounts no answer" }
	const { mounts } = (await all.json().catch(() => null) ?? {}) as { mounts?: Place[] }
	if (!Array.isArray(mounts))
		return { status: 502, why: "mounts not a list" }
	const named = mounts.filter(m => m.name === top)
	const place = named.length === 1 ? named[0] : mounts.find(m => m.isPrimary && (named.includes(m) || top === "Koofr"))
	if (!place)
		return { status: 502, why: "no mount" }

	const mount = `/api/v2/mounts/${encodeURIComponent(place.id)}/files/`, folder = "/" + names.join("/")
	const query = new URLSearchParams({ path: folder, filename: name, info: "true", autorename: "false" }), form = new FormData()
	if (match)
		query.set("overwriteIfHash", match.slice(1, -1))
	form.set("file", new Blob([body]), name)
	const answer = await ask(`/content${mount}put?${query}`, { method: "POST", body: form })
	if (!answer)
		return { status: 502, why: "put no answer" }
	const { status } = answer
	if (status !== 200) {
		const said = await why("put", answer)
		// It has 400 for a name that is taken, 409 for a file that changed, and 400 for much else besides. It wrote
		// nothing, and what is there now tells which it was. No file and none expected: the folder is missing.
		if ([400, 404, 409].includes(status)) {
			const now = await ask(`${mount}info?${new URLSearchParams({ path: folder.replace(/\/$/, "") + "/" + name })}`)
			if (now?.status === 404)
				return { status: match ? 412 : 404, why: said }
			const { hash } = (now?.status === 200 && await now.json().catch(() => null) || {}) as { hash?: string }
			if (now?.status === 200 ? !match || hash !== match.slice(1, -1) : status === 409)
				return { status: 412, why: said }
		}
		return { status: status === 401 || status < 400 ? 502 : status, why: said }
	}
	const now = (await answer.json().catch(() => null) ?? {}) as { name?: string, hash?: string }
	if (now.name !== undefined && plain(now.name) !== plain(name))
		return { status: 502, why: "put renamed" }
	// without a tag, as when the answer broke off, the app reads the file again and goes by that
	return { status: match ? 204 : 201, tag: now.hash === hash(body) ? tagOf(body) : undefined }
}
