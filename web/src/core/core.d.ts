// Built from the phone app's Java code by scripts/core.mjs. Use it through ./index.ts.
export function fileName(book: string): string
export function letters(text: string): string
export function chapters(toc: string, pageCount: number): string
export function page(words: string): number
export function drop(page: number): void
export function findMark(page: number, mark: string, pageIndex: number, pageCount: number): Int32Array
export function expectedPage(page: number, of: number, pageCount: number): number
export function findQuotes(page: number, quotes: string): Int32Array
export function afterClears(path: string, text: string, cleared: string): string
export function merge(path: string, base: string, mine: string, theirs: string): string
export function valid(path: string, text: string): boolean
export function cropSamples(pageCount: number): Int32Array
export function cropMeasure(argb: Int32Array, w: number, h: number): number
export function cropForget(): void
export function cropPlan(samples: Int32Array, dropHeaders: boolean): number
export function cropBox(plan: number, page: number, measure: number, dropHeaders: boolean): Float32Array
/** {pre, suf, pg, pc} as JSON. */
export function anchor(before: string, after: string, page: number, of: number): string
export function join(words: string): string
export function isPalm(penNear: boolean, lastSeen: number, now: number): boolean
export function penWidths(pressure: Float32Array): Float32Array
