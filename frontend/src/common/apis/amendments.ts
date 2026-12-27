import type { ContractAmendmentItem } from "@@/types/domain"
import { request } from "@/http/axios"

export interface CreateAmendmentPayload {
  reason: string
  diffSummaryJson?: string
  contentSummary?: string
}

export interface SealAmendmentPayload {
  sealId?: number
  comment?: string
}

export interface EmployeeAmendmentDecisionPayload {
  decision: "ACCEPTED" | "REJECTED"
  comment?: string
  signType?: string
  signatureImageBase64?: string
  stampPage?: number
  stampX?: number
  stampY?: number
}

/** 查询合同变更协议列表（可选按状态或合同 ID 筛选） */
export function getAmendmentsApi(params?: { decision?: string; contractId?: number }) {
  return request<ApiResponseData<ContractAmendmentItem[]>>({
    url: "/amendments",
    method: "get",
    params,
    silentError: true
  })
}

/** 基于指定合同发起变更协议草稿 */
export function createAmendmentApi(contractId: number | string, data: CreateAmendmentPayload) {
  return request<ApiResponseData<ContractAmendmentItem>>({
    url: `/contracts/${contractId}/amendments`,
    method: "post",
    data
  })
}

/** 企业对合同变更协议执行盖章定稿 */
export function sealAmendmentApi(amendmentId: number | string, data?: SealAmendmentPayload) {
  return request<ApiResponseData<ContractAmendmentItem>>({
    url: `/amendments/${amendmentId}/seal`,
    method: "post",
    data: data || {}
  })
}

/** 员工对合同变更协议提交同意或拒绝决定 */
export function employeeDecisionAmendmentApi(amendmentId: number | string, data: EmployeeAmendmentDecisionPayload) {
  return request<ApiResponseData<ContractAmendmentItem>>({
    url: `/amendments/${amendmentId}/employee-decision`,
    method: "post",
    data
  })
}
