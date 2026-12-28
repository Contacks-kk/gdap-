import type { RouteRecordRaw } from "vue-router"
import { createRouter } from "vue-router"
import { REDIRECT_PATH, routerConfig } from "@/router/config"
import { registerNavigationGuard } from "@/router/guard"
import { flatMultiLevelRoutes } from "./helper"

const Layouts = () => import("@/layouts/index.vue")

/** 常驻公开路由（登录、注册、公开邀请接收、选组织页与异常页面） */
export const constantRoutes: RouteRecordRaw[] = [
  {
    path: REDIRECT_PATH,
    component: Layouts,
    meta: {
      hidden: true
    },
    children: [
      {
        path: ":path(.*)",
        component: () => import("@/pages/redirect/index.vue")
      }
    ]
  },
  {
    path: "/403",
    name: "Forbidden",
    component: () => import("@/pages/error/403.vue"),
    meta: {
      hidden: true,
      title: "无权访问"
    }
  },
  {
    path: "/404",
    name: "NotFound",
    component: () => import("@/pages/error/404.vue"),
    meta: {
      hidden: true,
      title: "页面不存在"
    },
    alias: "/:pathMatch(.*)*"
  },
  {
    path: "/login",
    name: "Login",
    component: () => import("@/pages/login/index.vue"),
    meta: {
      hidden: true,
      title: "登录"
    }
  },
  {
    path: "/register",
    name: "Register",
    component: () => import("@/pages/login/index.vue"),
    meta: {
      hidden: true,
      title: "注册全局账号"
    }
  },
  {
    path: "/invite/:token",
    name: "AcceptInvite",
    component: () => import("@/pages/invite/AcceptInvite.vue"),
    meta: {
      hidden: true,
      title: "接受组织邀请"
    }
  },
  {
    path: "/personal/sign/:token",
    name: "AcceptPersonalSign",
    component: () => import("@/pages/personal/AcceptPersonalSign.vue"),
    meta: {
      hidden: true,
      title: "确认个人签约邀请"
    }
  },
  {
    path: "/select-org",
    name: "OrgSelect",
    component: () => import("@/pages/org-select/index.vue"),
    meta: {
      hidden: true,
      title: "选择工作组织"
    }
  },
  {
    path: "/templates",
    redirect: "/contracts",
    meta: {
      hidden: true
    }
  },
  {
    path: "/amendments",
    redirect: "/contracts",
    meta: {
      hidden: true
    }
  }
]

/** 基于多组织上下文与 RBAC 权限码动态挂载的业务路由 */
export const dynamicRoutes: RouteRecordRaw[] = [
  // ==================== 组织工作台概览 ====================
  {
    path: "/dashboard",
    component: Layouts,
    name: "AdminDashboardRoot",
    meta: {
      requiresOrg: true,
      permissions: ["dashboard:view"]
    },
    children: [
      {
        path: "",
        component: () => import("@/pages/dashboard/index.vue"),
        name: "Dashboard",
        meta: {
          title: "数据概览看板",
          elIcon: "DataAnalysis",
          affix: true,
          requiresOrg: true,
          permissions: ["dashboard:view"]
        }
      }
    ]
  },

  // ==================== 组织、成员、角色、印章与邀请 ====================
  {
    path: "/org",
    component: Layouts,
    redirect: "/org/companies",
    name: "OrgManagement",
    meta: {
      title: "组织与权限管理",
      elIcon: "OfficeBuilding",
      alwaysShow: true,
      requiresOrg: true,
      permissions: ["org:manage", "org:member:manage", "org:role:assign", "org:invite:create"]
    },
    children: [
      {
        path: "companies",
        component: () => import("@/pages/admin/org/CompanyDeptManage.vue"),
        name: "CompanyDeptManage",
        meta: {
          title: "组织与部门管理",
          requiresOrg: true,
          permissions: ["org:manage"]
        }
      },
      {
        path: "users",
        component: () => import("@/pages/admin/org/UserManage.vue"),
        name: "UserManage",
        meta: {
          title: "组织成员管理",
          requiresOrg: true,
          permissions: ["org:member:manage", "org:manage"]
        }
      },
      {
        path: "roles",
        component: () => import("@/pages/admin/org/RolePermissionManage.vue"),
        name: "RolePermissionManage",
        meta: {
          title: "角色与权限矩阵",
          requiresOrg: true,
          permissions: ["org:role:assign", "org:manage"]
        }
      },
      {
        path: "seals",
        redirect: "/contracts/seals",
        meta: {
          hidden: true
        }
      },
      {
        path: "invites",
        component: () => import("@/pages/admin/org/InviteManage.vue"),
        name: "InviteManage",
        meta: {
          title: "邀请链接与二维码",
          requiresOrg: true,
          permissions: ["org:invite:create", "org:manage"]
        }
      }
    ]
  },

  // ==================== 组织签约管理（合同台账 / 合同原件 / 组织印章） ====================
  {
    path: "/contracts",
    component: Layouts,
    name: "ContractManagement",
    meta: {
      title: "组织签约",
      elIcon: "Suitcase",
      alwaysShow: true,
      requiresOrg: true
    },
    children: [
      {
        path: "",
        component: () => import("@/pages/contracts/index.vue"),
        name: "ContractCenter",
        meta: {
          title: "合同台账",
          elIcon: "DocumentChecked",
          activeMenu: "/contracts",
          requiresOrg: true
        }
      },
      {
        path: "originals",
        component: () => import("@/pages/contracts/OriginalsManage.vue"),
        name: "ContractOriginalsManage",
        meta: {
          title: "合同原件",
          elIcon: "Files",
          activeMenu: "/contracts/originals",
          requiresOrg: true,
          permissions: ["template:view", "template:draft", "template:publish", "contract:view_all"]
        }
      },
      {
        path: "seals",
        component: () => import("@/pages/admin/org/SealManage.vue"),
        name: "SealManage",
        meta: {
          title: "组织印章",
          elIcon: "Stamp",
          activeMenu: "/contracts/seals",
          requiresOrg: true,
          permissions: ["org:seal:manage", "org:manage"]
        }
      },
      {
        path: "launch",
        component: () => import("@/pages/contracts/LaunchSigning.vue"),
        name: "ContractLaunch",
        meta: {
          title: "发起签约",
          hidden: true,
          activeMenu: "/contracts",
          requiresOrg: true,
          permissions: ["contract:launch"]
        }
      },
      {
        path: "originals/:templateId/participants",
        component: () => import("@/pages/contracts/OriginalParticipants.vue"),
        name: "OriginalParticipants",
        meta: {
          title: "签署人员列表",
          hidden: true,
          activeMenu: "/contracts",
          requiresOrg: true,
          permissions: ["contract:view_all"]
        }
      },
      {
        path: "detail/:id",
        component: () => import("@/pages/admin/contracts/ContractDetail.vue"),
        name: "ContractDetail",
        meta: {
          title: "合同详情与存证链",
          hidden: true,
          activeMenu: "/contracts",
          requiresOrg: false
        }
      },
      {
        path: "list",
        redirect: "/contracts",
        name: "ContractListLegacyRedirect",
        meta: {
          hidden: true
        }
      }
    ]
  },

  // ==================== 链上存证与审计 ====================
  {
    path: "/evidences",
    component: Layouts,
    name: "EvidenceRoot",
    meta: {
      requiresOrg: true,
      permissions: ["evidence:view"]
    },
    children: [
      {
        path: "",
        component: () => import("@/pages/admin/evidences/index.vue"),
        name: "EvidenceList",
        meta: {
          title: "链上存证记录",
          elIcon: "Connection",
          requiresOrg: true,
          permissions: ["evidence:view"]
        }
      }
    ]
  },
  {
    path: "/audit-logs",
    component: Layouts,
    name: "AuditLogRoot",
    meta: {
      requiresOrg: true,
      permissions: ["audit:view"]
    },
    children: [
      {
        path: "",
        component: () => import("@/pages/admin/audit/index.vue"),
        name: "AuditLogList",
        meta: {
          title: "审计日志查询",
          elIcon: "Tickets",
          requiresOrg: true,
          permissions: ["audit:view"]
        }
      }
    ]
  },

  // ==================== 员工签署与通知内部路由（不在左侧菜单展示） ====================
  {
    path: "/employee",
    component: Layouts,
    redirect: "/contracts",
    name: "EmployeeWorkspace",
    meta: {
      hidden: true
    },
    children: [
      {
        path: "contracts",
        component: () => import("@/pages/employee/MyContracts.vue"),
        name: "EmployeeContracts",
        meta: {
          title: "我的待办与变更",
          hidden: true,
          activeMenu: "/contracts",
          requiresOrg: true
        }
      },
      {
        path: "sign/:id",
        component: () => import("@/pages/employee/ContractSign.vue"),
        name: "EmployeeContractSign",
        meta: {
          title: "合同预览与手写签名",
          hidden: true,
          activeMenu: "/contracts",
          requiresOrg: true
        }
      },
      {
        path: "notifications",
        component: () => import("@/pages/employee/Notifications.vue"),
        name: "EmployeeNotifications",
        meta: {
          title: "站内通知中心",
          hidden: true,
          activeMenu: "/contracts"
        }
      }
    ]
  },

  // ==================== 个人签约管理（个人空间主入口） ====================
  {
    path: "/personal/contracts",
    component: Layouts,
    name: "PersonalContractsRoot",
    meta: {
      title: "个人签约",
      elIcon: "UserFilled",
      alwaysShow: true,
      requiresOrg: false,
      personalOnly: true
    },
    children: [
      {
        path: "",
        component: () => import("@/pages/personal/PersonalContracts.vue"),
        name: "PersonalContracts",
        meta: {
          title: "个人合同",
          elIcon: "Document",
          activeMenu: "/personal/contracts",
          requiresOrg: false,
          personalOnly: true
        }
      },
      // 保留绝对路径以维持 /personal/originals 与 /personal/seals 既有 URL 不变
      {
        path: "/personal/originals",
        component: () => import("@/pages/personal/PersonalOriginals.vue"),
        name: "PersonalOriginals",
        meta: {
          title: "个人原件",
          elIcon: "DocumentCopy",
          activeMenu: "/personal/originals",
          requiresOrg: false,
          personalOnly: true
        }
      },
      {
        path: "/personal/seals",
        component: () => import("@/pages/personal/PersonalSeals.vue"),
        name: "PersonalSeals",
        meta: {
          title: "个人印章",
          elIcon: "EditPen",
          activeMenu: "/personal/seals",
          requiresOrg: false,
          personalOnly: true
        }
      },
      {
        path: "create",
        component: () => import("@/pages/personal/PersonalCreate.vue"),
        name: "PersonalContractCreate",
        meta: {
          title: "发起个人签约",
          hidden: true,
          activeMenu: "/personal/contracts",
          requiresOrg: false,
          personalOnly: true
        }
      },
      {
        path: ":id",
        component: () => import("@/pages/personal/PersonalContractDetail.vue"),
        name: "PersonalContractDetail",
        meta: {
          title: "个人协议详情",
          hidden: true,
          activeMenu: "/personal/contracts",
          requiresOrg: false,
          personalOnly: true
        }
      }
    ]
  },

  // ==================== 个人跨组织历史存档 ====================
  {
    path: "/personal",
    component: Layouts,
    redirect: "/personal/history",
    name: "PersonalWorkspace",
    meta: {
      title: "个人工作台",
      elIcon: "FolderOpened"
    },
    children: [
      {
        path: "history",
        component: () => import("@/pages/personal/HistoricalOrgs.vue"),
        name: "HistoricalOrgs",
        meta: {
          title: "历史组织存档",
          elIcon: "Clock"
        }
      }
    ]
  },

  // ==================== 合同可信验真（个人/全局可用） ====================
  {
    path: "/verifier",
    component: Layouts,
    redirect: "/verifier/workbench",
    name: "VerifierWorkspace",
    meta: {
      title: "合同可信验真",
      elIcon: "Finished",
      alwaysShow: true
    },
    children: [
      {
        path: "workbench",
        component: () => import("@/pages/verifier/Workbench.vue"),
        name: "VerifierWorkbench",
        meta: {
          title: "文件验真工作台",
          elIcon: "UploadFilled"
        }
      },
      {
        path: "history",
        component: () => import("@/pages/verifier/History.vue"),
        name: "VerifierHistory",
        meta: {
          title: "历史验真记录",
          elIcon: "Memo"
        }
      }
    ]
  }
]

/** 收集全部常驻路由名称用于安全卸载动态路由 */
function collectRouteNames(routes: RouteRecordRaw[], names = new Set<string>()) {
  routes.forEach((route) => {
    if (typeof route.name === "string") {
      names.add(route.name)
    }
    if (route.children && route.children.length > 0) {
      collectRouteNames(route.children, names)
    }
  })
  return names
}

const constantRouteNames = collectRouteNames(constantRoutes)

/** 创建全局路由实例 */
export const router = createRouter({
  history: routerConfig.history,
  routes: routerConfig.thirdLevelRouteCache ? flatMultiLevelRoutes(constantRoutes) : constantRoutes
})

/** 重置已动态挂载的业务路由，保留常驻公开路由 */
export function resetRouter() {
  try {
    router.getRoutes().forEach((route) => {
      const name = route.name
      if (typeof name === "string" && !constantRouteNames.has(name)) {
        if (router.hasRoute(name)) {
          router.removeRoute(name)
        }
      }
    })
  } catch {
    location.reload()
  }
}

registerNavigationGuard(router)
