// Choices that belong to this browser. The phone keeps its own, so nothing here is sent anywhere.
import { useSyncExternalStore } from "react"

export type Lang = "en" | "vi"
export type LibrarySort = "read" | "title" | "author" | "new"
export type LibraryFilter = "folders" | "all" | "here" | "reading" | "favourites" | "epub" | "pdf"

export interface Settings {
	lang: "auto" | Lang
	/** Of the screens around the books. */
	theme: "auto" | "light" | "dark"
	sort: LibrarySort
	view: "grid" | "list"
	/** Says above the books, and at the sign-in, that what is read here can go to the folder: until the reader says no. */
	offer: boolean
	/** Reading. */
	mode: "pages" | "two" | "scroll"
	/** Text size in CSS pixels. */
	size: number
	line: number
	/** Widest text column in CSS pixels. */
	width: number
	align: "justify" | "left"
	/** A family of FONTS in engine/style, or "" for the engine's own. */
	font: string
	/** An id of PAPERS, or "": cream, and night where the screens around the books are dark. */
	paper: string
	/** Follow the book's own styles. */
	publisher: boolean
	turn: "slide" | "none"
	/** PDF: cut empty margins off; also running heads and page numbers. */
	crop: boolean
	dropHeaders: boolean
	/** PDF: colour the pages like the paper instead of leaving them as printed. */
	tint: boolean
	/** Show the passages the AI marked. */
	quotes: boolean
	/** Minutes to read a day, 0 for no goal; -1: what the phone has. */
	goal: number
	/** Marking: the last colour of each tool; for words `markCol`, for lines under or through them `lineCol`. */
	markCol: string
	lineCol: string
	penCol: string
	/** 0 thin, 1 usual, 2 thick as on the phone. */
	penWidth: number
	/** A finger turns and scrolls and never draws. */
	fingers: boolean
	/** The button on the side of the pen swaps pen and highlighter while it is held. */
	penButton: boolean
	/** Asking an AI from here, by the phone's names. The key is not here: see AppData.setKey. */
	aiService: "claude" | "openai"
	claudeUrl: string
	claudeModel: string
	/** Characters of the book in one question. */
	claudeChars: number
	/** Anything that speaks as OpenAI's chat completions do. */
	openaiUrl: string
	openaiModel: string
	openaiChars: number
	/** The language of the answers, in words; "": that of the book. */
	aiLanguage: string
	/** The reader's own instructions, sent before every question. */
	aiMaster: string
	/** The book map takes the ideas of key passages instead of a chapter's text. */
	aiMapIdeas: boolean
	/** What the phone has was looked at once: later choices here are not written over. */
	aiPhone: boolean
	/** Long work of an AI that did not come to its end, by what it is and the book: see src/ai/long.ts. */
	runs: Record<string, unknown>
}

/** The model a new phone starts with: see vite.config.ts. */
declare const CLAUDE_MODEL: string

export const usual: Settings = {
	lang: "auto", theme: "auto", sort: "read", view: "grid", offer: true,
	mode: "two", size: 19, line: 1.5, width: 520, align: "justify", font: "Literata", paper: "", publisher: true,
	turn: "slide", crop: true, dropHeaders: true, tint: false, quotes: true, goal: -1,
	markCol: "#ffd400", lineCol: "#2ea8e5", penCol: "#1c3faa", penWidth: 1, fingers: true, penButton: true,
	aiService: "claude", claudeUrl: "https://api.anthropic.com", claudeModel: CLAUDE_MODEL, claudeChars: 600_000,
	openaiUrl: "https://api.openai.com/v1", openaiModel: "", openaiChars: 24_000, aiLanguage: "", aiMaster: "", aiMapIdeas: false, aiPhone: false, runs: {},
}
/** For the one who signs in next, when everything here is removed: what the one before told, and chose for the statistics and the AI. */
export const personal = Object.fromEntries((["offer", "goal", "aiService", "claudeUrl", "claudeModel", "claudeChars", "openaiUrl", "openaiModel", "openaiChars", "aiLanguage", "aiMaster", "aiMapIdeas", "aiPhone", "runs"] as const).map(k => [k, usual[k]])) as Partial<Settings>

/** Paper, text and link colour of a page. */
export interface Paper { id: string, paper: string, ink: string, link: string }
export const PAPERS: Paper[] = [
	{ id: "white", paper: "#FFFFFF", ink: "#1A1A1A", link: "#2E6B4F" },
	{ id: "cream", paper: "#FBFAF6", ink: "#1C211D", link: "#2E6B4F" },
	{ id: "sepia", paper: "#F4ECD8", ink: "#3B3022", link: "#7A4F06" },
	{ id: "night", paper: "#14161C", ink: "#D9D6CC", link: "#AEB9FF" },
	{ id: "grey", paper: "#33363B", ink: "#DEDCD5", link: "#B9C2FF" },
	{ id: "black", paper: "#000000", ink: "#BDBAB1", link: "#AEB9FF" },
]
export const paperOf = (s: Settings) => PAPERS.find(p => p.id === (s.paper || (themeOf(s) === "dark" ? "night" : ""))) ?? PAPERS[1]

const dark = globalThis.matchMedia?.("(prefers-color-scheme: dark)")
/** The colours of the screens around the books. */
export const themeOf = (s: Settings) => s.theme !== "auto" ? s.theme : dark?.matches ? "dark" : "light"

const KEY = "ygg.settings", hearers = new Set<() => void>()

function read(): Settings {
	try {
		const kept = JSON.parse(localStorage.getItem(KEY) ?? "{}") as Record<string, unknown>
		// only what is still known, and of the kind it should be
		const good = Object.entries(kept).filter(([k, v]) => k in usual && typeof v === typeof usual[k as keyof Settings])
		return { ...usual, ...Object.fromEntries(good) }
	} catch {
		return usual
	}
}
let now = read()

export const settings = () => now
export function setSettings(change: Partial<Settings>) {
	now = { ...now, ...change }
	// only what was chosen: the rest goes on to follow what is usual
	const chosen = Object.entries(now).filter(([k, v]) => v !== usual[k as keyof Settings])
	try {
		localStorage.setItem(KEY, JSON.stringify(Object.fromEntries(chosen)))
	} catch { /* full or refused: it holds for this visit */ }
	hearers.forEach(f => f())
}
const subscribe = (f: () => void) => {
	hearers.add(f)
	return () => void hearers.delete(f)
}
dark?.addEventListener("change", () => {
	now = { ...now } // the choices stay, what they come to is new
	hearers.forEach(f => f())
})
globalThis.addEventListener?.("storage", e => {
	if ((e as StorageEvent).key === KEY) {
		now = read()
		hearers.forEach(f => f())
	}
})
export const useSettings = () => useSyncExternalStore(subscribe, settings, settings)

/** The language of the screens. */
export const lang = (s = now): Lang => s.lang !== "auto" ? s.lang : navigator.language?.toLowerCase().startsWith("vi") ? "vi" : "en"
