// Which AI service is asked from this browser, and the key to it: a form that stands in the settings and in
// the tool that needs it.
import { useEffect, useId, useRef, useState, type InputHTMLAttributes, type ReactNode } from "react"
import { strings } from "../i18n"
import { data, useData } from "../state/data"
import { setSettings, useSettings, type Settings } from "../state/settings"
import { Button, Segments } from "../ui/kit"
import type { Kind } from "./client"
import { fromPhone, isLocal, missing } from "./choices"
import "./setup.css"

const t = strings({
	service: "AI service", claude: "Claude", openai: "OpenAI-compatible", openaiX: "OpenAI, OpenRouter, or a server on this computer such as LM Studio or Ollama.",
	key: "API key", keyLocal: "API key (a server on this computer may need none)", kept: "One is kept. Type another to replace it.", get: "Get a key", model: "Model", url: "Address",
	language: "Answers in", languageX: "the language of the book", more: "More choices", master: "Your instructions for every AI action (optional)", chars: "Characters of the book in one question",
	safe: "The key stays in this browser and goes only to the service you chose, never to your folder or to other devices.", visit: "It is forgotten when you close this tab.",
	phone: "Service, model and language are taken from your phone. The key is not shared: type it here once.",
	local: "The server has to let this page ask it. LM Studio: turn on “Enable CORS”. Ollama: set OLLAMA_ORIGINS to {here}. If the browser asks whether this page may reach apps on this device, allow it.",
	save: "Save", cancel: "Cancel", needUrl: "This app can ask only api.anthropic.com, api.openai.com, openrouter.ai and a server on this computer (http://localhost:…).", needModel: "Name the model to ask.", needKey: "This service needs an API key.", unkept: "The key could not be kept in this browser. Is there room left?",
}, {
	service: "Dịch vụ AI", claude: "Claude", openai: "Theo chuẩn OpenAI", openaiX: "OpenAI, OpenRouter, hoặc một máy chủ trên chính máy này như LM Studio hay Ollama.",
	key: "Khóa API", keyLocal: "Khóa API (máy chủ trên máy này có thể không cần)", kept: "Đã có một khóa. Nhập khóa khác để thay.", get: "Lấy khóa", model: "Mô hình", url: "Địa chỉ",
	language: "Trả lời bằng", languageX: "ngôn ngữ của sách", more: "Lựa chọn khác", master: "Lời dặn của bạn cho mọi việc AI làm (không bắt buộc)", chars: "Số ký tự của sách trong một câu hỏi",
	safe: "Khóa chỉ nằm trong trình duyệt này và chỉ được gửi tới dịch vụ bạn chọn, không bao giờ vào thư mục của bạn hay sang thiết bị khác.", visit: "Khóa sẽ bị quên khi bạn đóng thẻ này.",
	phone: "Dịch vụ, mô hình và ngôn ngữ được lấy từ điện thoại của bạn. Khóa thì không được chia sẻ: hãy nhập ở đây một lần.",
	local: "Máy chủ phải cho phép trang này hỏi nó. LM Studio: bật “Enable CORS”. Ollama: đặt OLLAMA_ORIGINS thành {here}. Nếu trình duyệt hỏi có cho trang này truy cập ứng dụng trên thiết bị không, hãy cho phép.",
	save: "Lưu", cancel: "Hủy", needUrl: "Ứng dụng này chỉ hỏi được api.anthropic.com, api.openai.com, openrouter.ai và máy chủ trên chính máy này (http://localhost:…).", needModel: "Hãy ghi tên mô hình cần hỏi.", needKey: "Dịch vụ này cần khóa API.", unkept: "Không giữ được khóa trong trình duyệt này. Có còn chỗ trống không?",
})
const GET: Record<Kind, string> = { claude: "https://platform.claude.com/settings/keys", openai: "https://platform.openai.com/api-keys" }
const TROUBLE = { url: "needUrl", model: "needModel", key: "needKey", unkept: "unkept" } as const

const Field = ({ label, hint, bad, children, ...input }: { label: string, hint?: ReactNode, bad?: string, children?: ReactNode } & InputHTMLAttributes<HTMLInputElement>) => {
	const id = useId()
	return <div className="field"><label htmlFor={id}>{label}</label><input id={id} aria-describedby={id + "x"} aria-invalid={!!bad || undefined} autoComplete="off" autoCapitalize="none" spellCheck={false} {...input} />{children}<small id={id + "x"} role={bad ? "alert" : undefined}>{bad || hint}</small></div>
}

/** onDone: what was typed is kept, and is enough to ask the service. */
export function Setup({ onDone, onCancel }: { onDone: () => void, onCancel: () => void }) {
	const s = useSettings(), { account } = useData(), [typed, setTyped] = useState<Partial<Settings>>({}), [key, setKey] = useState(""), [trouble, setTrouble] = useState<keyof typeof TROUBLE>(), [phone, setPhone] = useState(false), form = useRef<HTMLFormElement>(null), id = useId()
	const now = { ...s, ...typed }, kind = now.aiService, url = now[`${kind}Url`], model = now[`${kind}Model`], chars = now[`${kind}Chars`], kept = !!account?.keys.includes(kind)
	const set = (change: Partial<Settings>) => {
		setTrouble(undefined)
		setTyped(before => ({ ...before, ...change }))
	}
	useEffect(() => {
		let gone = false
		// what the phone uses is most likely wanted here too; looked at once, or it would write over later choices
		if (!s.aiPhone)
			data.phoneAi().then(fromPhone).then(found => {
				if (gone || !Object.keys(found).length)
					return
				setSettings({ ...found, aiPhone: true })
				setPhone(true)
			}, () => {})
		return () => void (gone = true)
	}, [])
	useEffect(() => {
		if (trouble)
			form.current?.querySelector<HTMLElement>("[aria-invalid]")?.focus()
	}, [trouble])
	async function save() {
		const lacks = missing(kind, url, model, key.trim() || (kept ? "kept" : ""))
		if (lacks)
			return setTrouble(lacks)
		try {
			if (key.trim())
				await data.setKey(kind, key.trim())
		} catch {
			return setTrouble("unkept")
		}
		setSettings({ ...typed, [`${kind}Url`]: url.trim().replace(/\/+$/, ""), [`${kind}Model`]: model.trim(), [`${kind}Chars`]: Math.max(1000, Math.floor(chars) || 0), aiPhone: true })
		onDone()
	}
	const bad = (...some: (keyof typeof TROUBLE)[]) => trouble && some.includes(trouble) ? t(TROUBLE[trouble]) : undefined
	const address = <Field label={t("url")} name="ai-url" inputMode="url" value={url} onChange={e => set({ [`${kind}Url`]: e.target.value })} bad={bad("url")} hint={isLocal(url) && t("local", { here: globalThis.location?.origin ?? "" })} />
	return <form ref={form} className="setup" onSubmit={e => {
		e.preventDefault()
		void save()
	}}>
		<Segments label={t("service")} value={kind} options={(["claude", "openai"] as const).map(value => ({ value, label: t(value) }))} onChange={aiService => {
			setKey("")
			set({ aiService })
		}} />
		{phone && <p className="quiet" role="status">{t("phone")}</p>}
		{kind === "openai" && <><p className="quiet">{t("openaiX")}</p>{address}</>}
		<Field label={t(isLocal(url) ? "keyLocal" : "key")} name="ai-key" type="password" value={key} onChange={e => {
			setTrouble(undefined)
			setKey(e.target.value)
		}} bad={bad("key", "unkept")} hint={<>{kept && t("kept") + " "}{!isLocal(url) && <a href={GET[kind]} target="_blank" rel="noreferrer">{t("get")}</a>}</>} />
		<Field label={t("model")} name="ai-model" value={model} onChange={e => set({ [`${kind}Model`]: e.target.value })} bad={bad("model")} />
		<Field label={t("language")} name="ai-language" value={now.aiLanguage} placeholder={t("languageX")} autoCapitalize="words" onChange={e => set({ aiLanguage: e.target.value })} />
		<details className="more" open={trouble === "url" || undefined}><summary>{t("more")}</summary>
			{kind === "claude" && address}
			<Field label={t("chars")} name="ai-chars" type="number" min={1000} step={1000} value={chars} onChange={e => set({ [`${kind}Chars`]: Number(e.target.value) })} />
			<div className="field"><label htmlFor={id}>{t("master")}</label><textarea id={id} rows={3} value={now.aiMaster} onChange={e => set({ aiMaster: e.target.value })} /></div>
		</details>
		<p className="quiet">{t("safe")}{account?.kept === false && " " + t("visit")}</p>
		<div className="buttons"><Button kind="solid" type="submit">{t("save")}</Button><Button onClick={onCancel}>{t("cancel")}</Button></div>
	</form>
}
