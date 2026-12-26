// Built from the phone app's Java code by scripts/core.mjs. Use it through ../stats/report.ts.
// JSON goes in and out as text; "" is nothing. Days are counted from 1 January 1970, in the reader's local time.
export function start(cleared: number): void
export function feed(device: string, lines: string): number
export function report(period: string, device: string, today: number, now: number, tz: number, goal: number, library: string): string
export function book(key: string, today: number): string
export function calendar(day: number): Int32Array
