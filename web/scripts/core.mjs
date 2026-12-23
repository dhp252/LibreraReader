// Builds src/core/core.js from the phone app's own Java code, so both apps follow the same rules.
// Takes core/src and every class of ../app it reaches; a file in core/shim stands in for a class
// that needs Android. Needs Java 17 or newer and Maven.
import { execFileSync } from "node:child_process"
import { copyFileSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs"
import { dirname, join } from "node:path"
import { fileURLToPath } from "node:url"

const web = join(dirname(fileURLToPath(import.meta.url)), "..")
const own = join(web, "core/src/main/java"), shim = join(web, "core/shim"), app = join(web, "../app/src/main/java")
const out = join(web, "core/target/src")

const fileOf = name => [own, shim, app].map(root => join(root, name.replaceAll(".", "/") + ".java")).find(existsSync)
const taken = new Map()

function take(name) {
	if (taken.has(name))
		return
	const file = fileOf(name)
	if (!file)
		return
	const text = readFileSync(file, "utf8")
	taken.set(name, file.startsWith(app) ? forBrowser(text) : text)
	const code = text.replace(/\/\*[\s\S]*?\*\/|\/\/.*|"(?:\\.|[^"\\\n])*"/g, " ")
	for (const [full] of code.matchAll(/\bcom\.foobnix\.[a-z.]*[A-Z]\w*/g))
		take(full)
	const folder = dirname(file), pack = name.slice(0, name.lastIndexOf("."))
	const words = new Set(code.match(/\b[A-Z]\w*/g))
	for (const f of readdirSync(folder))
		if (f.endsWith(".java") && words.has(f.slice(0, -5)))
			take(pack + "." + f.slice(0, -5))
}

/** Two things TeaVM lacks: java.text.Normalizer, and \p{N} in patterns (\p{Nd} differs only for signs such as Ⅷ and ½). */
function forBrowser(text) {
	return text.replace("import java.text.Normalizer;", "import web.Normalizer;").replaceAll("\\\\p{N}", "\\\\p{Nd}")
}

take("web.Core")
take("web.Normalizer")
rmSync(join(web, "core/target"), { recursive: true, force: true })
for (const [name, text] of taken) {
	const to = join(out, name.replaceAll(".", "/") + ".java")
	mkdirSync(dirname(to), { recursive: true })
	writeFileSync(to, text)
}
console.log(taken.size + " classes")
if (process.argv.includes("--list"))
	console.log([...taken.keys()].sort().join("\n"))
execFileSync("mvn", ["-q", "-B", "-f", join(web, "core/pom.xml"), "process-classes"], { stdio: "inherit" })
mkdirSync(join(web, "src/core"), { recursive: true })
copyFileSync(join(web, "core/target/js/core.js"), join(web, "src/core/core.js"))
console.log("src/core/core.js", readFileSync(join(web, "src/core/core.js")).length, "bytes")
