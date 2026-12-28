<script lang="ts" setup>
import type { VerifyFileOptions } from "@@/apis/verifier"
import type { VerifyResponseItem } from "@@/types/domain"
import type { UploadFile, UploadInstance } from "element-plus"
import { verifyContractFileApi } from "@@/apis/verifier"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { computeFileSha256, copyToClipboard } from "@@/utils/crypto"
import { CircleCheckFilled, CircleCloseFilled, Clock, Document, UploadFilled, WarningFilled } from "@element-plus/icons-vue"

const router = useRouter()

const uploadRef = ref<UploadInstance>()
const selectedFile = ref<File | null>(null)
const contractNoInput = ref("")
const contractIdInput = ref("")
const advancedPanels = ref<string[]>([])
const browserPreviewHash = ref("")
const hashing = ref(false)
const verifying = ref(false)
const verifyError = ref("")
const verifyResult = ref<VerifyResponseItem | null>(null)

const authoritativeCompareHash = computed(() => {
  if (!verifyResult.value) {
    return ""
  }
  return verifyResult.value.chainFileHash || verifyResult.value.expectedFileHash || ""
})

const hashEqual = computed(() => {
  if (!verifyResult.value) {
    return false
  }
  const uploadedHash = (verifyResult.value.uploadedFileHash || "").toLowerCase()
  const targetHash = authoritativeCompareHash.value.toLowerCase()
  return uploadedHash.length > 0 && uploadedHash === targetHash
})

/** 接收拖拽或选择的文件并在浏览器侧即时计算 SHA-256 预览 */
async function handleFileSelect(uploadFile: UploadFile) {
  const raw = uploadFile.raw
  if (!raw) {
    return
  }

  selectedFile.value = raw
  verifyResult.value = null
  verifyError.value = ""
  browserPreviewHash.value = ""
  hashing.value = true

  try {
    // 浏览器本地先计算文件 SHA-256 方便与后端返回值交叉验证
    browserPreviewHash.value = await computeFileSha256(raw)
  } catch {
    browserPreviewHash.value = ""
  } finally {
    hashing.value = false
  }
}

/** 清除已选文件、定位参数和上次验真结果 */
function handleReset() {
  uploadRef.value?.clearFiles()
  selectedFile.value = null
  contractNoInput.value = ""
  contractIdInput.value = ""
  browserPreviewHash.value = ""
  verifyResult.value = null
  verifyError.value = ""
}

/** 上传文件至后端执行链上哈希比对验真 */
async function handleRunVerify() {
  if (!selectedFile.value) {
    ElMessage.warning("请先拖拽或选择需要验真的合同文件")
    return
  }

  // 清洗可选定位参数并校验数字合同 ID 格式
  const trimmedContractNo = contractNoInput.value.trim()
  const trimmedContractId = contractIdInput.value.trim()
  if (trimmedContractId.length > 0 && !/^[1-9]\d*$/.test(trimmedContractId)) {
    ElMessage.warning("合同内部编号必须为正整数，留空时将按合同编号或文件哈希检索")
    return
  }

  // 仅携带用户实际填写的定位字段（若仅填写合同编号则不传 contractId）
  const verifyOptions: VerifyFileOptions = {}
  if (trimmedContractNo.length > 0) {
    verifyOptions.contractNo = trimmedContractNo
  }
  if (trimmedContractId.length > 0) {
    verifyOptions.contractId = Number(trimmedContractId)
  }

  verifying.value = true
  verifyError.value = ""
  verifyResult.value = null

  // 发起文件验真请求并按返回结论提示用户
  try {
    const res = await verifyContractFileApi(selectedFile.value, verifyOptions)
    verifyResult.value = res.data || null

    if (verifyResult.value?.verifyResult === "MATCHED") {
      ElMessage.success("验真通过：文件与链上存证完全一致")
    } else if (verifyResult.value?.verifyResult === "TAMPERED") {
      ElMessage.error("验真告警：文件哈希与链上存证不匹配，疑似被篡改")
    } else if (verifyResult.value?.verifyResult === "CHAIN_MISMATCH") {
      ElMessage.error("验真告警：数据库存证与实时链上状态不一致")
    } else {
      ElMessage.info("未在存证记录中检索到对应文件哈希")
    }
  } catch (error) {
    verifyResult.value = null
    verifyError.value = error instanceof Error ? error.message : "文件验真请求失败，请检查后端服务状态"
  } finally {
    verifying.value = false
  }
}

/** 将字节数格式化为可读文件体积 */
function formatFileSize(bytes?: number) {
  if (!bytes) {
    return "-"
  }
  if (bytes < 1024) {
    return `${bytes} B`
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          合同文件可信验真工作台
        </h2>
        <p class="page-subtitle">
          拖拽上传待核验的劳动合同 PDF，实时比对本地文件 SHA-256 与区块链存证摘要，识别任何字节级篡改
        </p>
      </div>
      <el-button :icon="Clock" @click="router.push('/verifier/history')">
        查看历史验真记录
      </el-button>
    </div>

    <el-row :gutter="18">
      <el-col :xs="24" :lg="10">
        <el-card shadow="never">
          <template #header>
            <span class="card-title">1. 上传待验真合同文件</span>
          </template>

          <el-upload
            ref="uploadRef"
            drag
            action="#"
            :auto-upload="false"
            :show-file-list="false"
            accept=".pdf,application/pdf"
            :on-change="handleFileSelect"
          >
            <el-icon class="el-icon--upload">
              <UploadFilled />
            </el-icon>
            <div class="el-upload__text">
              将劳动合同 PDF 文件拖到此处，或 <em>点击选择文件</em>
            </div>
            <template #tip>
              <div class="el-upload__tip">
                文件将上传至服务端计算 SHA-256 摘要，并与联盟链及存证库中的权威摘要实时比对
              </div>
            </template>
          </el-upload>

          <div v-if="selectedFile" class="selected-file-box">
            <div class="file-row">
              <el-icon :size="18" color="var(--z-ink)">
                <Document />
              </el-icon>
              <div class="file-meta">
                <div class="file-name">
                  {{ selectedFile.name }}
                </div>
                <div class="file-size">
                  {{ formatFileSize(selectedFile.size) }}
                </div>
              </div>
            </div>
            <div class="preview-hash-box">
              <div class="hash-label">
                浏览器本地预计算摘要（SHA-256）：
              </div>
              <div class="mono-text hash-wrap">
                {{ hashing ? "正在计算文件摘要..." : (browserPreviewHash || "浏览器环境不支持本地预计算") }}
              </div>
            </div>
          </div>

          <el-form label-position="top" class="mt-4" @submit.prevent>
            <el-form-item label="合同编号（选填，用于精确反查篡改目标）">
              <el-input
                v-model="contractNoInput"
                placeholder="例如：LC-20260401-0001（留空时按文件摘要全局检索）"
                clearable
                @keyup.enter="handleRunVerify"
              />
            </el-form-item>

            <el-collapse v-model="advancedPanels" class="advanced-collapse">
              <el-collapse-item name="contractId">
                <template #title>
                  <div class="advanced-title-row">
                    <span class="advanced-title">高级定位：合同内部编号（选填）</span>
                    <el-tag v-if="contractIdInput.trim()" size="small" type="info" effect="plain">
                      #{{ contractIdInput.trim() }}
                    </el-tag>
                  </div>
                </template>
                <el-form-item label="合同内部编号（仅在需要按数字序号精确比对时填写）" class="mb-0">
                  <el-input
                    v-model="contractIdInput"
                    placeholder="例如：1（若已填写上方合同编号，此处请留空）"
                    clearable
                    @keyup.enter="handleRunVerify"
                  />
                </el-form-item>
              </el-collapse-item>
            </el-collapse>
          </el-form>

          <div class="action-row">
            <el-button
              type="primary"
              size="large"
              class="flex-1"
              :loading="verifying"
              :disabled="!selectedFile"
              @click="handleRunVerify"
            >
              开始链上哈希比对验真
            </el-button>
            <el-button size="large" @click="handleReset">
              重置
            </el-button>
          </div>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="14">
        <el-card shadow="never" class="result-card">
          <template #header>
            <div class="result-header">
              <span class="card-title">2. 链上哈希比对结果与存证凭证</span>
              <ChainModeBadge v-if="verifyResult" :mode="verifyResult.chainMode" />
            </div>
          </template>

          <el-alert
            v-if="verifyError"
            type="error"
            show-icon
            :closable="false"
            class="mb-4"
            :title="`验真请求失败：${verifyError}`"
          />

          <template v-if="verifyResult">
            <div
              class="verdict-banner"
              :class="{
                'verdict--matched': verifyResult.verifyResult === 'MATCHED',
                'verdict--tampered': verifyResult.verifyResult === 'TAMPERED' || verifyResult.verifyResult === 'CHAIN_MISMATCH',
                'verdict--notfound': verifyResult.verifyResult === 'NOT_FOUND',
              }"
            >
              <el-icon :size="36">
                <CircleCheckFilled v-if="verifyResult.verifyResult === 'MATCHED'" />
                <CircleCloseFilled v-else-if="verifyResult.verifyResult === 'TAMPERED' || verifyResult.verifyResult === 'CHAIN_MISMATCH'" />
                <WarningFilled v-else />
              </el-icon>
              <div class="verdict-body">
                <div class="verdict-title">
                  <template v-if="verifyResult.verifyResult === 'MATCHED'">
                    文件真实有效，未被篡改
                  </template>
                  <template v-else-if="verifyResult.verifyResult === 'TAMPERED'">
                    文件疑似被篡改，哈希不一致
                  </template>
                  <template v-else-if="verifyResult.verifyResult === 'CHAIN_MISMATCH'">
                    链上状态与数据库存证存在偏差
                  </template>
                  <template v-else>
                    未检索到匹配的链上存证记录
                  </template>
                </div>
                <div class="verdict-desc">
                  {{ verifyResult.detailMessage || "已完成文件 SHA-256 摘要校验" }}
                </div>
              </div>
              <StatusTag kind="verify" :value="verifyResult.verifyResult" />
            </div>

            <el-alert
              v-if="verifyResult.chainMode === 'LOCAL'"
              type="warning"
              show-icon
              :closable="false"
              class="mb-4"
              title="请注意：当前验真通道为本地仿真存证模式，并非真实联盟链节点"
            />

            <div class="hash-compare-grid">
              <div class="hash-box">
                <div class="hash-box-head">
                  <span>上传文件哈希</span>
                  <el-button
                    v-if="verifyResult.uploadedFileHash"
                    link
                    type="primary"
                    size="small"
                    @click="copyToClipboard(verifyResult.uploadedFileHash, '上传文件哈希')"
                  >
                    复制
                  </el-button>
                </div>
                <div
                  class="hash-chip hash-chip--wrap"
                  @click="verifyResult.uploadedFileHash && copyToClipboard(verifyResult.uploadedFileHash, '上传文件哈希')"
                >
                  {{ verifyResult.uploadedFileHash || "-" }}
                </div>
              </div>

              <div class="hash-box" :class="hashEqual ? 'hash-box--ok' : 'hash-box--diff'">
                <div class="hash-box-head">
                  <span>链上权威哈希</span>
                  <el-button
                    v-if="authoritativeCompareHash"
                    link
                    type="primary"
                    size="small"
                    @click="copyToClipboard(authoritativeCompareHash, '链上权威哈希')"
                  >
                    复制
                  </el-button>
                </div>
                <div
                  class="hash-chip hash-chip--wrap"
                  @click="authoritativeCompareHash && copyToClipboard(authoritativeCompareHash, '链上权威哈希')"
                >
                  {{ authoritativeCompareHash || "未查到链上哈希" }}
                </div>
              </div>
            </div>

            <el-descriptions :column="2" border class="mt-4">
              <el-descriptions-item label="存证模式">
                <ChainModeBadge :mode="verifyResult.chainMode" />
              </el-descriptions-item>
              <el-descriptions-item label="区块高度">
                <span class="mono-text tabular-nums">{{ verifyResult.blockNumber ?? "-" }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="交易哈希" :span="2">
                <div class="tx-row">
                  <span
                    v-if="verifyResult.txHash"
                    class="hash-chip hash-chip--wrap"
                    @click="copyToClipboard(verifyResult.txHash, '交易哈希')"
                  >
                    {{ verifyResult.txHash }}
                  </span>
                  <span v-else>-</span>
                  <el-button
                    v-if="verifyResult.txHash"
                    link
                    type="primary"
                    size="small"
                    @click="copyToClipboard(verifyResult.txHash, '交易哈希')"
                  >
                    复制
                  </el-button>
                </div>
              </el-descriptions-item>
              <el-descriptions-item label="关联合同">
                <span class="tabular-nums">{{ verifyResult.contractNo || "-" }}（#{{ verifyResult.contractId ?? "-" }}）</span>
              </el-descriptions-item>
              <el-descriptions-item label="验真记录编号">
                <span class="tabular-nums">#{{ verifyResult.verifyRecordId }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="链上校验耗时">
                <span class="tabular-nums">{{ verifyResult.pureVerifyMs !== undefined && verifyResult.pureVerifyMs !== null ? `${verifyResult.pureVerifyMs} ms` : "-" }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="接口总耗时">
                <span class="tabular-nums">{{ verifyResult.totalApiMs !== undefined && verifyResult.totalApiMs !== null ? `${verifyResult.totalApiMs} ms` : "-" }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="上传文件名">
                {{ verifyResult.uploadedFileName || "-" }}
              </el-descriptions-item>
              <el-descriptions-item label="本次验真时间">
                <span class="tabular-nums">{{ verifyResult.verifiedAt || "-" }}</span>
              </el-descriptions-item>
            </el-descriptions>
          </template>

          <el-empty v-else description="请在左侧上传劳动合同 PDF 文件并点击“开始链上哈希比对验真”" :image-size="110" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style lang="scss" scoped>
.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.result-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.selected-file-box {
  margin-top: 14px;
  padding: 12px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
}

.file-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.file-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
}

.file-size {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.preview-hash-box {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed var(--z-border-strong);
}

.hash-label {
  font-size: 12px;
  color: var(--z-ink-secondary);
  margin-bottom: 4px;
}

.action-row {
  display: flex;
  gap: 10px;
  margin-top: 16px;
}

.advanced-collapse {
  border-top: 1px solid var(--z-border);
  border-bottom: 1px solid var(--z-border);
}

.advanced-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.advanced-title {
  font-size: 13px;
  color: var(--z-ink-muted);
}

.verdict-banner {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px 18px;
  border-radius: 10px;
  margin-bottom: 16px;
  border: 1px solid transparent;

  &.verdict--matched {
    background-color: var(--z-success-bg);
    border-color: var(--z-success-border);
    color: var(--z-success-fg);
  }

  &.verdict--tampered {
    background-color: var(--z-danger-bg);
    border-color: var(--z-danger-border);
    color: var(--z-danger-fg);
  }

  &.verdict--notfound {
    background-color: var(--z-muted);
    border-color: var(--z-border);
    color: var(--z-ink-secondary);
  }
}

.verdict-body {
  flex: 1;
}

.verdict-title {
  font-size: 16px;
  font-weight: 700;
  margin-bottom: 4px;
}

.verdict-desc {
  font-size: 13px;
  line-height: 1.5;
  opacity: 0.9;
}

.hash-compare-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;

  @media (max-width: 768px) {
    grid-template-columns: 1fr;
  }
}

.hash-box {
  padding: 12px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);

  &--ok {
    border-color: var(--z-success-border);
    background-color: var(--z-success-bg);
  }

  &--diff {
    border-color: var(--z-danger-border);
    background-color: var(--z-danger-bg);
  }

  &-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-size: 12px;
    font-weight: 600;
    color: var(--z-ink-secondary);
    margin-bottom: 6px;
  }
}

.hash-chip--wrap {
  display: inline-block;
  white-space: normal;
  word-break: break-all;
  cursor: pointer;
}

.hash-wrap {
  word-break: break-all;
}

.tx-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
</style>
