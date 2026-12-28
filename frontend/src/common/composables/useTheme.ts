import { setCssVar } from "@@/utils/css"
import { getActiveThemeName, setActiveThemeName } from "@@/utils/local-storage"

const DEFAULT_THEME_NAME = "normal"

type DefaultThemeName = typeof DEFAULT_THEME_NAME

/** 注册的主题名称（仅保留完善打磨的浅色与深色双模式） */
export type ThemeName = DefaultThemeName | "dark"

interface ThemeList {
  title: string
  name: ThemeName
}

/** 可切换主题列表 */
const themeList: ThemeList[] = [
  {
    title: "浅色",
    name: DEFAULT_THEME_NAME
  },
  {
    title: "深色",
    name: "dark"
  }
]

/** 读取并校验持久化主题名，若为已淘汰主题（如 dark-blue）则平滑回退浅色 */
function resolveInitialThemeName(): ThemeName {
  const stored = getActiveThemeName()
  if (stored === "dark") {
    return "dark"
  }

  return DEFAULT_THEME_NAME
}

/** 正在应用的主题名称 */
const activeThemeName = ref<ThemeName>(resolveInitialThemeName())

/** 切换浅色/深色主题并触发圆形视图过渡 */
function setTheme({ clientX, clientY }: MouseEvent, value: ThemeName) {
  const maxRadius = Math.hypot(
    Math.max(clientX, window.innerWidth - clientX),
    Math.max(clientY, window.innerHeight - clientY)
  )
  setCssVar("--v3-theme-x", `${clientX}px`)
  setCssVar("--v3-theme-y", `${clientY}px`)
  setCssVar("--v3-theme-r", `${maxRadius}px`)

  const handler = () => {
    activeThemeName.value = value
  }
  document.startViewTransition ? document.startViewTransition(handler) : handler()
}

/** 在 html 根元素上挂载当前主题 class */
function addHtmlClass(value: ThemeName) {
  document.documentElement.classList.add(value)
}

/** 移除 html 根元素上的其他主题及遗留 dark-blue class */
function removeHtmlClass(value: ThemeName) {
  const removable = themeList.map(item => item.name).filter(name => name !== value)
  document.documentElement.classList.remove(...removable, "dark-blue")
}

/** 初始化主题响应式绑定 */
function initTheme() {
  watchEffect(() => {
    const value = activeThemeName.value
    removeHtmlClass(value)
    addHtmlClass(value)
    setActiveThemeName(value)
  })
}

/** 主题 Composable */
export function useTheme() {
  return {
    themeList,
    activeThemeName,
    initTheme,
    setTheme
  }
}
