import type { CreateSealPayload } from "@@/apis/seals"
import type { SealItem } from "@@/types/domain"
import { request } from "@/http/axios"

/** 个人签约协议类型枚举 */
export type PersonalContractType = "RENTAL" | "LOAN" | "TRADE" | "SERVICE" | "OTHER"

/** 个人签约列表页筛选标签 */
export type PersonalContractFilter = "ALL" | "PENDING_ME" | "WAITING_OTHER" | "COMPLETED"

/** 个人合同签署角色 */
export type PersonalRole = "PARTY_A" | "PARTY_B"

/** 个人合同归一化签名框类型 */
export type PersonalSignFieldType = "PARTY_A_SIGN" | "PARTY_B_SIGN"

/** 个人合同签名框坐标定义（左上角原点，0..1 归一化比例） */
export interface PersonalSignFieldItem {
  fieldId: string
  fieldType: PersonalSignFieldType
  label: string
  page: number
  xRatio: number
  yRatio: number
  wRatio: number
  hRatio: number
  required?: boolean
}

/** 个人签约列表查询参数 */
export interface PersonalContractListParams {
  filter?: PersonalContractFilter | string
  contractType?: PersonalContractType | string
  keyword?: string
  pageNum?: number
  pageSize?: number
}

/** 个人签约通用分页结果 */
export interface PersonalPageResult<T> {
  pageNum: number
  pageSize: number
  total: number
  records: T[]
}

/** 个人合同邀请链接与二维码信息 */
export interface PersonalInviteInfo {
  id?: number
  token?: string | null
  inviteToken?: string | null
  inviteUrl?: string | null
  bindPhone?: string | null
  bindPhoneMasked?: string | null
  expectedNameHint?: string | null
  expireAt?: string | null
  status?: string | null
  maxUses?: number | null
  usedCount?: number | null
  claimedAt?: string | null
  claimedByUserId?: number | null
  valid?: boolean
}

/** 个人合同主记录 */
export interface PersonalContractItem {
  id: number
  orgId?: number | null
  contractNo: string
  title: string
  contractType?: PersonalContractType | string | null
  bizType?: string | null
  status: string
  currentVersionNo: number
  chainStatus: string
  finalFileHash?: string | null
  templateHash?: string | null
  signFieldsJson?: string | null
  effectiveDate?: string | null
  expireDate?: string | null
  remark?: string | null
  initiatorId?: number | null
  initiatorName?: string | null
  initiatorAvatarUrl?: string | null
  partyAUserId?: number | null
  partyAName?: string | null
  partyBUserId?: number | null
  partyBName?: string | null
  counterpartyUserId?: number | null
  counterpartyName?: string | null
  counterpartyAvatarUrl?: string | null
  counterpartyPhone?: string | null
  counterpartyStatus?: string | null
  inviteStatus?: string | null
  waitingForMe?: boolean
  myRole?: PersonalRole | string | null
  canSign?: boolean
  canCancel?: boolean
  canAmend?: boolean
  activeInvite?: PersonalInviteInfo | null
  inviteToken?: string | null
  inviteUrl?: string | null
  inviteExpireAt?: string | null
  bindPhoneMasked?: string | null
  expectedNameHint?: string | null
  pendingAmendmentId?: number | null
  pendingAmendmentCanDecide?: boolean
  createdAt: string
  updatedAt?: string | null
}

/** 个人合同签署方记录 */
export interface PersonalSignerItem {
  id: number
  contractId: number
  userId?: number | null
  signerRole: string
  signerName: string
  signerPhone?: string | null
  signOrder: number
  signStatus: string
  signDeadline?: string | null
  signedAt?: string | null
  createdAt?: string
  updatedAt?: string | null
}

/** 个人合同版本记录 */
export interface PersonalContractVersionItem {
  id: number
  contractId: number
  versionNo: number
  versionType?: string | null
  versionStage: string
  parentVersionId?: number | null
  amendmentId?: number | null
  bizType?: string | null
  fileName: string
  filePath?: string | null
  fileSize?: number | null
  fileHash: string
  templateHash?: string | null
  isFinal: number
  chainStatus: string
  chainEvidenceId?: string | null
  prevEvidenceId?: string | null
  createdBy?: number | null
  createdAt: string
}

/** 个人合同签署留痕记录 */
export interface PersonalSignRecordItem {
  id: number
  contractId: number
  taskId?: number | null
  signerId: number
  userId?: number | null
  versionId?: number | null
  signAction: string
  signType: string
  signedFileHash?: string | null
  signComment?: string | null
  clientIp?: string | null
  signedAt: string
}

/** 个人合同链上存证记录 */
export interface PersonalEvidenceItem {
  id: number
  orgId?: number | null
  bizType?: string | null
  contractId: number
  versionId: number
  evidenceId: string
  prevEvidenceId?: string | null
  fileHash: string
  templateHash?: string | null
  chainMode: "FISCO" | "LOCAL"
  networkName?: string | null
  groupId?: number | null
  contractAddress?: string | null
  txHash: string
  blockNumber: number
  blockHash?: string | null
  chainStatus: string
  pureChainMs?: number | null
  totalApiMs?: number | null
  anchoredBy?: number | null
  anchoredAt: string
  createdAt: string
}

/** 个人合同时间线节点 */
export interface PersonalTimelineItem {
  id?: number | string
  versionNo?: number | null
  bizType?: string | null
  eventType?: string | null
  title?: string | null
  description?: string | null
  fileHash?: string | null
  templateHash?: string | null
  evidenceId?: string | null
  prevEvidenceId?: string | null
  chainMode?: "FISCO" | "LOCAL" | null
  txHash?: string | null
  blockNumber?: number | null
  operatorName?: string | null
  createdAt?: string | null
}

/** 个人合同变更或解除协议记录 */
export interface PersonalAmendmentItem {
  id: number
  contractId: number
  amendmentNo?: string | null
  amendmentType?: "AMENDMENT" | "TERMINATION" | string | null
  title?: string | null
  reason?: string | null
  diffSummaryJson?: string | null
  changeSummary?: string | null
  status: string
  decision?: string | null
  initiatorUserId?: number | null
  initiatorName?: string | null
  initiatorRole?: string | null
  counterpartyUserId?: number | null
  counterpartyName?: string | null
  counterpartyComment?: string | null
  fileHash?: string | null
  evidenceId?: string | null
  prevEvidenceId?: string | null
  chainMode?: "FISCO" | "LOCAL" | null
  txHash?: string | null
  blockNumber?: number | null
  canDecide?: boolean
  createdAt?: string
  updatedAt?: string | null
  decidedAt?: string | null
}

/** 个人合同聚合详情载荷 */
export interface PersonalContractDetailPayload {
  contract: PersonalContractItem
  myRole?: PersonalRole | string | null
  canSign?: boolean
  canCancel?: boolean
  canAmend?: boolean
  pendingAmendment?: PersonalAmendmentItem | null
  pendingAmendmentCanDecide?: boolean
  signers: PersonalSignerItem[]
  versions: PersonalContractVersionItem[]
  signRecords?: PersonalSignRecordItem[]
  blockchainRecord?: PersonalEvidenceItem | null
  amendments?: PersonalAmendmentItem[]
  timeline?: PersonalTimelineItem[]
  activeInvite?: PersonalInviteInfo | null
}

/** 个人签约邀请公开预览载荷 */
export interface PersonalInvitePreview {
  token?: string
  contractId?: number | null
  contractNo?: string | null
  contractTitleMasked?: string | null
  contractTitle?: string | null
  contractType?: PersonalContractType | string | null
  initiatorNameMasked?: string | null
  bindPhoneMasked?: string | null
  expectedNameHint?: string | null
  expireAt?: string | null
  contractStatus?: string | null
  status?: string | null
  valid: boolean
  invalidReason?: string | null
  message?: string | null
}

/** 认领个人签约邀请结果 */
export interface PersonalInviteClaimResult {
  contractId: number
  contractNo?: string | null
  redirectPath?: string | null
  myRole?: PersonalRole | string | null
}

/** 个人签约乙方签署请求 */
export interface PersonalSignPayload {
  signatureImageBase64: string
  signComment?: string
}

/** 个人合同签署响应 */
export interface PersonalSignResult {
  contractId: number
  contractNo?: string | null
  contractStatus?: string | null
  versionNo?: number | null
  signedFileHash?: string | null
  evidenceId?: string | null
  blockNumber?: number | null
  txHash?: string | null
}

/** 重新生成个人签约邀请链接请求 */
export interface PersonalRegenerateInvitePayload {
  bindPhone?: string
  expectedNameHint?: string
  expireHours?: number
}

/** 发起个人合同变更或解除协议请求 */
export interface PersonalCreateAmendmentPayload {
  amendmentType: "AMENDMENT" | "TERMINATION"
  reason: string
  diffSummaryJson?: string
}

/** 个人合同变更或解除协议决定请求 */
export interface PersonalDecideAmendmentPayload {
  decision: "ACCEPTED" | "REJECTED"
  signatureImageBase64?: string
  comment?: string
}

/** 个人常用合同模板记录 */
export interface PersonalTemplateItem {
  id: number
  templateCode: string
  templateName: string
  category?: string | null
  versionId?: number | null
  versionNo?: number | null
  sourceFileName?: string | null
  templateFileHash?: string | null
  signFieldsJson?: string | null
  signFieldCount?: number | null
  usageCount?: number | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 更新个人常用合同模板请求载荷 */
export interface PersonalTemplateUpdatePayload {
  templateName?: string
  category?: string
  signFieldsJson?: string
}

/** 个人协议类型下拉选项 */
export const PERSONAL_CONTRACT_TYPE_OPTIONS: Array<{
  value: PersonalContractType
  label: string
}> = [
  {
    value: "RENTAL",
    label: "房屋租赁"
  },
  {
    value: "LOAN",
    label: "借款协议"
  },
  {
    value: "TRADE",
    label: "买卖交易"
  },
  {
    value: "SERVICE",
    label: "个人劳务"
  },
  {
    value: "OTHER",
    label: "其他协议"
  }
]

const PERSONAL_TYPE_LABEL_MAP: Record<string, string> = {
  RENTAL: "房屋租赁",
  LOAN: "借款协议",
  TRADE: "买卖交易",
  SERVICE: "个人劳务",
  OTHER: "其他协议"
}

const PERSONAL_ROLE_LABEL_MAP: Record<string, string> = {
  PARTY_A: "甲方",
  PARTY_B: "乙方",
  INITIATOR: "甲方",
  COUNTERPARTY: "乙方"
}

/** 将个人协议类型枚举转换为中文名称 */
export function formatPersonalContractType(raw?: string | null): string {
  if (!raw) {
    return "其他协议"
  }
  const key = raw.trim().toUpperCase()
  return PERSONAL_TYPE_LABEL_MAP[key] || raw.trim()
}

/** 将个人签约角色枚举转换为中文标签 */
export function formatPersonalRoleLabel(role?: string | null): string {
  if (!role) {
    return "-"
  }
  const key = role.trim().toUpperCase()
  return PERSONAL_ROLE_LABEL_MAP[key] || role.trim()
}

/** 将个人协议对方状态汇总为简明展示文本 */
export function formatCounterpartyStatus(item: PersonalContractItem): string {
  const displayName = item.myRole === "PARTY_B"
    ? (item.initiatorName || item.partyAName || item.counterpartyName)
    : (item.counterpartyName || item.partyBName)
  if (item.chainStatus === "CONFIRMED" || item.status === "ON_CHAIN") {
    return displayName ? `${displayName} · 已上链` : "已上链"
  }
  if (displayName) {
    return displayName
  }
  if (item.counterpartyUserId || item.counterpartyStatus === "CLAIMED" || item.inviteStatus === "CLAIMED") {
    return "已认领待签"
  }
  return "待认领"
}

/** 分页查询当前登录用户的个人签约合同列表 */
export function getPersonalContractsApi(params: PersonalContractListParams = {}) {
  return request<ApiResponseData<PersonalPageResult<PersonalContractItem> | PersonalContractItem[]>>({
    url: "/personal/contracts",
    method: "get",
    params,
    skipOrgHeader: true,
    silentError: true
  })
}

/** 上传协议文件并由甲方完成签署发起个人签约 */
export function createPersonalContractApi(formData: FormData) {
  return request<ApiResponseData<PersonalContractDetailPayload | PersonalContractItem>>({
    url: "/personal/contracts",
    method: "post",
    data: formData,
    skipOrgHeader: true
  })
}

/** 查询个人签约合同聚合详情 */
export function getPersonalContractDetailApi(id: number | string) {
  return request<ApiResponseData<PersonalContractDetailPayload>>({
    url: `/personal/contracts/${id}`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 查询个人签约合同生命周期时间线 */
export function getPersonalContractTimelineApi(id: number | string) {
  return request<ApiResponseData<PersonalTimelineItem[]>>({
    url: `/personal/contracts/${id}/timeline`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 查询个人签约合同完整链上存证历史链表 */
export function getPersonalContractEvidenceHistoryApi(id: number | string) {
  return request<ApiResponseData<PersonalEvidenceItem[]>>({
    url: `/personal/contracts/${id}/evidence-history`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 下载指定版本个人签约合同 PDF 二进制流 */
export function fetchPersonalVersionPdfBlobApi(id: number | string, versionNo: number) {
  return request<Blob>({
    url: `/personal/contracts/${id}/versions/${versionNo}/download`,
    method: "get",
    responseType: "blob",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 乙方执行手写签名并触发定稿上链存证 */
export function signPersonalContractApi(id: number | string, data: PersonalSignPayload) {
  return request<ApiResponseData<PersonalContractDetailPayload>>({
    url: `/personal/contracts/${id}/sign`,
    method: "post",
    data,
    skipOrgHeader: true
  })
}

/** 取消尚未定稿上链的个人签约合同 */
export function cancelPersonalContractApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/personal/contracts/${id}/cancel`,
    method: "post",
    skipOrgHeader: true
  })
}

/** 重新生成个人签约对方邀请二维码与链接 */
export function regeneratePersonalInviteApi(id: number | string, data: PersonalRegenerateInvitePayload) {
  return request<ApiResponseData<PersonalInviteInfo>>({
    url: `/personal/contracts/${id}/invites/regenerate`,
    method: "post",
    data,
    skipOrgHeader: true
  })
}

/** 发起个人合同变更协议或解除协议 */
export function createPersonalAmendmentApi(id: number | string, data: PersonalCreateAmendmentPayload) {
  return request<ApiResponseData<PersonalContractDetailPayload>>({
    url: `/personal/contracts/${id}/amendments`,
    method: "post",
    data,
    skipOrgHeader: true
  })
}

/** 处理对方发起的个人合同变更或解除协议 */
export function decidePersonalAmendmentApi(amendmentId: number | string, data: PersonalDecideAmendmentPayload) {
  return request<ApiResponseData<PersonalContractDetailPayload>>({
    url: `/personal/amendments/${amendmentId}/decision`,
    method: "post",
    data,
    skipOrgHeader: true
  })
}

/** 免登录公开预览个人签约邀请脱敏信息 */
export function previewPersonalInviteApi(token: string) {
  return request<ApiResponseData<PersonalInvitePreview>>({
    url: `/personal/invites/preview/${encodeURIComponent(token)}`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 当前登录用户认领个人签约邀请并绑定乙方身份 */
export function claimPersonalInviteApi(token: string) {
  return request<ApiResponseData<PersonalInviteClaimResult>>({
    url: `/personal/invites/${encodeURIComponent(token)}/claim`,
    method: "post",
    skipOrgHeader: true
  })
}

/** 查询当前登录用户的个人常用合同模板列表 */
export function getPersonalTemplatesApi(params: { category?: string, keyword?: string } = {}) {
  return request<ApiResponseData<PersonalTemplateItem[]>>({
    url: "/personal/templates",
    method: "get",
    params,
    skipOrgHeader: true,
    silentError: true
  })
}

/** 查询指定个人常用合同模板详情 */
export function getPersonalTemplateDetailApi(id: number | string) {
  return request<ApiResponseData<PersonalTemplateItem>>({
    url: `/personal/templates/${id}`,
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 下载指定个人常用合同模板原件 PDF 文件流 */
export function fetchPersonalTemplatePdfBlobApi(id: number | string) {
  return request<Blob>({
    url: `/personal/templates/${id}/file`,
    method: "get",
    responseType: "blob",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 上传文件并创建个人常用合同模板 */
export function createPersonalTemplateApi(formData: FormData) {
  return request<ApiResponseData<PersonalTemplateItem>>({
    url: "/personal/templates",
    method: "post",
    data: formData,
    skipOrgHeader: true
  })
}

/** 更新个人常用合同模板元数据及签名框配置 */
export function updatePersonalTemplateApi(id: number | string, data: PersonalTemplateUpdatePayload) {
  return request<ApiResponseData<PersonalTemplateItem>>({
    url: `/personal/templates/${id}`,
    method: "put",
    data,
    skipOrgHeader: true
  })
}

/** 删除指定个人常用合同模板 */
export function deletePersonalTemplateApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/personal/templates/${id}`,
    method: "delete",
    skipOrgHeader: true
  })
}

/** 查询当前登录用户的个人印章与签名列表 */
export function getPersonalSealsApi() {
  return request<ApiResponseData<SealItem[]>>({
    url: "/personal/seals",
    method: "get",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 新增个人印章或手写签名 */
export function createPersonalSealApi(data: CreateSealPayload) {
  return request<ApiResponseData<SealItem>>({
    url: "/personal/seals",
    method: "post",
    data,
    skipOrgHeader: true
  })
}

/** 以鉴权 blob 方式拉取个人印章或签名预览图片 */
export function getPersonalSealImageBlobApi(id: number | string) {
  return request<Blob>({
    url: `/personal/seals/${id}/image`,
    method: "get",
    responseType: "blob",
    skipOrgHeader: true,
    silentError: true
  })
}

/** 更新个人印章或签名启用/停用状态 */
export function updatePersonalSealStatusApi(id: number | string, status: number | string) {
  return request<ApiResponseData<SealItem>>({
    url: `/personal/seals/${id}/status`,
    method: "put",
    data: {
      status
    },
    skipOrgHeader: true
  })
}

/** 软删除指定个人印章或签名 */
export function deletePersonalSealApi(id: number | string) {
  return request<ApiResponseData<null>>({
    url: `/personal/seals/${id}`,
    method: "delete",
    skipOrgHeader: true
  })
}
