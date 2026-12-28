/** 平台多组织角色标识（兼容历史三角色与组织内 RBAC 角色） */
export type UserRole = string

/** 精确 RBAC 权限码 */
export type PermissionCode
  = | "org:manage"
    | "org:member:manage"
    | "org:role:assign"
    | "org:seal:manage"
    | "org:invite:create"
    | "template:view"
    | "template:draft"
    | "template:publish"
    | "contract:view_all"
    | "contract:launch"
    | "contract:amend"
    | "contract:revoke"
    | "seal:company_stamp"
    | "evidence:view"
    | "audit:view"
    | "dashboard:view"

/** 组织成员状态 */
export type MemberStatus = "ACTIVE" | "LEFT" | "SUSPENDED" | "PENDING_APPROVAL"

/** 区块链存证执行模式：严格区分真实 FISCO BCOS 链与本地仿真 */
export type ChainMode = "FISCO" | "LOCAL"

/** 当前标签页工作空间模式：个人签约空间或组织工作空间 */
export type WorkspaceMode = "PERSONAL" | "ORG"

/** 合同业务归属范围：组织合同或个人点对点协议 */
export type ContractScopeType = "ORG" | "PERSONAL"

/** 合同生命周期状态 */
export type ContractStatus
  = | "DRAFT"
    | "PENDING_SEAL"
    | "PENDING_EMPLOYEE_SIGN"
    | "PENDING_SIGN"
    | "PARTIALLY_SIGNED"
    | "SIGNED"
    | "ON_CHAIN"
    | "EXPIRED"
    | "REJECTED"
    | "REVOKED"

/** 链上存证状态 */
export type EvidenceStatus = "CONFIRMED" | "PENDING" | "FAILED" | "NONE"

/** 签署任务状态 */
export type SignTaskStatus = "PENDING" | "WAITING" | "COMPLETED" | "REJECTED" | "CANCELLED"

/** 签署人状态 */
export type SignerStatus = "PENDING" | "SIGNED" | "REJECTED"

/** 合同文件验真结果 */
export type VerifyStatus = "MATCHED" | "TAMPERED" | "NOT_FOUND" | "CHAIN_MISMATCH"

/** 通用分页响应结构 */
export interface PageResult<T> {
  pageNum: number
  pageSize: number
  total: number
  records: T[]
}

/** 通用分页查询参数 */
export interface PageQuery {
  pageNum: number
  pageSize: number
  keyword?: string
}

/** 用户所属组织摘要（用于切换器、选组织页与历史存档） */
export interface OrgSummaryItem {
  orgId: number
  orgName: string
  logoUrl?: string | null
  orgEnabled?: boolean
  unifiedSocialCreditCode?: string | null
  memberId?: number | null
  deptId?: number | null
  deptName?: string | null
  memberStatus?: MemberStatus | string
  roleCodes?: string[]
  roleNames?: string[]
  pendingSignCount?: number
  joinedAt?: string | null
  leftAt?: string | null
}

/** 当前选中组织的权限上下文（GET /api/auth/current-context） */
export interface CurrentOrgContext {
  orgId: number
  orgName: string
  orgEnabled: boolean
  memberId: number
  deptId?: number | null
  memberStatus: MemberStatus | string
  roleCodes: string[]
  roleNames: string[]
  permissions: string[]
}

/** 全局用户资料（GET /api/auth/me） */
export interface UserProfile {
  userId: number
  username: string
  realName: string
  phone?: string | null
  email?: string | null
  avatarUrl?: string | null
  defaultOrgId?: number | null
  defaultWorkspaceType?: WorkspaceMode
  lastActiveOrgId?: number | null
  isVerifierEnabled?: boolean | number | null
  companyId?: number | null
  deptId?: number | null
  roleCode?: string | null
  employeeNo?: string | null
}

/** 我的组织列表响应（GET /api/auth/my-orgs） */
export interface MyOrgsPayload {
  activeOrgs: OrgSummaryItem[]
  historicalOrgs: OrgSummaryItem[]
  defaultOrgId?: number | null
  defaultWorkspaceType?: WorkspaceMode
  resolvedOrgId?: number | null
  resolvedWorkspaceType?: WorkspaceMode
}

/** 登录响应载荷（POST /api/auth/login） */
export interface LoginPayload {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  user: UserProfile
  defaultOrgId?: number | null
  defaultWorkspaceType?: WorkspaceMode
  resolvedOrgId?: number | null
  resolvedWorkspaceType?: WorkspaceMode
  activeOrgs: OrgSummaryItem[]
  historicalOrgs: OrgSummaryItem[]
}

/** 概览看板指标汇总 */
export interface DashboardSummary {
  orgId?: number | null
  orgName?: string | null
  totalContracts: number
  pendingSignContracts: number
  signedContracts: number
  onChainContracts: number
  totalAnchoredEvidences: number
  totalVerifications: number
  matchedVerifications: number
  tamperedVerifications: number
  avgPureChainMs: number
  avgTotalApiMs: number
  activeChainMode: ChainMode
  redisEnabled: boolean
  activeMemberCount?: number | null
  publishedTemplateCount?: number | null
  pendingAmendmentCount?: number | null
  pendingSignTaskCount?: number | null
  contractStatusBreakdown: Record<string, number>
}

/** 组织/企业主体信息 */
export interface OrganizationItem {
  id: number
  orgId?: number
  orgName?: string
  companyName?: string
  unifiedSocialCreditCode: string
  legalRepresentative: string
  contactPhone?: string | null
  contactEmail?: string | null
  address?: string | null
  sealImagePath?: string | null
  status: number | string
  createdAt?: string
  updatedAt?: string | null
}

/** 兼容旧引用别名 */
export type CompanyItem = OrganizationItem

/** 组织部门信息 */
export interface DepartmentItem {
  id: number
  orgId?: number
  companyId?: number
  parentId?: number | null
  deptName: string
  deptCode: string
  leaderName?: string | null
  sortOrder?: number | null
  status: number | string
  createdAt?: string
  updatedAt?: string | null
}

/** 组织成员信息（GET /api/org/members） */
export interface OrgMemberItem {
  id: number
  orgId?: number
  orgName?: string | null
  userId: number
  username?: string
  realName?: string
  employeeNo?: string | null
  deptId?: number | null
  deptName?: string | null
  phone?: string | null
  email?: string | null
  memberStatus?: MemberStatus | string
  status?: MemberStatus | string
  roleIds?: number[]
  roleCodes?: string[]
  roleNames?: string[]
  joinedAt?: string | null
  leftAt?: string | null
  createdAt?: string
  updatedAt?: string | null
}

/** 权限定义项（GET /api/org/permissions） */
export interface PermissionItem {
  id: number
  permissionCode: string
  permissionName: string
  moduleName?: string | null
  description?: string | null
}

/** 组织角色信息（GET /api/org/roles） */
export interface RoleItem {
  id: number
  orgId?: number | null
  roleCode: string
  roleName: string
  description?: string | null
  isSystem?: boolean | number | null
  permissionIds?: number[]
  permissionCodes?: string[]
  createdAt?: string
  updatedAt?: string | null
}

/** 组织或个人电子印章与签名 */
export interface SealItem {
  id: number
  orgId?: number
  scopeType?: "ORG" | "PERSONAL" | string | null
  ownerUserId?: number | null
  sealName: string
  sealType?: string | null
  sourceType?: "UPLOAD" | "HANDWRITTEN" | string | null
  sealNo?: string | null
  sealImagePath?: string | null
  imageBase64?: string | null
  isDefault?: boolean | number | null
  status: number | string
  createdAt?: string
  updatedAt?: string | null
}

/** 邀请链接与二维码记录（GET /api/invitations） */
export interface InvitationItem {
  id: number
  orgId?: number
  orgName?: string | null
  token?: string
  inviteToken?: string | null
  inviteUrl?: string | null
  inviteType?: string | null
  presetDeptId?: number | null
  presetDeptName?: string | null
  presetRoleId?: number | null
  presetRoleName?: string | null
  deptId?: number | null
  deptName?: string | null
  roleIds?: number[]
  roleCodes?: string[]
  roleNames?: string[]
  targetContractId?: number | null
  targetContractNo?: string | null
  targetContractTitle?: string | null
  contractId?: number | null
  contractNo?: string | null
  bindPhone?: string | null
  requireApproval?: number | null
  maxUses?: number | null
  usedCount?: number
  expireAt?: string | null
  status?: string | number
  remark?: string | null
  createdAt?: string
}

/** 公开邀请预览信息（GET /api/invitations/preview/{token}） */
export interface InvitationPreview {
  token?: string
  orgId?: number
  orgName?: string | null
  deptName?: string | null
  presetRoleName?: string | null
  roleCodes?: string[]
  roleNames?: string[]
  inviteType?: string | null
  hasContract?: boolean
  contractTitleMasked?: string | null
  bindPhoneMasked?: string | null
  requireApproval?: boolean
  contractId?: number | null
  contractNo?: string | null
  contractTitle?: string | null
  expireAt?: string | null
  remainingUses?: number | null
  valid: boolean
  invalidReason?: string | null
  message?: string | null
}

/** 接受邀请结果（POST /api/invitations/{token}/accept） */
export interface InvitationAcceptResult {
  orgId: number
  memberId: number
  memberStatus: string
  contractId?: number | null
  redirectPath?: string | null
}

/** 合同模板主信息 */
export interface ContractTemplateItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  companyId?: number | null
  templateCode: string
  templateName: string
  category?: string | null
  latestVersionNo?: number | null
  versionNo?: number | null
  latestPublishedVersionId?: number | null
  latestPublishedVersionNo?: number | null
  contentHtml?: string
  variablesSchema?: string | null
  filePath?: string | null
  templateHash?: string | null
  status: number | string
  createdBy?: number | null
  createdByMemberId?: number | null
  createdAt: string
  updatedAt?: string | null
}

/** 合同模板详情聚合响应（GET /api/templates/{id}、POST /api/templates） */
export interface TemplateDetailPayload {
  template: ContractTemplateItem
  latestVersion?: TemplateVersionItem | null
  versions?: TemplateVersionItem[]
}

/** 模板或合同上的归一化签名/公章框选区域（左上角原点，0..1 比例） */
export interface SignFieldItem {
  fieldId: string
  fieldType: "EMPLOYEE_SIGN" | "COMPANY_SEAL" | "PARTY_A_SIGN" | "PARTY_B_SIGN"
  label: string
  page: number
  xRatio: number
  yRatio: number
  wRatio: number
  hRatio: number
  required?: boolean
}

/** 合同模板版本记录 */
export interface TemplateVersionItem {
  id: number
  templateId: number
  orgId?: number | null
  versionNo: number
  versionTag?: string | null
  sourceType?: "HTML" | "FILE" | string
  sourceFileName?: string | null
  sourceFilePath?: string | null
  signFieldsJson?: string | null
  publishStatus?: "DRAFT" | "PUBLISHED" | "SUPERSEDED" | string
  status?: "DRAFT" | "PUBLISHED" | "SUPERSEDED" | "ARCHIVED" | string | number
  changeSummary?: string | null
  contentHtml?: string | null
  variablesSchema?: string | null
  templateFileName?: string | null
  templateFilePath?: string | null
  templateFileHash?: string | null
  fileName?: string | null
  fileHash?: string | null
  templateHash?: string | null
  chainMode?: ChainMode | null
  chainStatus?: EvidenceStatus | null
  chainEvidenceId?: string | null
  txHash?: string | null
  blockNumber?: number | null
  evidenceId?: string | null
  publishedAt?: string | null
  publishedByMemberId?: number | null
  publishedBy?: number | null
  createdBy?: number | null
  createdAt?: string
}

/** 劳动合同主记录 */
export interface ContractItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  companyId?: number | null
  contractNo: string
  title: string
  templateId?: number | null
  templateVersionId?: number | null
  templateVersionNo?: number | null
  templateHash?: string | null
  signFieldsJson?: string | null
  batchId?: number | null
  initiatorId?: number | null
  contractType?: string | null
  bizType?: string | null
  scopeType?: ContractScopeType
  status: ContractStatus
  currentVersionNo: number
  finalVersionId?: number | null
  chainStatus: EvidenceStatus
  finalFileHash?: string | null
  effectiveDate?: string | null
  expireDate?: string | null
  remark?: string | null
  createdAt: string
  updatedAt?: string | null
}

/** 批量发起任务批次记录 */
export interface ContractBatchItem {
  id: number
  orgId?: number
  batchNo?: string | null
  title?: string | null
  templateId?: number | null
  templateVersionId?: number | null
  templateVersionNo?: number | null
  totalCount: number
  successCount: number
  failedCount?: number
  status?: string
  createdBy?: number | null
  createdAt?: string
}

/** 合同有序签署方记录 */
export interface ContractSignerItem {
  id: number
  contractId: number
  userId?: number | null
  signerRole: string
  signerName: string
  signerPhone?: string | null
  signOrder: number
  signStatus: SignerStatus
  signDeadline?: string | null
  signedAt?: string | null
  createdAt: string
  updatedAt?: string | null
}

/** 合同不可变 PDF 版本记录 */
export interface ContractVersionItem {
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
  chainStatus: EvidenceStatus
  chainEvidenceId?: string | null
  prevEvidenceId?: string | null
  createdBy?: number | null
  createdAt: string
}

/** 合同全生命周期存证链时间线节点 */
export interface ContractTimelineItem {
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
  chainMode?: ChainMode | null
  txHash?: string | null
  blockNumber?: number | null
  operatorName?: string | null
  createdAt?: string | null
}

/** 合同变更协议记录 */
export interface ContractAmendmentItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  contractId: number
  contractNo?: string | null
  contractTitle?: string | null
  amendmentNo?: string | null
  amendmentType?: "AMENDMENT" | "TERMINATION" | string | null
  title: string
  reason?: string | null
  changeSummary?: string | null
  contentHtml?: string | null
  baseVersionNo?: number | null
  newVersionNo?: number | null
  baseVersionId?: number | null
  proposedVersionId?: number | null
  status: string
  decision?: string | null
  fileHash?: string | null
  sealedAt?: string | null
  sealedBy?: number | null
  employeeUserId?: number | null
  employeeName?: string | null
  employeeDecision?: string | null
  employeeComment?: string | null
  decidedAt?: string | null
  evidenceId?: string | null
  prevEvidenceId?: string | null
  chainMode?: ChainMode | null
  txHash?: string | null
  blockNumber?: number | null
  createdAt?: string
  updatedAt?: string | null
}

/** 签署任务记录 */
export interface SignTaskItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  taskNo: string
  contractId: number
  amendmentId?: number | null
  signerId: number
  taskType?: "SEAL_STAMP" | "EMPLOYEE_SIGN" | "AMENDMENT_CONFIRM" | string
  assigneeUserId?: number | null
  signOrder: number
  taskStatus: SignTaskStatus
  dueAt?: string | null
  completedAt?: string | null
  createdAt: string
  updatedAt?: string | null
}

/** 签署执行留痕记录 */
export interface SignRecordItem {
  id: number
  contractId: number
  taskId: number
  signerId: number
  userId: number
  versionId?: number | null
  signAction: string
  signType: string
  signatureImagePath?: string | null
  stampPage?: number | null
  stampX?: number | null
  stampY?: number | null
  signedFileHash?: string | null
  signComment?: string | null
  clientIp?: string | null
  userAgent?: string | null
  signedAt: string
}

/** 链上存证记录 */
export interface EvidenceItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  bizType?: string | null
  contractId: number
  versionId: number
  evidenceId: string
  prevEvidenceId?: string | null
  fileHash: string
  templateHash?: string | null
  chainMode: ChainMode
  networkName?: string | null
  groupId?: number | null
  contractAddress?: string | null
  txHash: string
  blockNumber: number
  blockHash?: string | null
  chainStatus: EvidenceStatus
  pureChainMs?: number | null
  totalApiMs?: number | null
  rawReceipt?: string | null
  anchoredBy?: number | null
  anchoredAt: string
  createdAt: string
}

/** 手动/自动上链存证返回载荷 */
export interface EvidenceAnchorResult {
  contractId: number
  contractNo: string
  versionId: number
  versionNo: number
  evidenceId: string
  prevEvidenceId?: string | null
  bizType?: string | null
  fileHash: string
  chainMode: ChainMode
  networkName?: string | null
  txHash: string
  blockNumber: number
  chainStatus: EvidenceStatus
  pureChainMs?: number | null
  totalApiMs?: number | null
  anchoredAt: string
}

/** 合同聚合详情响应 */
export interface ContractDetailPayload {
  contract: ContractItem
  signers: ContractSignerItem[]
  versions: ContractVersionItem[]
  tasks: SignTaskItem[]
  blockchainRecord?: EvidenceItem | null
  amendments?: ContractAmendmentItem[]
  timeline?: ContractTimelineItem[]
}

/** 执行电子签署响应 */
export interface SignExecuteResult {
  contractId: number
  contractNo: string
  contractStatus: ContractStatus
  taskId: number
  versionNo: number
  versionStage: string
  finalVersion: boolean
  signedFileHash: string
  anchorResponse?: EvidenceAnchorResult | null
}

/** 系统审计日志记录 */
export interface AuditLogItem {
  id: number
  traceId?: string | null
  orgId?: number | null
  orgName?: string | null
  companyId?: number | null
  userId?: number | null
  username?: string | null
  roleCode?: string | null
  roleCodes?: string[] | null
  permissionCode?: string | null
  bizType?: string | null
  contractId?: number | null
  moduleName: string
  actionName: string
  requestMethod?: string | null
  requestUri?: string | null
  requestParams?: string | null
  responseCode?: number | null
  success: number
  costMs?: number | null
  clientIp?: string | null
  userAgent?: string | null
  errorMessage?: string | null
  createdAt: string
}

/** 站内通知条目 */
export interface NotificationItem {
  id: number
  eventId?: string | null
  orgId?: number | null
  orgName?: string | null
  userId: number
  companyId?: number | null
  bizType: string
  bizId?: number | null
  targetPath?: string | null
  title: string
  content: string
  readStatus: number
  readAt?: string | null
  createdAt: string
}

/** 合同管理一级视图：按合同原件（模板）聚合的摘要行 */
export interface ContractOriginalSummaryItem {
  templateId: number
  templateCode: string
  templateName: string
  category?: string | null
  status: number | string
  sourceType?: string | null
  latestVersionNo?: number | null
  latestPublishedVersionId?: number | null
  latestPublishedVersionNo?: number | null
  latestPublishedHash?: string | null
  signFieldCount?: number | null
  managerView?: boolean | null
  totalContracts?: number | null
  signedMemberCount?: number | null
  pendingSealCount?: number | null
  pendingSignCount?: number | null
  pendingAmendmentCount?: number | null
  myContractId?: number | null
  myContractNo?: string | null
  myContractStatus?: ContractStatus | string | null
  myCurrentVersionNo?: number | null
  myPendingTaskId?: number | null
  myPendingTaskType?: string | null
  myAmendmentCount?: number | null
  latestActivityAt?: string | null
}

/** 合同管理二级视图：某份合同原件下的签署人员明细行 */
export interface OriginalParticipantItem {
  contractId: number
  contractNo: string
  title: string
  contractType?: string | null
  employeeMemberId?: number | null
  employeeUserId?: number | null
  employeeName?: string | null
  employeeUsername?: string | null
  employeeAvatarUrl?: string | null
  employeeNo?: string | null
  deptName?: string | null
  status: ContractStatus | string
  chainStatus?: EvidenceStatus | string | null
  currentVersionNo?: number | null
  effectiveVersionId?: number | null
  finalFileHash?: string | null
  amendmentCount?: number | null
  pendingTaskId?: number | null
  pendingTaskType?: string | null
  updatedAt?: string | null
  createdAt?: string | null
}

/** 合同管理一级视图：按（合同原件 × 签约人）聚合的最新签约记录 */
export interface ContractSignerPairItem {
  contractId: number
  contractNo: string
  title: string
  contractType?: string | null
  templateId?: number | null
  templateName?: string | null
  templateCode?: string | null
  category?: string | null
  employeeMemberId?: number | null
  employeeUserId?: number | null
  employeeName?: string | null
  employeeUsername?: string | null
  employeeAvatarUrl?: string | null
  employeeNo?: string | null
  deptName?: string | null
  status: ContractStatus | string
  chainStatus: EvidenceStatus | string
  currentVersionNo?: number | null
  finalFileHash?: string | null
  amendmentCount?: number | null
  contractCount?: number | null
  iterationCount?: number | null
  pendingTaskId?: number | null
  pendingTaskType?: string | null
  updatedAt?: string | null
  createdAt?: string | null
}

/** 实时文件验真响应载荷 */
export interface VerifyResponseItem {
  verifyRecordId: number
  orgId?: number | null
  orgName?: string | null
  bizType?: string | null
  contractId?: number | null
  contractNo?: string | null
  verifyResult: VerifyStatus
  uploadedFileName: string
  uploadedFileHash: string
  expectedFileHash?: string | null
  chainFileHash?: string | null
  templateHash?: string | null
  chainMode: ChainMode
  txHash?: string | null
  blockNumber?: number | null
  pureVerifyMs?: number | null
  totalApiMs?: number | null
  detailMessage?: string | null
  verifiedAt: string
}

/** 个人协议列表摘要项 */
export interface PersonalContractSummaryItem {
  id: number
  contractNo: string
  title: string
  contractType?: string | null
  status: ContractStatus | string
  chainStatus: EvidenceStatus | string
  currentVersionNo: number
  effectiveDate?: string | null
  expireDate?: string | null
  initiatorId?: number | null
  initiatorName?: string | null
  counterpartyUserId?: number | null
  counterpartyName?: string | null
  counterpartyPhone?: string | null
  inviteStatus?: string | null
  inviteToken?: string | null
  inviteExpireAt?: string | null
  myRole: "PARTY_A" | "PARTY_B"
  waitingForMe: boolean
  pendingAmendmentId?: number | null
  createdAt: string
  updatedAt?: string | null
}

/** 个人签约邀请记录 */
export interface PersonalInviteDTO {
  id: number
  contractId: number
  inviteToken: string
  bindPhone?: string | null
  expectedNameHint?: string | null
  maxUses: number
  usedCount: number
  claimedByUserId?: number | null
  claimedAt?: string | null
  expireAt: string
  status: string
  createdAt?: string | null
}

/** 公开个人签约邀请预览响应 */
export interface PersonalInvitePreviewResponse {
  contractTitleMasked?: string | null
  contractType?: string | null
  initiatorNameMasked?: string | null
  bindPhoneMasked?: string | null
  expectedNameHint?: string | null
  valid: boolean
  invalidReason?: string | null
  expireAt?: string | null
  contractStatus?: string | null
}

/** 个人协议全量详情响应 */
export interface PersonalContractDetailResponse {
  contract: ContractItem
  signers: ContractSignerItem[]
  versions: ContractVersionItem[]
  tasks: SignTaskItem[]
  signRecords: SignRecordItem[]
  amendments: ContractAmendmentItem[]
  blockchainRecord?: EvidenceItem | null
  activeInvite?: PersonalInviteDTO | null
  myRole: "PARTY_A" | "PARTY_B"
  canSign: boolean
  canCancel: boolean
  canAmend: boolean
  pendingAmendment?: ContractAmendmentItem | null
  pendingAmendmentCanDecide: boolean
}

/** 个人签约邀请认领响应 */
export interface PersonalClaimResponse {
  contractId: number
  contractNo?: string | null
  title?: string | null
  status?: ContractStatus | string | null
  taskId?: number | null
  myRole?: "PARTY_A" | "PARTY_B" | null
  redirectPath?: string | null
  alreadyClaimed?: boolean
}

/** 历史文件验真记录 */
export interface VerifyRecordItem {
  id: number
  orgId?: number | null
  orgName?: string | null
  contractId?: number | null
  blockchainRecordId?: number | null
  verifierUserId?: number | null
  verifySource?: string | null
  uploadedFileName: string
  uploadedFileHash: string
  expectedFileHash?: string | null
  verifyResult: VerifyStatus
  chainMode: ChainMode
  pureVerifyMs?: number | null
  totalApiMs?: number | null
  detailMessage?: string | null
  clientIp?: string | null
  verifiedAt: string
}
