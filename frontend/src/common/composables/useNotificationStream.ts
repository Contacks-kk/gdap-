import type { NotificationItem } from "@@/types/domain"
import { getNotificationsApi, getUnreadNotificationCountApi } from "@@/apis/employee"
import { getApiBaseUrl, getToken } from "@@/utils/local-storage"
import { formatNotification } from "@@/utils/notification-format"
import { useUserStore } from "@/pinia/stores/user"

const INITIAL_BACKOFF_MS = 3000
const MAX_BACKOFF_MS = 30000
const FALLBACK_POLL_MS = 30000
const POPUP_BIZ_TYPES = new Set([
  "SIGN_TASK",
  "AMENDMENT",
  "SEAL_PENDING",
  "ORG_JOIN_REQUEST",
  "MEMBER_CHANGE"
])

/** 全局共享的右侧通知抽屉显隐状态、未读数与刷新序号 */
export const notificationDrawerVisible = ref(false)
export const notificationUnreadCount = ref(0)
export const notificationRefreshSeq = ref(0)

/** 打开右侧站内通知抽屉并触发列表刷新 */
export function openNotificationDrawer() {
  notificationDrawerVisible.value = true
  notificationRefreshSeq.value += 1
}

/** 关闭右侧站内通知抽屉 */
export function closeNotificationDrawer() {
  notificationDrawerVisible.value = false
}

/** 同步全局未读通知角标数量 */
export function setNotificationUnreadCount(count: number) {
  notificationUnreadCount.value = Math.max(0, count)
}

/** 判断通知类型是否需要弹出右上角实时提醒 */
function shouldPopupNotification(item: NotificationItem): boolean {
  if (!item.bizType) {
    return true
  }
  return POPUP_BIZ_TYPES.has(item.bizType) || item.bizType.includes("SIGN") || item.bizType.includes("AMEND")
}

/** 构造 SSE 流请求地址（严格复用运行时 API 基础地址） */
function buildStreamUrl(): string {
  const baseUrl = getApiBaseUrl().replace(/\/+$/, "")
  return `${baseUrl}/notifications/stream`
}

/** 解析单个 SSE 文本块并提取 event: notification 的 JSON 载荷 */
function parseSseBlock(rawBlock: string): NotificationItem | null {
  const lines = rawBlock.split(/\r?\n/)
  let eventName = ""
  const dataLines: string[] = []

  for (const line of lines) {
    if (!line || line.startsWith(":")) {
      continue
    }
    if (line.startsWith("event:")) {
      eventName = line.slice(6).trim()
      continue
    }
    if (line.startsWith("data:")) {
      dataLines.push(line.slice(5).trim())
    }
  }

  if (dataLines.length === 0) {
    return null
  }
  if (eventName && eventName !== "notification") {
    return null
  }

  try {
    const parsed = JSON.parse(dataLines.join("\n")) as NotificationItem
    if (!parsed || typeof parsed !== "object" || typeof parsed.id !== "number") {
      return null
    }
    return parsed
  } catch {
    return null
  }
}

/** 订阅站内实时通知 SSE 流（附 30s 未读数降级轮询与断线指数退避重连） */
export function useNotificationStream() {
  const userStore = useUserStore()

  const seenIds = new Set<number>()
  let abortController: AbortController | null = null
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null
  let pollTimer: ReturnType<typeof setInterval> | null = null
  let backoffMs = INITIAL_BACKOFF_MS
  let lastUnreadCount = 0
  let disposed = false
  let running = false

  /** 弹出右上角站内通知卡片并支持点击打开右侧通知抽屉 */
  function showPopup(item: NotificationItem) {
    const orgLabel = item.orgName || (item.orgId ? `组织 #${item.orgId}` : "系统通知")
    const formatted = formatNotification(item)
    const notifyHandle = ElNotification({
      title: `[${orgLabel}] ${formatted.title}`,
      message: `${formatted.summary}（点击打开右侧信箱）`,
      type: item.bizType === "AMENDMENT" || item.bizType === "ORG_JOIN_REQUEST" ? "warning" : "info",
      position: "top-right",
      duration: 8000,
      onClick: () => {
        notifyHandle.close()
        openNotificationDrawer()
      }
    })
  }

  /** 去重处理新抵达的通知事件 */
  function handleIncomingNotification(item: NotificationItem, allowPopup = true) {
    if (seenIds.has(item.id)) {
      return
    }
    seenIds.add(item.id)
    notificationRefreshSeq.value += 1

    if (allowPopup && shouldPopupNotification(item)) {
      showPopup(item)
    }
  }

  /** 启动时静默预热已存在未读通知集合，避免刷新页面重复弹窗 */
  async function seedExistingUnread() {
    if (!getToken()) {
      return
    }
    try {
      const [countRes, listRes] = await Promise.all([
        getUnreadNotificationCountApi().catch(() => ({ data: { unreadCount: 0 } })),
        getNotificationsApi({
          pageNum: 1,
          pageSize: 20,
          readStatus: 0
        }).catch(() => ({ data: { records: [] as NotificationItem[] } }))
      ])

      lastUnreadCount = countRes.data?.unreadCount || 0
      setNotificationUnreadCount(lastUnreadCount)
      const records = listRes.data?.records || []
      for (const item of records) {
        seenIds.add(item.id)
      }
    } catch {
      // 初始化静默失败时不阻断 SSE 连接
    }
  }

  /** 30s 降级轮询未读数量，确保 Redis 或 SSE 不可用时仍能收到提醒 */
  async function pollUnreadFallback() {
    if (disposed || !getToken()) {
      return
    }
    try {
      const countRes = await getUnreadNotificationCountApi()
      const currentUnread = countRes.data?.unreadCount || 0

      // 仅在未读数增加时补拉最新未读通知，避免频繁查询列表接口
      if (currentUnread > lastUnreadCount) {
        const listRes = await getNotificationsApi({
          pageNum: 1,
          pageSize: 10,
          readStatus: 0
        })
        const records = listRes.data?.records || []
        for (const item of records) {
          handleIncomingNotification(item, true)
        }
      }
      lastUnreadCount = currentUnread
      setNotificationUnreadCount(currentUnread)
    } catch {
      // 降级轮询失败保持静默，等待下次周期重试
    }
  }

  /** 清理重连定时器 */
  function clearReconnectTimer() {
    if (reconnectTimer !== null) {
      clearTimeout(reconnectTimer)
      reconnectTimer = null
    }
  }

  /** 安排指数退避重连（3s -> 6s -> 12s -> 最大 30s） */
  function scheduleReconnect() {
    if (disposed || !getToken()) {
      return
    }
    clearReconnectTimer()
    const delay = backoffMs
    backoffMs = Math.min(backoffMs * 2, MAX_BACKOFF_MS)
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null
      connectStream()
    }, delay)
  }

  /** 使用原生 fetch + ReadableStream 建立带 Bearer 请求头的 SSE 长连接 */
  async function connectStream() {
    const token = getToken()
    if (disposed || !token) {
      return
    }

    abortController?.abort()
    const controller = new AbortController()
    abortController = controller

    try {
      const response = await fetch(buildStreamUrl(), {
        method: "GET",
        headers: {
          Accept: "text/event-stream",
          Authorization: `Bearer ${token}`
        },
        cache: "no-store",
        signal: controller.signal
      })

      if (response.status === 401 || response.status === 403) {
        return
      }
      if (!response.ok || !response.body) {
        scheduleReconnect()
        return
      }

      // 连接建立成功后重置退避间隔
      backoffMs = INITIAL_BACKOFF_MS

      const reader = response.body.getReader()
      const decoder = new TextDecoder("utf-8")
      let buffer = ""

      while (!disposed && !controller.signal.aborted) {
        const { done, value } = await reader.read()
        if (done) {
          break
        }

        buffer += decoder.decode(value, {
          stream: true
        })

        // 兼容 CRLF 与 LF 两种 SSE 消息分隔符
        const parts = buffer.split(/\r?\n\r?\n/)
        buffer = parts.pop() || ""

        for (const block of parts) {
          const item = parseSseBlock(block)
          if (item) {
            handleIncomingNotification(item, true)
            lastUnreadCount += 1
            setNotificationUnreadCount(lastUnreadCount)
          }
        }
      }

      if (!disposed && !controller.signal.aborted && getToken()) {
        scheduleReconnect()
      }
    } catch {
      if (!disposed && !controller.signal.aborted && getToken()) {
        scheduleReconnect()
      }
    }
  }

  /** 启动实时通知流与降级轮询 */
  async function start() {
    if (running || !getToken()) {
      return
    }
    running = true
    disposed = false
    backoffMs = INITIAL_BACKOFF_MS

    await seedExistingUnread()
    if (disposed || !getToken()) {
      running = false
      return
    }

    connectStream()
    if (pollTimer === null) {
      pollTimer = setInterval(pollUnreadFallback, FALLBACK_POLL_MS)
    }
  }

  /** 停止 SSE 长连接与所有定时器 */
  function stop() {
    running = false
    clearReconnectTimer()
    if (pollTimer !== null) {
      clearInterval(pollTimer)
      pollTimer = null
    }
    if (abortController) {
      abortController.abort()
      abortController = null
    }
    seenIds.clear()
    lastUnreadCount = 0
    setNotificationUnreadCount(0)
    notificationDrawerVisible.value = false
  }

  watch(
    () => userStore.token,
    (nextToken) => {
      if (nextToken) {
        start()
      } else {
        stop()
      }
    }
  )

  onMounted(() => {
    if (userStore.token) {
      start()
    }
  })

  onBeforeUnmount(() => {
    disposed = true
    stop()
  })
}
