import type {
  NotificationItem,
  PageQuery,
  PageResult,
  SignExecuteResult,
  SignTaskItem,
  SignTaskStatus
} from "@@/types/domain"
import { request } from "@/http/axios"

export interface SignExecutePayload {
  signType?: string
  signatureImageBase64?: string
  stampPage?: number
  stampX?: number
  stampY?: number
  signComment?: string
  autoAnchorOnFinal?: boolean
}

export interface SealTaskPayload {
  sealId?: number
  stampPage?: number
  stampX?: number
  stampY?: number
  signComment?: string
}

export interface SignRejectPayload {
  reason: string
}

/** 查询当前登录用户分配到的签署任务列表 */
export function getMySignTasksApi(params?: { taskStatus?: SignTaskStatus | "" }) {
  return request<ApiResponseData<SignTaskItem[]>>({
    url: "/sign/tasks/my",
    method: "get",
    params,
    silentError: true
  })
}

/** 使用组织电子印章执行企业盖章任务 */
export function sealSignTaskApi(taskId: number | string, data?: SealTaskPayload) {
  return request<ApiResponseData<SignExecuteResult>>({
    url: `/sign/tasks/${taskId}/seal`,
    method: "post",
    data: data || {}
  })
}

/** 提交手写签名执行指定签署任务 */
export function executeSignTaskApi(taskId: number | string, data: SignExecutePayload) {
  return request<ApiResponseData<SignExecuteResult>>({
    url: `/sign/tasks/${taskId}/sign`,
    method: "post",
    data
  })
}

/** 拒签指定签署任务并提交理由 */
export function rejectSignTaskApi(taskId: number | string, data: SignRejectPayload) {
  return request<ApiResponseData<null>>({
    url: `/sign/tasks/${taskId}/reject`,
    method: "post",
    data
  })
}

export type NotificationCategory = "CONTRACT" | "ORG_APPLY" | "MEMBER_CHANGE"

/** 分页查询当前用户站内通知列表 */
export function getNotificationsApi(
  params: PageQuery & {
    readStatus?: 0 | 1
    orgId?: number
    category?: NotificationCategory | ""
  }
) {
  return request<ApiResponseData<PageResult<NotificationItem>>>({
    url: "/notifications",
    method: "get",
    params: {
      pageNum: params.pageNum,
      pageSize: params.pageSize,
      readStatus: params.readStatus,
      orgId: params.orgId,
      category: params.category || undefined
    },
    silentError: true
  })
}

/** 查询当前用户未读站内通知数量 */
export function getUnreadNotificationCountApi() {
  return request<ApiResponseData<{ unreadCount: number }>>({
    url: "/notifications/unread-count",
    method: "get",
    silentError: true
  })
}

/** 将单条站内通知标记为已读 */
export function markNotificationReadApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/notifications/${id}/read`,
    method: "post"
  })
}

/** 将当前用户全部站内通知标记为已读 */
export function markAllNotificationsReadApi() {
  return request<ApiResponseData<null>>({
    url: "/notifications/read-all",
    method: "post"
  })
}
