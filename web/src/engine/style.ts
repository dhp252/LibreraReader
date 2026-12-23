// How a reflowing book looks: the phone app's rules (BookCSS.toCssString), with this browser's choices.
import base from "../../../app/src/main/assets/app-Yggdrasil.css?raw"

export interface BookStyle {
	/** Text size in CSS pixels. */
	size: number
	/** Line height, in text sizes: 1.4 is the phone's usual. */
	line: number
	/** Space above and below a paragraph, in text sizes. */
	gap: number
	/** First-line indent, in text sizes. */
	indent: number
	align: "justify" | "left"
	/** A family of {@link FONTS}, or "" for the engine's own serif (Charis SIL). */
	font: string
	/** Paper, text and link colour, #rrggbb. */
	paper: string
	ink: string
	link: string
	/** False: the book's own styles are left out, apart from what is bold or italic. */
	publisher: boolean
}

/** Book fonts that come with the app; files fonts/<file>-Regular|Bold|Italic|BoldItalic.ttf. */
export const FONTS: Record<string, string> = { "Literata": "Literata", "Noto Sans": "NotoSans" }

export const usualStyle: BookStyle = {
	size: 19, line: 1.5, gap: 0.2, indent: 1, align: "justify", font: "Literata",
	paper: "#FBFAF6", ink: "#1C211D", link: "#2E6B4F", publisher: true,
}

export function css(s: BookStyle): string {
	const all = "body, div, p, span", night = luminance(s.paper) < 0.4
	return base.replace(/@page\s*\{[^}]*\}/g, "")
		// the screen leaves the margins around the page; this sliver keeps slanted letters whole
		+ "@page {margin:0 0.15em !important;}"
		+ "empty-line {padding:0.1em;} svg {margin:0 !important;padding:0 !important;}"
		+ `a {color:${s.link} !important;}`
		+ (s.gap > 0 ? `div, p {margin:${s.gap}em 0;}` : "")
		+ (night ? `h1, h2, h3, h4, h5, h6, hr, li, td, th, blockquote {background-color:${s.paper} !important;color:${s.ink} !important;}` : "")
		+ `body {background-color:${s.paper};color:${s.ink};hyphens:auto;}h1, h2, h3, h4, h5, h6 {hyphens:manual;}`
		+ `${all} {font-size:medium !important;background-color:${s.paper}${night ? " !important" : ""};color:${s.ink}${night ? " !important" : ""};`
		+ `line-height:${s.line}em !important;text-indent:${s.indent}em !important;text-align:${s.align};`
		+ (s.font ? `font-family:'${s.font}' !important;` : "") + "}"
		+ (s.font ? `h1, h2, h3, h4, h5, h6, li, td, th, blockquote, em, i, b, strong, a {font-family:'${s.font}' !important;}` : "")
		+ `sub, sup {line-height:${s.line}em !important;}`
		+ "div {margin-right:0 !important;margin-left:0 !important;padding-left:0 !important;padding-right:0 !important;}"
		+ "h1, h2, h3, h4, h5, h6 {font-weight:bold;}"
		+ "abbr {text-decoration:none;font-weight:inherit;}" // the phone underlines every "Mr."
}

/** 0 black to 1 white. */
export function luminance(hex: string): number {
	const n = parseInt(hex.slice(1), 16)
	return (0.299 * (n >> 16) + 0.587 * (n >> 8 & 255) + 0.114 * (n & 255)) / 255
}
export const rgb = (hex: string) => parseInt(hex.slice(1), 16)
