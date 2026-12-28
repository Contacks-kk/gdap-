import type { Router } from "vue-router"
import { setRouteChange } from "@@/composables/useRouteListener"
import { useTitle } from "@@/composables/useTitle"
import { getCurrentOrgId, getToken, getWorkspaceMode, setWorkspaceMode } from "@@/utils/local-storage"
import NProgress from "nprogress"
import { usePermissionStore } from "@/pinia/stores/permission"
import { resolveHomePath, useUserStore } from "@/pinia/stores/user"
import { isWhiteList } from "@/router/whitelist"

NProgress.configure({ showSpinner: false })

const { setTitle } = useTitle()

const LOGIN_PATH = "/login"
const SELECT_ORG_PATH = "/select-org"

/** 注册全局路由守卫，支持多组织隔离上下文恢复、邀请链接直达与 RBAC 权限校验 */
export function registerNavigationGuard(router: Router) {
  router.beforeEach(async (to) => {
    NProgress.start()
    const userStore = useUserStore()
    const permissionStore = usePermissionStore()

    // 未登录状态下仅放行白名单路由（含 /invite/:token）
    if (!getToken()) {
      if (isWhiteList(to)) {
        return true
      }
      return `${LOGIN_PATH}?redirect=${encodeURIComponent(to.fullPath)}`
    }

    // 已登录访问组织邀请或个人签约邀请接受页时直接放行，避免被选组织流程拦截
    if (to.path.startsWith("/invite/") || to.path.startsWith("/personal/sign/")) {
      if (!userStore.isGotUserInfo) {
        await userStore.getInfo().catch(() => undefined)
      }
      return true
    }

    // 首次进入或刷新页面时拉取用户资料、组织列表并恢复当前标签页的工作空间上下文
    if (!userStore.isGotUserInfo || !userStore.isOrgsLoaded || permissionStore.addRoutes.length === 0) {
      try {
        if (!userStore.isGotUserInfo) {
          await userStore.getInfo()
        }

        if (!userStore.isOrgsLoaded) {
          await userStore.fetchMyOrgs()
        }

        const savedWorkspaceMode = getWorkspaceMode()
        const tabOrgId = getCurrentOrgId()
        const activeIds = new Set(userStore.activeOrgs.map(o => o.orgId))

        // 优先保留当前标签页已选择的个人空间模式，防止刷新后自动跳回组织
        if (savedWorkspaceMode === "PERSONAL") {
          userStore.clearOrgContext()
          userStore.workspaceMode = "PERSONAL"
        } else {
          // 未锁定个人空间时，优先恢复标签页组织；无标签页组织且默认偏好为个人空间时进入个人空间
          const preferPersonalDefault
            = !tabOrgId
              && (userStore.resolvedWorkspaceType === "PERSONAL"
                || userStore.defaultWorkspaceType === "PERSONAL")
          const targetOrgId = preferPersonalDefault
            ? null
            : (tabOrgId && activeIds.has(tabOrgId) ? tabOrgId : null)
              || (userStore.resolvedOrgId && activeIds.has(userStore.resolvedOrgId) ? userStore.resolvedOrgId : null)
              || (userStore.activeOrgs.length === 1 ? userStore.activeOrgs[0].orgId : null)

          if (targetOrgId) {
            setWorkspaceMode("ORG")
            userStore.workspaceMode = "ORG"
            if (!userStore.isContextLoaded || userStore.currentOrgId !== targetOrgId) {
              await userStore.loadOrgContext(targetOrgId)
            }
          } else {
            userStore.clearOrgContext()
            if (preferPersonalDefault || userStore.activeOrgs.length === 0) {
              setWorkspaceMode("PERSONAL")
            }
            userStore.workspaceMode = "PERSONAL"
          }
        }

        userStore.rebuildRoutes()

        // 若目标为登录/注册/根路径，按工作空间偏好与组织数量决定去向
        if (to.path === LOGIN_PATH || to.path === "/register" || to.path === "/") {
          const shouldSelectOrg
            = !userStore.hasActiveOrg
              && userStore.activeOrgs.length > 1
              && savedWorkspaceMode !== "PERSONAL"
              && userStore.defaultWorkspaceType !== "PERSONAL"
              && userStore.resolvedWorkspaceType !== "PERSONAL"
          if (shouldSelectOrg) {
            return {
              path: SELECT_ORG_PATH,
              replace: true
            }
          }
          return {
            path: resolveHomePath(userStore.permissions, userStore.roleCodes, userStore.hasActiveOrg),
            replace: true
          }
        }

        return {
          ...to,
          replace: true
        }
      } catch (error) {
        userStore.resetToken()
        ElMessage.error((error as Error).message || "获取登录状态失败，请重新登录")
        return LOGIN_PATH
      }
    }

    // 选组织页随时允许已登录用户访问
    if (to.path === SELECT_ORG_PATH) {
      return true
    }

    // 已登录访问登录/注册/根路径时跳转工作台或组织选择页
    if (to.path === LOGIN_PATH || to.path === "/register" || to.path === "/") {
      const shouldSelectOrg
        = !userStore.hasActiveOrg
          && userStore.activeOrgs.length > 1
          && getWorkspaceMode() !== "PERSONAL"
          && userStore.defaultWorkspaceType !== "PERSONAL"
          && userStore.resolvedWorkspaceType !== "PERSONAL"
      if (shouldSelectOrg) {
        return SELECT_ORG_PATH
      }
      return resolveHomePath(userStore.permissions, userStore.roleCodes, userStore.hasActiveOrg)
    }

    // 需要活跃组织上下文的路由在未选组织时引导去选组织页或个人签约空间
    if (to.meta?.requiresOrg && !userStore.hasActiveOrg) {
      if (userStore.activeOrgs.length > 0) {
        return SELECT_ORG_PATH
      }
      return "/personal/contracts"
    }

    // 校验已加载路由的 RBAC 权限码与角色
    const requiredPermissions = to.meta?.permissions
    const requiredRoles = to.meta?.roles
    const hasPermCheck = Boolean(requiredPermissions && requiredPermissions.length > 0)
    const hasRoleCheck = Boolean(requiredRoles && requiredRoles.length > 0)

    if (hasPermCheck || hasRoleCheck) {
      const permOk = hasPermCheck
        ? requiredPermissions!.some(p => userStore.permissions.includes(p))
        : false
      const roleOk = hasRoleCheck
        ? requiredRoles!.some(r => userStore.roleCodes.includes(r))
        : false
      if (!permOk && !roleOk) {
        return "/403"
      }
    }

    return true
  })

  router.afterEach((to) => {
    setRouteChange(to)
    setTitle(to.meta.title)
    NProgress.done()
  })
}
