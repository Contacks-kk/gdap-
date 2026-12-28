import type { LoginRequest } from "@@/apis/auth"
import type {
  CurrentOrgContext,
  MemberStatus,
  OrgSummaryItem,
  UserProfile,
  WorkspaceMode
} from "@@/types/domain"
import {
  getCurrentContextApi,
  getCurrentUserApi,
  getMyOrgsApi,
  loginApi,
  logoutApi,
  updateDefaultOrgApi,
  updateDefaultWorkspaceApi
} from "@@/apis/auth"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import {
  setCurrentOrgId as _setCurrentOrgId,
  setToken as _setToken,
  setWorkspaceMode as _setWorkspaceMode,
  getCurrentOrgId,
  getToken,
  getWorkspaceMode,
  removeCurrentOrgId,
  removeToken,
  removeWorkspaceMode
} from "@@/utils/local-storage"
import { pinia } from "@/pinia"
import { resetRouter, router } from "@/router"
import { routerConfig } from "@/router/config"
import { usePermissionStore } from "./permission"
import { useTagsViewStore } from "./tags-view"

/** 根据当前组织权限与上下文计算默认首页路径 */
export function resolveHomePath(permissions: string[], roleCodes: string[], hasActiveOrg: boolean): string {
  if (!hasActiveOrg) {
    return "/personal/contracts"
  }

  if (permissions.includes("dashboard:view")) {
    return "/dashboard"
  }

  if (roleCodes.includes("EMPLOYEE")) {
    return "/contracts"
  }

  if (permissions.includes("contract:view_all") || permissions.includes("contract:launch")) {
    return "/contracts"
  }

  if (permissions.includes("template:view") || permissions.includes("template:draft")) {
    return "/contracts"
  }

  if (permissions.includes("evidence:view")) {
    return "/evidences"
  }

  if (permissions.includes("audit:view")) {
    return "/audit-logs"
  }

  return "/contracts"
}

export const useUserStore = defineStore("user", () => {
  const token = ref<string>(getToken() || "")
  const profile = ref<UserProfile | null>(null)
  const username = ref<string>("")
  const realName = ref<string>("")

  const activeOrgs = ref<OrgSummaryItem[]>([])
  const historicalOrgs = ref<OrgSummaryItem[]>([])
  const defaultOrgId = ref<number | null>(null)
  const defaultWorkspaceType = ref<WorkspaceMode>("ORG")
  const resolvedOrgId = ref<number | null>(null)
  const resolvedWorkspaceType = ref<WorkspaceMode | null>(null)

  const workspaceMode = ref<WorkspaceMode>(getWorkspaceMode() || (getCurrentOrgId() ? "ORG" : "PERSONAL"))
  const currentOrgId = ref<number | null>(getCurrentOrgId())
  const currentOrgName = ref<string>("")
  const orgEnabled = ref<boolean>(true)
  const memberId = ref<number | null>(null)
  const deptId = ref<number | null>(null)
  const memberStatus = ref<MemberStatus | string>("")
  const roleCodes = ref<string[]>([])
  const roleNames = ref<string[]>([])
  const permissions = ref<string[]>([])

  const isGotUserInfo = ref<boolean>(false)
  const isOrgsLoaded = ref<boolean>(false)
  const isContextLoaded = ref<boolean>(false)

  const tagsViewStore = useTagsViewStore()
  const permissionStore = usePermissionStore()

  /** 持久化并更新当前登录令牌 */
  const setToken = (value: string) => {
    _setToken(value)
    token.value = value
  }

  /** 持久化并更新当前标签页工作空间模式 */
  const applyWorkspaceMode = (mode: WorkspaceMode) => {
    _setWorkspaceMode(mode)
    workspaceMode.value = mode
  }

  /** 清空内存与 sessionStorage 中的当前组织上下文 */
  const clearOrgContext = () => {
    removeCurrentOrgId()
    currentOrgId.value = null
    currentOrgName.value = ""
    orgEnabled.value = true
    memberId.value = null
    deptId.value = null
    memberStatus.value = ""
    roleCodes.value = []
    roleNames.value = []
    permissions.value = []
    isContextLoaded.value = false
  }

  /** 应用全局用户资料 */
  const applyUserProfile = (data: UserProfile) => {
    profile.value = data
    username.value = data.username
    realName.value = data.realName || data.username
    if (data.defaultOrgId !== undefined) {
      defaultOrgId.value = data.defaultOrgId ?? null
    }
    if (data.defaultWorkspaceType) {
      defaultWorkspaceType.value = data.defaultWorkspaceType
    }
    isGotUserInfo.value = true
  }

  /** 应用后端返回的当前组织上下文 */
  const applyOrgContext = (ctx: CurrentOrgContext) => {
    _setCurrentOrgId(ctx.orgId)
    currentOrgId.value = ctx.orgId
    currentOrgName.value = ctx.orgName || ""
    orgEnabled.value = ctx.orgEnabled !== false
    memberId.value = ctx.memberId ?? null
    deptId.value = ctx.deptId ?? null
    memberStatus.value = ctx.memberStatus || ""
    roleCodes.value = Array.isArray(ctx.roleCodes) ? ctx.roleCodes : []
    roleNames.value = Array.isArray(ctx.roleNames) ? ctx.roleNames : []
    permissions.value = Array.isArray(ctx.permissions) ? ctx.permissions : []
    isContextLoaded.value = true
  }

  /** 依据当前组织上下文重新计算并挂载动态路由 */
  const rebuildRoutes = () => {
    const hasOrg = currentOrgId.value !== null
    resetRouter()

    if (routerConfig.dynamic) {
      permissionStore.setRoutes({
        roles: roleCodes.value,
        permissions: permissions.value,
        hasActiveOrg: hasOrg
      })
    } else {
      permissionStore.setAllRoutes()
    }

    permissionStore.addRoutes.forEach((route) => {
      router.addRoute(route)
    })
  }

  /** 清空 TagsView 以防止跨组织页签与 keepAlive 缓存串扰 */
  const resetTagsView = () => {
    tagsViewStore.delAllVisitedViews()
    tagsViewStore.delAllCachedViews()
  }

  /** 提交账号密码登录并缓存组织清单 */
  const login = async (payload: LoginRequest) => {
    const res = await loginApi(payload)
    const data = res.data
    if (!data?.accessToken) {
      throw new Error("登录响应缺少有效 accessToken")
    }

    // 重置旧标签页组织上下文与工作空间模式后再写入新会话
    clearOrgContext()
    removeWorkspaceMode()
    setToken(data.accessToken)

    if (data.user) {
      applyUserProfile(data.user)
    }

    activeOrgs.value = Array.isArray(data.activeOrgs) ? data.activeOrgs : []
    historicalOrgs.value = Array.isArray(data.historicalOrgs) ? data.historicalOrgs : []
    defaultOrgId.value = data.defaultOrgId ?? data.user?.defaultOrgId ?? null
    defaultWorkspaceType.value = data.defaultWorkspaceType || data.user?.defaultWorkspaceType || "ORG"
    resolvedOrgId.value = data.resolvedOrgId ?? null
    resolvedWorkspaceType.value = data.resolvedWorkspaceType ?? null
    isOrgsLoaded.value = true

    return data
  }

  /** 向后端查询当前全局用户资料 */
  const getInfo = async () => {
    const { data } = await getCurrentUserApi()
    applyUserProfile(data)
    return data
  }

  /** 向后端刷新活跃组织与历史组织列表 */
  const fetchMyOrgs = async () => {
    const res = await getMyOrgsApi()
    const data = res.data
    activeOrgs.value = Array.isArray(data?.activeOrgs) ? data.activeOrgs : []
    historicalOrgs.value = Array.isArray(data?.historicalOrgs) ? data.historicalOrgs : []
    defaultOrgId.value = data?.defaultOrgId ?? defaultOrgId.value ?? null
    defaultWorkspaceType.value = data?.defaultWorkspaceType || defaultWorkspaceType.value || "ORG"
    resolvedOrgId.value = data?.resolvedOrgId ?? null
    resolvedWorkspaceType.value = data?.resolvedWorkspaceType ?? null
    isOrgsLoaded.value = true
    return data
  }

  /** 拉取并应用指定组织的 RBAC 权限上下文 */
  const loadOrgContext = async (orgId: number) => {
    const res = await getCurrentContextApi(orgId)
    if (!res.data) {
      throw new Error("未能获取目标组织上下文信息")
    }
    applyOrgContext(res.data)
    return res.data
  }

  /** 切换当前标签页工作组织：更新 sessionStorage -> 拉取上下文 -> 重建路由 -> 清空 TagsView -> 跳转首页 */
  const switchOrg = async (
    orgId: number,
    options?: {
      navigate?: boolean
      targetPath?: string
      replace?: boolean
    }
  ) => {
    _setCurrentOrgId(orgId)
    currentOrgId.value = orgId

    try {
      await loadOrgContext(orgId)
    } catch (error) {
      clearOrgContext()
      removeWorkspaceMode()
      rebuildRoutes()
      throw error
    }

    // 同步切换工作空间模式、动态路由并清空旧组织缓存页签
    applyWorkspaceMode("ORG")
    rebuildRoutes()
    resetTagsView()

    const shouldNavigate = options?.navigate !== false
    if (shouldNavigate) {
      const nextPath = options?.targetPath || resolveHomePath(permissions.value, roleCodes.value, true)
      if (options?.replace) {
        await router.replace(nextPath)
      } else {
        await router.push(nextPath)
      }
    }
  }

  /** 进入无活跃组织的个人签约工作空间 */
  const enterPersonalWorkspace = async (options?: { navigate?: boolean; targetPath?: string }) => {
    applyWorkspaceMode("PERSONAL")
    clearOrgContext()
    rebuildRoutes()
    resetTagsView()

    if (options?.navigate !== false) {
      await router.replace(options?.targetPath || "/personal/contracts")
    }
  }

  /** 根据登录返回或刷新结果决定默认目标路径 */
  const resolvePostLoginRoute = async (redirect?: string): Promise<string> => {
    const hasInviteRedirect = Boolean(
      redirect && (redirect.startsWith("/invite/") || redirect.startsWith("/personal/sign/"))
    )
    if (hasInviteRedirect && redirect) {
      rebuildRoutes()
      return redirect
    }

    // 若用户无活跃组织，或默认/决议空间为个人空间，直接进入个人空间
    const preferPersonal
      = activeOrgs.value.length === 0
        || resolvedWorkspaceType.value === "PERSONAL"
        || defaultWorkspaceType.value === "PERSONAL"

    if (preferPersonal) {
      applyWorkspaceMode("PERSONAL")
      clearOrgContext()
      rebuildRoutes()

      if (redirect && (redirect.startsWith("/personal/") || redirect.startsWith("/verifier/"))) {
        return redirect
      }
      return "/personal/contracts"
    }

    // 优先使用后端计算的 resolvedOrgId，其次校验 defaultOrgId，最后在单组织时自动进入
    const activeIds = new Set(activeOrgs.value.map(o => o.orgId))
    const candidateOrgId
      = (resolvedOrgId.value && activeIds.has(resolvedOrgId.value) ? resolvedOrgId.value : null)
        || (defaultOrgId.value && activeIds.has(defaultOrgId.value) ? defaultOrgId.value : null)
        || (activeOrgs.value.length === 1 ? activeOrgs.value[0].orgId : null)

    if (candidateOrgId) {
      await switchOrg(candidateOrgId, {
        navigate: false
      })
      if (redirect && redirect !== "/login" && redirect !== "/register" && redirect !== "/") {
        return redirect
      }
      return resolveHomePath(permissions.value, roleCodes.value, true)
    }

    clearOrgContext()
    removeWorkspaceMode()
    workspaceMode.value = "PERSONAL"
    rebuildRoutes()

    if (activeOrgs.value.length > 1) {
      return "/select-org"
    }

    if (redirect && (redirect.startsWith("/verifier/") || redirect.startsWith("/personal/"))) {
      return redirect
    }
    return "/personal/contracts"
  }

  /** 更新或清除默认登录组织偏好 */
  const setDefaultOrg = async (orgId: number | null) => {
    await updateDefaultOrgApi(orgId)
    defaultOrgId.value = orgId
    if (profile.value) {
      profile.value = {
        ...profile.value,
        defaultOrgId: orgId
      }
    }
  }

  /** 更新下次默认登录工作空间偏好（PERSONAL 或 ORG） */
  const setDefaultWorkspace = async (workspaceType: WorkspaceMode, orgId?: number | null) => {
    const res = await updateDefaultWorkspaceApi({
      workspaceType,
      defaultOrgId: workspaceType === "ORG" ? (orgId ?? null) : undefined
    })
    const data = res.data
    defaultWorkspaceType.value = data?.defaultWorkspaceType || workspaceType
    resolvedWorkspaceType.value = data?.resolvedWorkspaceType ?? null

    if (data && data.defaultOrgId !== undefined) {
      defaultOrgId.value = data.defaultOrgId ?? null
    } else if (workspaceType === "ORG") {
      defaultOrgId.value = orgId ?? null
    }

    if (Array.isArray(data?.activeOrgs)) {
      activeOrgs.value = data.activeOrgs
    }
    if (Array.isArray(data?.historicalOrgs)) {
      historicalOrgs.value = data.historicalOrgs
    }
    if (data && data.resolvedOrgId !== undefined) {
      resolvedOrgId.value = data.resolvedOrgId ?? null
    }

    if (profile.value) {
      profile.value = {
        ...profile.value,
        defaultWorkspaceType: defaultWorkspaceType.value,
        defaultOrgId: defaultOrgId.value
      }
    }
  }

  /** 处理后端 4031 ORG_ACCESS_REVOKED：刷新组织列表并跳回组织选择页 */
  const handleOrgAccessRevoked = async () => {
    clearOrgContext()
    removeWorkspaceMode()
    workspaceMode.value = "PERSONAL"
    resetTagsView()
    if (token.value) {
      await fetchMyOrgs().catch(() => undefined)
    }
    rebuildRoutes()
    if (router.currentRoute.value.path !== "/select-org") {
      await router.replace("/select-org")
    }
  }

  /** 执行退出登录并清理本地令牌、会话组织与动态路由 */
  const logout = async () => {
    if (token.value) {
      await logoutApi().catch(() => undefined)
    }

    resetToken()
    resetRouter()
    resetTagsView()
    router.replace("/login")
  }

  /** 清理全部本地与内存登录状态 */
  const resetToken = () => {
    removeToken()
    token.value = ""
    profile.value = null
    username.value = ""
    realName.value = ""
    activeOrgs.value = []
    historicalOrgs.value = []
    defaultOrgId.value = null
    defaultWorkspaceType.value = "ORG"
    resolvedOrgId.value = null
    resolvedWorkspaceType.value = null
    isGotUserInfo.value = false
    isOrgsLoaded.value = false
    removeWorkspaceMode()
    workspaceMode.value = "PERSONAL"
    clearOrgContext()
  }

  const roles = computed<string[]>(() => roleCodes.value)
  const primaryRole = computed<string>(() => roleCodes.value[0] || "")
  const primaryRoleName = computed<string>(() => roleNames.value[0] || roleCodes.value[0] || "个人账号")
  const hasActiveOrg = computed<boolean>(() => currentOrgId.value !== null)
  const currentOrgSummary = computed<OrgSummaryItem | null>(() => {
    if (currentOrgId.value === null) {
      return null
    }
    return activeOrgs.value.find(item => item.orgId === currentOrgId.value) || null
  })
  const avatarUrl = computed<string>(() => resolvePublicAssetUrl(profile.value?.avatarUrl))
  const currentOrgLogoUrl = computed<string>(() => resolvePublicAssetUrl(currentOrgSummary.value?.logoUrl))
  const homePath = computed<string>(() => resolveHomePath(permissions.value, roleCodes.value, hasActiveOrg.value))

  return {
    token,
    profile,
    username,
    realName,
    avatarUrl,
    activeOrgs,
    historicalOrgs,
    defaultOrgId,
    defaultWorkspaceType,
    resolvedOrgId,
    resolvedWorkspaceType,
    workspaceMode,
    currentOrgId,
    currentOrgName,
    currentOrgLogoUrl,
    orgEnabled,
    memberId,
    deptId,
    memberStatus,
    roleCodes,
    roleNames,
    roles,
    permissions,
    primaryRole,
    primaryRoleName,
    hasActiveOrg,
    currentOrgSummary,
    homePath,
    isGotUserInfo,
    isOrgsLoaded,
    isContextLoaded,
    setToken,
    clearOrgContext,
    applyUserProfile,
    login,
    getInfo,
    fetchMyOrgs,
    loadOrgContext,
    switchOrg,
    enterPersonalWorkspace,
    resolvePostLoginRoute,
    setDefaultOrg,
    setDefaultWorkspace,
    rebuildRoutes,
    handleOrgAccessRevoked,
    logout,
    resetToken
  }
})

/** 在组件 setup 外部获取用户状态实例 */
export function useUserStoreOutside() {
  return useUserStore(pinia)
}
