import type { ThemeName } from "@@/composables/useTheme"
import type { SidebarClosed, SidebarOpened } from "@@/constants/app-key"
import type { WorkspaceMode } from "@@/types/domain"
import type { LayoutsConfig } from "@/layouts/config"
import type { TagView } from "@/pinia/stores/tags-view"
import { CacheKey } from "@@/constants/cache-key"

/** 读取当前登录令牌 */
export function getToken() {
  return localStorage.getItem(CacheKey.TOKEN)
}

/** 写入当前登录令牌 */
export function setToken(token: string) {
  localStorage.setItem(CacheKey.TOKEN, token)
}

/** 移除当前登录令牌 */
export function removeToken() {
  localStorage.removeItem(CacheKey.TOKEN)
}

/** 从 sessionStorage 读取当前标签页绑定的组织 ID，避免多标签页串扰 */
export function getCurrentOrgId(): number | null {
  const raw = sessionStorage.getItem(CacheKey.CURRENT_ORG_ID)
  if (!raw) {
    return null
  }

  const parsed = Number(raw)
  if (!Number.isInteger(parsed) || parsed <= 0) {
    sessionStorage.removeItem(CacheKey.CURRENT_ORG_ID)
    return null
  }
  return parsed
}

/** 将当前工作组织 ID 写入 sessionStorage，传入 null 时清除 */
export function setCurrentOrgId(orgId: number | null) {
  if (orgId === null || !Number.isInteger(orgId) || orgId <= 0) {
    sessionStorage.removeItem(CacheKey.CURRENT_ORG_ID)
    return
  }
  sessionStorage.setItem(CacheKey.CURRENT_ORG_ID, String(orgId))
}

/** 清除当前标签页绑定的组织 ID */
export function removeCurrentOrgId() {
  sessionStorage.removeItem(CacheKey.CURRENT_ORG_ID)
}

export const WORKSPACE_MODE_KEY = CacheKey.WORKSPACE_MODE

/** 从 sessionStorage 读取当前标签页工作空间模式（PERSONAL / ORG） */
export function getWorkspaceMode(): WorkspaceMode | null {
  const raw = sessionStorage.getItem(WORKSPACE_MODE_KEY)
  if (!raw) {
    return null
  }

  const normalized = raw.trim().toUpperCase()
  if (normalized !== "PERSONAL" && normalized !== "ORG") {
    sessionStorage.removeItem(WORKSPACE_MODE_KEY)
    return null
  }
  return normalized
}

/** 将当前标签页工作空间模式写入 sessionStorage */
export function setWorkspaceMode(mode: WorkspaceMode) {
  sessionStorage.setItem(WORKSPACE_MODE_KEY, mode)
}

/** 清除当前标签页工作空间模式 */
export function removeWorkspaceMode() {
  sessionStorage.removeItem(WORKSPACE_MODE_KEY)
}

/** 读取运行时自定义后端 API 基础地址 */
export function getApiBaseUrl() {
  const custom = localStorage.getItem(CacheKey.API_BASE_URL)
  if (custom && custom.trim().length > 0) {
    return custom.trim()
  }
  return import.meta.env.VITE_BASE_URL || "/api"
}

/** 保存运行时后端 API 基础地址 */
export function setApiBaseUrl(url: string) {
  const trimmed = url.trim().replace(/\/+$/, "")
  if (trimmed.length === 0) {
    localStorage.removeItem(CacheKey.API_BASE_URL)
    return
  }
  localStorage.setItem(CacheKey.API_BASE_URL, trimmed)
}

/** 恢复默认后端 API 基础地址 */
export function resetApiBaseUrl() {
  localStorage.removeItem(CacheKey.API_BASE_URL)
}

/** 读取系统布局配置 */
export function getLayoutsConfig() {
  const json = localStorage.getItem(CacheKey.CONFIG_LAYOUT)
  if (!json) {
    return null
  }
  return JSON.parse(json) as LayoutsConfig
}

/** 写入系统布局配置 */
export function setLayoutsConfig(settings: LayoutsConfig) {
  localStorage.setItem(CacheKey.CONFIG_LAYOUT, JSON.stringify(settings))
}

/** 移除系统布局配置 */
export function removeLayoutsConfig() {
  localStorage.removeItem(CacheKey.CONFIG_LAYOUT)
}

/** 读取侧边栏展开状态 */
export function getSidebarStatus() {
  return localStorage.getItem(CacheKey.SIDEBAR_STATUS)
}

/** 写入侧边栏展开状态 */
export function setSidebarStatus(sidebarStatus: SidebarOpened | SidebarClosed) {
  localStorage.setItem(CacheKey.SIDEBAR_STATUS, sidebarStatus)
}

/** 读取当前主题名称 */
export function getActiveThemeName() {
  return localStorage.getItem(CacheKey.ACTIVE_THEME_NAME) as ThemeName | null
}

/** 写入当前主题名称 */
export function setActiveThemeName(themeName: ThemeName) {
  localStorage.setItem(CacheKey.ACTIVE_THEME_NAME, themeName)
}

/** 读取已访问标签页列表 */
export function getVisitedViews() {
  const json = localStorage.getItem(CacheKey.VISITED_VIEWS)
  return JSON.parse(json ?? "[]") as TagView[]
}

/** 写入已访问标签页列表 */
export function setVisitedViews(views: TagView[]) {
  views.forEach((view) => {
    delete view.matched
    delete view.redirectedFrom
  })
  localStorage.setItem(CacheKey.VISITED_VIEWS, JSON.stringify(views))
}

/** 读取已缓存标签页名称列表 */
export function getCachedViews() {
  const json = localStorage.getItem(CacheKey.CACHED_VIEWS)
  return JSON.parse(json ?? "[]") as string[]
}

/** 写入已缓存标签页名称列表 */
export function setCachedViews(views: string[]) {
  localStorage.setItem(CacheKey.CACHED_VIEWS, JSON.stringify(views))
}
