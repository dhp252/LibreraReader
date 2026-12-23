// Vite plugin: makes dist/sw.js out of src/offline/sw.ts, for exactly the files of this build.
import { createHash } from "node:crypto"
import { readdirSync, readFileSync, writeFileSync } from "node:fs"
import { join } from "node:path"
import { transformWithOxc, type Plugin } from "vite"

const SOURCE = new URL("../src/offline/sw.ts", import.meta.url)
// not needed to start or read: maps, fonts for browsers too old for the app, pictures for installing, what only servers, robots and lawyers read
const LEAVE = /\.(map|woff)$|^(icons\/|_headers$|robots\.txt$|licenses\.md$|sw\.js$)/
const sha = (data: string | Buffer) => createHash("sha256").update(data).digest("base64")

/** The files the app keeps: address to checksum. */
export const kept = (dist: string) => Object.fromEntries(readdirSync(dist, { recursive: true, withFileTypes: true })
	.filter(f => f.isFile())
	.map(f => join(f.parentPath, f.name))
	.map(path => [path.slice(join(dist, "/").length).replaceAll("\\", "/"), path])
	.filter(([name]) => !LEAVE.test(name))
	.sort()
	// "/index.html" would be sent on to "/", and a page may not be answered with an answer that was sent on
	.map(([name, path]) => [name === "index.html" ? "/" : "/" + name, "sha256-" + sha(readFileSync(path))]))

export async function serviceWorker(dist: string) {
	const files = JSON.stringify(kept(dist), null, "\t"), { code } = await transformWithOxc(readFileSync(SOURCE, "utf8"), "sw.ts")
	// other headers are a new version too: they are kept with the page
	const version = sha(files + code + readFileSync(join(dist, "_headers"))).replace(/\W/g, "").slice(0, 12)
	return `const VERSION = "${version}", FILES = ${files}\n${code}`
}

export const offline = (): Plugin => ({
	name: "offline",
	apply: "build",
	writeBundle: {
		order: "post",
		sequential: true,
		async handler({ dir }) {
			writeFileSync(join(dir!, "sw.js"), await serviceWorker(dir!))
		},
	},
})
