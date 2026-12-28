import type {
  CurrentOrgContext,
  LoginPayload,
  MyOrgsPayload,
  UserProfile,
  WorkspaceMode
} from "@@/types/domain"
import { request } from "@/http/axios"

export interface LoginRequest {
  username: string
  password: string
}

export interface RegisterRequest {
  username: string
  password: string
  realName: string
  phone?: string
  email?: string
}

/** 用户账号密码登录（返回全局令牌与组织列表） */
export function loginApi(data: LoginRequest) {
  return request<ApiResponseData<LoginPayload>>({
    url: "/auth/login",
    method: "post",
    skipOrgHeader: true,
    data
  })
}

/** 注册通用全局平台账号（不强制锁定单一角色） */
export function registerApi(data: RegisterRequest) {
  return request<ApiResponseData<UserProfile>>({
    url: "/auth/register",
    method: "post",
    skipOrgHeader: true,
    data
  })
}

/** 查询当前登录全局用户资料 */
export function getCurrentUserApi() {
  return request<ApiResponseData<UserProfile>>({
    url: "/auth/me",
    method: "get",
    skipOrgHeader: true
  })
}

/** 上传并更新当前登录用户头像 */
export function uploadAvatarApi(file: File) {
  const formData = new FormData()
  formData.append("file", file)
  return request<ApiResponseData<UserProfile>>({
    url: "/auth/avatar",
    method: "post",
    skipOrgHeader: true,
    data: formData
  })
}

/** 查询当前用户的活跃组织与历史离职组织列表 */
export function getMyOrgsApi() {
  return request<ApiResponseData<MyOrgsPayload>>({
    url: "/auth/my-orgs",
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 更新或清空下次默认登录组织偏好 */
export function updateDefaultOrgApi(orgId: number | null) {
  return request<ApiResponseData<MyOrgsPayload>>({
    url: "/auth/default-org",
    method: "put",
    skipOrgHeader: true,
    data: {
      orgId
    }
  })
}

export interface DefaultWorkspaceUpdateRequest {
  workspaceType: WorkspaceMode
  defaultOrgId?: number | null
}

/** 更新下次默认登录工作空间偏好（PERSONAL 或 ORG） */
export function updateDefaultWorkspaceApi(payload: DefaultWorkspaceUpdateRequest) {
  return request<ApiResponseData<MyOrgsPayload>>({
    url: "/auth/default-workspace",
    method: "put",
    skipOrgHeader: true,
    data: {
      workspaceType: payload.workspaceType,
      defaultOrgId: payload.defaultOrgId
    }
  })
}

/** 查询指定组织上下文下的成员身份、角色与精确权限码集合 */
export function getCurrentContextApi(orgId?: number) {
  const headers: Record<string, string> = {}
  if (orgId && orgId > 0) {
    headers["X-Org-Id"] = String(orgId)
  }

  return request<ApiResponseData<CurrentOrgContext>>({
    url: "/auth/current-context",
    method: "get",
    headers,
    silentError: true
  })
}

/** 通知后端注销当前会话并拉黑 JWT */
export function logoutApi() {
  return request<ApiResponseData<null>>({
    url: "/auth/logout",
    method: "post",
    skipOrgHeader: true,
    silentError: true
  })
}
