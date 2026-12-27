<script lang="ts" setup>
import type {
  ContractDetailPayload,
  ContractTimelineItem,
  EvidenceItem,
  SealItem,
  SignRecordItem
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
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import {
  ArrowLeft,
  Connection,
  Delete,
  Download,
  Edit,
  EditPen,
  Position,
  Refresh,
  Stamp
} from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contractId = computed(() => String(route.params.id || ""))
const activeTab = ref<"pdf" | "timeline" | "versions" | "signers" | "tasks" | "records">("pdf")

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

const isManagerView = computed(() => {
  return !isHistoricalReadonly.value && userStore.permissions.includes("contract:view_all")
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
const signTasks = computed(() => payload.value?.tasks || [])
const blockchainRecord = computed(() => payload.value?.blockchainRecord || null)

const selectedVersionNo = ref<number>(1)
const pdfLoading = ref(false)
const pdfError = ref("")
const pdfSource = ref<Blob | null>(null)

const submitting = ref(false)
const anchoring = ref(false)

// 当前用户的待签署任务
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

// 可供企业盖章的待处理任务（优先本人任务，其次首个待处理任务）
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

const templateHashDisplay = computed(() => {
  return detail.value?.templateHash || blockchainRecord.value?.templateHash || ""
})

const finalFileHashDisplay = computed(() => {
  return detail.value?.finalFileHash || blockchainRecord.value?.fileHash || ""
})

/** 加载合同聚合详情、时间线、存证链表、印章与签署记录 */
async function loadContractOverview() {
  if (!contractId.value) {
    return
  }

  loading.value = true
  loadError.value = ""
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

    const latestNo = detailRes.data?.contract?.currentVersionNo || 1
    selectedVersionNo.value = latestNo
    loadContractPdf(latestNo)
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
    const blob = await fetchContractVersionPdfBlobApi(contractId.value, versionNo, orgOpts)
    pdfSource.value = blob
  } catch (error) {
    pdfSource.value = null
    pdfError.value = error instanceof Error ? error.message : "暂未拉取到该版本合同 PDF 文件"
  } finally {
    pdfLoading.value = false
  }
}

/** 下载指定版本合同 PDF */
async function handleDownloadVersion(versionNo: number) {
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
    link.download = `${detail.value?.contractNo || `contract_${contractId.value}`}_v${versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(objectUrl)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "PDF 下载失败")
  }
}

/** 切换并预览指定版本 PDF */
function previewVersion(versionNo: number) {
  activeTab.value = "pdf"
  loadContractPdf(versionNo)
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
    ElMessage.success(
      `上链存证成功（模式：${res.data?.chainMode || "未知"}，区块 #${res.data?.blockNumber ?? "-"}）`
    )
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
    ElMessage.success("变更协议已发起，可在「合同管理 - 待办盖章与变更」中盖章")
    amendDialogVisible.value = false
    loadContractOverview()
  } catch {
    // 拦截器已统一提示
  } finally {
    amending.value = false
  }
}

/** 返回合同管理页或所属原件人员列表 */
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
  if (isManagerView.value && detail.value?.templateId) {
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

/** 根据签署人 ID 获取展示姓名 */
function resolveSignerName(signerId: number) {
  const matched = signers.value.find(item => item.id === signerId)
  return matched ? `${matched.signerName} (${matched.signerRole})` : `签署人 #${signerId}`
}

onMounted(() => {
  loadContractOverview()
})
</script>

<template>
  <div class="app-container">
    <el-breadcrumb separator="/" class="mb-3">
      <el-breadcrumb-item :to="historicalOrgId ? { path: '/contracts', query: { orgId: String(historicalOrgId) } } : { path: '/contracts' }">
        合同管理
      </el-breadcrumb-item>
      <el-breadcrumb-item
        v-if="isManagerView && detail?.templateId"
        :to="{ path: `/contracts/originals/${detail.templateId}/participants` }"
      >
        签署人员列表
      </el-breadcrumb-item>
      <el-breadcrumb-item>{{ detail?.contractNo || `合同 #${contractId}` }}</el-breadcrumb-item>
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
        <ChainModeBadge v-if="detail" :mode="blockchainRecord?.chainMode || null" />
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
          手写签署 (#{{ myPendingTask.signOrder }})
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

    <el-alert
      v-if="isHistoricalReadonly"
      type="info"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`当前为历史离职组织「${historicalOrgName || '已离职组织'}」只读存档视图，仅支持查阅与下载历史文件。`"
    />

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`无法加载合同详情：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never" class="mb-4">
      <div class="hash-compare-strip mb-4">
        <div class="hash-card">
          <div class="hash-card-label">
            源模板锚定哈希 (templateHash)
          </div>
          <div class="hash-card-val mono-text">
            {{ templateHashDisplay || "未关联已发布锚定模板" }}
          </div>
          <el-button
            v-if="templateHashDisplay"
            link
            type="primary"
            size="small"
            @click="copyToClipboard(templateHashDisplay, 'templateHash')"
          >
            复制 templateHash
          </el-button>
        </div>
        <div class="hash-arrow">
          →
        </div>
        <div class="hash-card hash-card--final">
          <div class="hash-card-label">
            定稿合同文件哈希 (finalFileHash)
          </div>
          <div class="hash-card-val mono-text">
            {{ finalFileHashDisplay || "暂未定稿" }}
          </div>
          <el-button
            v-if="finalFileHashDisplay"
            link
            type="primary"
            size="small"
            @click="copyToClipboard(finalFileHashDisplay, 'finalFileHash')"
          >
            复制 finalFileHash
          </el-button>
        </div>
      </div>

      <el-descriptions :column="3" border>
        <el-descriptions-item label="合同编号">
          {{ detail?.contractNo || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="合同类型 / 业务类型">
          {{ detail?.contractType || "-" }} / {{ detail?.bizType || "CONTRACT_SIGN" }}
        </el-descriptions-item>
        <el-descriptions-item label="当前版本">
          v{{ detail?.currentVersionNo || 1 }}
        </el-descriptions-item>
        <el-descriptions-item label="合同有效期">
          {{ detail?.effectiveDate || "-" }} 至 {{ detail?.expireDate || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="存证状态">
          <StatusTag kind="evidence" :value="detail?.chainStatus" />
        </el-descriptions-item>
        <el-descriptions-item label="区块高度">
          {{ blockchainRecord?.blockNumber ?? "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="最新存证编号 (evidenceId)">
          {{ blockchainRecord?.evidenceId || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="前序存证 (prevEvidenceId)" :span="2">
          <span class="mono-text">{{ blockchainRecord?.prevEvidenceId || "创世节点（无前序）" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="链上交易哈希 (txHash)" :span="2">
          <div class="hash-row">
            <span class="mono-text">{{ blockchainRecord?.txHash || "暂未上链" }}</span>
            <el-button
              v-if="blockchainRecord?.txHash"
              link
              type="primary"
              @click="copyToClipboard(blockchainRecord.txHash, '交易哈希')"
            >
              复制
            </el-button>
          </div>
        </el-descriptions-item>
        <el-descriptions-item label="存证时间">
          {{ blockchainRecord?.anchoredAt || "-" }}
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="合同 PDF 在线预览" name="pdf">
          <div class="pdf-version-bar">
            <div class="version-left">
              <span>预览版本：</span>
              <el-select v-model="selectedVersionNo" size="small" style="width: 240px" @change="loadContractPdf">
                <el-option
                  v-for="v in versions"
                  :key="v.id"
                  :label="`v${v.versionNo} · ${v.versionStage}${v.isFinal === 1 ? ' (定稿)' : ''}`"
                  :value="v.versionNo"
                />
              </el-select>
            </div>
            <el-button type="primary" plain size="small" :icon="Download" @click="handleDownloadVersion(selectedVersionNo)">
              下载 v{{ selectedVersionNo }} PDF
            </el-button>
          </div>
          <PdfPreviewer
            :source="pdfSource"
            :file-name="detail ? `${detail.contractNo}_v${selectedVersionNo}.pdf` : '合同.pdf'"
            :loading="pdfLoading"
            :error-message="pdfError"
            @retry="loadContractPdf(selectedVersionNo)"
          />
        </el-tab-pane>

        <el-tab-pane :label="`签约与修改历史 (${timeline.length || evidenceHistory.length})`" name="timeline">
          <el-empty v-if="timeline.length === 0 && evidenceHistory.length === 0" description="暂无存证链表事件" />
          <el-timeline v-if="timeline.length > 0" class="mt-2">
            <el-timeline-item
              v-for="(node, idx) in timeline"
              :key="node.id || idx"
              :timestamp="node.createdAt || ''"
              placement="top"
              type="primary"
            >
              <el-card shadow="never" class="timeline-card">
                <div class="timeline-head">
                  <span class="timeline-title">
                    <el-tag v-if="node.versionNo" size="small" type="success" class="mr-1">v{{ node.versionNo }}</el-tag>
                    {{ node.title || node.eventType || node.bizType || "存证节点" }}
                  </span>
                  <div class="timeline-tags">
                    <el-tag v-if="node.bizType" size="small" effect="plain">
                      {{ node.bizType }}
                    </el-tag>
                    <ChainModeBadge v-if="node.chainMode" :mode="node.chainMode" />
                  </div>
                </div>
                <p v-if="node.description" class="timeline-desc">
                  {{ node.description }}
                </p>
                <div class="timeline-meta mono-text">
                  <span v-if="node.evidenceId">evidenceId: {{ node.evidenceId }}</span>
                  <span v-if="node.prevEvidenceId">prev: {{ formatShortHash(node.prevEvidenceId, 8, 5) }}</span>
                  <span v-if="node.fileHash">hash: {{ formatShortHash(node.fileHash, 8, 6) }}</span>
                  <span v-if="node.blockNumber !== undefined && node.blockNumber !== null">block #{{ node.blockNumber }}</span>
                </div>
              </el-card>
            </el-timeline-item>
          </el-timeline>

          <template v-if="evidenceHistory.length > 0">
            <el-divider content-position="left">
              链上历史存证链表 (GET /api/blockchain/contracts/{{ contractId }}/history)
            </el-divider>
            <el-table :data="evidenceHistory" stripe size="small">
              <el-table-column prop="evidenceId" label="存证编号" width="175" />
              <el-table-column prop="prevEvidenceId" label="前序存证 ID" width="165">
                <template #default="{ row }">
                  <span class="mono-text">{{ row.prevEvidenceId || "创世节点" }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="bizType" label="业务类型" width="135" />
              <el-table-column label="模式" width="130">
                <template #default="{ row }">
                  <ChainModeBadge :mode="row.chainMode" />
                </template>
              </el-table-column>
              <el-table-column prop="blockNumber" label="区块" width="90" />
              <el-table-column label="交易哈希" min-width="155">
                <template #default="{ row }">
                  <span class="mono-text">{{ formatShortHash(row.txHash) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="anchoredAt" label="上链时间" width="160" />
            </el-table>
          </template>
        </el-tab-pane>

        <el-tab-pane :label="`合同版本历史 (${versions.length})`" name="versions">
          <el-table :data="versions" stripe empty-text="暂无版本记录">
            <el-table-column label="版本号" width="95">
              <template #default="{ row }">
                v{{ row.versionNo }}
                <el-tag v-if="row.isFinal === 1" type="success" size="small" class="ml-1">
                  定稿
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="versionStage" label="阶段" width="165" />
            <el-table-column prop="fileName" label="文件名" min-width="180" />
            <el-table-column label="版本文件哈希" min-width="230">
              <template #default="{ row }">
                <el-button link type="primary" @click="copyToClipboard(row.fileHash, '版本哈希')">
                  <span class="mono-text">{{ row.fileHash }}</span>
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="上链状态" width="110">
              <template #default="{ row }">
                <StatusTag kind="evidence" :value="row.chainStatus" />
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="生成时间" width="165" />
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="previewVersion(row.versionNo)">
                  预览
                </el-button>
                <el-button link type="success" @click="handleDownloadVersion(row.versionNo)">
                  下载
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`有序签署人 (${signers.length})`" name="signers">
          <el-table :data="signers" stripe empty-text="暂无签署人配置">
            <el-table-column label="顺序" width="80">
              <template #default="{ row }">
                #{{ row.signOrder }}
              </template>
            </el-table-column>
            <el-table-column prop="signerName" label="签署人姓名" width="140" />
            <el-table-column prop="signerRole" label="签署角色" width="130" />
            <el-table-column prop="userId" label="关联用户 ID" width="120" />
            <el-table-column prop="signerPhone" label="联系电话" width="140" />
            <el-table-column label="签署状态" width="110">
              <template #default="{ row }">
                <StatusTag kind="signer" :value="row.signStatus" />
              </template>
            </el-table-column>
            <el-table-column prop="signDeadline" label="截止时间" width="170" />
            <el-table-column prop="signedAt" label="签署时间" width="170" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`签署任务队列 (${signTasks.length})`" name="tasks">
          <el-table :data="signTasks" stripe empty-text="尚未发起签署任务">
            <el-table-column prop="taskNo" label="任务编号" min-width="180" />
            <el-table-column label="顺位" width="75">
              <template #default="{ row }">
                #{{ row.signOrder }}
              </template>
            </el-table-column>
            <el-table-column label="签署人" min-width="160">
              <template #default="{ row }">
                {{ resolveSignerName(row.signerId) }}
              </template>
            </el-table-column>
            <el-table-column label="任务状态" width="130">
              <template #default="{ row }">
                <StatusTag kind="task" :value="row.taskStatus" />
              </template>
            </el-table-column>
            <el-table-column prop="dueAt" label="截止时间" width="170" />
            <el-table-column prop="completedAt" label="完成时间" width="170" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`签署执行记录 (${signRecords.length})`" name="records">
          <el-table :data="signRecords" stripe empty-text="暂无签署执行留痕">
            <el-table-column prop="signAction" label="动作" width="100" />
            <el-table-column prop="signType" label="方式" width="130" />
            <el-table-column prop="userId" label="操作用户 ID" width="110" />
            <el-table-column prop="clientIp" label="客户端 IP" width="135" />
            <el-table-column label="签署后文件哈希" min-width="220">
              <template #default="{ row }">
                <span class="mono-text">{{ row.signedFileHash || "-" }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="signComment" label="备注 / 拒签理由" min-width="160" />
            <el-table-column prop="signedAt" label="执行时间" width="170" />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="signDialogVisible" title="执行电子签署（手写签名）" width="560px">
      <SignaturePad :height="200" @change="(url) => signatureDataUrl = url" />
      <el-form label-position="top" class="mt-3">
        <el-form-item label="签署备注（选填）">
          <el-input v-model="signComment" placeholder="如：企业用人单位审核确认签署" />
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
              :label="`${s.sealName} (${s.sealType || '印章'})`"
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
    font-weight: 700;
  }
}

.top-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.hash-compare-strip {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  gap: 12px;

  @media (max-width: 820px) {
    grid-template-columns: 1fr;
  }
}

.hash-card {
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--el-border-color);
  background-color: var(--el-fill-color-lighter);

  &--final {
    border-color: var(--z-ink);
    background-color: var(--z-muted);
  }
}

.hash-card-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
  margin-bottom: 4px;
}

.hash-card-val {
  color: var(--el-text-color-primary);
}

.hash-arrow {
  font-size: 20px;
  font-weight: 700;
  color: #64748b;
  text-align: center;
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
  gap: 8px;
  font-size: 13px;
}

.timeline-card {
  border-radius: 8px;
}

.timeline-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.timeline-title {
  font-size: 14px;
  font-weight: 700;
}

.timeline-tags {
  display: flex;
  align-items: center;
  gap: 6px;
}

.timeline-desc {
  margin: 6px 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.timeline-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.hash-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
</style>
