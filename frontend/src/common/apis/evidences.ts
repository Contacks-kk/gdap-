import type { EvidenceItem, PageQuery, PageResult } from "@@/types/domain"
import { request } from "@/http/axios"

/** 分页查询链上存证记录 */
export function getEvidenceListApi(params: Pick<PageQuery, "pageNum" | "pageSize"> & { bizType?: string }) {
  return request<ApiResponseData<PageResult<EvidenceItem>>>({
    url: "/blockchain/records",
    method: "get",
    params,
    silentError: true
  })
}

/** 按合同 ID 查询最新区块链存证记录 */
export function getContractEvidenceApi(contractId: number | string) {
  return request<ApiResponseData<EvidenceItem>>({
    url: `/blockchain/contracts/${contractId}/evidence`,
    method: "get",
    silentError: true
  })
}

/** 按合同 ID 查询追加式完整链上存证历史（含 prevEvidenceId 链表） */
export function getContractEvidenceHistoryApi(contractId: number | string) {
  return request<ApiResponseData<EvidenceItem[]>>({
    url: `/blockchain/contracts/${contractId}/history`,
    method: "get",
    silentError: true
  })
}
