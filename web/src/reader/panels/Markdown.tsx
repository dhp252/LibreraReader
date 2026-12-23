// The little Markdown an AI answers with: paragraphs, headings, lists, **bold** and *italic*.
// Everything else stays the text it is; nothing ever becomes HTML.
import type { ReactNode } from "react"

const HEAD = /^\s{0,3}#{1,6}\s+(.+?)[\s#]*$/, POINT = /^\s*(?:[-*+•]|(\d{1,3})[.)])\s+(.+)$/
// the length is limited so that a text full of loose stars is not gone through again for each of them
const STRONG = /(\*\*|__)(?=\S)(.{1,999}?)(?<=\S)\1(?!\*)|(?<!\w)([*_])(?=\S)(.{1,999}?)(?<=\S)\3(?!\w)/g

function inline(text: string): ReactNode[] {
	const out: ReactNode[] = []
	let at = 0
	for (const m of text.matchAll(STRONG)) {
		const Kind = m[2] ? "strong" : "em"
		out.push(text.slice(at, m.index), <Kind key={m.index}>{inline(m[2] ?? m[4])}</Kind>)
		at = m.index + m[0].length
	}
	return [...out, text.slice(at)]
}

export function Markdown({ text }: { text: string }) {
	const blocks: { kind: "p" | "h4" | "ul" | "ol", start?: number, lines: string[] }[] = []
	let open = false // whether the next plain line goes on with the block before it
	for (const line of text.split(/\r?\n/)) {
		const head = HEAD.exec(line), point = POINT.exec(line), now = blocks.at(-1)
		if (head) {
			blocks.push({ kind: "h4", lines: [head[1]] })
		} else if (point) {
			const kind = point[1] ? "ol" : "ul"
			if (now?.kind === kind)
				now.lines.push(point[2])
			else
				blocks.push({ kind, start: Number(point[1]), lines: [point[2]] })
		} else if (line.trim()) {
			if (now && open)
				now.lines.push(now.lines.pop() + "\n" + line.trim())
			else
				blocks.push({ kind: "p", lines: [line.trim()] })
		}
		open = !!line.trim() && !head
	}
	return <div className="prose">{blocks.map(({ kind: Kind, start, lines }, i) => Kind === "ul" || Kind === "ol"
		? <Kind key={i} start={start || undefined}>{lines.map((l, n) => <li key={n}>{inline(l)}</li>)}</Kind>
		: <Kind key={i}>{inline(lines[0])}</Kind>)}</div>
}
