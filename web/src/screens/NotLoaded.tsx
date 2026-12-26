// Instead of a screen that comes when it is asked for, and could not be fetched.
import { strings } from "../i18n"
import { Button } from "../ui/kit"
import { Empty, Shell } from "./Shell"

const t = strings({ title: "Not loaded", text: "This part of the app could not be fetched. Check the connection, then load the page again.", load: "Load this page again" },
	{ title: "Chưa tải được", text: "Chưa tải được phần này của ứng dụng. Hãy kiểm tra kết nối mạng rồi tải lại trang.", load: "Tải lại trang" })

export const NotLoaded = () => <Shell title={t("title")}><Empty title={t("title")}><p>{t("text")}</p><Button onClick={() => location.reload()}>{t("load")}</Button></Empty></Shell>
