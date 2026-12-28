<script lang="ts" setup>
import type { NotificationCategory } from "@@/apis/employee"
import type { NotificationItem } from "@@/types/domain"
import {
  getNotificationsApi,
  getUnreadNotificationCountApi,
  markAllNotificationsReadApi,
  markNotificationReadApi
} from "@@/apis/employee"
import { setNotificationUnreadCount } from "@@/composables/useNotificationStream"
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
const pageSize = ref(10)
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

/** 拉取当前用户站内通知列表与未读数量 */
async function loadNotifications() {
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
    ElMessage.success("已标记为已读")
  } catch {
    // 拦截器已统一提示
  }
}

/** 调用后端全部已读接口将当前用户所有通知标记为已读 */
async function handleMarkPageRead() {
  try {
    await markAllNotificationsReadApi()
    ElMessage.success("已将全部通知标记为已读")
    loadNotifications()
  } catch {
    // 拦截器已统一提示
  }
}

/** 判断通知是否属于个人签约空间 */
function isPersonalNotification(item: NotificationItem): boolean {
  return !item.orgId && Boolean(item.targetPath?.startsWith("/personal/"))
}

/** 判断通知是否属于当前活跃组织 */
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

/** 跳转至通知关联页面（跨组织时弹出明确切换确认框且完成后停留目标组织） */
async function openRelatedContract(item: NotificationItem) {
  const targetPath = resolveTargetPath(item)

  // 辅助标记当前通知为已读（仅在确认前往后执行）
  const markReadIfNeeded = async () => {
    if (item.readStatus === 0) {
      await markNotificationReadApi(item.id).catch(() => undefined)
      item.readStatus = 1
      unreadCount.value = Math.max(0, unreadCount.value - 1)
      setNotificationUnreadCount(unreadCount.value)
    }
  }

  // 个人空间通知：当前处于组织上下文时弹出切换确认且完成后停留在个人空间
  if (isPersonalNotification(item)) {
    if (userStore.hasActiveOrg) {
      try {
        await ElMessageBox.confirm(
          "该请求属于「个人空间」，即将切换至个人空间处理，完成后不会自动跳回原组织。",
          "切换至个人空间提示",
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
      await userStore.enterPersonalWorkspace({
        targetPath
      })
      return
    }

    await markReadIfNeeded()
    router.push(targetPath)
    return
  }

  // 跨组织签约或处理前必须明确提示并切换会话组织上下文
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
  router.push(targetPath)
}

/** 将后端 bizType 映射为展示文案、样式与按钮文案 */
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

/** 切换未读过滤开关时重置页码 */
function handleFilterChange() {
  pageNum.value = 1
  loadNotifications()
}

onMounted(() => {
  loadNotifications()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          站内通知中心
        </h2>
        <p class="page-subtitle">
          集中查看跨组织签署提醒、企业盖章待办、组织申请与人员变动消息
          <el-tag v-if="unreadCount > 0" type="danger" size="small" class="ml-2">
            未读 {{ unreadCount }}
          </el-tag>
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadNotifications">
          刷新
        </el-button>
        <el-button type="primary" plain :icon="Check" @click="handleMarkPageRead">
          全部标为已读
        </el-button>
      </div>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-radio-group v-model="categoryFilter" @change="handleFilterChange">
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
          <el-select
            v-model="orgFilter"
            placeholder="全部组织"
            clearable
            class="toolbar-select"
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
            active-text="仅看未读"
            @change="handleFilterChange"
          />
        </div>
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
          class="notice-item"
          :class="{ 'is-unread': item.readStatus === 0 }"
        >
          <div class="notice-main">
            <div class="notice-head">
              <span v-if="item.readStatus === 0" class="unread-dot" />
              <el-tag size="small" :type="resolveBizMeta(item.bizType).type">
                {{ resolveBizMeta(item.bizType).label }}
              </el-tag>
              <el-tag
                v-if="isPersonalNotification(item)"
                size="small"
                effect="plain"
                :type="userStore.hasActiveOrg ? 'warning' : 'info'"
              >
                个人空间
              </el-tag>
              <el-tag
                v-else-if="item.orgId"
                size="small"
                effect="plain"
                :type="isCurrentOrg(item) ? 'info' : 'warning'"
              >
                {{ isCurrentOrg(item) ? "当前组织" : `其他组织：${item.orgName || `#${item.orgId}`}` }}
              </el-tag>
              <span class="notice-title">{{ formatNotification(item).title }}</span>
              <span class="notice-time" :title="formatNotification(item).fullTime">
                {{ formatNotification(item).displayTime }}
              </span>
            </div>
            <p class="notice-content">
              {{ formatNotification(item).summary }}
            </p>
            <div v-if="formatNotification(item).rows.length > 0" class="notice-facts">
              <div
                v-for="row in formatNotification(item).rows"
                :key="`${item.id}-${row.label}-${row.value}`"
                class="fact-item"
              >
                <span class="fact-label">{{ row.label }}：</span>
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
          </div>
          <div class="notice-actions">
            <el-button
              v-if="item.bizId || item.targetPath"
              type="primary"
              size="small"
              @click="openRelatedContract(item)"
            >
              {{ resolveBizMeta(item.bizType).actionText }}
            </el-button>
            <el-button v-if="item.readStatus === 0" link type="info" @click="handleMarkRead(item)">
              标为已读
            </el-button>
          </div>
        </div>
      </div>

      <div class="pager">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadNotifications"
        />
      </div>
    </el-card>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.toolbar-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.notice-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.notice-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 16px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);

  &.is-unread {
    border-color: var(--z-accent-border);
    border-left: 3px solid var(--z-brand);
    background-color: var(--z-drawer-head-tint);
  }
}

.notice-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 6px;
}

.unread-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background-color: var(--z-danger-dot);
}

.notice-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.notice-time {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.notice-main {
  flex: 1;
  min-width: 0;
}

.notice-content {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
  line-height: 1.6;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.notice-facts {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  font-size: 12px;
}

.fact-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.fact-label {
  color: var(--z-ink-muted);
}

.fact-value {
  color: var(--z-ink);
  overflow-wrap: anywhere;
}

.fact-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.notice-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
