// The relay (worker/index.ts) as Vercel runs it: vercel.json sends every /dav/... here.
import relay from "../worker/index.ts"

declare const process: { env: Record<string, string | undefined> }
// Another WebDAV server: its address, and the path of the Yggdrasil folder there, as environment variables of the project.
// They are typed by hand, and the relay needs the path between slashes and the address without one at its end.
const UPSTREAM = (process.env.UPSTREAM || "https://app.koofr.net").trim().replace(/\/+$/, "")
const ROOT = `/${process.env.ROOT || "/dav/Koofr/Yggdrasil"}/`.replace(/\s*\/[\s/]*/g, "/")
/** A function here takes no more than 4.5 MB. What is more goes past it, by a rule in vercel.json that knows Koofr only. */
const PAST = UPSTREAM === "https://app.koofr.net" && ROOT.startsWith("/dav/Koofr/") ? "/wide" : undefined
const KOOFR = process.env.KOOFR?.trim().replace(/\/+$/, "")
/** The files of the app are sent by Vercel itself: who gets here without /dav/ asked for this function by its own name. */
const ASSETS = { fetch: async () => new Response(null, { status: 404 }) }

export default {
	fetch: (request: Request) => relay.fetch(request, { ASSETS, UPSTREAM, ROOT, KOOFR, PAST }),
}
