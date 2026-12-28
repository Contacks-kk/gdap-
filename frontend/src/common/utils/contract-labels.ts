const CONTRACT_TYPE_LABELS: Record<string, string> = {
  FIXED_TERM: "固定期限合同",
  INDEFINITE_TERM: "无固定期限合同",
  PROJECT_BASED: "项目制合同",
  LABOR_CONTRACT: "劳动合同",
  INTERNSHIP: "实习协议",
  NDA: "保密协议",
  NON_COMPETE: "竞业限制协议",
  RENTAL: "房屋租赁",
  LOAN: "借款协议",
  TRADE: "买卖交易",
  SERVICE: "个人劳务",
  OTHER: "其他协议",
  TERMINATION: "解除协议",
  AMENDMENT: "变更协议"
}

const VERSION_STAGE_LABELS: Record<string, string> = {
  DRAFT: "源模板",
  SEALED_PENDING_SIGN: "企业盖章版",
  INTERMEDIATE_SIGNED: "签署中版本",
  FINAL_SIGNED: "已定稿"
}

const SIGNER_ROLE_LABELS: Record<string, string> = {
  EMPLOYER: "用人单位",
  EMPLOYEE: "员工",
  LEGAL_REP: "法定代表人",
  HR: "HR 经办",
  PARTY_A: "甲方",
  PARTY_B: "乙方"
}

const SIGN_ACTION_LABELS: Record<string, string> = {
  SIGN: "完成签署",
  REJECT: "已拒签"
}

const SIGN_TYPE_LABELS: Record<string, string> = {
  HANDWRITTEN: "手写签名",
  HANDWRITE: "手写签名",
  COMPANY_SEAL: "企业电子印章",
  AUTO_STAMP: "系统自动签章"
}

/** 将合同类型枚举映射为自然中文业务名称 */
export function formatContractType(raw?: string | null): string {
  if (!raw) {
    return "合同文件"
  }
  const key = raw.trim().toUpperCase()
  return CONTRACT_TYPE_LABELS[key] || raw.trim()
}

/** 将合同版本阶段枚举映射为业务可读标签 */
export function formatVersionStage(stage?: string | null, isFinal?: number | null): string {
  if (isFinal === 1) {
    return "已定稿"
  }
  if (!stage) {
    return "历史版本"
  }
  const key = stage.trim().toUpperCase()
  return VERSION_STAGE_LABELS[key] || "修订版本"
}

/** 将签署人角色枚举映射为中文名称 */
export function formatSignerRole(role?: string | null): string {
  if (!role) {
    return "签署方"
  }
  const key = role.trim().toUpperCase()
  return SIGNER_ROLE_LABELS[key] || role.trim()
}

/** 将签署动作枚举映射为中文说明 */
export function formatSignAction(action?: string | null): string {
  if (!action) {
    return "已处理"
  }
  const key = action.trim().toUpperCase()
  return SIGN_ACTION_LABELS[key] || action.trim()
}

/** 将签章方式枚举映射为中文说明 */
export function formatSignType(type?: string | null): string {
  if (!type) {
    return "电子签章"
  }
  const key = type.trim().toUpperCase()
  return SIGN_TYPE_LABELS[key] || type.trim()
}

/** 将存证网络模式映射为证书底部克制说明文字 */
export function formatChainNetworkLabel(mode?: string | null): string {
  if (mode === "FISCO") {
    return "FISCO BCOS 联盟链正式环境"
  }
  if (mode === "LOCAL") {
    return "本地联盟链仿真环境（非公网司法链）"
  }
  return "尚未完成链上存证"
}

/** 构造安全的 HTML 转义文本（用于证书纯净打印输出） */
export function escapeHtml(raw?: string | number | null): string {
  return String(raw ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;")
}
