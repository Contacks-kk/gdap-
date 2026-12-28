import type { RouteLocationNormalizedGeneric, RouteRecordNameGeneric } from "vue-router"

const whiteListByPath: string[] = [
  "/login",
  "/register"
]

const whiteListByPrefix: string[] = [
  "/invite/",
  "/personal/sign/"
]

const whiteListByName: RouteRecordNameGeneric[] = [
  "Login",
  "Register",
  "AcceptInvite",
  "AcceptPersonalSign"
]

/** 判断目标路由是否在免登录白名单中 */
export function isWhiteList(to: RouteLocationNormalizedGeneric) {
  if (whiteListByPath.includes(to.path)) {
    return true
  }
  if (whiteListByName.includes(to.name)) {
    return true
  }
  return whiteListByPrefix.some(prefix => to.path.startsWith(prefix))
}
