// The one data object of the app, and its hook.
import { useSyncExternalStore } from "react"
import { createData } from "../sync"
import type { AppData } from "./contract"

export const data: AppData = createData()
export const useData = () => useSyncExternalStore(data.subscribe, data.get, data.get)
