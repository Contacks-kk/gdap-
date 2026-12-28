<script lang="ts" setup>
import type { ContractDetailPayload, SignFieldItem, SignTaskItem } from "@@/types/domain"
import { employeeDecisionAmendmentApi } from "@@/apis/amendments"
import { fetchContractVersionPdfBlobApi, getContractDetailApi } from "@@/apis/contracts"
import { executeSignTaskApi, rejectSignTaskApi } from "@@/apis/employee"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import PdfSignFieldOverlay from "@@/components/PdfSignFieldOverlay/index.vue"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { formatChainNetworkLabel } from "@@/utils/contract-labels"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { ArrowLeft, Check, Close, Download, EditPen, Location, Refresh } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contractId = computed(() => String(route.params.id || ""))
const queryTaskId = computed(() => {
  const raw = route.query.taskId
  return typeof raw === "string" && /^\d+$/.test(raw) ? Number(raw) : undefined
})

const loading = ref(false)
const loadError = ref("")
const payload = ref<ContractDetailPayload | null>(null)

const contract = computed(() => payload.value?.contract || null)
const signers = computed(() => payload.value?.signers || [])
const tasks = computed(() => payload.value?.tasks || [])
const blockchainRecord = computed(() => payload.value?.blockchainRecord || null)

const templateHashDisplay = computed(() => {
  return contract.value?.templateHash || blockchainRecord.value?.templateHash || ""
})

const contractHashDisplay = computed(() => {
  return contract.value?.finalFileHash || blockchainRecord.value?.fileHash || ""
})

// 定位当前登录员工在该合同下对应的签署任务
const myTask = computed<SignTaskItem | null>(() => {
  if (queryTaskId.value) {
    const byQuery = tasks.value.find(item => item.id === queryTaskId.value)
    if (byQuery) {
      return byQuery
    }
  }
  const uid = userStore.profile?.userId
  if (!uid) {
    return null
  }
  const pendingMine = tasks.value.find(item => item.assigneeUserId === uid && item.taskStatus === "PENDING")
  if (pendingMine) {
    return pendingMine
  }
  return tasks.value.find(item => item.assigneeUserId === uid) || null
})

const canSign = computed(() => myTask.value?.taskStatus === "PENDING")
const isAmendmentTask = computed(() => {
  return Boolean(myTask.value?.taskType === "AMENDMENT_CONFIRM" && myTask.value?.amendmentId)
})

const pdfLoading = ref(false)
const pdfError = ref("")
const pdfSource = ref<Blob | null>(null)
const signPdfRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)

const signatureDataUrl = ref("")
const signComment = ref("")
const agreedStatement = ref(false)
const signing = ref(false)

const signDialogVisible = ref(false)
const modalPadRef = ref<InstanceType<typeof SignaturePad> | null>(null)

const rejectDialogVisible = ref(false)
const rejectReason = ref("")
const rejecting = ref(false)

const SIGN_STATUS_LABELS: Record<string, string> = {
  SIGNED: "已签署",
  PENDING: "待签署",
  REJECTED: "已拒签",
  WAITING: "待顺位"
}

/** 将签署人状态枚举映射为中文短标签 */
function formatSignStatusLabel(status?: string | null): string {
  if (!status) {
    return "待处理"
  }
  return SIGN_STATUS_LABELS[status.toUpperCase()] || "待处理"
}

/** 解析当前合同绑定的归一化签名区域列表 */
const contractSignFields = computed<SignFieldItem[]>(() => {
  const raw = contract.value?.signFieldsJson
  if (!raw) {
    return []
  }
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
})

const employeeSignField = computed<SignFieldItem | null>(() => {
  return contractSignFields.value.find(item => item.fieldType === "EMPLOYEE_SIGN") || null
})

/** PDF 加载完成后若存在待签框则自动跳转到目标页（变更确认任务跳过原合同画框） */
function handlePdfLoaded() {
  if (canSign.value && !isAmendmentTask.value && employeeSignField.value) {
    nextTick(() => {
      signPdfRef.value?.goToPage(employeeSignField.value!.page)
    })
  }
}

/** 跳转至员工待签落笔框所在页码 */
function jumpToSignField() {
  if (!employeeSignField.value) {
    return
  }
  signPdfRef.value?.goToPage(employeeSignField.value.page)
}

/** 打开居中的手写姓名弹窗 */
function openSignDialog() {
  if (!canSign.value) {
    return
  }
  signDialogVisible.value = true
  nextTick(() => {
    modalPadRef.value?.resizeCanvas()
  })
}

/** 确认弹窗内的手写笔迹并返回合同页面在圈定框内实时预览 */
function handleConfirmModalSignature() {
  const dataUrl = modalPadRef.value?.getSignatureDataUrl() || ""
  if (!dataUrl) {
    ElMessage.warning("请先在画板中书写您的姓名")
    return
  }
  signatureDataUrl.value = dataUrl
  signDialogVisible.value = false

  // 自动跳转到签名框所在页码以供核对落笔效果
  if (employeeSignField.value) {
    nextTick(() => {
      signPdfRef.value?.goToPage(employeeSignField.value!.page)
    })
  }
  ElMessage.success("签名已暂存至合同指定位置，确认无误后请点击【提交签署】")
}

/** 清除当前暂存的未提交手写签名 */
function clearPendingSignature() {
  signatureDataUrl.value = ""
}

/** 加载合同聚合详情并同步拉取最新版本 PDF 流 */
async function loadContract() {
  if (!contractId.value) {
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await getContractDetailApi(contractId.value)
    payload.value = res.data || null

    const currentVer = res.data?.contract?.currentVersionNo || 1
    loadPdfFile(currentVer)
  } catch (error) {
    payload.value = null
    loadError.value = error instanceof Error ? error.message : "加载合同详情失败"
  } finally {
    loading.value = false
  }
}

/** 拉取指定版本合同 PDF 二进制流用于左侧画布预览 */
async function loadPdfFile(versionNo = contract.value?.currentVersionNo || 1) {
  if (!contractId.value) {
    return
  }
  pdfLoading.value = true
  pdfError.value = ""
  try {
    const blob = await fetchContractVersionPdfBlobApi(contractId.value, versionNo)
    pdfSource.value = blob
  } catch (error) {
    pdfSource.value = null
    pdfError.value = error instanceof Error ? error.message : "暂未获取到合同 PDF 文件流"
  } finally {
    pdfLoading.value = false
  }
}

/** 下载当前版本合同 PDF 到本地 */
async function handleDownloadCurrentPdf() {
  if (!contractId.value) {
    return
  }
  const versionNo = contract.value?.currentVersionNo || 1
  try {
    const blob = await fetchContractVersionPdfBlobApi(contractId.value, versionNo)
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement("a")
    link.href = objectUrl
    link.download = `${contract.value?.contractNo || `contract_${contractId.value}`}_v${versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(objectUrl)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "下载合同 PDF 失败")
  }
}

/** 二次确认并提交员工手写签名至后端合成、落库及上链存证 */
async function handleConfirmSign() {
  if (!myTask.value) {
    ElMessage.warning("未匹配到可执行的待签任务")
    return
  }
  if (!signatureDataUrl.value) {
    ElMessage.warning("请先点击【签约】完成手写签名")
    return
  }
  if (!agreedStatement.value) {
    ElMessage.warning("请先勾选并确认电子签署法律声明")
    return
  }

  try {
    await ElMessageBox.confirm(
      "是否确认提交？提交后您的手写签名将合成至合同文件圈定区域、写入数据库并上链存证，一旦上链不可篡改或撤销。",
      "确认提交签署",
      {
        type: "warning",
        confirmButtonText: "确认提交",
        cancelButtonText: "再检查一下"
      }
    )
  } catch {
    return
  }

  signing.value = true
  try {
    // 变更确认任务走变更决策接口，普通合同签署走签署接口
    if (isAmendmentTask.value && myTask.value.amendmentId) {
      await employeeDecisionAmendmentApi(myTask.value.amendmentId, {
        decision: "ACCEPTED",
        comment: signComment.value.trim() || undefined,
        signType: "HANDWRITTEN",
        signatureImageBase64: signatureDataUrl.value,
        stampPage: 1
      })
      ElMessage.success("变更协议已确认签署并追加上链存证")
    } else {
      const res = await executeSignTaskApi(myTask.value.id, {
        signType: "HANDWRITTEN",
        signatureImageBase64: signatureDataUrl.value,
        stampPage: employeeSignField.value?.page || 1,
        signComment: signComment.value.trim() || undefined,
        autoAnchorOnFinal: true
      })

      if (res.data?.anchorResponse) {
        const networkLabel = formatChainNetworkLabel(res.data.anchorResponse.chainMode)
        ElMessage.success(
          `签署完成并已自动上链（${networkLabel} · 区块 #${res.data.anchorResponse.blockNumber}）`
        )
      } else {
        ElMessage.success(`签署完成，已生成不可变版本 v${res.data?.versionNo ?? "-"}`)
      }
    }

    signatureDataUrl.value = ""
    agreedStatement.value = false
    signComment.value = ""
    await loadContract()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    signing.value = false
  }
}

/** 提交员工拒签理由 */
async function handleConfirmReject() {
  if (!myTask.value) {
    ElMessage.warning("未匹配到可拒签的任务")
    return
  }
  if (!rejectReason.value.trim()) {
    ElMessage.warning("请填写拒签说明或异议条款")
    return
  }

  rejecting.value = true
  try {
    if (isAmendmentTask.value && myTask.value.amendmentId) {
      await employeeDecisionAmendmentApi(myTask.value.amendmentId, {
        decision: "REJECTED",
        comment: rejectReason.value.trim()
      })
      ElMessage.success("已拒绝该变更协议，原合同版本保持有效")
    } else {
      await rejectSignTaskApi(myTask.value.id, {
        reason: rejectReason.value.trim()
      })
      ElMessage.success("已提交拒签反馈，系统将通知企业 HR")
    }
    rejectDialogVisible.value = false
    loadContract()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    rejecting.value = false
  }
}

onMounted(() => {
  loadContract()
})
</script>

<template>
  <div class="app-container">
    <div class="top-bar">
      <div class="top-left">
        <el-button :icon="ArrowLeft" @click="router.push('/contracts')">
          返回合同管理
        </el-button>
        <el-tag type="primary" effect="plain">
          当前组织：{{ userStore.currentOrgName || (userStore.currentOrgId ? `#${userStore.currentOrgId}` : "未选择") }}
        </el-tag>
        <h2 class="title">
          {{ contract?.title || `合同预览与签署 #${contractId}` }}
        </h2>
        <StatusTag v-if="contract?.status" kind="contract" :value="contract.status" />
        <ChainModeBadge v-if="contract" :mode="blockchainRecord?.chainMode || null" />
      </div>
      <div class="top-actions">
        <el-button :icon="Download" @click="handleDownloadCurrentPdf">
          下载当前 PDF
        </el-button>
        <el-button :icon="Refresh" :loading="loading" @click="loadContract">
          刷新状态
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载合同失败：${loadError}`"
    />

    <div v-loading="loading" class="sign-layout">
      <div class="pdf-pane">
        <PdfPreviewer
          ref="signPdfRef"
          :source="pdfSource"
          :file-name="contract ? `${contract.contractNo}_v${contract.currentVersionNo}.pdf` : '合同.pdf'"
          :loading="pdfLoading"
          :error-message="pdfError"
          @loaded="handlePdfLoaded"
          @retry="loadPdfFile()"
        >
          <template #overlay="{ page }">
            <PdfSignFieldOverlay
              v-if="canSign && !isAmendmentTask && contractSignFields.length > 0"
              :fields="contractSignFields"
              :current-page="page"
              mode="preview"
              :can-sign="canSign"
              :signature-preview-url="signatureDataUrl"
              @sign-field-click="openSignDialog"
            />
          </template>
        </PdfPreviewer>
      </div>

      <div class="action-pane">
        <el-card shadow="never" class="mb-4">
          <template #header>
            <span class="panel-title">模板链上哈希核验面板</span>
          </template>
          <el-alert
            v-if="templateHashDisplay"
            type="success"
            show-icon
            :closable="false"
            class="mb-3"
            title="本合同源自已发布并上链锚定的标准模板版本"
          />
          <el-alert
            v-else
            type="info"
            show-icon
            :closable="false"
            class="mb-3"
            title="当前合同未绑定链上锚定模板哈希（自定义发起或待模板发布关联）"
          />
          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="模板哈希">
              <button
                v-if="templateHashDisplay"
                type="button"
                class="hash-chip hash-copy-btn"
                :title="templateHashDisplay"
                @click="copyToClipboard(templateHashDisplay, '模板哈希')"
              >
                {{ formatShortHash(templateHashDisplay, 10, 8) }} · 复制
              </button>
              <span v-else class="muted-text">-</span>
            </el-descriptions-item>
            <el-descriptions-item label="合同定稿哈希">
              <button
                v-if="contractHashDisplay"
                type="button"
                class="hash-chip hash-copy-btn"
                :title="contractHashDisplay"
                @click="copyToClipboard(contractHashDisplay, '定稿哈希')"
              >
                {{ formatShortHash(contractHashDisplay, 10, 8) }} · 复制
              </button>
              <span v-else class="muted-text">签署完成后生成</span>
            </el-descriptions-item>
          </el-descriptions>
        </el-card>

        <el-card shadow="never" class="mb-4">
          <template #header>
            <span class="panel-title">合同核心信息</span>
          </template>
          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="合同编号">
              <span class="mono-text">{{ contract?.contractNo || "-" }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="当前版本">
              v{{ contract?.currentVersionNo || 1 }}
            </el-descriptions-item>
            <el-descriptions-item label="合同期限">
              {{ contract?.effectiveDate || "-" }} 至 {{ contract?.expireDate || "-" }}
            </el-descriptions-item>
            <el-descriptions-item v-if="myTask" label="我的签署任务">
              #{{ myTask.signOrder }} ·
              <StatusTag kind="task" :value="myTask.taskStatus" />
            </el-descriptions-item>
            <el-descriptions-item label="顺序签署进度">
              <div class="signer-chips">
                <el-tag
                  v-for="s in signers"
                  :key="s.id"
                  size="small"
                  :type="s.signStatus === 'SIGNED' ? 'success' : s.signStatus === 'REJECTED' ? 'danger' : 'warning'"
                >
                  #{{ s.signOrder }} {{ s.signerName }} · {{ formatSignStatusLabel(s.signStatus) }}
                </el-tag>
              </div>
            </el-descriptions-item>
          </el-descriptions>
        </el-card>

        <el-card v-if="canSign" shadow="never">
          <template #header>
            <div class="cert-header">
              <span class="panel-title">{{ isAmendmentTask ? "合同变更确认签署" : "电子签约操作" }}</span>
              <el-button
                v-if="!isAmendmentTask && employeeSignField"
                link
                type="primary"
                size="small"
                :icon="Location"
                @click="jumpToSignField"
              >
                定位待签区（第 {{ employeeSignField.page }} 页）
              </el-button>
            </div>
          </template>

          <el-alert
            v-if="!signatureDataUrl"
            type="info"
            show-icon
            :closable="false"
            class="mb-3"
            :title="employeeSignField ? '请完整阅读左侧合同原文，点击【签约】弹窗手写姓名，落笔效果将自动预览在划定框内。' : '请完整阅读左侧合同原文后点击【签约】弹窗手写姓名。'"
          />

          <div v-if="signatureDataUrl" class="sig-preview">
            <div class="sig-preview-head">
              <span class="sig-preview-label">已采集手写笔迹（尚未提交）</span>
              <div>
                <el-button link type="primary" size="small" @click="openSignDialog">
                  重新签名
                </el-button>
                <el-button link type="danger" size="small" @click="clearPendingSignature">
                  清除
                </el-button>
              </div>
            </div>
            <div class="sig-preview-paper">
              <img :src="signatureDataUrl" alt="手写签名预览" class="sig-preview-img">
            </div>
          </div>

          <el-button
            v-if="!signatureDataUrl"
            type="primary"
            size="large"
            class="w-full"
            :icon="EditPen"
            @click="openSignDialog"
          >
            签约
          </el-button>

          <template v-else>
            <el-input
              v-model="signComment"
              class="mt-3"
              placeholder="签署备注（选填）"
              clearable
            />

            <el-checkbox v-model="agreedStatement" class="statement-check">
              本人已完整阅读左侧合同全部条款并核对落笔位置与原件锚定信息，确认由本人真实意愿手写签署，并知悉定稿文件 SHA-256 哈希将写入区块链存证。
            </el-checkbox>

            <div class="sign-submit-row">
              <el-button
                type="primary"
                size="large"
                class="flex-1"
                :icon="Check"
                :loading="signing"
                :disabled="!agreedStatement"
                @click="handleConfirmSign"
              >
                提交签署
              </el-button>
            </div>
          </template>

          <div class="sign-secondary-row">
            <el-button
              type="danger"
              plain
              class="w-full"
              :icon="Close"
              @click="rejectDialogVisible = true"
            >
              拒签并反馈异议
            </el-button>
          </div>
        </el-card>

        <el-card v-else shadow="never">
          <template #header>
            <div class="cert-header">
              <span class="panel-title">签署与链上存证凭证</span>
              <ChainModeBadge v-if="contract" :mode="blockchainRecord?.chainMode || null" />
            </div>
          </template>

          <el-alert
            v-if="myTask?.taskStatus === 'WAITING'"
            type="info"
            show-icon
            :closable="false"
            class="mb-3"
            title="当前尚未轮到您的签署顺位，请等待前置签署人完成后再执行签署。"
          />

          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="合同状态">
              <StatusTag v-if="contract?.status" kind="contract" :value="contract.status" />
            </el-descriptions-item>
            <el-descriptions-item label="任务完成时间">
              {{ myTask?.completedAt || "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="区块高度">
              {{ blockchainRecord?.blockNumber !== undefined && blockchainRecord?.blockNumber !== null ? `#${blockchainRecord.blockNumber}` : "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="上链耗时">
              <span v-if="blockchainRecord" class="tabular-nums">
                链上 {{ blockchainRecord.pureChainMs ?? "-" }} ms · 总计 {{ blockchainRecord.totalApiMs ?? "-" }} ms
              </span>
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="交易哈希">
              <button
                v-if="blockchainRecord?.txHash"
                type="button"
                class="hash-chip hash-copy-btn"
                :title="blockchainRecord.txHash"
                @click="copyToClipboard(blockchainRecord.txHash, '交易哈希')"
              >
                {{ formatShortHash(blockchainRecord.txHash, 10, 8) }} · 复制
              </button>
              <span v-else class="muted-text">-</span>
            </el-descriptions-item>
          </el-descriptions>
        </el-card>
      </div>
    </div>

    <el-dialog
      v-model="signDialogVisible"
      title="手写签署您的姓名"
      width="640px"
      append-to-body
      destroy-on-close
    >
      <SignaturePad ref="modalPadRef" :height="240" />
      <template #footer>
        <el-button @click="signDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" @click="handleConfirmModalSignature">
          确认签名
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rejectDialogVisible" title="拒签合同" width="440px">
      <el-form label-position="top">
        <el-form-item label="请填写拒签原因或条款异议" required>
          <el-input
            v-model="rejectReason"
            type="textarea"
            :rows="4"
            placeholder="例如：薪资条款与录用通知不一致，请 HR 核对后重新发起"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialogVisible = false">
          取消
        </el-button>
        <el-button type="danger" :loading="rejecting" @click="handleConfirmReject">
          确认拒签
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.top-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.top-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;

  .title {
    margin: 0;
    font-size: 18px;
    font-weight: 600;
    color: var(--z-ink);
  }
}

.top-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sign-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(340px, 0.95fr);
  gap: 18px;
  align-items: start;

  @media (max-width: 1080px) {
    grid-template-columns: 1fr;
  }
}

.panel-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.signer-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.cert-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.sig-preview {
  margin-top: 4px;
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);

  &-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
  }

  &-label {
    font-size: 12px;
    color: var(--z-ink-muted);
  }

  &-paper {
    padding: 8px;
    border-radius: var(--z-radius-sm);
    border: 1px solid var(--z-paper-border);
    background-color: var(--z-paper-bg);
  }

  &-img {
    max-height: 76px;
    max-width: 100%;
    object-fit: contain;
    display: block;
    margin: 0 auto;
  }
}

.statement-check {
  margin-top: 14px;
  white-space: normal;
  height: auto;
  align-items: flex-start;

  :deep(.el-checkbox__label) {
    white-space: normal;
    line-height: 1.55;
    font-size: 12px;
  }
}

.sign-submit-row {
  margin-top: 14px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.sign-secondary-row {
  margin-top: 10px;
}

.hash-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.muted-text {
  font-size: 12px;
  color: var(--z-ink-muted);
}
</style>
