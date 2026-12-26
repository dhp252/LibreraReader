// Reads the logs and counts, away from the screens. Answers come in the order of the questions.
import * as ops from "./report"

export type Ops = typeof ops

onmessage = ({ data: { id, op, ask } }: MessageEvent<{ id: number, op: keyof Ops, ask: never }>) => {
	try {
		postMessage({ id, result: ops[op](ask) })
	} catch (e) {
		postMessage({ id, error: String(e) })
	}
}
