import type { InvitationAcceptResult, InvitationItem, InvitationPreview } from "@@/types/domain"
import { request } from "@/http/axios"

export interface CreateInvitationPayload {
  inviteType: "JOIN_ORG" | "JOIN_AND_SIGN"
  presetDeptId?: number | null
  presetRoleId?: number | null
  targetContractId?: number | null
  bindPhone?: string
  requireApproval?: number
  maxUses?: number
  expireHours?: number
  expireAt?: string
  remark?: string
}

/** 查询当前组织的邀请链接与二维码列表 */
export function getInvitationsApi() {
  return request<ApiResponseData<InvitationItem[]>>({
    url: "/invitations",
    method: "get",
    silentError: true
  })
}

/** 创建新的组织邀请链接/二维码 */
export function createInvitationApi(data: CreateInvitationPayload) {
  return request<ApiResponseData<InvitationItem>>({
    url: "/invitations",
    method: "post",
    data
  })
}

/** 撤销指定邀请链接 */
export function revokeInvitationApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/invitations/${id}`,
    method: "delete"
  })
}

/** 免登录公开预览邀请详情与待认领合同 */
export function previewInvitationApi(token: string) {
  return request<ApiResponseData<InvitationPreview>>({
    url: `/invitations/preview/${encodeURIComponent(token)}`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 当前登录用户接受邀请并加入目标组织 */
export function acceptInvitationApi(token: string) {
  return request<ApiResponseData<InvitationAcceptResult>>({
    url: `/invitations/${encodeURIComponent(token)}/accept`,
    method: "post",
    skipOrgHeader: true
  })
}
