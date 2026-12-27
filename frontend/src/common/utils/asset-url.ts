import { getApiBaseUrl } from "@@/utils/local-storage"

/** 将后端返回的公开图片路径（/api/assets/public/...）解析为当前运行环境下可直接加载的 URL */
export function resolvePublicAssetUrl(rawUrl?: string | null): string {
  if (!rawUrl) {
    return ""
  }
  const trimmed = rawUrl.trim()
  if (!trimmed) {
    return ""
  }
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith("data:") || trimmed.startsWith("blob:")) {
    return trimmed
  }

  const baseUrl = getApiBaseUrl().replace(/\/+$/, "")
  if (trimmed.startsWith("/api/")) {
    return `${baseUrl}${trimmed.slice(4)}`
  }
  if (trimmed.startsWith("/")) {
    return `${baseUrl}${trimmed}`
  }
  return `${baseUrl}/${trimmed}`
}
