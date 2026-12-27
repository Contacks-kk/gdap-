import type { AxiosInstance, AxiosRequestConfig } from "axios"
import { getApiBaseUrl, getCurrentOrgId, getToken } from "@@/utils/local-storage"
import axios from "axios"
import { get } from "lodash-es"
import { useUserStore } from "@/pinia/stores/user"

/** 扩展请求配置，支持静默错误提示与跳过 X-Org-Id 请求头 */
export interface RequestOptions extends AxiosRequestConfig {
  silentError?: boolean
  skipOrgHeader?: boolean
}

let isHandlingOrgRevoked = false

/** 判断后端业务状态码是否成功 */
function isSuccessCode(code: number | string | undefined) {
  return code === 0 || code === 200 || code === "0" || code === "200"
}

/** 将 HTTP 状态码映射为可读错误文案 */
function resolveHttpErrorMessage(status: number | undefined, serverMessage: string | undefined, fallback: string) {
  if (serverMessage && serverMessage.trim().length > 0) {
    return serverMessage
  }
  switch (status) {
    case 400:
      return "请求参数错误"
    case 401:
      return "登录状态已过期，请重新登录"
    case 403:
      return "当前角色无权访问该资源"
    case 404:
      return "请求接口不存在，请检查后端服务或 API 地址配置"
    case 408:
      return "请求超时，请稍后重试"
    case 500:
      return "后端服务内部错误"
    case 502:
      return "后端网关错误或服务未启动"
    case 503:
      return "后端服务暂不可用"
    case 504:
      return "后端响应超时"
    default:
      return fallback || "网络请求失败，请确认后端服务已启动"
  }
}

/** 处理 4031 ORG_ACCESS_REVOKED：提示并清理失效组织上下文后跳转至选组织页 */
async function triggerOrgAccessRevoked(message?: string) {
  if (isHandlingOrgRevoked) {
    return
  }

  isHandlingOrgRevoked = true
  try {
    ElMessage.warning(message || "您在该组织的访问权限已被撤销或停用，请重新选择组织")

    // 刷新组织列表并重置当前标签页的组织上下文
    await useUserStore().handleOrgAccessRevoked()
  } finally {
    setTimeout(() => {
      isHandlingOrgRevoked = false
    }, 1000)
  }
}

/** 尝试解析错误 Blob 中的后端 Result JSON 提示 */
async function extractBlobErrorPayload(blob: Blob): Promise<{ code?: number | string; message?: string } | null> {
  try {
    const text = await blob.text()
    const parsed = JSON.parse(text) as { code?: number | string; message?: string }
    if (parsed && typeof parsed === "object") {
      return parsed
    }
    return null
  } catch {
    return null
  }
}

/** 创建带统一拦截器的 Axios 实例 */
function createInstance() {
  const instance = axios.create()

  // 请求前置拦截器：透传配置
  instance.interceptors.request.use(
    config => config,
    error => Promise.reject(error)
  )

  // 响应拦截器：统一解包二进制流与标准 API 响应结构
  instance.interceptors.response.use(
    async (response) => {
      const apiData = response.data
      const responseType = response.config.responseType
      const reqConfig = response.config as RequestOptions

      // 兼容后端对二进制下载接口抛出 BusinessException 返回 HTTP 200 JSON 的情况
      if (responseType === "blob" || responseType === "arraybuffer") {
        if (apiData instanceof Blob && apiData.type.includes("application/json")) {
          const payload = await extractBlobErrorPayload(apiData)
          const message = payload?.message || "文件下载失败"
          if (Number(payload?.code) === 4031) {
            await triggerOrgAccessRevoked(message)
            return Promise.reject(new Error(message))
          }
          if (!reqConfig.silentError) {
            ElMessage.error(message)
          }
          return Promise.reject(new Error(message))
        }
        return apiData
      }

      if (apiData === null || apiData === undefined || typeof apiData !== "object") {
        return apiData
      }

      const code = apiData.code
      if (code === undefined) {
        return apiData
      }

      if (isSuccessCode(code)) {
        return apiData
      }

      // 区分已登录态令牌失效与登录页凭证校验失败
      if (code === 401) {
        const message = apiData.message || "未授权或登录状态已过期"
        if (!reqConfig.silentError) {
          ElMessage.error(message)
        }
        if (getToken()) {
          useUserStore().logout()
        }
        return Promise.reject(new Error(message))
      }

      // 处理 4031：组织访问权限被撤销或成员已离职/停用
      if (code === 4031 || code === "4031") {
        const message = apiData.message || "您在该组织的访问权限已失效，请重新选择组织"
        await triggerOrgAccessRevoked(message)
        return Promise.reject(new Error(message))
      }

      // 处理 4032：当前组织角色缺少对应 RBAC 权限码
      if (code === 4032 || code === "4032") {
        const message = apiData.message || "当前组织角色缺少执行该操作所需的权限"
        if (!reqConfig.silentError) {
          ElMessage.error(message)
        }
        return Promise.reject(new Error(message))
      }

      if (!reqConfig.silentError) {
        ElMessage.error(apiData.message || "业务请求失败")
      }
      return Promise.reject(new Error(apiData.message || "业务请求失败"))
    },
    async (error) => {
      const status = get(error, "response.status") as number | undefined
      const responseData = get(error, "response.data") as unknown
      let serverCode = get(error, "response.data.code") as number | string | undefined
      let serverMessage = get(error, "response.data.message") as string | undefined
      const reqConfig = (error.config || {}) as RequestOptions

      // 二进制请求报错时从 Blob 中提取 JSON 错误码与信息
      if (!serverMessage && responseData instanceof Blob && responseData.type.includes("application/json")) {
        const payload = await extractBlobErrorPayload(responseData)
        serverCode = payload?.code
        serverMessage = payload?.message
      }

      if (status === 401 && getToken()) {
        useUserStore().logout()
      }

      // HTTP 层返回 4031 时同样触发组织访问回收流程
      if (Number(serverCode) === 4031) {
        await triggerOrgAccessRevoked(serverMessage)
        return Promise.reject(error)
      }

      // HTTP 层返回 4032 时友好提示权限不足
      if (Number(serverCode) === 4032) {
        const message = serverMessage || "当前组织角色缺少执行该操作所需的权限"
        error.message = message
        if (!reqConfig.silentError) {
          ElMessage.error(message)
        }
        return Promise.reject(error)
      }

      const finalMessage = resolveHttpErrorMessage(status, serverMessage, error.message)
      error.message = finalMessage

      if (!reqConfig.silentError) {
        ElMessage.error(finalMessage)
      }
      return Promise.reject(error)
    }
  )

  return instance
}

/** 构造带动态 API Base URL、Bearer Token 与 sessionStorage X-Org-Id 的请求函数 */
function createRequest(instance: AxiosInstance) {
  return <T>(config: RequestOptions): Promise<T> => {
    const token = getToken()
    const currentOrgId = getCurrentOrgId()
    const isFormData = typeof FormData !== "undefined" && config.data instanceof FormData

    // 构造基础请求头，上传 FormData 时交由浏览器自动设置 boundary
    const baseHeaders: Record<string, string> = {}
    if (token) {
      baseHeaders.Authorization = `Bearer ${token}`
    }

    // 多组织隔离：仅在显式存在且未被 skipOrgHeader 跳过的组织上下文中注入 X-Org-Id
    if (!config.skipOrgHeader && currentOrgId !== null) {
      baseHeaders["X-Org-Id"] = String(currentOrgId)
    }

    if (!isFormData) {
      baseHeaders["Content-Type"] = "application/json"
    }

    const mergedConfig: RequestOptions = {
      baseURL: getApiBaseUrl(),
      timeout: 15000,
      withCredentials: false,
      ...config,
      headers: {
        ...baseHeaders,
        ...(config.headers as Record<string, string> | undefined)
      }
    }

    return instance(mergedConfig) as Promise<T>
  }
}

const instance = createInstance()

/** 平台统一 HTTP 请求方法 */
export const request = createRequest(instance)
