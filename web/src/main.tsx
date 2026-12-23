import { StrictMode } from "react"
import { createRoot } from "react-dom/client"
import { App } from "./App"
import { startOffline } from "./offline"
import { data } from "./state/data"
import "./ui/fonts.css"
import "./ui/kit.css"

void data.start()
startOffline()
createRoot(document.getElementById("root")!).render(<StrictMode><App /></StrictMode>)
