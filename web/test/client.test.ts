import { afterEach, beforeEach, expect, test, vi } from "vitest"
import { Engine } from "../src/engine/client"

/** Answers what it is asked, until it is asked for the book it never finishes. */
class Thread {
	static all: Thread[] = []
	static loads = true
	onmessage?: (e: { data: unknown }) => void
	asked: string[] = []
	gone = false
	stuck = false
	constructor() {
		Thread.all.push(this)
		if (Thread.loads)
			queueMicrotask(() => this.say({ progress: 1 }))
	}
	say = (data: unknown) => this.gone || this.onmessage?.({ data })
	postMessage({ id, op, ask }: { id: number, op: string, ask?: { name: string } }) {
		this.asked.push(op)
		this.stuck ||= ask?.name === "endless.epub"
		if (!this.stuck)
			queueMicrotask(() => this.say({ id, result: ask?.name ?? op }))
	}
	terminate = () => void (this.gone = true)
}
beforeEach(() => {
	vi.useFakeTimers()
	vi.stubGlobal("Worker", Thread)
	Thread.all = []
	Thread.loads = true
})
afterEach(() => {
	vi.useRealTimers()
	vi.unstubAllGlobals()
})
const file = new Blob([])
const seen = (p: Promise<unknown>) => p.then(String, e => "no: " + e.message)

test("a book that is never finished does not hold up the next one", async () => {
	const engine = new Engine(), first = seen(engine.open({ file, name: "endless.epub" })), left = seen(engine.close()), next = seen(engine.open({ file, name: "sound.epub" }))
	await vi.advanceTimersByTimeAsync(3000)
	expect(await Promise.all([first, left, next])).toEqual(["no: closed", "no: closed", "sound.epub"])
	expect(Thread.all.map(t => [t.gone, t.asked])).toEqual([[true, ["open", "close", "open"]], [false, ["open"]]])
	await vi.advanceTimersByTimeAsync(60_000)
	expect(await seen(engine.close())).toBe("close")
	expect(Thread.all.length).toBe(2)
})

test("a book that is finished keeps the engine, and so does one left while the engine loads", async () => {
	const engine = new Engine()
	expect(await Promise.all([engine.open({ file, name: "a.epub" }), engine.place(3), engine.close()].map(seen))).toEqual(["a.epub", "place", "close"])
	await vi.advanceTimersByTimeAsync(60_000)
	expect(Thread.all.map(t => t.gone)).toEqual([false])
	Thread.loads = false
	const slow = new Engine()
	void seen(slow.open({ file, name: "endless.epub" }))
	void seen(slow.close())
	await vi.advanceTimersByTimeAsync(60_000)
	expect(Thread.all.at(-1)!.gone).toBe(false)
	Thread.all.at(-1)!.say({ progress: 1 })
	await vi.advanceTimersByTimeAsync(3000)
	expect(Thread.all.at(-1)!.gone).toBe(true)
})
