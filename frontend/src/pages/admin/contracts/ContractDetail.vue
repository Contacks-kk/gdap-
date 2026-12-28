<script lang="ts" setup>
import type {
  ContractDetailPayload,
  ContractTimelineItem,
  ContractVersionItem,
  EvidenceItem,
  SealItem,
  SignRecordItem,
  VerifyResponseItem
} from "@@/types/domain"
import { createAmendmentApi } from "@@/apis/amendments"
import {
  anchorContractEvidenceApi,
  fetchContractVersionPdfBlobApi,
  getContractDetailApi,
  getContractSignRecordsApi,
  getContractTimelineApi,
  revokeContractApi,
  submitContractForSigningApi
} from "@@/apis/contracts"
import { executeSignTaskApi, sealSignTaskApi } from "@@/apis/employee"
import { getContractEvidenceHistoryApi } from "@@/apis/evidences"
import { getSealsApi } from "@@/apis/seals"
import { verifyContractFileApi, verifyPublicContractFileApi } from "@@/apis/verifier"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import IterationTimeline from "@@/components/IterationTimeline/index.vue"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { buildContractIterations } from "@@/utils/contract-iterations"
import { formatContractType } from "@@/utils/contract-labels"
import { computeFileSha256 } from "@@/utils/crypto"
import {
  ArrowDown,
  ArrowLeft,
  CircleCheckFilled,
  Connection,
  Delete,
  DocumentChecked,
  Download,
  Edit,
  EditPen,
  Position,
  Refresh,
  Stamp,
  WarningFilled
} from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"
import EvidenceCertificateDialog from "./components/EvidenceCertificateDialog.vue"
import VersionDiffDialog from "./components/VersionDiffDialog.vue"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contractId = computed(() => String(route.params.id || ""))

const historicalOrgId = computed<number | null>(() => {
  const raw = route.query.orgId
  if (typeof raw !== "string" || !/^\d+$/.test(raw)) {
    return null
  }
  const parsed = Number(raw)
  const inHistorical = userStore.historicalOrgs.some(item => item.orgId === parsed)
  return inHistorical ? parsed : null
})

const isHistoricalReadonly = computed(() => {
  return historicalOrgId.value !== null || !userStore.hasActiveOrg
})

const historicalOrgName = computed(() => {
  if (!historicalOrgId.value) {
    return ""
  }
  const matched = userStore.historicalOrgs.find(item => item.orgId === historicalOrgId.value)
  return matched?.orgName || `历史组织 #${historicalOrgId.value}`
})

const isFromOriginal = computed(() => {
  return route.query.from === "original" && Boolean(detail.value?.templateId)
})

const loading = ref(false)
const loadError = ref("")
const payload = ref<ContractDetailPayload | null>(null)
const signRecords = ref<SignRecordItem[]>([])
const timeline = ref<ContractTimelineItem[]>([])
const evidenceHistory = ref<EvidenceItem[]>([])
const seals = ref<SealItem[]>([])

const detail = computed(() => payload.value?.contract || null)
const signers = computed(() => payload.value?.signers || [])
const versions = computed(() => payload.value?.versions || [])
const amendments = computed(() => payload.value?.amendments || [])
const signTasks = computed(() => payload.value?.tasks || [])
const blockchainRecord = computed(() => payload.value?.blockchainRecord || null)

const selectedVersionNo = ref<number>(1)
const selectedIterSeq = ref<number>(1)
const docViewMode = ref<"signed" | "original">("signed")
const pdfLoading = ref(false)
const pdfError = ref("")
const pdfSource = ref<Blob | null>(null)

const submitting = ref(false)
const anchoring = ref(false)

// 实时三步验签状态（0=未开始, 1=计算本地指纹, 2=调用链上核验, 3=完成）
const verifying = ref(false)
const verifyStep = ref<0 | 1 | 2 | 3>(0)
const verifyError = ref("")
const verifyResult = ref<VerifyResponseItem | null>(null)
const localComputedHash = ref("")

// 弹窗态
const certDialogVisible = ref(false)
const diffDialogVisible = ref(false)

const myPendingTask = computed(() => {
  if (isHistoricalReadonly.value) {
    return null
  }
  const uid = userStore.profile?.userId
  if (!uid) {
    return null
  }
  return signTasks.value.find(t => t.assigneeUserId === uid && t.taskStatus === "PENDING") || null
})

const sealableTask = computed(() => {
  if (isHistoricalReadonly.value) {
    return null
  }
  if (myPendingTask.value) {
    return myPendingTask.value
  }
  return signTasks.value.find(t => t.taskStatus === "PENDING") || null
})

const signDialogVisible = ref(false)
const signing = ref(false)
const signatureDataUrl = ref("")
const signComment = ref("")

const sealDialogVisible = ref(false)
const sealing = ref(false)
const selectedSealId = ref<number | undefined>(undefined)
const sealComment = ref("")

const amendDialogVisible = ref(false)
const amending = ref(false)
const amendReason = ref("")
const amendSummary = ref("")

const canSubmit = computed(() => {
  return !isHistoricalReadonly.value
    && userStore.permissions.includes("contract:launch")
    && detail.value?.status === "DRAFT"
})
const canAnchor = computed(() => {
  return !isHistoricalReadonly.value
    && detail.value?.status === "SIGNED"
    && detail.value?.chainStatus !== "CONFIRMED"
})
const canAmend = computed(() => {
  return !isHistoricalReadonly.value
    && userStore.permissions.includes("contract:amend")
    && (detail.value?.status === "SIGNED" || detail.value?.status === "ON_CHAIN")
})
const canRevoke = computed(() => {
  if (isHistoricalReadonly.value || !userStore.permissions.includes("contract:revoke")) {
    return false
  }
  const st = detail.value?.status
  return Boolean(st && st !== "SIGNED" && st !== "ON_CHAIN" && st !== "REVOKED" && detail.value?.chainStatus !== "CONFIRMED")
})

const templateHashValue = computed(() => {
  return detail.value?.templateHash || blockchainRecord.value?.templateHash || ""
})

const finalFileHashValue = computed(() => {
  return detail.value?.finalFileHash || blockchainRecord.value?.fileHash || ""
})

const sortedVersions = computed<ContractVersionItem[]>(() => {
  return [...versions.value].sort((a, b) => a.versionNo - b.versionNo)
})

// 按签约轮次合并底层版本记录为无箭头迭代轨道数据（最新在前）
const iterations = computed(() => {
  return buildContractIterations(versions.value, amendments.value, signers.value, signRecords.value)
})

const activeIteration = computed(() => {
  return iterations.value.find(item => item.seq === selectedIterSeq.value) || iterations.value[0] || null
})

const activeFileLabel = computed(() => {
  if (!activeIteration.value) {
    return detail.value ? `${detail.value.contractNo}.pdf` : "合同.pdf"
  }
  const suffix = docViewMode.value === "signed"
    ? (activeIteration.value.isFinalized ? "已签定稿" : "待签最新稿")
    : "合同原件"
  return `${detail.value?.contractNo || `contract_${contractId.value}`}_迭代${activeIteration.value.seq}_${suffix}.pdf`
})

const trustCardState = computed<"verified" | "danger" | "pending">(() => {
  if (verifyResult.value) {
    if (verifyResult.value.verifyResult === "MATCHED") {
      return "verified"
    }
    if (verifyResult.value.verifyResult === "TAMPERED" || verifyResult.value.verifyResult === "CHAIN_MISMATCH") {
      return "danger"
    }
  }
  if (detail.value?.chainStatus === "CONFIRMED" || blockchainRecord.value?.chainStatus === "CONFIRMED") {
    return "verified"
  }
  return "pending"
})

const trustHeadline = computed(() => {
  if (verifyResult.value) {
    if (verifyResult.value.verifyResult === "MATCHED") {
      return "实时核验通过 · 文件未被篡改"
    }
    if (verifyResult.value.verifyResult === "TAMPERED" || verifyResult.value.verifyResult === "CHAIN_MISMATCH") {
      return "警告：文件数字指纹不一致"
    }
    return "暂未在链上匹配到存证"
  }
  if (trustCardState.value === "verified") {
    return "区块链存证核验通过 · 未被篡改"
  }
  return "当前合同尚未定稿上链"
})

const trustSubline = computed(() => {
  if (verifyResult.value?.verifyResult === "MATCHED") {
    const blk = verifyResult.value.blockNumber ?? blockchainRecord.value?.blockNumber
    const ms = verifyResult.value.pureVerifyMs ?? verifyResult.value.totalApiMs
    return `链上区块 ${blk !== undefined && blk !== null ? `#${blk}` : "-"} 核验一致${ms !== undefined && ms !== null ? ` · 耗时 ${ms}ms` : ""}`
  }
  if (blockchainRecord.value?.anchoredAt) {
    const blk = blockchainRecord.value.blockNumber
    return `已于 ${blockchainRecord.value.anchoredAt} 存证（区块 #${blk ?? "-"}）`
  }
  return "完成各方签署后自动上链存证，锁定防篡改指纹。"
})

/** 将签章类型枚举映射为中文名称 */
function formatSealTypeLabel(sealType?: string | null): string {
  const map: Record<string, string> = {
    OFFICIAL: "企业公章",
    CONTRACT: "合同专用章",
    LEGAL_REP: "法人名章",
    PERSONAL_SIGN: "手写签名章"
  }
  if (!sealType) {
    return "印章"
  }
  return map[sealType.toUpperCase()] || "印章"
}

/** 选中某次迭代后，默认优先预览该轮签约后定稿合同 */
function handleSelectIteration(seq: number) {
  const matched = iterations.value.find(item => item.seq === seq)
  if (!matched) {
    return
  }
  selectedIterSeq.value = matched.seq
  docViewMode.value = "signed"
  loadContractPdf(matched.signedVersion.versionNo)
}

/** 在当前迭代内切换预览「已签定稿」或「合同原件」 */
function handleSwitchDocView(mode: "signed" | "original") {
  if (!activeIteration.value) {
    return
  }
  if (mode === "original" && !activeIteration.value.hasDistinctOriginal) {
    ElMessage.info("当前迭代仅有一份文件，暂无独立原件")
    return
  }
  docViewMode.value = mode
  const targetVersionNo = mode === "signed"
    ? activeIteration.value.signedVersion.versionNo
    : activeIteration.value.originalVersion.versionNo
  loadContractPdf(targetVersionNo)
}

/** 响应下载下拉选项（当前迭代签约合同 / 对应原件模板） */
function handleDownloadChoice(kind: string | number | object) {
  const mode: "signed" | "original" = kind === "original" ? "original" : "signed"
  if (!activeIteration.value) {
    handleDownloadVersion(selectedVersionNo.value)
    return
  }
  const targetVer = mode === "signed"
    ? activeIteration.value.signedVersion.versionNo
    : activeIteration.value.originalVersion.versionNo
  const suffix = mode === "signed" ? "已签定稿" : "合同原件"
  handleDownloadVersion(targetVer, `${detail.value?.contractNo || `contract_${contractId.value}`}_迭代${activeIteration.value.seq}_${suffix}.pdf`)
}

/** 加载合同聚合详情、时间线、存证链表、印章与签署记录 */
async function loadContractOverview() {
  if (!contractId.value) {
    return
  }

  loading.value = true
  loadError.value = ""
  verifyResult.value = null
  verifyStep.value = 0
  verifyError.value = ""

  try {
    const orgOpts = historicalOrgId.value
      ? {
          orgId: historicalOrgId.value
        }
      : undefined
    const [detailRes, recordRes, timelineRes, historyRes, sealRes] = await Promise.all([
      getContractDetailApi(contractId.value, orgOpts),
      getContractSignRecordsApi(contractId.value, orgOpts).catch(() => ({ data: [] as SignRecordItem[] })),
      getContractTimelineApi(contractId.value, orgOpts).catch(() => ({ data: [] as ContractTimelineItem[] })),
      isHistoricalReadonly.value
        ? Promise.resolve({ data: [] as EvidenceItem[] })
        : getContractEvidenceHistoryApi(contractId.value).catch(() => ({ data: [] as EvidenceItem[] })),
      isHistoricalReadonly.value
        ? Promise.resolve({ data: [] as SealItem[] })
        : getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])

    payload.value = detailRes.data || null
    signRecords.value = Array.isArray(recordRes.data) ? recordRes.data : []
    timeline.value = Array.isArray(timelineRes.data)
      ? timelineRes.data
      : (detailRes.data?.timeline || [])
    evidenceHistory.value = Array.isArray(historyRes.data) ? historyRes.data : []
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []

    const latestIter = iterations.value[0]
    if (latestIter) {
      selectedIterSeq.value = latestIter.seq
      docViewMode.value = "signed"
      loadContractPdf(latestIter.signedVersion.versionNo)
    } else {
      const latestNo = detailRes.data?.contract?.currentVersionNo || 1
      selectedVersionNo.value = latestNo
      loadContractPdf(latestNo)
    }
  } catch (error) {
    payload.value = null
    signRecords.value = []
    timeline.value = []
    evidenceHistory.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同详情失败"
  } finally {
    loading.value = false
  }
}

/** 拉取指定版本合同 PDF 二进制流 */
async function loadContractPdf(versionNo = selectedVersionNo.value) {
  if (!contractId.value) {
    return
  }
  selectedVersionNo.value = versionNo
  pdfLoading.value = true
  pdfError.value = ""
  try {
    const orgOpts = historicalOrgId.value
      ? {
          orgId: historicalOrgId.value
        }
      : undefined
    pdfSource.value = await fetchContractVersionPdfBlobApi(contractId.value, versionNo, orgOpts)
  } catch (error) {
    pdfSource.value = null
    pdfError.value = error instanceof Error ? error.message : "暂未拉取到该版本合同 PDF 文件"
  } finally {
    pdfLoading.value = false
  }
}

/** 下载指定版本合同 PDF */
async function handleDownloadVersion(versionNo: number, customFileName?: string) {
  if (!contractId.value) {
    return
  }
  try {
    const orgOpts = historicalOrgId.value
      ? {
          orgId: historicalOrgId.value
        }
      : undefined
    const blob = await fetchContractVersionPdfBlobApi(contractId.value, versionNo, orgOpts)
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement("a")
    link.href = objectUrl
    link.download = customFileName || `${detail.value?.contractNo || `contract_${contractId.value}`}_v${versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(objectUrl)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "PDF 下载失败")
  }
}

/** 执行真实三步实时验签：重算 PDF SHA-256 并调后端核对链上记录 */
async function handleLiveVerify() {
  if (!detail.value || verifying.value) {
    return
  }

  verifying.value = true
  verifyError.value = ""
  verifyResult.value = null
  localComputedHash.value = ""
  verifyStep.value = 1

  try {
    const targetVersion = detail.value.currentVersionNo || selectedVersionNo.value
    const orgOpts = historicalOrgId.value
      ? {
          orgId: historicalOrgId.value
        }
      : undefined
    const blob = await fetchContractVersionPdfBlobApi(contractId.value, targetVersion, orgOpts)
    const fileName = `${detail.value.contractNo}_v${targetVersion}.pdf`
    const file = new File([blob], fileName, {
      type: "application/pdf"
    })

    // 步骤 1：浏览器本地重算真实 PDF SHA-256 指纹
    localComputedHash.value = await computeFileSha256(file)
    verifyStep.value = 2

    // 步骤 2：调用后端验真接口与链上存证交叉比对
    const numericId = Number(contractId.value)
    const verifyOpts = Number.isInteger(numericId) && numericId > 0
      ? {
          contractId: numericId
        }
      : {
          contractNo: detail.value.contractNo
        }
    const res = isHistoricalReadonly.value
      ? await verifyPublicContractFileApi(file, verifyOpts)
      : await verifyContractFileApi(file, verifyOpts)

    verifyResult.value = res.data || null
    verifyStep.value = 3
  } catch (error) {
    verifyError.value = error instanceof Error ? error.message : "实时验签失败，请稍后重试"
  } finally {
    verifying.value = false
  }
}

/** 提交草稿合同进入顺序签署流程 */
async function handleSubmitSigning() {
  submitting.value = true
  try {
    await submitContractForSigningApi(contractId.value)
    ElMessage.success("合同已提交签署，首位签署任务已激活")
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    submitting.value = false
  }
}

/** 打开企业印章盖章弹窗 */
function openSealDialog() {
  const defaultSeal = seals.value.find(s => s.isDefault) || seals.value[0]
  selectedSealId.value = defaultSeal?.id
  sealComment.value = ""
  sealDialogVisible.value = true
}

/** 调用企业电子印章盖章接口 */
async function handleConfirmSeal() {
  if (!sealableTask.value) {
    ElMessage.warning("当前无待盖章任务")
    return
  }

  sealing.value = true
  try {
    const res = await sealSignTaskApi(sealableTask.value.id, {
      sealId: selectedSealId.value,
      stampPage: 1,
      signComment: sealComment.value.trim() || undefined
    })
    ElMessage.success(`企业盖章成功（已生成版本 v${res.data?.versionNo ?? "-"}）`)
    sealDialogVisible.value = false
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    sealing.value = false
  }
}

/** 手动触发已定稿合同的链上存证 */
async function handleAnchorEvidence() {
  anchoring.value = true
  try {
    const res = await anchorContractEvidenceApi(contractId.value)
    ElMessage.success(`上链存证成功（区块 #${res.data?.blockNumber ?? "-"}）`)
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    anchoring.value = false
  }
}

/** 打开发起合同变更协议弹窗 */
function goInitiateAmendment() {
  amendReason.value = ""
  amendSummary.value = ""
  amendDialogVisible.value = true
}

/** 提交新建合同变更协议草稿 */
async function handleConfirmAmend() {
  if (!amendReason.value.trim()) {
    ElMessage.warning("请填写变更原因")
    return
  }

  amending.value = true
  try {
    await createAmendmentApi(contractId.value, {
      reason: amendReason.value.trim(),
      diffSummaryJson: amendSummary.value.trim() || undefined
    })
    ElMessage.success("变更协议已发起，可在「合同管理」中完成盖章")
    amendDialogVisible.value = false
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    amending.value = false
  }
}

/** 返回合同管理页、历史组织或所属原件人员列表 */
function goBack() {
  if (historicalOrgId.value) {
    router.push({
      path: "/contracts",
      query: {
        orgId: String(historicalOrgId.value)
      }
    })
    return
  }
  if (isFromOriginal.value && detail.value?.templateId) {
    router.push(`/contracts/originals/${detail.value.templateId}/participants`)
    return
  }
  router.push("/contracts")
}

/** 撤销尚未上链定稿的合同 */
async function handleRevoke() {
  try {
    await ElMessageBox.confirm("确认撤销当前合同？已上链锚定的合同不可撤销。", "撤销合同", {
      type: "warning"
    })
  } catch {
    return
  }

  try {
    await revokeContractApi(contractId.value)
    ElMessage.success("合同已撤销")
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  }
}

/** 打开手写签名弹窗 */
function openInlineSignDialog() {
  signatureDataUrl.value = ""
  signComment.value = ""
  signDialogVisible.value = true
}

/** 提交手写签名任务 */
async function submitInlineSign() {
  if (!myPendingTask.value) {
    return
  }
  if (!signatureDataUrl.value) {
    ElMessage.warning("请先在手写板完成签名")
    return
  }

  signing.value = true
  try {
    const res = await executeSignTaskApi(myPendingTask.value.id, {
      signType: "HANDWRITTEN",
      signatureImageBase64: signatureDataUrl.value,
      stampPage: 1,
      signComment: signComment.value.trim() || undefined,
      autoAnchorOnFinal: true
    })
    ElMessage.success(
      res.data?.finalVersion
        ? "全部签署已完成，最终版本已触发上链存证"
        : `签署成功（已生成 v${res.data?.versionNo}）`
    )
    signDialogVisible.value = false
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    signing.value = false
  }
}

onMounted(() => {
  loadContractOverview()
})
</script>

<template>
  <div class="app-container detail-page">
    <el-breadcrumb separator="/" class="mb-3">
      <template v-if="isFromOriginal && detail?.templateId">
        <el-breadcrumb-item :to="{ path: '/contracts/originals' }">
          原件管理
        </el-breadcrumb-item>
        <el-breadcrumb-item :to="{ path: `/contracts/originals/${detail.templateId}/participants` }">
          签署人员列表
        </el-breadcrumb-item>
      </template>
      <el-breadcrumb-item
        v-else
        :to="historicalOrgId ? { path: '/contracts', query: { orgId: String(historicalOrgId) } } : { path: '/contracts' }"
      >
        合同管理
      </el-breadcrumb-item>
      <el-breadcrumb-item>{{ detail?.title || `合同 #${contractId}` }}</el-breadcrumb-item>
    </el-breadcrumb>

    <div class="top-bar">
      <div class="top-left">
        <el-button :icon="ArrowLeft" @click="goBack">
          返回
        </el-button>
        <h2 class="title">
          {{ detail?.title || `合同详情 #${contractId}` }}
        </h2>
        <StatusTag v-if="detail?.status" kind="contract" :value="detail.status" />
      </div>
      <div class="top-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadContractOverview">
          刷新
        </el-button>
        <el-button
          v-if="canSubmit"
          type="primary"
          :icon="Position"
          :loading="submitting"
          @click="handleSubmitSigning"
        >
          提交发起签署
        </el-button>
        <el-button
          v-if="sealableTask && userStore.permissions.includes('seal:company_stamp')"
          type="warning"
          :icon="Stamp"
          @click="openSealDialog"
        >
          企业盖章
        </el-button>
        <el-button v-if="myPendingTask" type="primary" plain :icon="EditPen" @click="openInlineSignDialog">
          手写签署
        </el-button>
        <el-button
          v-if="canAmend"
          type="primary"
          plain
          :icon="Edit"
          @click="goInitiateAmendment"
        >
          发起合同变更
        </el-button>
        <el-button v-if="canAnchor" type="success" plain :icon="Connection" :loading="anchoring" @click="handleAnchorEvidence">
          触发链上存证
        </el-button>
        <el-button
          v-if="canRevoke"
          type="danger"
          plain
          :icon="Delete"
          @click="handleRevoke"
        >
          撤销合同
        </el-button>
      </div>
    </div>

    <div v-if="detail" class="meta-strip">
      <span>类型：<strong>{{ formatContractType(detail.contractType) }}</strong></span>
      <span class="meta-dot">·</span>
      <span>编号：<span class="mono-text">{{ detail.contractNo }}</span></span>
      <span class="meta-dot">·</span>
      <span>有效期：<strong>{{ detail.effectiveDate || "-" }} 至 {{ detail.expireDate || "-" }}</strong></span>
      <span class="meta-dot">·</span>
      <span>签约迭代：<strong>共 {{ iterations.length || 1 }} 次<template v-if="activeIteration">（当前 #{{ activeIteration.seq }} · {{ activeIteration.label }}）</template></strong></span>
    </div>

    <el-alert
      v-if="isHistoricalReadonly"
      type="info"
      show-icon
      :closable="false"
      class="mb-3"
      :title="`当前为历史离职组织「${historicalOrgName || '已离职组织'}」只读存档视图，仅支持查阅与下载历史文件。`"
    />

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-3"
      :title="`无法加载合同详情：${loadError}`"
    />

    <div v-loading="loading" class="workbench-grid">
      <!-- 左栏：专注合同 PDF 正文阅读 -->
      <section class="left-reader">
        <el-card shadow="never" class="reader-card">
          <div class="pdf-version-bar">
            <div class="version-left">
              <div class="doc-seg-switch" role="tablist" aria-label="文档视图切换">
                <button
                  type="button"
                  class="doc-seg-btn"
                  :class="{ 'is-active': docViewMode === 'signed' }"
                  @click="handleSwitchDocView('signed')"
                >
                  {{ activeIteration && !activeIteration.isFinalized ? "待签最新稿" : "已签定稿" }}
                </button>
                <button
                  type="button"
                  class="doc-seg-btn"
                  :class="{ 'is-active': docViewMode === 'original' }"
                  :disabled="!activeIteration?.hasDistinctOriginal"
                  @click="handleSwitchDocView('original')"
                >
                  合同原件
                </button>
              </div>
              <el-tooltip
                :disabled="sortedVersions.length >= 2"
                content="至少存在两个版本时可对比差异"
                placement="top"
              >
                <span>
                  <el-button
                    size="small"
                    :disabled="sortedVersions.length < 2"
                    @click="diffDialogVisible = true"
                  >
                    对比差异
                  </el-button>
                </span>
              </el-tooltip>
            </div>
            <el-dropdown trigger="click" @command="(cmd) => handleDownloadChoice(cmd)">
              <el-button type="primary" plain size="small" :icon="Download">
                下载文件
                <el-icon class="el-icon--right">
                  <ArrowDown />
                </el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="signed">
                    当前迭代签约合同（PDF）
                  </el-dropdown-item>
                  <el-dropdown-item command="original" :disabled="!activeIteration?.hasDistinctOriginal">
                    对应合同原件 / 模板（PDF）
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>

          <PdfPreviewer
            :source="pdfSource"
            :file-name="activeFileLabel"
            :loading="pdfLoading"
            :error-message="pdfError"
            @retry="loadContractPdf(selectedVersionNo)"
          />
        </el-card>
      </section>

      <!-- 右栏：常驻粘性安全验签、签署进度与版本溯源 -->
      <aside class="right-rail">
        <!-- 卡片 1：安全验签状态 -->
        <div class="trust-card" :class="`trust-card--${trustCardState}`">
          <div class="trust-head">
            <span class="trust-icon-wrap">
              <el-icon v-if="trustCardState === 'verified'">
                <CircleCheckFilled />
              </el-icon>
              <el-icon v-else>
                <WarningFilled />
              </el-icon>
            </span>
            <div class="trust-copy">
              <div class="trust-title">
                {{ trustHeadline }}
              </div>
              <div class="trust-sub">
                {{ trustSubline }}
              </div>
            </div>
          </div>

          <div class="trust-actions">
            <el-button
              size="small"
              class="trust-btn-outline"
              :loading="verifying"
              @click="handleLiveVerify"
            >
              {{ verifyStep === 3 && verifyResult?.verifyResult === 'MATCHED' ? '再次实时验签' : '一键实时验签' }}
            </el-button>
            <el-button
              size="small"
              type="primary"
              class="trust-btn-solid"
              :icon="DocumentChecked"
              @click="certDialogVisible = true"
            >
              查看存证证书
            </el-button>
          </div>

          <div v-if="verifyStep > 0 || verifyError" class="verify-steps">
            <div class="verify-step" :class="{ 'is-done': verifyStep >= 2 || Boolean(localComputedHash) }">
              <span>{{ verifyStep >= 2 || localComputedHash ? '✓' : '•' }}</span>
              <span>计算当前 PDF 文件数字指纹 (SHA-256)</span>
            </div>
            <div
              class="verify-step"
              :class="{ 'is-done': verifyStep === 3 && !verifyError, 'is-fail': Boolean(verifyError) }"
            >
              <span>{{ verifyStep === 3 && !verifyError ? '✓' : (verifyError ? '×' : '•') }}</span>
              <span>查询联盟链存证记录并交叉比对</span>
            </div>
            <div
              v-if="verifyStep === 3 && verifyResult"
              class="verify-step"
              :class="{ 'is-done': verifyResult.verifyResult === 'MATCHED', 'is-fail': verifyResult.verifyResult !== 'MATCHED' }"
            >
              <span>{{ verifyResult.verifyResult === 'MATCHED' ? '✓' : '!' }}</span>
              <span>
                {{ verifyResult.verifyResult === 'MATCHED'
                  ? '指纹完全一致，文件未经篡改'
                  : (verifyResult.detailMessage || '文件指纹未通过核验') }}
              </span>
            </div>
            <div v-if="verifyError" class="verify-err">
              {{ verifyError }}
            </div>
          </div>
        </div>

        <!-- 合并后的签约迭代轨道（无箭头实线直连靶心圆环与实心圆点）+ 选中迭代双方 -->
        <IterationTimeline
          :iterations="iterations"
          :selected-seq="activeIteration?.seq || 1"
          :doc-view-mode="docViewMode"
          :can-diff="sortedVersions.length >= 2"
          @select="handleSelectIteration"
          @toggle-doc-view="handleSwitchDocView"
          @diff="diffDialogVisible = true"
        />
      </aside>
    </div>

    <EvidenceCertificateDialog
      v-model="certDialogVisible"
      :contract="detail"
      :blockchain-record="blockchainRecord"
      :evidence-history="evidenceHistory"
      :template-hash="templateHashValue"
      :final-file-hash="finalFileHashValue"
    />

    <VersionDiffDialog
      v-model="diffDialogVisible"
      :contract-id="contractId"
      :contract-no="detail?.contractNo"
      :versions="sortedVersions"
      :historical-org-id="historicalOrgId"
      :initial-left-version-no="sortedVersions[0]?.versionNo"
      :initial-right-version-no="sortedVersions[sortedVersions.length - 1]?.versionNo"
    />

    <el-dialog v-model="signDialogVisible" title="执行电子签署（手写签名）" width="560px">
      <SignaturePad :height="200" @change="(url) => signatureDataUrl = url" />
      <el-form label-position="top" class="mt-3">
        <el-form-item label="签署备注（选填）">
          <el-input v-model="signComment" placeholder="如：确认同意合同全部条款" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="signDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="signing" :disabled="!signatureDataUrl" @click="submitInlineSign">
          确认签署
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="sealDialogVisible" title="使用组织电子印章盖章" width="460px">
      <el-form label-position="top">
        <el-form-item label="选择组织印章">
          <el-select v-model="selectedSealId" clearable placeholder="默认使用组织默认印章" class="w-full">
            <el-option
              v-for="s in seals"
              :key="s.id"
              :label="`${s.sealName}（${formatSealTypeLabel(s.sealType)}）`"
              :value="s.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="盖章备注（选填）">
          <el-input v-model="sealComment" placeholder="如：用人单位加盖合同专用章" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sealDialogVisible = false">
          取消
        </el-button>
        <el-button type="warning" :loading="sealing" @click="handleConfirmSeal">
          确认加盖企业印章
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="amendDialogVisible" title="发起合同变更协议" width="520px">
      <el-form label-position="top">
        <el-form-item label="变更原因" required>
          <el-input v-model="amendReason" placeholder="例如：条款调整或补充约定" />
        </el-form-item>
        <el-form-item label="变更摘要（选填）">
          <el-input v-model="amendSummary" type="textarea" :rows="3" placeholder="简述变更内容" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="amendDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="amending" @click="handleConfirmAmend">
          发起变更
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
  margin-bottom: 8px;
}

.top-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;

  .title {
    margin: 0;
    font-size: 20px;
    font-weight: 600;
    letter-spacing: -0.02em;
    color: var(--z-ink);
  }
}

.top-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.meta-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 10px;
  margin-bottom: 14px;
  font-size: 12.5px;
  color: var(--z-ink-muted);

  strong {
    font-weight: 600;
    color: var(--z-ink);
  }
}

.meta-dot {
  color: var(--z-border-strong);
}

.workbench-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 16px;
  align-items: start;

  @media (max-width: 1100px) {
    grid-template-columns: 1fr;
  }
}

.left-reader {
  min-width: 0;
}

.reader-card {
  border-radius: var(--z-radius);

  :deep(.el-card__body) {
    padding: 14px;
  }
}

.pdf-version-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}

.version-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.doc-seg-switch {
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
}

.doc-seg-btn {
  padding: 3px 11px;
  border: 0;
  border-radius: calc(var(--z-radius-sm) - 1px);
  background: transparent;
  color: var(--z-ink-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;

  &:hover:not(:disabled) {
    color: var(--z-ink);
  }

  &.is-active {
    background-color: var(--z-surface);
    color: var(--z-ink);
    font-weight: 600;
  }

  &:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }
}

.right-rail {
  display: flex;
  flex-direction: column;
  gap: 12px;
  position: sticky;
  top: 16px;

  @media (max-width: 1100px) {
    position: static;
  }
}

.trust-card {
  border-radius: var(--z-radius);
  padding: 14px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);

  &--verified {
    background-color: var(--z-success-bg);
    border-color: var(--z-success-border);

    .trust-icon-wrap {
      color: var(--z-success-dot);
    }

    .trust-title {
      color: var(--z-success-fg);
    }
  }

  &--pending {
    background-color: var(--z-warn-bg);
    border-color: var(--z-warn-border);

    .trust-icon-wrap {
      color: var(--z-warn-dot);
    }

    .trust-title {
      color: var(--z-warn-fg);
    }
  }

  &--danger {
    background-color: var(--z-danger-bg);
    border-color: var(--z-danger-border);

    .trust-icon-wrap {
      color: var(--z-danger-dot);
    }

    .trust-title {
      color: var(--z-danger-fg);
    }
  }
}

.trust-head {
  display: flex;
  align-items: flex-start;
  gap: 9px;
}

.trust-icon-wrap {
  font-size: 20px;
  line-height: 1;
  padding-top: 2px;
  flex-shrink: 0;
}

.trust-title {
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.35;
}

.trust-sub {
  margin-top: 3px;
  font-size: 12px;
  color: var(--z-ink-secondary);
  line-height: 1.45;
}

.trust-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-top: 12px;
}

.verify-steps {
  margin-top: 10px;
  padding: 9px 10px;
  border-radius: var(--z-radius-sm);
  background-color: var(--z-surface);
  border: 1px solid var(--z-border);
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12px;
}

.verify-step {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  color: var(--z-ink-muted);

  &.is-done {
    color: var(--z-success-fg);
    font-weight: 500;
  }

  &.is-fail {
    color: var(--z-danger-fg);
    font-weight: 500;
  }
}

.verify-err {
  color: var(--z-danger-fg);
  font-size: 12px;
}
</style>
