import type {
  ContractBatchItem,
  ContractDetailPayload,
  ContractItem,
  ContractOriginalSummaryItem,
  ContractSignerPairItem,
  ContractStatus,
  ContractTimelineItem,
  ContractVersionItem,
  EvidenceAnchorResult,
  OriginalParticipantItem,
  PageQuery,
  PageResult,
  SignRecordItem
} from "@@/types/domain"
import { request } from "@/http/axios"

export interface OrgRequestOptions {
  orgId?: number
  skipOrgHeader?: boolean
}

/** 构造支持显式覆盖 X-Org-Id 的请求头配置 */
function buildOrgOverrideOptions(options?: OrgRequestOptions) {
  if (options?.orgId) {
    return {
      skipOrgHeader: true,
      headers: {
        "X-Org-Id": String(options.orgId)
      }
    }
  }
  return {
    skipOrgHeader: options?.skipOrgHeader
  }
}

export interface ContractSignerPayload {
  userId?: number
  signerRole: string
  signerName: string
  signerPhone?: string
  signOrder: number
  signDeadline?: string
}

export interface CreateContractPayload {
  title: string
  templateId?: number
  templateVersionId?: number
  contractType?: string
  effectiveDate?: string
  expireDate?: string
  contentSummary?: string
  remark?: string
  signers: ContractSignerPayload[]
}

export interface BatchLaunchEmployeeItem {
  employeeMemberId?: number
  employeeUserId?: number
  employeeName: string
  employeePhone?: string
  title?: string
  effectiveDate?: string
  expireDate?: string
  signDeadline?: string
  remark?: string
  variables?: Record<string, unknown>
}

export interface BatchLaunchContractsPayload {
  templateVersionId: number
  title: string
  contractType?: string
  sealId?: number
  effectiveDate?: string
  expireDate?: string
  signDeadline?: string
  remark?: string
  autoSubmit?: boolean
  items: BatchLaunchEmployeeItem[]
}

/** 按（模板原件 × 签约人）扁平分页查询签约记录列表 */
export function getContractSignerPairsApi(params?: {
  keyword?: string
  status?: string
  templateId?: number | string
  pageNum?: number
  pageSize?: number
}) {
  return request<ApiResponseData<PageResult<ContractSignerPairItem>>>({
    url: "/contracts/signer-pairs",
    method: "get",
    params,
    silentError: true
  })
}

/** 按合同原件聚合查询合同管理一级列表（支持历史离职组织只读透传 X-Org-Id） */
export function getContractOriginalsApi(params?: { keyword?: string; orgId?: number; skipOrgHeader?: boolean }) {
  const queryParams = params?.keyword ? { keyword: params.keyword } : undefined
  const orgOpts = buildOrgOverrideOptions(params)
  return request<ApiResponseData<ContractOriginalSummaryItem[]>>({
    url: "/contracts/originals",
    method: "get",
    params: queryParams,
    skipOrgHeader: orgOpts.skipOrgHeader,
    headers: orgOpts.headers,
    silentError: true
  })
}

/** 查询指定合同原件下的签署人员明细列表（二级视图） */
export function getOriginalParticipantsApi(templateId: number | string) {
  return request<ApiResponseData<OriginalParticipantItem[]>>({
    url: `/contracts/originals/${templateId}/participants`,
    method: "get",
    silentError: true
  })
}

/** 分页查询当前组织合同列表 */
export function getContractListApi(params: PageQuery & { status?: ContractStatus | "" }) {
  return request<ApiResponseData<PageResult<ContractItem>>>({
    url: "/contracts",
    method: "get",
    params,
    silentError: true
  })
}

/** 创建草稿劳动合同并配置有序签署人 */
export function createContractApi(data: CreateContractPayload) {
  return request<ApiResponseData<ContractDetailPayload>>({
    url: "/contracts",
    method: "post",
    data
  })
}

/** 基于已发布模板版本批量发起劳动合同 */
export function batchLaunchContractsApi(data: BatchLaunchContractsPayload) {
  return request<ApiResponseData<ContractBatchItem>>({
    url: "/contracts/batch-launch",
    method: "post",
    data
  })
}

/** 查询当前组织批量发起合同批次记录 */
export function getContractBatchesApi(params?: Partial<PageQuery>) {
  return request<ApiResponseData<ContractBatchItem[] | PageResult<ContractBatchItem>>>({
    url: "/contracts/batches",
    method: "get",
    params,
    silentError: true
  })
}

/** 查询单个合同聚合详情 */
export function getContractDetailApi(id: number | string, options?: OrgRequestOptions) {
  const orgOpts = buildOrgOverrideOptions(options)
  return request<ApiResponseData<ContractDetailPayload>>({
    url: `/contracts/${id}`,
    method: "get",
    skipOrgHeader: orgOpts.skipOrgHeader,
    headers: orgOpts.headers,
    silentError: true
  })
}

/** 提交草稿合同进入顺序签署流程并激活首个签署任务 */
export function submitContractForSigningApi(id: number | string) {
  return request<ApiResponseData<ContractDetailPayload>>({
    url: `/contracts/${id}/submit`,
    method: "post"
  })
}

/** 撤销未上链锚定的合同 */
export function revokeContractApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/contracts/${id}`,
    method: "delete"
  })
}

/** 查询合同不可变版本列表 */
export function getContractVersionsApi(id: number | string) {
  return request<ApiResponseData<ContractVersionItem[]>>({
    url: `/contracts/${id}/versions`,
    method: "get",
    silentError: true
  })
}

/** 查询合同 v1 -> v2 -> ... 追加式生命周期存证时间线 */
export function getContractTimelineApi(id: number | string, options?: OrgRequestOptions) {
  const orgOpts = buildOrgOverrideOptions(options)
  return request<ApiResponseData<ContractTimelineItem[]>>({
    url: `/contracts/${id}/timeline`,
    method: "get",
    skipOrgHeader: orgOpts.skipOrgHeader,
    headers: orgOpts.headers,
    silentError: true
  })
}

/** 查询个人跨组织历史已签署合同存档（只读，不含模板库） */
export function getMyContractHistoryApi(params?: Partial<PageQuery>) {
  return request<ApiResponseData<ContractItem[] | PageResult<ContractItem>>>({
    url: "/contracts/my-history",
    method: "get",
    skipOrgHeader: true,
    params,
    silentError: true
  })
}

/** 查询合同签署执行记录列表 */
export function getContractSignRecordsApi(contractId: number | string, options?: OrgRequestOptions) {
  const orgOpts = buildOrgOverrideOptions(options)
  return request<ApiResponseData<SignRecordItem[]>>({
    url: `/sign/contracts/${contractId}/records`,
    method: "get",
    skipOrgHeader: orgOpts.skipOrgHeader,
    headers: orgOpts.headers,
    silentError: true
  })
}

/** 手动触发已签定稿合同上链存证 */
export function anchorContractEvidenceApi(contractId: number | string) {
  return request<ApiResponseData<EvidenceAnchorResult>>({
    url: `/blockchain/contracts/${contractId}/anchor`,
    method: "post"
  })
}

/** 下载指定版本合同 PDF 二进制流用于在线预览或本地保存 */
export function fetchContractVersionPdfBlobApi(id: number | string, versionNo: number, options?: OrgRequestOptions) {
  const orgOpts = buildOrgOverrideOptions(options)
  return request<Blob>({
    url: `/contracts/${id}/versions/${versionNo}/download`,
    method: "get",
    responseType: "blob",
    skipOrgHeader: orgOpts.skipOrgHeader,
    headers: orgOpts.headers,
    silentError: true
  })
}
