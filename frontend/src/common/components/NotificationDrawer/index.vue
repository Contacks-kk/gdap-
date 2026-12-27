<script lang="ts" setup>
import type { NotificationCategory } from "@@/apis/employee"
import type { NotificationItem } from "@@/types/domain"
import {
  getNotificationsApi,
  getUnreadNotificationCountApi,
  markAllNotificationsReadApi,
  markNotificationReadApi
} from "@@/apis/employee"
import {
  closeNotificationDrawer,
  notificationDrawerVisible,
  notificationRefreshSeq,
  setNotificationUnreadCount
} from "@@/composables/useNotificationStream"
import { copyToClipboard } from "@@/utils/crypto"
import { formatNotification } from "@@/utils/notification-format"
import { Check, Refresh } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const loadError = ref("")
const unreadOnly = ref(false)
const orgFilter = ref<number | "">("")
const categoryFilter = ref<NotificationCategory | "">("")
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const unreadCount = ref(0)
const list = ref<NotificationItem[]>([])

const orgFilterOptions = computed(() => {
  const map = new Map<number, { orgId: number; orgName: string; isHistorical: boolean }>()
  for (const org of userStore.activeOrgs) {
    map.set(org.orgId, {
      orgId: org.orgId,
      orgName: org.orgName,
      isHistorical: false
    })
  }
  for (const org of userStore.historicalOrgs) {
    if (!map.has(org.orgId)) {
      map.set(org.orgId, {
        orgId: org.orgId,
        orgName: org.orgName,
        isHistorical: true
      })
    }
  }
  return Array.from(map.values())
})

const displayedList = computed(() => list.value)

/** 拉取跨组织站内通知列表并同步顶栏未读角标 */
async function loadNotifications() {
  if (!userStore.token) {
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const [listRes, countRes] = await Promise.all([
      getNotificationsApi({
        pageNum: pageNum.value,
        pageSize: pageSize.value,
        orgId: orgFilter.value || undefined,
        readStatus: unreadOnly.value ? 0 : undefined,
        category: categoryFilter.value || undefined
      }),
      getUnreadNotificationCountApi().catch(() => ({ data: { unreadCount: 0 } }))
    ])

    list.value = listRes.data?.records || []
    total.value = listRes.data?.total || 0
    unreadCount.value = countRes.data?.unreadCount || 0
    setNotificationUnreadCount(unreadCount.value)
  } catch (error) {
    list.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载站内通知失败"
  } finally {
    loading.value = false
  }
}

/** 标记单条通知为已读 */
async function handleMarkRead(item: NotificationItem) {
  if (item.readStatus === 1) {
    return
  }
  try {
    await markNotificationReadApi(item.id)
    item.readStatus = 1
    unreadCount.value = Math.max(0, unreadCount.value - 1)
    setNotificationUnreadCount(unreadCount.value)
  } catch {
    // 拦截器已统一提示
  }
}

/** 将全部未读通知标为已读 */
async function handleMarkAllRead() {
  try {
    await markAllNotificationsReadApi()
    ElMessage.success("已将全部通知标记为已读")
    await loadNotifications()
  } catch {
    // 拦截器已统一提示
  }
}

/** 判断通知是否属于当前标签页工作组织 */
function isCurrentOrg(item: NotificationItem): boolean {
  if (!item.orgId) {
    return true
  }
  return item.orgId === userStore.currentOrgId
}

/** 解析通知默认的跳转路由 */
function resolveTargetPath(item: NotificationItem): string {
  if (item.targetPath) {
    return item.targetPath
  }
  if (item.bizType === "ORG_JOIN_REQUEST") {
    return "/org/users?memberStatus=PENDING_APPROVAL"
  }
  if (item.bizType === "MEMBER_CHANGE") {
    return "/org/users"
  }
  if (item.bizType === "AMENDMENT") {
    return "/contracts"
  }
  if (item.bizId) {
    return `/employee/sign/${item.bizId}`
  }
  return "/contracts"
}

/** 处理通知点击跳转并在跨组织时弹出明确切换确认 */
async function openRelatedItem(item: NotificationItem) {
  const targetPath = resolveTargetPath(item)

  const markReadIfNeeded = async () => {
    if (item.readStatus === 0) {
      await markNotificationReadApi(item.id).catch(() => undefined)
      item.readStatus = 1
      unreadCount.value = Math.max(0, unreadCount.value - 1)
      setNotificationUnreadCount(unreadCount.value)
    }
  }

  // 目标不属于当前组织时先弹窗确认，切换后停留在目标组织不自动跳回
  if (item.orgId && item.orgId !== userStore.currentOrgId) {
    const orgLabel = item.orgName || `#${item.orgId}`
    const isActiveTarget = userStore.activeOrgs.some(org => org.orgId === item.orgId)
    if (isActiveTarget) {
      const isOrgAdminNotice = item.bizType === "ORG_JOIN_REQUEST" || item.bizType === "MEMBER_CHANGE"
      const actionLabel = item.bizType === "ORG_JOIN_REQUEST"
        ? "审批入组织申请"
        : (item.bizType === "MEMBER_CHANGE" ? "查看人员变动" : "进行签约")
      try {
        await ElMessageBox.confirm(
          `该消息属于组织「${orgLabel}」，即将切换至该组织${actionLabel}。完成后将停留在「${orgLabel}」，不会自动跳回原组织。`,
          isOrgAdminNotice ? "跨组织管理提示" : "跨组织签约提示",
          {
            confirmButtonText: "切换并前往",
            cancelButtonText: "取消",
            type: "info"
          }
        )
      } catch {
        return
      }

      await markReadIfNeeded()
      closeNotificationDrawer()
      try {
        await userStore.switchOrg(item.orgId, {
          targetPath
        })
      } catch {
        // 拦截器已统一提示
      }
      return
    }

    const isHistoricalTarget = userStore.historicalOrgs.some(org => org.orgId === item.orgId)
    if (isHistoricalTarget) {
      await markReadIfNeeded()
      closeNotificationDrawer()
      if (targetPath.startsWith("/contracts/detail/")) {
        router.push({
          path: targetPath,
          query: {
            orgId: String(item.orgId)
          }
        })
      } else {
        router.push({
          path: "/contracts",
          query: {
            orgId: String(item.orgId)
          }
        })
      }
      return
    }

    ElMessage.warning(`您当前无法访问组织「${orgLabel}」`)
    return
  }

  await markReadIfNeeded()
  closeNotificationDrawer()
  router.push(targetPath)
}

/** 映射通知业务类型标签文案、样式与按钮文案 */
function resolveBizMeta(bizType: string): {
  label: string
  type: "warning" | "success" | "info" | "primary" | "danger"
  actionText: string
} {
  if (bizType === "ORG_JOIN_REQUEST") {
    return {
      label: "组织申请",
      type: "danger",
      actionText: "去审批"
    }
  }
  if (bizType === "MEMBER_CHANGE") {
    return {
      label: "人员变动",
      type: "info",
      actionText: "查看成员"
    }
  }
  if (bizType === "SIGN_TASK") {
    return {
      label: "签署任务",
      type: "warning",
      actionText: "前往签署"
    }
  }
  if (bizType === "AMENDMENT") {
    return {
      label: "变更协议",
      type: "warning",
      actionText: "查看变更"
    }
  }
  if (bizType === "SEAL_PENDING") {
    return {
      label: "待企业盖章",
      type: "primary",
      actionText: "前往盖章"
    }
  }
  if (bizType === "CONTRACT_ON_CHAIN" || bizType === "CONTRACT_SIGNED") {
    return {
      label: "签署/存证完成",
      type: "success",
      actionText: "查看合同"
    }
  }
  if (bizType === "TEMPLATE_PUBLISHED") {
    return {
      label: "原件已发布",
      type: "info",
      actionText: "查看原件"
    }
  }
  return {
    label: bizType || "系统通知",
    type: "info",
    actionText: "前往查看"
  }
}

/** 筛选条件变化时重置页码并刷新列表 */
function handleFilterChange() {
  pageNum.value = 1
  loadNotifications()
}

watch(notificationDrawerVisible, (opened) => {
  if (opened) {
    loadNotifications()
  }
})

watch(notificationRefreshSeq, () => {
  if (notificationDrawerVisible.value) {
    loadNotifications()
  }
})
</script>

<template>
  <el-drawer
    v-model="notificationDrawerVisible"
    direction="rtl"
    size="460px"
    append-to-body
    class="notification-drawer"
  >
    <template #header>
      <div class="drawer-header-row">
        <span class="drawer-title">站内通知信箱</span>
        <el-tag v-if="unreadCount > 0" type="danger" size="small">
          未读 {{ unreadCount }}
        </el-tag>
      </div>
    </template>

    <div class="drawer-body">
      <div class="category-tabs">
        <el-radio-group v-model="categoryFilter" size="small" @change="handleFilterChange">
          <el-radio-button value="">
            全部
          </el-radio-button>
          <el-radio-button value="CONTRACT">
            合同签署
          </el-radio-button>
          <el-radio-button value="ORG_APPLY">
            组织申请
          </el-radio-button>
          <el-radio-button value="MEMBER_CHANGE">
            人员变动
          </el-radio-button>
        </el-radio-group>
      </div>

      <div class="drawer-toolbar">
        <el-select
          v-model="orgFilter"
          placeholder="全部组织"
          clearable
          size="small"
          class="org-select"
          @change="handleFilterChange"
        >
          <el-option
            v-for="opt in orgFilterOptions"
            :key="opt.orgId"
            :label="opt.isHistorical ? `${opt.orgName}（已离职）` : opt.orgName"
            :value="opt.orgId"
          />
        </el-select>
        <el-switch
          v-model="unreadOnly"
          size="small"
          active-text="仅未读"
          @change="handleFilterChange"
        />
      </div>

      <div class="drawer-actions">
        <el-button size="small" :icon="Refresh" :loading="loading" @click="loadNotifications">
          刷新
        </el-button>
        <el-button
          size="small"
          type="primary"
          plain
          :icon="Check"
          :disabled="unreadCount === 0"
          @click="handleMarkAllRead"
        >
          全部标为已读
        </el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mb-3"
        :title="`暂未拉取到站内通知：${loadError}`"
      />

      <div v-loading="loading" class="notice-list">
        <el-empty v-if="displayedList.length === 0" description="暂无站内通知" />
        <div
          v-for="item in displayedList"
          :key="item.id"
          class="notice-card"
          :class="{ 'is-unread': item.readStatus === 0 }"
        >
          <div class="notice-meta">
            <span v-if="item.readStatus === 0" class="unread-dot" />
            <el-tag size="small" :type="resolveBizMeta(item.bizType).type">
              {{ resolveBizMeta(item.bizType).label }}
            </el-tag>
            <el-tag
              v-if="item.orgId"
              size="small"
              effect="plain"
              :type="isCurrentOrg(item) ? 'info' : 'warning'"
            >
              {{ isCurrentOrg(item) ? "当前组织" : (item.orgName || `组织 #${item.orgId}`) }}
            </el-tag>
            <span class="notice-time" :title="formatNotification(item).fullTime">
              {{ formatNotification(item).displayTime }}
            </span>
          </div>

          <div class="notice-title">
            {{ formatNotification(item).title }}
          </div>
          <p class="notice-content">
            {{ formatNotification(item).summary }}
          </p>

          <div v-if="formatNotification(item).rows.length > 0" class="notice-facts">
            <div
              v-for="row in formatNotification(item).rows"
              :key="`${item.id}-${row.label}-${row.value}`"
              class="fact-row"
            >
              <span class="fact-label">{{ row.label }}</span>
              <button
                v-if="row.copyValue"
                type="button"
                class="hash-chip fact-copy-btn"
                title="点击复制完整哈希"
                @click="copyToClipboard(row.copyValue, row.label)"
              >
                {{ row.value }}
              </button>
              <span v-else class="fact-value" :class="{ 'mono-text': row.mono }">
                {{ row.value }}
              </span>
            </div>
          </div>

          <div class="notice-footer">
            <el-button
              v-if="item.bizId || item.targetPath"
              type="primary"
              size="small"
              @click="openRelatedItem(item)"
            >
              {{ resolveBizMeta(item.bizType).actionText }}
            </el-button>
            <el-button
              v-if="item.readStatus === 0"
              link
              type="info"
              size="small"
              @click="handleMarkRead(item)"
            >
              标为已读
            </el-button>
          </div>
        </div>
      </div>

      <div v-if="total > pageSize" class="drawer-pager">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :total="total"
          small
          layout="total, prev, pager, next"
          @current-change="loadNotifications"
        />
      </div>
    </div>
  </el-drawer>
</template>

<style lang="scss" scoped>
.drawer-header-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

:global(.notification-drawer .el-drawer__header) {
  background-color: var(--z-drawer-head-tint);
}

.drawer-title {
  font-size: 16px;
  font-weight: 700;
  color: var(--z-ink);
}

.drawer-body {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.category-tabs {
  margin-bottom: 10px;
}

.drawer-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;

  .org-select {
    flex: 1;
    min-width: 0;
  }
}

.drawer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}

.notice-list {
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 2px;
}

.notice-card {
  min-width: 0;
  padding: 12px 14px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);

  &.is-unread {
    border-color: var(--z-accent-border);
    border-left: 3px solid var(--z-brand);
    background-color: var(--z-drawer-head-tint);
  }
}

.notice-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}

.unread-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background-color: var(--z-danger-dot);
  flex-shrink: 0;
}

.notice-time {
  margin-left: auto;
  font-size: 11px;
  color: var(--z-ink-muted);
}

.notice-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
  margin-bottom: 4px;
  overflow-wrap: anywhere;
}

.notice-content {
  margin: 0 0 8px;
  font-size: 12px;
  line-height: 1.55;
  color: var(--z-ink-secondary);
  overflow-wrap: anywhere;
  word-break: break-word;
}

.notice-facts {
  margin: 0 0 10px;
  padding: 7px 10px;
  border-radius: var(--z-radius-sm);
  background-color: var(--z-bg);
  border: 1px solid var(--z-border);
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.fact-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
  font-size: 12px;
}

.fact-label {
  color: var(--z-ink-muted);
  flex-shrink: 0;
}

.fact-value {
  color: var(--z-ink);
  text-align: right;
  min-width: 0;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.fact-copy-btn {
  border: none;
  cursor: pointer;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;

  &:hover {
    opacity: 0.82;
  }
}

.notice-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.drawer-pager {
  padding-top: 12px;
  display: flex;
  justify-content: flex-end;
  border-top: 1px solid var(--z-border);
}
</style>
