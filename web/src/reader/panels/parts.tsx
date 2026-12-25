// What several panels need.
import { engine } from "../../engine/client"
import { number, strings } from "../../i18n"
import type { Chapter, Passage } from "../../types"

const t = strings({
	page: "p. {at}", front: "Before the first chapter", pages: "Pages {from} to {to}",
}, {
	page: "tr. {at}", front: "Trước chương đầu", pages: "Trang {from} đến {to}",
})

/** "p. 212": pages count from 0 inside and from 1 on screen. */
export const pageNo = (page: number) => t("page", { at: number(page + 1) })

/** A chapter without a title is what comes before the first one, or a part of a book without contents. */
export const chapterTitle = (c: Chapter) => c.title || (c.key === "@front" ? t("front") : t("pages", { from: number(c.from + 1), to: number(c.to) }))

/** After a jump: on a narrow screen the panel lies over the page it led to, so it closes. */
export function closeSheet(onClose: () => void) {
	if (matchMedia("(max-width: 760px)").matches)
		onClose()
}

/** Looks through the pages for a passage by the rule that colours it there. The page the phone noted only holds for fixed pages. */
export async function pageOf({ text, page: noted = -1 }: Pick<Passage, "text" | "page">, from: number, pages: number, flow: boolean, wanted: () => boolean) {
	const has = async (page: number) => (await engine.overlay({ page, quotes: [text] })).quotes.length > 0
	if (!flow && noted >= 0 && noted < pages && await has(noted))
		return noted
	// its chapter first; it can also stand on the page where the next one begins, or in one of several short chapters
	for (let i = 0; i < pages && wanted(); i++)
		if (await has((from + i) % pages))
			return (from + i) % pages
	return -1
}
