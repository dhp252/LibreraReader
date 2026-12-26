// Built from the phone app's Java code by scripts/core.mjs. Use it through ./tools.ts.
// JSON goes in and out as text; "" is nothing.
export function menu(ai: string, assist: string, study: string, map: boolean, chapter: string): string
export function stored(ai: string, assist: string, chapters: string): string
export function skeleton(toc: string, pages: number, item: string, study: string, page: number, wpm: number): string
export function study(study: string, wpm: number): string
export function map(map: string, study: string, title: string, chapter: string, page: number, whole: string): string
export function cast(toc: string, pages: number, page: number, item: string): string
export function timeline(toc: string, pages: number, page: number, item: string): string
export function zoom(item: string): string
export function xray(ai: string, chapter: string, item: string): string
export function lens(item: string): string
export function pictures(item: string): string
export function simulate(item: string, values: string, points: number): string
export function updated(item: string): string
export function recall(item: string): string
export function markdown(book: string, ai: string, skeleton: string, study: string, map: string): string
// To ask an AI: use them through ./asking.ts.
export function read(pages: number, fixed: boolean): number
export function page(text: number, page: number, words: string, boxes: Float32Array, lines: Int32Array): void
export function body(text: number, page: number): string
export function forget(text: number): void
export function ask(tool: string, input: string, answers: string): string
export function visible(soFar: string): string
export function studied(study: string, toc: string, pages: number): string
export function marks(ai: string, chapters: string, since: number): string
export function mapped(map: string, chapters: string): string
export function unread(pages: number, item: string, page: number, of: number, since: number): string
