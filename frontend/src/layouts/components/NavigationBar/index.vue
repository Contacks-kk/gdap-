<script lang="ts" setup>
import type { UploadFile } from "element-plus"
import { uploadAvatarApi } from "@@/apis/auth"
import ApiEndpointSetting from "@@/components/ApiEndpointSetting/index.vue"
import OrgSwitcher from "@@/components/OrgSwitcher/index.vue"
import Screenfull from "@@/components/Screenfull/index.vue"
import SearchMenu from "@@/components/SearchMenu/index.vue"
import ThemeSwitch from "@@/components/ThemeSwitch/index.vue"
import { notificationUnreadCount, openNotificationDrawer } from "@@/composables/useNotificationStream"
import { useDevice } from "@@/composables/useDevice"
import { useLayoutMode } from "@@/composables/useLayoutMode"
import { Bell } from "@element-plus/icons-vue"
import { useAppStore } from "@/pinia/stores/app"
import { useSettingsStore } from "@/pinia/stores/settings"
import { useUserStore } from "@/pinia/stores/user"
import { Breadcrumb, Hamburger, Sidebar } from "../index"

const router = useRouter()
const { isMobile } = useDevice()
const { isTop } = useLayoutMode()
const appStore = useAppStore()
const userStore = useUserStore()
const settingsStore = useSettingsStore()

const { showThemeSwitch, showScreenfull, showSearchMenu } = storeToRefs(settingsStore)

/** 切换左侧导航栏折叠状态 */
function toggleSidebar() {
  appStore.toggleSidebar(false)
}

/** 打开右侧站内通知抽屉 */
function openInboxDrawer() {
  openNotificationDrawer()
}

const avatarDialogVisible = ref(false)
const avatarUploading = ref(false)
const avatarLoadError = ref(false)

/** 打开更换头像弹窗 */
function openAvatarDialog() {
  avatarDialogVisible.value = true
}

/** 上传并更新当前用户头像 */
async function handleAvatarUpload(file: UploadFile) {
  const raw = file.raw
  if (!raw) {
    return
  }
  if (raw.size > 2 * 1024 * 1024) {
    ElMessage.warning("头像图片不能超过 2MB")
    return
  }

  avatarUploading.value = true
  try {
    const res = await uploadAvatarApi(raw)
    if (res.data) {
      userStore.applyUserProfile(res.data)
    }
    avatarLoadError.value = false
    avatarDialogVisible.value = false
    ElMessage.success("头像已更新")
  } catch {
    // 拦截器已统一提示
  } finally {
    avatarUploading.value = false
  }
}

watch(
  () => userStore.avatarUrl,
  () => {
    avatarLoadError.value = false
  }
)

/** 跳转至组织选择页 */
function goSelectOrg() {
  router.push("/select-org")
}
</script>

<template>
  <div class="navigation-bar">
    <Hamburger
      v-if="!isTop || isMobile"
      :is-active="appStore.sidebar.opened"
      class="hamburger"
      @toggle-click="toggleSidebar"
    />
    <OrgSwitcher v-if="!isMobile" class="nav-org-switcher" />
    <Breadcrumb v-if="!isTop || isMobile" class="breadcrumb" />
    <Sidebar v-if="isTop && !isMobile" class="sidebar" />
    <div class="right-menu">
      <ApiEndpointSetting class="right-menu-item api-item" />
      <SearchMenu v-if="showSearchMenu" class="right-menu-item" />
      <Screenfull v-if="showScreenfull" class="right-menu-item" />
      <ThemeSwitch v-if="showThemeSwitch" class="right-menu-item" />
      <el-tooltip content="站内通知信箱" placement="bottom">
        <div class="right-menu-item icon-btn" @click="openInboxDrawer">
          <el-badge :value="notificationUnreadCount" :max="99" :hidden="notificationUnreadCount <= 0">
            <el-icon :size="19">
              <Bell />
            </el-icon>
          </el-badge>
        </div>
      </el-tooltip>
      <el-dropdown>
        <div class="right-menu-item user">
          <img
            v-if="userStore.avatarUrl && !avatarLoadError"
            :src="userStore.avatarUrl"
            alt="头像"
            class="user-avatar-img"
            @error="avatarLoadError = true"
          >
          <div v-else class="user-avatar">
            {{ (userStore.realName || userStore.username || "U").slice(0, 1) }}
          </div>
          <span class="user-name">{{ userStore.realName || userStore.username }}</span>
          <el-tag size="small" type="info" effect="plain">
            {{ userStore.primaryRoleName }}
          </el-tag>
        </div>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item disabled>
              账号：{{ userStore.username || "-" }}
            </el-dropdown-item>
            <el-dropdown-item v-if="userStore.hasActiveOrg" disabled>
              组织：{{ userStore.currentOrgName }} (#{{ userStore.currentOrgId }})
            </el-dropdown-item>
            <el-dropdown-item v-if="userStore.roleNames.length > 0" disabled>
              角色：{{ userStore.roleNames.join(" / ") }}
            </el-dropdown-item>
            <el-dropdown-item divided @click="openAvatarDialog">
              更换头像
            </el-dropdown-item>
            <el-dropdown-item @click="goSelectOrg">
              组织管理 / 切换组织
            </el-dropdown-item>
            <el-dropdown-item @click="router.push('/personal/history')">
              历史组织存档
            </el-dropdown-item>
            <el-dropdown-item divided @click="userStore.logout">
              退出登录
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dialog v-model="avatarDialogVisible" title="更换个人头像" width="380px" append-to-body>
        <div class="avatar-dialog-body">
          <img
            v-if="userStore.avatarUrl && !avatarLoadError"
            :src="userStore.avatarUrl"
            alt="当前头像"
            class="avatar-preview-lg"
          >
          <div v-else class="avatar-preview-fallback">
            {{ (userStore.realName || userStore.username || "U").slice(0, 1) }}
          </div>
          <p class="avatar-tip">
            支持 PNG / JPG / WEBP（≤ 2MB），上传后同步存储至对象存储公开桶。
          </p>
          <el-upload
            action="#"
            :auto-upload="false"
            :show-file-list="false"
            accept="image/png,image/jpeg,image/webp"
            :on-change="handleAvatarUpload"
          >
            <el-button type="primary" :loading="avatarUploading">
              选择图片并上传
            </el-button>
          </el-upload>
        </div>
      </el-dialog>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.navigation-bar {
  height: var(--v3-navigationbar-height);
  overflow: hidden;
  color: var(--z-ink-secondary);
  background-color: var(--z-surface);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-right: 12px;

  .hamburger {
    display: flex;
    align-items: center;
    height: 100%;
    padding: 0 14px;
    cursor: pointer;
    color: var(--z-ink-secondary);
    &:hover {
      color: var(--z-ink);
    }
  }

  .nav-org-switcher {
    margin-right: 14px;
    flex-shrink: 0;
  }

  .breadcrumb {
    flex: 1;
    font-size: 13px;
    @media screen and (max-width: 576px) {
      display: none;
    }
  }

  .sidebar {
    flex: 1;
    min-width: 0;
    :deep(.el-menu) {
      background-color: transparent;
    }
  }

  .right-menu {
    height: 100%;
    display: flex;
    align-items: center;
    gap: 4px;

    &-item {
      height: 30px;
      margin: 0 2px;
      padding: 0 6px;
      border-radius: 6px;
      cursor: pointer;
      display: inline-flex;
      align-items: center;
      transition: background-color 0.14s ease, color 0.14s ease;
    }

    .api-item {
      height: auto;
    }

    .icon-btn {
      color: var(--z-ink-secondary);
      &:hover {
        background-color: var(--z-muted);
        color: var(--z-ink);
      }
    }

    .user {
      height: 34px;
      display: flex;
      align-items: center;
      gap: 8px;
      margin-left: 6px;
      padding: 0 8px;
      border-radius: 8px;
      border: 1px solid transparent;

      &:hover {
        background-color: var(--z-muted);
        border-color: var(--z-border);
      }

      .user-avatar-img {
        width: 24px;
        height: 24px;
        border-radius: 5px;
        object-fit: cover;
        border: 1px solid var(--z-border);
        flex-shrink: 0;
      }

      .user-avatar {
        width: 24px;
        height: 24px;
        border-radius: 5px;
        background-color: var(--z-avatar-bg);
        color: var(--z-avatar-fg);
        display: inline-flex;
        align-items: center;
        justify-content: center;
        font-size: 12px;
        font-weight: 700;
        flex-shrink: 0;
      }

      .user-name {
        font-size: 13px;
        font-weight: 500;
        color: var(--z-ink);
      }
    }
  }
}
.avatar-dialog-body {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 8px 0;
  text-align: center;
}

.avatar-preview-lg,
.avatar-preview-fallback {
  width: 84px;
  height: 84px;
  border-radius: 10px;
  object-fit: cover;
  border: 1px solid var(--z-border);
}

.avatar-preview-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: var(--z-avatar-bg);
  color: var(--z-avatar-fg);
  font-size: 28px;
  font-weight: 700;
}

.avatar-tip {
  margin: 0;
  font-size: 12px;
  color: var(--z-ink-muted);
}
</style>
