import type { NotificationItem } from "@@/types/domain"

export interface NotificationMetaRow {
  label: string
  value: string
  mono?: boolean
  copyValue?: string
}

export interface FormattedNotification {
  title: string
  summary: string
  rows: NotificationMetaRow[]
  displayTime: string
  fullTime: string
}

const MEMBER_STATUS_LABELS: Record<string, string> = {
  ACTIVE: "在职",
  LEFT: "已离职",
  SUSPENDED: "已暂停",
  PENDING_APPROVAL: "待审批"
}

const DECISION_LABELS: Record<string, string> = {
  ACCEPTED: "已同意",
  REJECTED: "已拒绝",
  CANCELLED: "已取消",
  PENDING_SEAL: "待企业盖章",
  PENDING_EMPLOYEE: "待员工确认"
}

/** 缩略展示超长链上哈希或交易编号（前 10 位 + 省略号 + 后 6 位） */
export function shortenHash(rawHash: string): string {
  const value = rawHash.trim()
  if (value.length <= 20) {
    return value
  }
  return `${value.slice(0, 10)}…${value.slice(-6)}`
}

/** 将后端时间戳字符串格式化为紧凑可读文案（今天 / 昨天 / MM-DD / YYYY-MM-DD） */
export function formatNotificationTime(rawTime?: string | null): string {
  if (!rawTime) {
    return ""
  }
  const normalized = rawTime.replace("T", " ").trim()
  const match = normalized.match(/^(\d{4})-(\d{2})-(\d{2})\s+(\d{2}:\d{2})/)
  if (!match) {
    return normalized
  }

  const [, yearStr, monthStr, dayStr, hm] = match
  const now = new Date()
  const target = new Date(Number(yearStr), Number(monthStr) - 1, Number(dayStr))
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const diffDays = Math.round((today.getTime() - target.getTime()) / 86400000)

  if (diffDays === 0) {
    return `今天 ${hm}`
  }
  if (diffDays === 1) {
    return `昨天 ${hm}`
  }
  if (Number(yearStr) === now.getFullYear()) {
    return `${monthStr}-${dayStr} ${hm}`
  }
  return `${yearStr}-${monthStr}-${dayStr} ${hm}`
}

/** 将状态枚举翻译为中文描述 */
function translateMemberStatusText(text: string): string {
  return text.replace(/\b(ACTIVE|LEFT|SUSPENDED|PENDING_APPROVAL)\b/g, code => MEMBER_STATUS_LABELS[code] || code)
}

/** 解析存量英文「合同上链存证」通知 */
function parseLegacyContractAnchored(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Contract\s+([^\s]+)\s+anchored\s+with\s+txHash=(0x[a-fA-F0-9]+|[a-fA-F0-9]{16,})/i)
  if (!match) {
    return null
  }
  const [, contractNo, txHash] = match
  return {
    summary: "合同定稿已完成链上锚定，可点击查看存证凭证与区块记录。",
    rows: [
      {
        label: "合同编号",
        value: contractNo,
        mono: true
      },
      {
        label: "存证交易",
        value: shortenHash(txHash),
        mono: true,
        copyValue: txHash
      }
    ]
  }
}

/** 解析存量英文「合同待企业盖章」通知 */
function parseLegacyContractAwaitSeal(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Contract\s+([^\s]+)\s+\((.+?)\)\s+is\s+ready\s+for\s+company\s+seal\s+stamping\.?$/i)
  if (!match) {
    return null
  }
  const [, contractNo, title] = match
  return {
    summary: "请核对合同条款与印章位置后完成企业盖章，盖章后将自动发送给员工签署。",
    rows: [
      {
        label: "合同名称",
        value: title
      },
      {
        label: "合同编号",
        value: contractNo,
        mono: true
      }
    ]
  }
}

/** 解析存量英文「原件版本上链存证」通知 */
function parseLegacyTemplateAnchored(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Template\s+(.+?):(\d+)\s+anchored\s+with\s+txHash=(0x[a-fA-F0-9]+|[a-fA-F0-9]{16,})/i)
  if (!match) {
    return null
  }
  const [, tplCode, versionNo, txHash] = match
  return {
    summary: "合同原件版本已完成链上锚定，可用于发起员工签约。",
    rows: [
      {
        label: "合同原件",
        value: `${tplCode} · v${versionNo}`
      },
      {
        label: "存证交易",
        value: shortenHash(txHash),
        mono: true,
        copyValue: txHash
      }
    ]
  }
}

/** 解析存量英文「原件新版本已发布」通知 */
function parseLegacyTemplatePublished(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Template\s+(.+?)\s+v(\d+)\s+has\s+been\s+anchored\s+on\s+chain\.?$/i)
  if (!match) {
    return null
  }
  const [, tplCode, versionNo] = match
  return {
    summary: "合同原件新版本已完成发布并上链锚定。",
    rows: [
      {
        label: "合同原件",
        value: `${tplCode} · v${versionNo}`
      }
    ]
  }
}

/** 解析存量英文「变更协议员工决策结果」通知 */
function parseLegacyAmendmentDecision(content: string): { title: string; summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Amendment\s+([^\s]+)\s+on\s+contract\s+([^\s]+)\s+ended\s+with\s+decision:\s*([A-Z_]+)/i)
  if (!match) {
    return null
  }
  const [, amendmentNo, contractNo, decision] = match
  const decisionZh = DECISION_LABELS[decision] || decision
  const accepted = decision === "ACCEPTED"
  return {
    title: accepted ? "员工已同意变更并上链" : "员工已拒绝变更协议",
    summary: accepted
      ? "员工已确认接受本次合同变更，新版本已生效并上链存证。"
      : "员工已拒绝本次合同变更，原合同版本继续保持有效。",
    rows: [
      {
        label: "变更单号",
        value: amendmentNo,
        mono: true
      },
      {
        label: "关联合同",
        value: contractNo,
        mono: true
      },
      {
        label: "处理结果",
        value: decisionZh
      }
    ]
  }
}

/** 解析存量英文「变更协议待企业盖章」通知 */
function parseLegacyAmendmentAwaitSeal(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Amendment\s+([^\s]+)\s+for\s+contract\s+([^\s]+)\s+awaits\s+company\s+seal\s+stamping\.?$/i)
  if (!match) {
    return null
  }
  const [, amendmentNo, contractNo] = match
  return {
    summary: "请核对变更内容并完成企业盖章，随后发送给员工确认。",
    rows: [
      {
        label: "变更单号",
        value: amendmentNo,
        mono: true
      },
      {
        label: "关联合同",
        value: contractNo,
        mono: true
      }
    ]
  }
}

/** 解析存量英文「变更协议待员工确认」通知 */
function parseLegacyAmendmentAwaitEmployee(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const match = content.match(/^Amendment\s+([^\s]+)\s+for\s+contract\s+([^\s]+)\s+has\s+been\s+sealed\s+and\s+awaits\s+your\s+consent\.?$/i)
  if (!match) {
    return null
  }
  const [, amendmentNo, contractNo] = match
  return {
    summary: "企业已完成变更协议盖章，请查阅修改内容后选择同意或拒绝。",
    rows: [
      {
        label: "变更单号",
        value: amendmentNo,
        mono: true
      },
      {
        label: "关联合同",
        value: contractNo,
        mono: true
      }
    ]
  }
}

/** 解析存量英文「合同待员工签署」通知 */
function parseLegacyContractReadyToSign(content: string): { summary: string; rows: NotificationMetaRow[] } | null {
  const sealedMatch = content.match(/^Contract\s+([^\s]+)\s+has\s+been\s+sealed\s+by\s+(.+?)\s+and\s+awaits\s+your\s+signature\.?$/i)
  if (sealedMatch) {
    const [, contractNo, orgName] = sealedMatch
    return {
      summary: `「${orgName}」已完成企业盖章，请阅读条款并完成手写签署。`,
      rows: [
        {
          label: "合同编号",
          value: contractNo,
          mono: true
        }
      ]
    }
  }

  const turnMatch = content.match(/^Contract\s+([^\s]+)\s+awaits\s+sign_order\s*#?(\d+)/i)
  if (turnMatch) {
    const [, contractNo, orderNo] = turnMatch
    return {
      summary: `前序签署已完成，现轮到第 ${orderNo} 顺位签署，请尽快处理。`,
      rows: [
        {
          label: "合同编号",
          value: contractNo,
          mono: true
        }
      ]
    }
  }
  return null
}

/** 从通用中文通知正文中提取编号与超长哈希，避免长字符串破坏排版 */
function extractStructuredFacts(rawContent: string): { summary: string; rows: NotificationMetaRow[] } {
  let summary = translateMemberStatusText(rawContent.trim())
  const rows: NotificationMetaRow[] = []

  // 提取完整 0x 哈希并在正文中替换为简短引导文案
  const hashMatch = summary.match(/(0x[a-fA-F0-9]{16,})/)
  if (hashMatch) {
    const fullHash = hashMatch[1]
    rows.push({
      label: "存证交易",
      value: shortenHash(fullHash),
      mono: true,
      copyValue: fullHash
    })
    summary = summary
      .replace(/[，,]\s*存证交易[：:]\s*0x[a-fA-F0-9]{16,}/g, "")
      .replace(/\s*txHash\s*=\s*0x[a-fA-F0-9]{16,}/gi, "")
      .replace(fullHash, shortenHash(fullHash))
      .trim()
  }

  // 提取缩略交易号（新后端直接下发短哈希）
  if (rows.length === 0) {
    const shortHashMatch = summary.match(/存证交易[：:]\s*(0x[a-fA-F0-9]+…[a-fA-F0-9]+)/)
    if (shortHashMatch) {
      rows.push({
        label: "存证交易",
        value: shortHashMatch[1],
        mono: true
      })
      summary = summary.replace(/[，,]\s*存证交易[：:]\s*0x[a-fA-F0-9]+…[a-fA-F0-9]+。?/g, "。").trim()
    }
  }

  // 提取常见合同或变更编号到信息行
  const contractNoMatch = summary.match(/(LC-[A-Za-z0-9-]+)/)
  if (contractNoMatch) {
    rows.push({
      label: "合同编号",
      value: contractNoMatch[1],
      mono: true
    })
  }
  const amendmentNoMatch = summary.match(/(AMD-[A-Za-z0-9-]+)/)
  if (amendmentNoMatch) {
    rows.push({
      label: "变更单号",
      value: amendmentNoMatch[1],
      mono: true
    })
  }

  return {
    summary,
    rows
  }
}

/** 将站内通知（兼容新中文与存量英文）统一格式化为高可读性结构化视图对象 */
export function formatNotification(item: NotificationItem): FormattedNotification {
  const rawTitle = (item.title || "").trim()
  const rawContent = (item.content || "").trim()
  const fullTime = item.createdAt || ""
  const displayTime = formatNotificationTime(fullTime)

  const contractAnchored = parseLegacyContractAnchored(rawContent)
  if (contractAnchored) {
    return {
      title: "合同已上链存证",
      summary: contractAnchored.summary,
      rows: contractAnchored.rows,
      displayTime,
      fullTime
    }
  }

  const contractAwaitSeal = parseLegacyContractAwaitSeal(rawContent)
  if (contractAwaitSeal) {
    return {
      title: "合同待企业盖章",
      summary: contractAwaitSeal.summary,
      rows: contractAwaitSeal.rows,
      displayTime,
      fullTime
    }
  }

  const tplAnchored = parseLegacyTemplateAnchored(rawContent)
  if (tplAnchored) {
    return {
      title: "合同原件已发布上链",
      summary: tplAnchored.summary,
      rows: tplAnchored.rows,
      displayTime,
      fullTime
    }
  }

  const tplPublished = parseLegacyTemplatePublished(rawContent)
  if (tplPublished) {
    return {
      title: "合同原件新版本已发布",
      summary: tplPublished.summary,
      rows: tplPublished.rows,
      displayTime,
      fullTime
    }
  }

  const amendDecision = parseLegacyAmendmentDecision(rawContent)
  if (amendDecision) {
    return {
      title: amendDecision.title,
      summary: amendDecision.summary,
      rows: amendDecision.rows,
      displayTime,
      fullTime
    }
  }

  const amendSeal = parseLegacyAmendmentAwaitSeal(rawContent)
  if (amendSeal) {
    return {
      title: "变更协议待企业盖章",
      summary: amendSeal.summary,
      rows: amendSeal.rows,
      displayTime,
      fullTime
    }
  }

  const amendEmployee = parseLegacyAmendmentAwaitEmployee(rawContent)
  if (amendEmployee) {
    return {
      title: "变更协议待您确认",
      summary: amendEmployee.summary,
      rows: amendEmployee.rows,
      displayTime,
      fullTime
    }
  }

  const signTask = parseLegacyContractReadyToSign(rawContent)
  if (signTask) {
    return {
      title: rawTitle.toLowerCase().includes("turn") ? "轮到您签署合同" : "合同待您手写签署",
      summary: signTask.summary,
      rows: signTask.rows,
      displayTime,
      fullTime
    }
  }

  const extracted = extractStructuredFacts(rawContent)
  return {
    title: rawTitle || "系统通知",
    summary: extracted.summary || "点击查看详情",
    rows: extracted.rows,
    displayTime,
    fullTime
  }
}
