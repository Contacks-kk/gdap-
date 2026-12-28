<script lang="ts" setup>
import { useDevice } from "@@/composables/useDevice"
import { useLayoutMode } from "@@/composables/useLayoutMode"
import { useAppStore } from "@/pinia/stores/app"
import { usePermissionStore } from "@/pinia/stores/permission"
import { useSettingsStore } from "@/pinia/stores/settings"
import { useUserStore } from "@/pinia/stores/user"
import { Logo } from "../index"
import Item from "./Item.vue"

const { isMobile } = useDevice()
const { isLeft, isTop } = useLayoutMode()
const route = useRoute()
const appStore = useAppStore()
const permissionStore = usePermissionStore()
const settingsStore = useSettingsStore()
const userStore = useUserStore()

/** 计算当前激活菜单项，兼顾历史组织存档与原件来源上下文 */
const activeMenu = computed(() => {
  // 合同详情在无活跃组织或来自历史组织时高亮历史存档，避免误指向组织台账
  if (route.name === "ContractDetail") {
    const rawOrgId = route.query.orgId
    const parsedOrgId = typeof rawOrgId === "string" && /^\d+$/.test(rawOrgId) ? Number(rawOrgId) : null
    const isHistoricalOrg = parsedOrgId !== null && userStore.historicalOrgs.some(item => item.orgId === parsedOrgId)
    if (!userStore.hasActiveOrg || isHistoricalOrg) {
      return "/personal/history"
    }

    if (route.query.from === "original") {
      return "/contracts/originals"
    }
  }

  return route.meta.activeMenu || route.path
})
const noHiddenRoutes = computed(() => permissionStore.routes.filter(item => !item.meta?.hidden))
const isCollapse = computed(() => !appStore.sidebar.opened)
const isLogo = computed(() => isLeft.value && settingsStore.showLogo)
const sidebarMenuItemHeight = computed(() => (!isTop.value ? "var(--v3-sidebar-menu-item-height)" : "var(--v3-navigationbar-height)"))
</script>

<template>
  <div class="z-sidebar" :class="{ 'has-logo': isLogo }">
    <Logo v-if="isLogo" :collapse="isCollapse" />
    <el-scrollbar wrap-class="scrollbar-wrapper">
      <el-menu
        :default-active="activeMenu"
        :collapse="isCollapse && !isTop"
        :collapse-transition="false"
        :mode="isTop && !isMobile ? 'horizontal' : 'vertical'"
      >
        <Item
          v-for="noHiddenRoute in noHiddenRoutes"
          :key="noHiddenRoute.path"
          :item="noHiddenRoute"
          :base-path="noHiddenRoute.path"
        />
      </el-menu>
    </el-scrollbar>
  </div>
</template>

<style lang="scss" scoped>
.z-sidebar {
  background-color: var(--z-sidebar-bg);
  color: var(--z-ink-secondary);
}

.has-logo {
  .el-scrollbar {
    height: calc(100% - var(--v3-navigationbar-height) - var(--v3-header-border-bottom-width));
  }
}

.el-scrollbar {
  height: 100%;
  :deep(.scrollbar-wrapper) {
    overflow-x: hidden;
    padding: 8px 0;
  }
  :deep(.el-scrollbar__bar) {
    &.is-horizontal {
      display: none;
    }
  }
}

.el-menu {
  user-select: none;
  border: none;
  width: 100%;
  background-color: transparent;
  --el-menu-bg-color: transparent;
  --el-menu-text-color: var(--z-ink-secondary);
  --el-menu-active-color: var(--z-accent-text);
  --el-menu-hover-bg-color: var(--z-muted);
  --el-menu-item-height: var(--v3-sidebar-menu-item-height);
  --el-menu-sub-item-height: 34px;
}

.el-menu--horizontal {
  height: v-bind(sidebarMenuItemHeight);
}

/* Legal Navy & Interactive Blue indicator-bar navigation items */
:deep(.el-menu-item),
:deep(.el-sub-menu__title) {
  position: relative;
  height: v-bind(sidebarMenuItemHeight);
  line-height: v-bind(sidebarMenuItemHeight);
  margin: 2px 10px;
  padding: 0 10px !important;
  border-radius: 5px;
  border: 1px solid transparent;
  font-size: 13px;
  font-weight: 500;
  color: var(--z-ink-secondary);
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;

  &:hover {
    background-color: var(--z-muted);
    color: var(--z-ink);
  }
}

:deep(.el-sub-menu .el-menu-item) {
  height: 34px;
  line-height: 34px;
  margin: 1px 10px 1px 22px;
  padding: 0 10px !important;
  border-radius: 5px;
  font-size: 13px;
  min-width: 0;
}

:deep(.el-menu-item.is-active) {
  background-color: var(--z-accent-soft);
  color: var(--z-accent-text);
  border-color: var(--z-accent-border);
  font-weight: 600;
}

.el-menu:not(.el-menu--horizontal) :deep(.el-menu-item.is-active::before) {
  content: "";
  position: absolute;
  left: 0;
  top: 7px;
  bottom: 7px;
  width: 3px;
  border-radius: 2px;
  background-color: var(--z-brand);
}

:deep(.el-sub-menu.is-active > .el-sub-menu__title) {
  color: var(--z-accent-text);
  font-weight: 600;

  .el-icon,
  .svg-icon {
    color: var(--z-brand);
    opacity: 1;
  }
}

.el-menu--collapse {
  :deep(.el-menu-item),
  :deep(.el-sub-menu__title) {
    margin: 4px 8px;
    padding: 0 !important;
    justify-content: center;
  }

  :deep(.el-menu-item.is-active::before) {
    display: none;
  }

  :deep(.el-sub-menu.is-active > .el-sub-menu__title) {
    background-color: var(--z-accent-soft);
    color: var(--z-accent-text);
    border-color: var(--z-accent-border);
  }
}
</style>
