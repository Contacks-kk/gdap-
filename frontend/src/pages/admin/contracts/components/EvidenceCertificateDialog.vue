<script lang="ts" setup>
import type { ContractItem, EvidenceItem } from "@@/types/domain"
import {
  escapeHtml,
  formatChainNetworkLabel,
  formatContractType
} from "@@/utils/contract-labels"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Download } from "@element-plus/icons-vue"

interface Props {
  modelValue: boolean
  contract: ContractItem | null
  blockchainRecord: EvidenceItem | null
  evidenceHistory: EvidenceItem[]
  templateHash: string
  finalFileHash: string
}

const props = defineProps<Props>()
const emit = defineEmits<{
  "update:modelValue": [value: boolean]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: val => emit("update:modelValue", val)
})

const showFullChain = ref(false)

const isConfirmed = computed(() => {
  return props.blockchainRecord?.chainStatus === "CONFIRMED"
    || props.contract?.chainStatus === "CONFIRMED"
})

const networkNote = computed(() => {
  return formatChainNetworkLabel(props.blockchainRecord?.chainMode)
})

const prevPointerLabel = computed(() => {
  const prev = props.blockchainRecord?.prevEvidenceId
  if (!prev) {
    return "创世节点（起点，无前序）"
  }
  return prev
})

/** 通过隔离 iframe 打印纯净版《区块链电子存证报告》，避免携带侧边栏与导航 */
function handleExportReportPdf() {
  const contractTitle = escapeHtml(props.contract?.title || "未命名合同")
  const contractNo = escapeHtml(props.contract?.contractNo || "-")
  const contractType = escapeHtml(formatContractType(props.contract?.contractType))
  const versionText = `v${escapeHtml(props.contract?.currentVersionNo || 1)}（已定稿）`
  const evidenceId = escapeHtml(props.blockchainRecord?.evidenceId || "-")
  const blockText = props.blockchainRecord?.blockNumber !== undefined && props.blockchainRecord?.blockNumber !== null
    ? `#${escapeHtml(props.blockchainRecord.blockNumber)}`
    : "-"
  const anchoredAt = escapeHtml(props.blockchainRecord?.anchoredAt || "-")
  const prevPointer = escapeHtml(prevPointerLabel.value)
  const tplHash = escapeHtml(props.templateHash || "未关联锚定模板")
  const fileHash = escapeHtml(props.finalFileHash || "-")
  const txHash = escapeHtml(props.blockchainRecord?.txHash || "-")
  const network = escapeHtml(networkNote.value)

  const html = `<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <title>区块链电子存证报告 - ${contractNo}</title>
  <style>
    * { box-sizing: border-box; }
    body {
      margin: 0;
      padding: 36px 40px;
      font-family: "PingFang SC", "Microsoft YaHei", sans-serif;
      color: #0f172a;
      background: #ffffff;
    }
    .sheet {
      position: relative;
      border: 1.5px solid #cbd5e1;
      border-radius: 10px;
      overflow: hidden;
      background: #f8fafc;
    }
    .bar {
      height: 6px;
      background: linear-gradient(90deg, #1e3a5f 0%, #2563eb 60%, #16a34a 100%);
    }
    .inner { padding: 28px 32px; position: relative; }
    .kicker { font-size: 11px; letter-spacing: 0.1em; color: #1e3a5f; font-weight: 700; }
    h1 { margin: 6px 0 18px; font-size: 22px; color: #0f172a; }
    .table { width: 100%; border-collapse: collapse; background: #ffffff; border: 1px solid #e2e8f0; }
    .table th, .table td {
      padding: 10px 14px;
      border-bottom: 1px solid #e2e8f0;
      font-size: 12.5px;
      text-align: left;
      vertical-align: top;
    }
    .table th { width: 150px; color: #475569; font-weight: 500; background: #f8fafc; }
    .mono { font-family: Consolas, Menlo, monospace; font-size: 11.5px; word-break: break-all; color: #1d4ed8; }
    .seal {
      position: absolute;
      right: 32px;
      bottom: 24px;
      width: 118px;
      height: 118px;
      border-radius: 999px;
      border: 3px solid rgba(21, 128, 61, 0.34);
      color: rgba(21, 128, 61, 0.48);
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      transform: rotate(-16deg);
      font-weight: 700;
      text-align: center;
    }
    .foot { margin-top: 18px; font-size: 11px; color: #475569; display: flex; justify-content: space-between; }
    @media print { body { padding: 12px; } }
  </style>
</head>
<body>
  <div class="sheet">
    <div class="bar"></div>
    <div class="inner">
      <div class="kicker">ELECTRONIC EVIDENCE CERTIFICATE</div>
      <h1>区块链电子存证报告</h1>
      <table class="table">
        <tr><th>存证对象</th><td><strong>${contractTitle}</strong>（${contractType} · ${versionText}）</td></tr>
        <tr><th>合同编号</th><td class="mono">${contractNo}</td></tr>
        <tr><th>存证编号</th><td class="mono">${evidenceId}</td></tr>
        <tr><th>区块高度</th><td>${blockText}</td></tr>
        <tr><th>上链时间</th><td>${anchoredAt}</td></tr>
        <tr><th>前序存证指针</th><td class="mono">${prevPointer}</td></tr>
        <tr><th>源模板锚定哈希</th><td class="mono">${tplHash}</td></tr>
        <tr><th>定稿文件哈希</th><td class="mono">${fileHash}</td></tr>
        <tr><th>链上交易哈希</th><td class="mono">${txHash}</td></tr>
      </table>
      <div class="foot">
        <span>存证网络：${network}</span>
        <span>打印时间：${escapeHtml(new Date().toLocaleString("zh-CN"))}</span>
      </div>
      ${isConfirmed.value ? `<div class="seal"><div style="font-size:11px;">区块链存证</div><div style="font-size:16px;margin:2px 0;">核验章</div><div style="font-size:9px;">VERIFIED</div></div>` : ""}
    </div>
  </div>
</body>
</html>`

  // 创建隐藏 iframe 隔离打印样式并在触发打印后释放 DOM
  const iframe = document.createElement("iframe")
  iframe.style.position = "fixed"
  iframe.style.right = "0"
  iframe.style.bottom = "0"
  iframe.style.width = "0"
  iframe.style.height = "0"
  iframe.style.border = "0"
  document.body.appendChild(iframe)

  const doc = iframe.contentWindow?.document
  if (!doc || !iframe.contentWindow) {
    document.body.removeChild(iframe)
    ElMessage.warning("当前浏览器暂不支持打印预览")
    return
  }

  doc.open()
  doc.write(html)
  doc.close()

  window.setTimeout(() => {
    iframe.contentWindow?.focus()
    iframe.contentWindow?.print()
    window.setTimeout(() => {
      if (iframe.parentNode) {
        iframe.parentNode.removeChild(iframe)
      }
    }, 1000)
  }, 120)
}
</script>

<template>
  <el-dialog
    v-model="visible"
    width="640px"
    append-to-body
    class="cert-dialog"
    :show-close="true"
  >
    <template #header>
      <div class="cert-dialog-head">
        <span class="cert-kicker">ELECTRONIC EVIDENCE CERTIFICATE</span>
        <span class="cert-title">区块链电子存证证书</span>
      </div>
    </template>

    <div class="cert-sheet">
      <div class="cert-accent-bar" />
      <div class="cert-body">
        <div v-if="isConfirmed" class="cert-watermark">
          <span class="wm-top">区块链存证</span>
          <span class="wm-mid">核验章</span>
          <span class="wm-bot">VERIFIED</span>
        </div>

        <div class="cert-section">
          <div class="cert-row">
            <span class="cert-label">存证对象</span>
            <span class="cert-value cert-value--strong">
              {{ contract?.title || "合同文件" }}（{{ formatContractType(contract?.contractType) }} · v{{ contract?.currentVersionNo || 1 }}）
            </span>
          </div>
          <div class="cert-row">
            <span class="cert-label">合同编号</span>
            <span class="cert-value mono-text">{{ contract?.contractNo || "-" }}</span>
          </div>
          <div class="cert-row">
            <span class="cert-label">存证编号</span>
            <span class="cert-value mono-text">{{ blockchainRecord?.evidenceId || "尚未生成" }}</span>
          </div>
        </div>

        <div class="cert-section cert-section--spaced">
          <div class="cert-row">
            <span class="cert-label">区块高度 / 时间</span>
            <span class="cert-value">
              {{ blockchainRecord?.blockNumber !== undefined && blockchainRecord?.blockNumber !== null ? `#${blockchainRecord.blockNumber}` : "-" }}
              · {{ blockchainRecord?.anchoredAt || "-" }}
            </span>
          </div>
          <div class="cert-row">
            <span class="cert-label">前序存证</span>
            <button
              v-if="blockchainRecord?.prevEvidenceId"
              type="button"
              class="hash-chip cert-copy-btn"
              :title="blockchainRecord.prevEvidenceId"
              @click="copyToClipboard(blockchainRecord.prevEvidenceId, '前序存证编号')"
            >
              {{ formatShortHash(blockchainRecord.prevEvidenceId, 8, 6) }}
            </button>
            <span v-else class="cert-value cert-muted">创世节点（起点，无前序）</span>
          </div>
          <div class="cert-row">
            <span class="cert-label">源模板锁定哈希</span>
            <button
              v-if="templateHash"
              type="button"
              class="hash-chip cert-copy-btn"
              :title="`悬停查看全文，点击复制：${templateHash}`"
              @click="copyToClipboard(templateHash, '源模板哈希')"
            >
              {{ formatShortHash(templateHash, 8, 7) }} · 复制
            </button>
            <span v-else class="cert-value cert-muted">未关联锚定模板</span>
          </div>
          <div class="cert-row">
            <span class="cert-label">定稿文件哈希</span>
            <button
              v-if="finalFileHash"
              type="button"
              class="hash-chip cert-copy-btn"
              :title="`悬停查看全文，点击复制：${finalFileHash}`"
              @click="copyToClipboard(finalFileHash, '定稿文件哈希')"
            >
              {{ formatShortHash(finalFileHash, 8, 7) }} · 复制
            </button>
            <span v-else class="cert-value cert-muted">暂未定稿</span>
          </div>
          <div class="cert-row">
            <span class="cert-label">链上交易哈希</span>
            <button
              v-if="blockchainRecord?.txHash"
              type="button"
              class="hash-chip cert-copy-btn"
              :title="`悬停查看全文，点击复制：${blockchainRecord.txHash}`"
              @click="copyToClipboard(blockchainRecord.txHash, '链上交易哈希')"
            >
              {{ formatShortHash(blockchainRecord.txHash, 8, 7) }} · 复制
            </button>
            <span v-else class="cert-value cert-muted">暂未上链</span>
          </div>
        </div>

        <div v-if="evidenceHistory.length > 0" class="cert-chain-toggle">
          <el-button link type="primary" size="small" @click="showFullChain = !showFullChain">
            {{ showFullChain ? "收起完整存证链表" : `展开完整存证链表（共 ${evidenceHistory.length} 条）` }}
          </el-button>
          <div v-if="showFullChain" class="chain-list">
            <div v-for="rec in evidenceHistory" :key="rec.id" class="chain-item">
              <div class="chain-item-top">
                <span class="mono-text">{{ rec.evidenceId }}</span>
                <span class="cert-muted">区块 #{{ rec.blockNumber }} · {{ rec.anchoredAt }}</span>
              </div>
              <div class="chain-item-sub">
                <span>前序：{{ rec.prevEvidenceId ? formatShortHash(rec.prevEvidenceId, 6, 4) : "创世节点" }}</span>
                <button
                  type="button"
                  class="hash-chip cert-copy-btn"
                  :title="rec.txHash"
                  @click="copyToClipboard(rec.txHash, '交易哈希')"
                >
                  {{ formatShortHash(rec.txHash, 8, 6) }}
                </button>
              </div>
            </div>
          </div>
        </div>

        <div class="cert-footer">
          <span class="cert-network-note">存证网络：{{ networkNote }}</span>
          <el-button type="primary" size="small" :icon="Download" @click="handleExportReportPdf">
            导出存证报告 PDF
          </el-button>
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<style lang="scss" scoped>
.cert-dialog-head {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cert-kicker {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--z-accent-text);
}

.cert-title {
  font-size: 17px;
  font-weight: 600;
  color: var(--z-ink);
}

.cert-sheet {
  position: relative;
  border: 1px solid var(--z-border-strong);
  border-radius: 8px;
  overflow: hidden;
  background-color: var(--z-bg);
}

.cert-accent-bar {
  height: 5px;
  background: linear-gradient(90deg, var(--z-primary) 0%, var(--z-brand) 60%, var(--z-success-dot) 100%);
}

.cert-body {
  position: relative;
  padding: 18px 20px;
}

.cert-watermark {
  position: absolute;
  right: 22px;
  bottom: 54px;
  width: 112px;
  height: 112px;
  border-radius: 999px;
  border: 3px solid var(--z-success-border);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  transform: rotate(-16deg);
  pointer-events: none;
  color: var(--z-success-fg);
  opacity: 0.45;
  font-weight: 700;
  line-height: 1.25;
  z-index: 1;

  .wm-top {
    font-size: 11px;
    letter-spacing: 0.08em;
  }

  .wm-mid {
    font-size: 15px;
    margin: 2px 0;
  }

  .wm-bot {
    font-size: 9px;
    letter-spacing: 0.06em;
  }
}

.cert-section {
  position: relative;
  z-index: 2;
  background-color: var(--z-surface);
  border: 1px solid var(--z-border);
  border-radius: 6px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 9px;

  &--spaced {
    margin-top: 10px;
  }
}

.cert-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12.5px;
  flex-wrap: wrap;
}

.cert-label {
  color: var(--z-ink-muted);
  flex-shrink: 0;
}

.cert-value {
  color: var(--z-ink);
  text-align: right;
  word-break: break-word;

  &--strong {
    font-weight: 600;
  }
}

.cert-muted {
  color: var(--z-ink-muted);
  font-size: 12px;
}

.cert-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.cert-chain-toggle {
  position: relative;
  z-index: 2;
  margin-top: 10px;
}

.chain-list {
  margin-top: 6px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
}

.chain-item {
  padding: 8px 10px;
  border-radius: 6px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  font-size: 12px;
}

.chain-item-top,
.chain-item-sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.chain-item-sub {
  margin-top: 4px;
  color: var(--z-ink-muted);
  font-size: 11px;
}

.cert-footer {
  position: relative;
  z-index: 2;
  margin-top: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}

.cert-network-note {
  font-size: 11.5px;
  color: var(--z-ink-muted);
}
</style>
