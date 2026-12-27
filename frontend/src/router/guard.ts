import type { Router } from "vue-router"
import { setRouteChange } from "@@/composables/useRouteListener"
import { useTitle } from "@@/composables/useTitle"
import { getCurrentOrgId, getToken } from "@@/utils/local-storage"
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

    // 已登录访问邀请接受页时直接放行，避免被选组织流程拦截
    if (to.path.startsWith("/invite/")) {
      if (!userStore.isGotUserInfo) {
        await userStore.getInfo().catch(() => undefined)
      }
      return true
    }

    // 首次进入或刷新页面时拉取用户资料、组织列表并恢复当前标签页的组织上下文
    if (!userStore.isGotUserInfo || !userStore.isOrgsLoaded || permissionStore.addRoutes.length === 0) {
      try {
        if (!userStore.isGotUserInfo) {
          await userStore.getInfo()
        }

        if (!userStore.isOrgsLoaded) {
          await userStore.fetchMyOrgs()
        }

        // 从 sessionStorage 恢复当前标签页组织，否则按默认/单组织规则决议
        const tabOrgId = getCurrentOrgId()
        const activeIds = new Set(userStore.activeOrgs.map(o => o.orgId))
        const targetOrgId
          = (tabOrgId && activeIds.has(tabOrgId) ? tabOrgId : null)
            || (userStore.resolvedOrgId && activeIds.has(userStore.resolvedOrgId) ? userStore.resolvedOrgId : null)
            || (userStore.activeOrgs.length === 1 ? userStore.activeOrgs[0].orgId : null)

        if (targetOrgId) {
          if (!userStore.isContextLoaded || userStore.currentOrgId !== targetOrgId) {
            await userStore.loadOrgContext(targetOrgId)
          }
        } else {
          userStore.clearOrgContext()
        }

        userStore.rebuildRoutes()

        // 若目标为登录/注册/根路径，按组织数量决定去选组织页或默认首页
        if (to.path === LOGIN_PATH || to.path === "/register" || to.path === "/") {
          if (!userStore.hasActiveOrg && userStore.activeOrgs.length > 1) {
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
      if (!userStore.hasActiveOrg && userStore.activeOrgs.length > 1) {
        return SELECT_ORG_PATH
      }
      return resolveHomePath(userStore.permissions, userStore.roleCodes, userStore.hasActiveOrg)
    }

    // 需要活跃组织上下文的路由在未选组织时引导去选组织页
    if (to.meta?.requiresOrg && !userStore.hasActiveOrg) {
      if (userStore.activeOrgs.length > 0) {
        return SELECT_ORG_PATH
      }
      return "/verifier/workbench"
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
