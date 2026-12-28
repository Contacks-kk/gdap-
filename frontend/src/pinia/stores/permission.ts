import type { RouteRecordRaw } from "vue-router"
import { pinia } from "@/pinia"
import { constantRoutes, dynamicRoutes } from "@/router"
import { routerConfig } from "@/router/config"
import { flatMultiLevelRoutes } from "@/router/helper"

interface UserPermissionInfo {
  roles: string[]
  permissions: string[]
  hasActiveOrg?: boolean
}

/** 判断用户是否满足当前路由的组织上下文、角色与权限点要求 */
function hasPermission(userPermissionInfo: UserPermissionInfo, route: RouteRecordRaw, forSidebar: boolean) {
  if (route.meta?.requiresOrg && !userPermissionInfo.hasActiveOrg) {
    return false
  }

  // personalOnly 路由在组织态下仅从侧边栏隐藏，仍保留动态注册以便 URL 直达
  if (forSidebar && route.meta?.personalOnly && userPermissionInfo.hasActiveOrg) {
    return false
  }

  const routeRoles = route.meta?.roles
  const routePermissions = route.meta?.permissions
  const hasRoles = routeRoles !== undefined && routeRoles.length > 0
  const hasPermissions = routePermissions !== undefined && routePermissions.length > 0

  if (!hasRoles && !hasPermissions) {
    return true
  }

  const matchedRole = hasRoles
    ? routeRoles.some(role => userPermissionInfo.roles.includes(role))
    : false
  const matchedPermission = hasPermissions
    ? routePermissions.some(permission => userPermissionInfo.permissions.includes(permission))
    : false

  return matchedRole || matchedPermission
}

/** 递归过滤当前用户可访问的动态路由树 */
function filterDynamicRoutes(
  routes: RouteRecordRaw[],
  userPermissionInfo: UserPermissionInfo,
  forSidebar: boolean
) {
  const res: RouteRecordRaw[] = []
  routes.forEach((route) => {
    const tempRoute = { ...route }
    if (hasPermission(userPermissionInfo, tempRoute, forSidebar)) {
      if (tempRoute.children && tempRoute.children.length > 0) {
        tempRoute.children = filterDynamicRoutes(tempRoute.children, userPermissionInfo, forSidebar)
        if (tempRoute.children.length === 0) {
          return
        }
      }
      res.push(tempRoute)
    }
  })
  return res
}

export const usePermissionStore = defineStore("permission", () => {
  const routes = ref<RouteRecordRaw[]>([])
  const addRoutes = ref<RouteRecordRaw[]>([])

  /** 根据组织上下文、角色与权限集合生成侧边栏路由与实际注册路由 */
  const setRoutes = (userPermissionInfo: UserPermissionInfo) => {
    const accessibleRoutes = filterDynamicRoutes(dynamicRoutes, userPermissionInfo, false)
    const menuRoutes = filterDynamicRoutes(dynamicRoutes, userPermissionInfo, true)
    set(menuRoutes, accessibleRoutes)
  }

  /** 挂载全部动态路由（仅在禁用动态过滤时使用） */
  const setAllRoutes = () => {
    set(dynamicRoutes, dynamicRoutes)
  }

  /** 统一写入侧边栏展示路由与动态注册路由 */
  const set = (menuRoutes: RouteRecordRaw[], accessibleRoutes: RouteRecordRaw[]) => {
    routes.value = constantRoutes.concat(menuRoutes)
    addRoutes.value = routerConfig.thirdLevelRouteCache
      ? flatMultiLevelRoutes(accessibleRoutes)
      : accessibleRoutes
  }

  return {
    routes,
    addRoutes,
    setRoutes,
    setAllRoutes
  }
})

/** 在 pinia 实例激活前或 setup 外部使用权限 store */
export function usePermissionStoreOutside() {
  return usePermissionStore(pinia)
}
