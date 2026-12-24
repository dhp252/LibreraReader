// The relay (worker/index.ts) as Vercel runs it: vercel.json sends every /dav/... here.
import relay from "../worker/index.ts"

declare const process: { env: Record<string, string | undefined> }
// Another WebDAV server: its address, and the path of the Yggdrasil folder there, as environment variables of the project.
const { UPSTREAM = "https://app.koofr.net", ROOT = "/dav/Koofr/Yggdrasil/" } = process.env
/** The files of the app are sent by Vercel itself: who gets here without /dav/ asked for this function by its own name. */
const ASSETS = { fetch: async () => new Response(null, { status: 404 }) }

export default {
	fetch: (request: Request) => relay.fetch(request, { ASSETS, UPSTREAM, ROOT }),
}
