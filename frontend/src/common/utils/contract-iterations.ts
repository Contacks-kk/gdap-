import { formatSignAction, formatSignerRole, formatSignType } from "@@/utils/contract-labels"

/** 迭代分组所需的最小版本结构（兼容组织合同与个人合同） */
export interface IterationSourceVersion {
  id: number
  versionNo: number
  versionType?: string | null
  versionStage: string
  amendmentId?: number | null
  fileName: string
  fileHash: string
  isFinal: number
  chainStatus: string
  createdAt: string
}

/** 迭代分组所需的最小变更协议结构 */
export interface IterationSourceAmendment {
  id: number
  amendmentNo?: string | null
  amendmentType?: string | null
  title?: string | null
  reason?: string | null
  decision?: string | null
  status?: string | null
  baseVersionId?: number | null
  proposedVersionId?: number | null
  decidedAt?: string | null
  createdAt?: string | null
}

/** 迭代分组所需的最小签署人结构 */
export interface IterationSourceSigner {
  id: number
  signerRole: string
  signerName: string
  signOrder: number
  signStatus: string
  signDeadline?: string | null
  signedAt?: string | null
}

/** 迭代分组所需的最小签署留痕结构 */
export interface IterationSourceSignRecord {
  id: number
  signerId: number
  versionId?: number | null
  signAction: string
  signType: string
  signedFileHash?: string | null
  signComment?: string | null
  clientIp?: string | null
  signedAt: string
}

/** 单次迭代中的签署方视图 */
export interface IterationPartyView {
  key: string
  signerId: number
  roleLabel: string
  name: string
  signOrder: number
  status: string
  actionLabel: string
  methodLabel: string
  timeText: string
  clientIp?: string | null
  signComment?: string | null
  signedFileHash?: string | null
  hasRecord: boolean
}

/** 合并后的单次签约迭代节点 */
export interface ContractIterationNode {
  seq: number
  key: string
  label: string
  summary: string
  isLatest: boolean
  isInitial: boolean
  isFinalized: boolean
  anchored: boolean
  amendmentId: number | null
  amendmentType: string | null
  originalVersion: IterationSourceVersion
  signedVersion: IterationSourceVersion
  hasDistinctOriginal: boolean
  versionIds: number[]
  displayTime: string
  shortTime: string
  parties: IterationPartyView[]
}

/** 判定版本是否为已定稿最终版 */
function isFinalVersion(version: IterationSourceVersion): boolean {
  return version.isFinal === 1 || (version.versionStage || "").toUpperCase() === "FINAL_SIGNED"
}

/** 将完整时间戳格式化为紧凑的 MM-DD HH:mm */
function formatCompactTime(raw?: string | null): string {
  if (!raw) {
    return ""
  }
  const normalized = raw.trim().replace("T", " ")
  const match = normalized.match(/^\d{4}-(\d{2}-\d{2}) (\d{2}:\d{2})/)
  if (match) {
    return `${match[1]} ${match[2]}`
  }
  return normalized.slice(0, 16)
}

/** 根据版本、变更协议匹配该轮次关联的变更实体 */
function matchAmendment(
  amendmentId: number | null,
  versionIds: Set<number>,
  amendments: IterationSourceAmendment[]
): IterationSourceAmendment | null {
  if (amendmentId !== null) {
    const direct = amendments.find(item => item.id === amendmentId)
    if (direct) {
      return direct
    }
  }
  return amendments.find(item => item.proposedVersionId != null && versionIds.has(item.proposedVersionId)) || null
}

/** 构建某次迭代对应的签订双方明细列表 */
function buildIterationParties(
  isInitial: boolean,
  versionIds: Set<number>,
  amendment: IterationSourceAmendment | null,
  signers: IterationSourceSigner[],
  signRecords: IterationSourceSignRecord[]
): IterationPartyView[] {
  const sortedSigners = [...signers].sort((a, b) => (a.signOrder || 0) - (b.signOrder || 0))
  const bucketRecords = signRecords.filter(rec => rec.versionId != null && versionIds.has(rec.versionId))

  // 若存在精确关联到本轮版本的留痕，优先按留痕还原双方签章时间与方式
  if (bucketRecords.length > 0) {
    const latestBySigner = new Map<number, IterationSourceSignRecord>()
    for (const rec of bucketRecords) {
      latestBySigner.set(rec.signerId, rec)
    }

    return sortedSigners.map((signer, idx) => {
      const rec = latestBySigner.get(signer.id)
      if (rec) {
        return {
          key: `p-${signer.id}-${rec.id}`,
          signerId: signer.id,
          roleLabel: formatSignerRole(signer.signerRole),
          name: signer.signerName || "待认领",
          signOrder: signer.signOrder || idx + 1,
          status: rec.signAction === "REJECT" ? "REJECTED" : "SIGNED",
          actionLabel: formatSignAction(rec.signAction),
          methodLabel: formatSignType(rec.signType),
          timeText: formatCompactTime(rec.signedAt),
          clientIp: rec.clientIp,
          signComment: rec.signComment,
          signedFileHash: rec.signedFileHash,
          hasRecord: true
        }
      }

      // 变更轮次可能仅记录单方确认动作，另一方以发起/待确认状态补齐双方视图
      const fallbackStatus = isInitial
        ? (signer.signStatus || "PENDING")
        : (idx === 0 && amendment ? "SIGNED" : (amendment?.decision === "REJECTED" ? "REJECTED" : "PENDING"))
      return {
        key: `p-${signer.id}-pending`,
        signerId: signer.id,
        roleLabel: formatSignerRole(signer.signerRole),
        name: signer.signerName || "待认领",
        signOrder: signer.signOrder || idx + 1,
        status: fallbackStatus,
        actionLabel: fallbackStatus === "SIGNED" ? "发起修订" : (fallbackStatus === "REJECTED" ? "已拒签" : "待签署"),
        methodLabel: fallbackStatus === "SIGNED" ? "修订发起" : "待处理",
        timeText: fallbackStatus === "SIGNED"
          ? formatCompactTime(isInitial ? signer.signedAt : amendment?.createdAt)
          : (signer.signDeadline ? `截止 ${formatCompactTime(signer.signDeadline)}` : "待对方处理"),
        hasRecord: false
      }
    })
  }

  // 无精确版本留痕时，首轮回退至签署人主表状态，后续变更轮次根据协议决策状态展示
  return sortedSigners.map((signer, idx) => {
    const decision = (amendment?.decision || amendment?.status || "").toUpperCase()
    const status = isInitial
      ? (signer.signStatus || "PENDING")
      : (decision === "ACCEPTED" ? "SIGNED" : (decision === "REJECTED" ? "REJECTED" : (idx === 0 ? "SIGNED" : "PENDING")))
    const rawTime = isInitial
      ? signer.signedAt
      : (idx === 0 ? amendment?.createdAt : amendment?.decidedAt)

    return {
      key: `p-${signer.id}-fallback`,
      signerId: signer.id,
      roleLabel: formatSignerRole(signer.signerRole),
      name: signer.signerName || "待认领",
      signOrder: signer.signOrder || idx + 1,
      status,
      actionLabel: status === "SIGNED" ? "完成签署" : (status === "REJECTED" ? "已拒签" : "待签署"),
      methodLabel: isInitial ? "电子签章" : (idx === 0 ? "发起变更" : "变更确认"),
      timeText: formatCompactTime(rawTime) || "尚未签署",
      hasRecord: false
    }
  })
}

/** 将底层多步版本记录（如 v1–v6）按签约轮次合并为迭代列表（最新在前） */
export function buildContractIterations(
  versions: IterationSourceVersion[],
  amendments: IterationSourceAmendment[] = [],
  signers: IterationSourceSigner[] = [],
  signRecords: IterationSourceSignRecord[] = []
): ContractIterationNode[] {
  if (!versions || versions.length === 0) {
    return []
  }

  const sorted = [...versions].sort((a, b) => a.versionNo - b.versionNo)
  const bucketMap = new Map<string, { amendmentId: number | null, versions: IterationSourceVersion[] }>()
  let legacyAmendSeq = 0
  let prevWasFinal = false

  for (const ver of sorted) {
    const amendId = ver.amendmentId ?? null
    const stageUpper = (ver.versionStage || "").toUpperCase()
    const typeUpper = (ver.versionType || "").toUpperCase()
    let key: string

    if (amendId !== null) {
      key = `amend:${amendId}`
    } else if (typeUpper === "AMENDMENT" || typeUpper === "RENEWAL") {
      if (prevWasFinal || stageUpper === "DRAFT" || legacyAmendSeq === 0) {
        legacyAmendSeq += 1
      }
      key = `legacy:${legacyAmendSeq}`
    } else {
      key = "initial"
    }

    const existing = bucketMap.get(key)
    if (existing) {
      existing.versions.push(ver)
    } else {
      bucketMap.set(key, {
        amendmentId: amendId,
        versions: [ver]
      })
    }
    prevWasFinal = isFinalVersion(ver)
  }

  // 按每轮最小版本号正序编号，再倒序输出（最新提交在最上方）
  const chronological = [...bucketMap.entries()]
    .map(([key, bucket]) => ({
      key,
      amendmentId: bucket.amendmentId,
      versions: [...bucket.versions].sort((a, b) => a.versionNo - b.versionNo)
    }))
    .sort((a, b) => a.versions[0].versionNo - b.versions[0].versionNo)

  const nodes = chronological.map((bucket, idx): ContractIterationNode => {
    const seq = idx + 1
    const isInitial = seq === 1
    const isLatest = seq === chronological.length
    const versionIds = new Set(bucket.versions.map(v => v.id))
    const amendment = matchAmendment(bucket.amendmentId, versionIds, amendments)
    const originalVersion = bucket.versions[0]
    const finalizedList = bucket.versions.filter(isFinalVersion)
    const signedVersion = finalizedList.length > 0
      ? finalizedList[finalizedList.length - 1]
      : bucket.versions[bucket.versions.length - 1]
    const isFinalized = isFinalVersion(signedVersion)
    const anchored = bucket.versions.some(v => v.chainStatus === "CONFIRMED")

    let label = "首次签约"
    let summary = "初始合同签署并留存存证"
    if (!isInitial) {
      if (amendment?.amendmentType === "TERMINATION") {
        label = "解除协议"
      } else {
        label = "变更修订"
      }
      summary = amendment?.reason?.trim() || amendment?.title?.trim() || "条款补充与变更修订"
    }

    const displayTime = signedVersion.createdAt || originalVersion.createdAt || ""
    return {
      seq,
      key: bucket.key,
      label,
      summary,
      isLatest,
      isInitial,
      isFinalized,
      anchored,
      amendmentId: amendment?.id ?? bucket.amendmentId,
      amendmentType: amendment?.amendmentType ?? null,
      originalVersion,
      signedVersion,
      hasDistinctOriginal: originalVersion.versionNo !== signedVersion.versionNo,
      versionIds: [...versionIds],
      displayTime,
      shortTime: formatCompactTime(displayTime),
      parties: buildIterationParties(isInitial, versionIds, amendment, signers, signRecords)
    }
  })

  return nodes.reverse()
}
