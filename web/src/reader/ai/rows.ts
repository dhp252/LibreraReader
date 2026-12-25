// The rows of the AI menu on the web: their names, icons and what they open. Which there are, in which
// order and groups, and what is ready, is the phone's (src/core/tools.ts).
import { BookOpen, ChartColumn, Check, Clock, Database, Download, FileText, FlaskConical, GitBranch, Highlighter, Image, Layers, Lightbulb, Link, Map, MessageSquare, Pencil, Printer, Repeat, Route, Search, Trash2, Users, type LucideIcon } from "lucide-react"
import type { Row } from "../../core/tools"
import { strings } from "../../i18n"
import type { ToolName } from "../contract"

type Entry = Exclude<Row, `HEAD_${string}`>
export const ICONS: Record<Entry, LucideIcon> = {
	SKELETON: GitBranch, BOOK_MAP: Map, STUDY: BookOpen, WHOS_WHO: Users, MARK_BOOK: Highlighter, EXPORT_MD: Download,
	IN_SHORT: FileText, MARK_CHAPTER: Highlighter, XRAY: Layers, LENS: Lightbulb, PICTURE: Image, UPDATED: Clock, ANOTHER_WAY: MessageSquare,
	RECALL: Pencil, REVIEW_CHAPTER: Repeat, REVIEW_TODAY: Check, USE_IT: FlaskConical, EDITION: Printer,
	PATH: Route, TOPIC: Search, CONNECTIONS: Link, KEY_PASSAGE_TOOLS: Highlighter, HOW_YOU_READ: ChartColumn, STORED: Database,
	CLEAR_ALL: Trash2, CLEAR_EVERY_BOOK: Trash2,
}
/** What is not here is only on the phone for now. */
export const OPENS: Partial<Record<Row, ToolName>> = {
	SKELETON: "skeleton", BOOK_MAP: "map", STUDY: "study", WHOS_WHO: "people", MARK_BOOK: "marked", IN_SHORT: "short", MARK_CHAPTER: "passages", XRAY: "xray", LENS: "lens", PICTURE: "picture", UPDATED: "updated",
	RECALL: "recall", KEY_PASSAGE_TOOLS: "marked", STORED: "stored",
}

export const nameOf = strings<Record<Row, string>>({
	HEAD_BOOK: "This book", SKELETON: "Skeleton first", BOOK_MAP: "Book map", STUDY: "Study this book", WHOS_WHO: "Who's who", MARK_BOOK: "Mark the whole book", EXPORT_MD: "Export to Markdown",
	HEAD_CHAPTER: "This chapter", IN_SHORT: "Chapter in short", MARK_CHAPTER: "Mark key passages", XRAY: "Argument X-ray", LENS: "In your terms", PICTURE: "As a picture", UPDATED: "The book, updated", ANOTHER_WAY: "Say this page another way",
	HEAD_REMEMBER: "Remember", RECALL: "Blank-page recall", REVIEW_CHAPTER: "Review this chapter's ideas", REVIEW_TODAY: "Today's review", USE_IT: "Use it", EDITION: "Your edition",
	HEAD_EXPLORE: "Explore", PATH: "Shortest path", TOPIC: "One topic, several books", CONNECTIONS: "Connections",
	HEAD_MORE: "More", KEY_PASSAGE_TOOLS: "Key passage tools", HOW_YOU_READ: "How you read this chapter", STORED: "What is stored",
	HEAD_DANGER: "Danger zone", CLEAR_ALL: "Clear all AI results", CLEAR_EVERY_BOOK: "Clear AI results of all books",
}, {
	HEAD_BOOK: "Cuốn sách này", SKELETON: "Khung sườn trước", BOOK_MAP: "Bản đồ sách", STUDY: "Học cuốn sách này", WHOS_WHO: "Ai là ai", MARK_BOOK: "Đánh dấu cả cuốn", EXPORT_MD: "Xuất ra Markdown",
	HEAD_CHAPTER: "Chương này", IN_SHORT: "Tóm gọn chương", MARK_CHAPTER: "Đánh dấu đoạn quan trọng", XRAY: "Soi lập luận", LENS: "Theo cách hiểu của bạn", PICTURE: "Dưới dạng hình", UPDATED: "Sách, cập nhật đến nay", ANOTHER_WAY: "Nói trang này theo cách khác",
	HEAD_REMEMBER: "Ghi nhớ", RECALL: "Nhớ lại trên giấy trắng", REVIEW_CHAPTER: "Ôn các ý của chương này", REVIEW_TODAY: "Bài ôn hôm nay", USE_IT: "Đem ra dùng", EDITION: "Ấn bản của bạn",
	HEAD_EXPLORE: "Khám phá", PATH: "Đường ngắn nhất", TOPIC: "Một chủ đề, nhiều cuốn sách", CONNECTIONS: "Các mối liên hệ",
	HEAD_MORE: "Thêm", KEY_PASSAGE_TOOLS: "Công cụ cho đoạn quan trọng", HOW_YOU_READ: "Bạn đọc chương này thế nào", STORED: "Những gì đã lưu",
	HEAD_DANGER: "Vùng nguy hiểm", CLEAR_ALL: "Xóa mọi kết quả AI", CLEAR_EVERY_BOOK: "Xóa kết quả AI của mọi cuốn sách",
})

/** What a tool gives, for one that has nothing yet. */
export const aboutOf = strings({
	SKELETON: "The whole argument on one page: where the book ends up, its parts, and where you are.",
	BOOK_MAP: "The threads of the book as lines through its chapters.",
	STUDY: "Which chapters to read, to skim and to skip for your goal, with questions to answer.",
	WHOS_WHO: "The people of a story and what has happened, up to your page and not further.",
	MARK_BOOK: "The passages that matter in every chapter, coloured on the page by what they do.",
	IN_SHORT: "The chapter in one line, as a summary, as its claims, or shortened.",
	MARK_CHAPTER: "The passages of the chapter that matter, coloured on the page by what they do.",
	XRAY: "What the chapter claims, with the reasons, evidence and caveats under each claim.",
	LENS: "The ideas of the chapter in the terms of a field you know well.",
	PICTURE: "The chapter as steps, as a table or as a loop, in the book's own words.",
	UPDATED: "What has been found or doubted since the book was written.",
	RECALL: "What you remembered of a chapter, beside the ideas it holds.",
}, {
	SKELETON: "Toàn bộ lập luận trên một trang: sách đi tới đâu, gồm những phần nào và bạn đang ở đâu.",
	BOOK_MAP: "Các mạch của cuốn sách, vẽ thành những đường chạy qua từng chương.",
	STUDY: "Chương nào nên đọc, đọc lướt hay bỏ qua theo mục tiêu của bạn, kèm câu hỏi để trả lời.",
	WHOS_WHO: "Các nhân vật và những gì đã xảy ra, chỉ đến trang bạn đang đọc.",
	MARK_BOOK: "Các đoạn quan trọng của mọi chương, tô màu trên trang theo vai trò của chúng.",
	IN_SHORT: "Chương sách trong một câu, thành bản tóm tắt, thành các ý chính hoặc bản rút gọn.",
	MARK_CHAPTER: "Các đoạn quan trọng của chương, tô màu trên trang theo vai trò của chúng.",
	XRAY: "Chương này khẳng định điều gì, với lý do, dẫn chứng và lưu ý nằm dưới từng ý.",
	LENS: "Các ý của chương, nói bằng ngôn ngữ của lĩnh vực bạn rành.",
	PICTURE: "Chương sách dưới dạng các bước, bảng hoặc vòng lặp, bằng chính lời của sách.",
	UPDATED: "Những gì đã được tìm ra hoặc bị nghi ngờ kể từ khi sách ra đời.",
	RECALL: "Những gì bạn nhớ được của một chương, đặt cạnh các ý của chương đó.",
})
