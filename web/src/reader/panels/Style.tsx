// How the book looks in this browser. Every change shows on the page at once.
import type { PanelProps } from "."
import { FONTS } from "../../engine/style"
import { locale, strings } from "../../i18n"
import { paperOf, PAPERS, setSettings, settings, usual, useSettings } from "../../state/settings"
import { Button, Panel, Segments, Stepper, Switch, toast } from "../../ui/kit"
import { isDark, TWO } from "../pages"

const t = strings({
	title: "Reading style", layout: "Layout", pages: "Pages", two: "Two pages", scroll: "Scroll",
	size: "Text size", line: "Line spacing", width: "Page width", beside: "The page is narrower while this panel is open.", font: "Font", align: "Alignment", justify: "Justified", left: "Left",
	publisher: "The book's own styles", bare: "When off, only bold and italic stay",
	paper: "Paper and text", white: "White", cream: "Cream", sepia: "Sepia", night: "Night", grey: "Grey", black: "Black",
	turn: "Page turn", slide: "Slide", none: "None",
	crop: "Cut off empty margins", headers: "Leave out page numbers and headers", same: "Only where they stand at the same height", tint: "Colour the pages like the paper",
	own: "These settings are for this browser. Your phone keeps its own.", usual: "Default settings", reset: "The default settings are back.", undo: "Undo",
}, {
	title: "Kiểu đọc", layout: "Bố cục", pages: "Một trang", two: "Hai trang", scroll: "Cuộn",
	size: "Cỡ chữ", line: "Giãn dòng", width: "Độ rộng trang", beside: "Trang hẹp hơn khi bảng này đang mở.", font: "Phông chữ", align: "Căn lề", justify: "Đều hai bên", left: "Trái",
	publisher: "Kiểu riêng của sách", bare: "Khi tắt, chỉ giữ chữ đậm và nghiêng",
	paper: "Giấy và chữ", white: "Trắng", cream: "Kem", sepia: "Nâu", night: "Đêm", grey: "Xám", black: "Đen",
	turn: "Lật trang", slide: "Trượt", none: "Không",
	crop: "Cắt lề trống", headers: "Bỏ số trang và tiêu đề đầu trang", same: "Chỉ khi chúng luôn nằm ở cùng độ cao", tint: "Tô trang theo màu giấy",
	own: "Cài đặt này chỉ dành cho trình duyệt này. Điện thoại có cài đặt riêng.", usual: "Về mặc định", reset: "Đã về cài đặt mặc định.", undo: "Hoàn tác",
})

/** Puts back what this panel sets; the language, the library and the marking tools stay as they are. */
export function reset() {
	const before = settings(), { lang, theme, sort, view, markCol, lineCol, penCol, penWidth, fingers, penButton, ...reading } = usual
	setSettings(reading)
	toast(t("reset"), { label: t("undo"), run: () => setSettings(before) })
}

const options = <T extends Parameters<typeof t>[0]>(...values: T[]) => values.map(value => ({ value, label: t(value) }))

export function Style({ r, onClose }: PanelProps) {
	const s = useSettings(), two = innerWidth >= TWO
	return <Panel title={t("title")} onClose={onClose}>
		<section className="style">
			<h3 className="label">{t("layout")}</h3>
			<Segments label={t("layout")} value={s.mode === "two" && !two ? "pages" : s.mode} options={two ? options("pages", "two", "scroll") : options("pages", "scroll")} onChange={mode => setSettings({ mode })} />
		</section>
		{r.opened.flow ? <section className="style">
			<Stepper label={t("size")} value={s.size} min={10} max={48} step={1} onChange={size => setSettings({ size })} />
			<Stepper label={t("line")} value={s.line} show={s.line.toLocaleString(locale(), { minimumFractionDigits: 1 })} min={1} max={2.4} step={0.1} onChange={line => setSettings({ line })} />
			{innerWidth >= 600 && <Stepper label={t("width")} value={s.width} min={320} max={960} step={20} onChange={width => setSettings({ width })} />}
			{innerWidth > 760 && s.width > r.room && <p className="quiet">{t("beside")}</p>}
			<label className="row"><span>{t("font")}</span><select className="btn" value={s.font} onChange={e => setSettings({ font: e.target.value })}>
				{Object.keys(FONTS).map(f => <option key={f}>{f}</option>)}
				<option value="">Charis SIL</option>
			</select></label>
			<div className="row"><span>{t("align")}</span><Segments label={t("align")} value={s.align} options={options("justify", "left")} onChange={align => setSettings({ align })} /></div>
			<Switch label={t("publisher")} hint={t("bare")} checked={s.publisher} onChange={publisher => setSettings({ publisher })} />
		</section> : <section className="style">
			<Switch label={t("crop")} checked={s.crop} onChange={crop => setSettings({ crop })} />
			{s.crop && <Switch label={t("headers")} hint={t("same")} checked={s.dropHeaders} onChange={dropHeaders => setSettings({ dropHeaders })} />}
			{!isDark(s) && <Switch label={t("tint")} checked={s.tint} onChange={tint => setSettings({ tint })} />}
		</section>}
		<fieldset className="style papers">
			<legend className="label">{t("paper")}</legend>
			{PAPERS.map(p => <label key={p.id}>
				<input type="radio" name="paper" className="sr" checked={paperOf(s).id === p.id} onChange={() => setSettings({ paper: p.id })} />
				<span aria-hidden style={{ backgroundColor: p.paper, color: p.ink }}>Aa</span>
				<small>{t(p.id as "white")}</small>
			</label>)}
		</fieldset>
		{s.mode !== "scroll" && <section className="style">
			<h3 className="label">{t("turn")}</h3>
			<Segments label={t("turn")} value={s.turn} options={options("slide", "none")} onChange={turn => setSettings({ turn })} />
		</section>}
		<p className="quiet">{t("own")}</p>
		<Button onClick={reset}>{t("usual")}</Button>
	</Panel>
}
