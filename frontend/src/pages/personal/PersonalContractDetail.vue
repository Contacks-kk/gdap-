<script lang="ts" setup>
import type {
  PersonalAmendmentItem,
  PersonalContractDetailPayload,
  PersonalContractVersionItem,
  PersonalEvidenceItem,
  PersonalSignRecordItem,
  PersonalTimelineItem
} from "@@/apis/personal"
import type { ContractItem, EvidenceItem, SealItem, VerifyResponseItem } from "@@/types/domain"
import {
  cancelPersonalContractApi,
  createPersonalAmendmentApi,
  decidePersonalAmendmentApi,
  fetchPersonalVersionPdfBlobApi,
  formatPersonalContractType,
  formatPersonalRoleLabel,
  getPersonalContractDetailApi,
  getPersonalContractEvidenceHistoryApi,
  getPersonalContractTimelineApi,
  getPersonalSealImageBlobApi,
  getPersonalSealsApi,
  regeneratePersonalInviteApi,
  signPersonalContractApi
} from "@@/apis/personal"
import { verifyPublicContractFileApi } from "@@/apis/verifier"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import IterationTimeline from "@@/components/IterationTimeline/index.vue"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { buildContractIterations } from "@@/utils/contract-iterations"
import { formatVersionStage } from "@@/utils/contract-labels"
import { computeFileSha256, copyToClipboard, formatShortHash } from "@@/utils/crypto"
import {
  ArrowDown,
  ArrowLeft,
  CircleCheckFilled,
  CopyDocument,
  Delete,
  DocumentChecked,
  Download,
  Edit,
  EditPen,
  Refresh,
  Share,
  WarningFilled
} from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import QRCode from "qrcode"
import EvidenceCertificateDialog from "@/pages/admin/contracts/components/EvidenceCertificateDialog.vue"

const route = useRoute()
const router = useRouter()

const contractId = computed(() => String(route.params.id || ""))

const loading = ref(false)
const loadError = ref("")
const payload = ref<PersonalContractDetailPayload | null>(null)
const timeline = ref<PersonalTimelineItem[]>([])
const evidenceHistory = ref<PersonalEvidenceItem[]>([])

const detail = computed(() => payload.value?.contract || null)
const myRole = computed(() => payload.value?.myRole || detail.value?.myRole || null)
const signers = computed(() => payload.value?.signers || [])
const versions = computed(() => payload.value?.versions || [])
const signRecords = computed<PersonalSignRecordItem[]>(() => payload.value?.signRecords || [])
const blockchainRecord = computed(() => payload.value?.blockchainRecord || null)
const amendments = computed<PersonalAmendmentItem[]>(() => payload.value?.amendments || [])
const activeInvite = computed(() => payload.value?.activeInvite || detail.value?.activeInvite || null)

const canSign = computed(() => Boolean(payload.value?.canSign ?? detail.value?.canSign))
const canCancel = computed(() => Boolean(payload.value?.canCancel ?? detail.value?.canCancel))
const canAmend = computed(() => Boolean(payload.value?.canAmend ?? detail.value?.canAmend))

const pendingAmendment = computed<PersonalAmendmentItem | null>(() => {
  if (payload.value?.pendingAmendment) {
    return payload.value.pendingAmendment
  }
  return amendments.value.find(item => item.canDecide || item.status === "PENDING_COUNTERPARTY" || item.status === "PENDING") || null
})

const pendingAmendmentCanDecide = computed(() => {
  if (payload.value?.pendingAmendmentCanDecide !== undefined) {
    return Boolean(payload.value.pendingAmendmentCanDecide)
  }
  return Boolean(detail.value?.pendingAmendmentCanDecide || pendingAmendment.value?.canDecide)
})

const inviteToken = computed(() => {
  return activeInvite.value?.inviteToken
    || activeInvite.value?.token
    || detail.value?.inviteToken
    || ""
})

const inviteUrl = computed(() => {
  const directUrl = activeInvite.value?.inviteUrl || detail.value?.inviteUrl
  if (directUrl && /^https?:\/\//i.test(directUrl)) {
    return directUrl
  }
  if (!inviteToken.value) {
    return ""
  }
  const resolved = router.resolve({
    path: `/personal/sign/${encodeURIComponent(inviteToken.value)}`
  })
  const rawHref = resolved.href.replace(/#+/g, "#")
  const normalizedHref = rawHref.startsWith("/") ? rawHref : `/${rawHref}`
  const basePath = window.location.pathname.replace(/\/+$/, "")

  // hash 模式下保留部署子路径并避免重复 #
  if (normalizedHref.startsWith("/#")) {
    return `${window.location.origin}${basePath}${normalizedHref}`
  }
  return `${window.location.origin}${normalizedHref}`
})

const counterpartyClaimed = computed(() => {
  if (detail.value?.partyBUserId || activeInvite.value?.claimedByUserId) {
    return true
  }
  return detail.value?.counterpartyStatus === "CLAIMED"
    || detail.value?.status === "ON_CHAIN"
    || detail.value?.status === "SIGNED"
})

const showInviteCard = computed(() => {
  if (myRole.value !== "PARTY_A") {
    return false
  }
  if (detail.value?.status === "REVOKED" || detail.value?.status === "ON_CHAIN" || detail.value?.status === "SIGNED") {
    return false
  }
  return !counterpartyClaimed.value || Boolean(inviteToken.value)
})

const selectedVersionNo = ref(1)
const selectedIterSeq = ref(1)
const docViewMode = ref<"signed" | "original">("signed")
const pdfLoading = ref(false)
const pdfError = ref("")
const pdfSource = ref<Blob | null>(null)

// 实时三步验签状态
const verifying = ref(false)
const verifyStep = ref<0 | 1 | 2 | 3>(0)
const verifyError = ref("")
const verifyResult = ref<VerifyResponseItem | null>(null)
const localComputedHash = ref("")

// 二维码画布
const qrCanvasRef = ref<HTMLCanvasElement | null>(null)
const qrDataUrl = ref("")

// 弹窗状态
const certDialogVisible = ref(false)
const diffDialogVisible = ref(false)

// 签署弹窗
const signDialogVisible = ref(false)
const signing = ref(false)
const signPadRef = ref<InstanceType<typeof SignaturePad> | null>(null)
const signComment = ref("")
const signPreviewDataUrl = ref("")
const savedSeals = ref<Array<{ item: SealItem; blob: Blob; previewUrl: string }>>([])
const selectedSignSealId = ref<number | null>(null)

// 发起变更 / 解除弹窗
const amendDialogVisible = ref(false)
const amending = ref(false)
const amendType = ref<"AMENDMENT" | "TERMINATION">("AMENDMENT")
const amendReason = ref("")
const amendDiffSummary = ref("")

// 处理变更 / 解除弹窗
const decideDialogVisible = ref(false)
const deciding = ref(false)
const decidingAmendment = ref<PersonalAmendmentItem | null>(null)
const decideValue = ref<"ACCEPTED" | "REJECTED">("ACCEPTED")
const decideComment = ref("")
const decidePadRef = ref<InstanceType<typeof SignaturePad> | null>(null)
const decideSignatureUrl = ref("")
const selectedDecideSealId = ref<number | null>(null)

// 重新生成邀请链接弹窗
const regenDialogVisible = ref(false)
const regenerating = ref(false)
const regenForm = reactive({
  bindPhone: "",
  expectedNameHint: "",
  expireHours: 168
})

// 双版本差异对比弹窗（独立使用个人下载接口）
const diffLeftVersionNo = ref(1)
const diffRightVersionNo = ref(1)
const diffLeftBlob = ref<Blob | null>(null)
const diffRightBlob = ref<Blob | null>(null)
const diffLeftLoading = ref(false)
const diffRightLoading = ref(false)
const diffLeftError = ref("")
const diffRightError = ref("")

const sortedVersions = computed<PersonalContractVersionItem[]>(() => {
  return [...versions.value].sort((a, b) => a.versionNo - b.versionNo)
})

const diffLeftMeta = computed(() => {
  return sortedVersions.value.find(item => item.versionNo === diffLeftVersionNo.value) || null
})

const diffRightMeta = computed(() => {
  return sortedVersions.value.find(item => item.versionNo === diffRightVersionNo.value) || null
})

const isDiffSameHash = computed(() => {
  if (!diffLeftMeta.value?.fileHash || !diffRightMeta.value?.fileHash) {
    return false
  }
  return diffLeftMeta.value.fileHash.toLowerCase() === diffRightMeta.value.fileHash.toLowerCase()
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
    return detail.value ? `${detail.value.contractNo}.pdf` : "个人合同.pdf"
  }
  const suffix = docViewMode.value === "signed"
    ? (activeIteration.value.isFinalized ? "已签定稿" : "待签最新稿")
    : "合同原件"
  return `${detail.value?.contractNo || `personal_${contractId.value}`}_迭代${activeIteration.value.seq}_${suffix}.pdf`
})

const templateHashValue = computed(() => {
  return detail.value?.templateHash || blockchainRecord.value?.templateHash || ""
})

const finalFileHashValue = computed(() => {
  return detail.value?.finalFileHash || blockchainRecord.value?.fileHash || ""
})

// 适配给复用的 EvidenceCertificateDialog 组件类型
const certContractAdapter = computed<ContractItem | null>(() => {
  if (!detail.value) {
    return null
  }
  return {
    ...detail.value,
    status: detail.value.status as ContractItem["status"],
    chainStatus: detail.value.chainStatus as ContractItem["chainStatus"]
  }
})

const certEvidenceAdapter = computed<EvidenceItem | null>(() => {
  if (!blockchainRecord.value) {
    return null
  }
  return {
    ...blockchainRecord.value,
    chainStatus: blockchainRecord.value.chainStatus as EvidenceItem["chainStatus"]
  }
})

const certHistoryAdapter = computed<EvidenceItem[]>(() => {
  return evidenceHistory.value.map(item => ({
    ...item,
    chainStatus: item.chainStatus as EvidenceItem["chainStatus"]
  }))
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
  if (detail.value?.chainStatus === "FAILED") {
    return "danger"
  }
  return "pending"
})

const trustHeadline = computed(() => {
  if (verifyResult.value) {
    if (verifyResult.value.verifyResult === "MATCHED") {
      return "实时核验通过 · 文件未被篡改"
    }
    if (verifyResult.value.verifyResult === "TAMPERED" || verifyResult.value.verifyResult === "CHAIN_MISMATCH") {
      return "异常：文件数字指纹不一致"
    }
    return "暂未在链上匹配到存证"
  }
  if (trustCardState.value === "verified") {
    return "区块链存证核验通过"
  }
  if (trustCardState.value === "danger") {
    return "存证状态异常，请核实"
  }
  return "待双方签署完成"
})

const trustSubline = computed(() => {
  if (verifyResult.value?.verifyResult === "MATCHED") {
    const blk = verifyResult.value.blockNumber ?? blockchainRecord.value?.blockNumber
    const ms = verifyResult.value.pureVerifyMs ?? verifyResult.value.totalApiMs
    return `链上区块 ${blk !== undefined && blk !== null ? `#${blk}` : "-"} 核验一致${ms !== undefined && ms !== null ? ` · 耗时 ${ms}ms` : ""}`
  }
  if (blockchainRecord.value?.anchoredAt) {
    return `已于 ${blockchainRecord.value.anchoredAt} 存证（区块 #${blockchainRecord.value.blockNumber ?? "-"}）`
  }
  return "双方完成手写签署后，系统将自动合成定稿 PDF 并永久上链存证。"
})

/** 映射变更/解除协议类型文案 */
function formatAmendmentType(type?: string | null): string {
  if (type === "TERMINATION") {
    return "解除协议"
  }
  return "变更协议"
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
  handleDownloadVersion(targetVer, `${detail.value?.contractNo || `personal_${contractId.value}`}_迭代${activeIteration.value.seq}_${suffix}.pdf`)
}

/** 渲染右侧邀请卡片内的内联二维码 */
async function renderInlineQr() {
  if (!showInviteCard.value || !inviteUrl.value) {
    qrDataUrl.value = ""
    return
  }
  await nextTick()
  try {
    if (qrCanvasRef.value) {
      await QRCode.toCanvas(qrCanvasRef.value, inviteUrl.value, {
        width: 196,
        margin: 2
      })
    }
    qrDataUrl.value = await QRCode.toDataURL(inviteUrl.value, {
      width: 360,
      margin: 2
    })
  } catch {
    qrDataUrl.value = ""
  }
}

/** 下载右侧邀请卡片的二维码 PNG */
function handleDownloadInlineQr() {
  if (!qrDataUrl.value) {
    return
  }
  const link = document.createElement("a")
  link.href = qrDataUrl.value
  link.download = `personal_invite_${detail.value?.contractNo || contractId.value}.png`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

/** 加载个人合同聚合详情、时间线与存证链表 */
async function loadOverview() {
  if (!contractId.value) {
    return
  }

  loading.value = true
  loadError.value = ""
  verifyResult.value = null
  verifyStep.value = 0
  verifyError.value = ""

  try {
    const [detailRes, timelineRes, historyRes] = await Promise.all([
      getPersonalContractDetailApi(contractId.value),
      getPersonalContractTimelineApi(contractId.value).catch(() => ({ data: [] as PersonalTimelineItem[] })),
      getPersonalContractEvidenceHistoryApi(contractId.value).catch(() => ({ data: [] as PersonalEvidenceItem[] }))
    ])

    payload.value = detailRes.data || null
    timeline.value = Array.isArray(timelineRes.data)
      ? timelineRes.data
      : (detailRes.data?.timeline || [])
    evidenceHistory.value = Array.isArray(historyRes.data) ? historyRes.data : []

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
    await renderInlineQr()
  } catch (error) {
    payload.value = null
    timeline.value = []
    evidenceHistory.value = []
    loadError.value = error instanceof Error ? error.message : "加载个人合同详情失败"
  } finally {
    loading.value = false
  }
}

/** 拉取指定版本个人合同 PDF 二进制流 */
async function loadContractPdf(versionNo = selectedVersionNo.value) {
  if (!contractId.value) {
    return
  }
  selectedVersionNo.value = versionNo
  pdfLoading.value = true
  pdfError.value = ""
  try {
    pdfSource.value = await fetchPersonalVersionPdfBlobApi(contractId.value, versionNo)
  } catch (error) {
    pdfSource.value = null
    pdfError.value = error instanceof Error ? error.message : "暂未拉取到该版本合同 PDF"
  } finally {
    pdfLoading.value = false
  }
}

/** 下载指定版本个人合同 PDF */
async function handleDownloadVersion(versionNo: number, customFileName?: string) {
  if (!contractId.value) {
    return
  }
  try {
    const blob = await fetchPersonalVersionPdfBlobApi(contractId.value, versionNo)
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement("a")
    link.href = objectUrl
    link.download = customFileName || `${detail.value?.contractNo || `personal_${contractId.value}`}_v${versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(objectUrl)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "PDF 下载失败")
  }
}

/** 执行真实三步实时验签：本地重算 SHA-256 并调公开验真接口交叉比对 */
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
    const blob = await fetchPersonalVersionPdfBlobApi(contractId.value, targetVersion)
    const file = new File([blob], `${detail.value.contractNo}_v${targetVersion}.pdf`, {
      type: "application/pdf"
    })

    // 步骤 1：浏览器端重算 PDF 文件 SHA-256 摘要
    localComputedHash.value = await computeFileSha256(file)
    verifyStep.value = 2

    // 步骤 2：免组织上下文调用公开验真接口比对链上记录
    const numericId = Number(contractId.value)
    const verifyOpts = Number.isInteger(numericId) && numericId > 0
      ? {
          contractId: numericId
        }
      : {
          contractNo: detail.value.contractNo
        }
    const res = await verifyPublicContractFileApi(file, verifyOpts)
    verifyResult.value = res.data || null
    verifyStep.value = 3
  } catch (error) {
    verifyError.value = error instanceof Error ? error.message : "实时验签失败，请稍后重试"
  } finally {
    verifying.value = false
  }
}

/** 判断印章或签名记录是否处于启用态 */
function isSealEnabled(status: number | string): boolean {
  return status === 1 || status === "ACTIVE" || status === "ENABLED"
}

/** 释放已保存印章预览 ObjectURL 防止内存泄漏 */
function revokeSavedSealUrls() {
  for (const entry of savedSeals.value) {
    URL.revokeObjectURL(entry.previewUrl)
  }
  savedSeals.value = []
}

/** 将二进制图片 Blob 转为 Base64 DataURL */
function blobToDataUrl(blob: Blob): Promise<string> {
  const normalized = blob.type ? blob : new Blob([blob], { type: "image/png" })
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => {
      resolve(typeof reader.result === "string" ? reader.result : "")
    }
    reader.onerror = () => {
      reject(new Error("读取图片失败"))
    }
    reader.readAsDataURL(normalized)
  })
}

/** 静默加载当前用户已启用的个人印章与签名，失败不阻塞正常手写签署 */
async function loadSavedSeals() {
  revokeSavedSealUrls()
  try {
    const res = await getPersonalSealsApi()
    const enabled = (Array.isArray(res.data) ? res.data : []).filter(item => isSealEnabled(item.status))
    const loaded = await Promise.all(
      enabled.map(async (item) => {
        try {
          const blob = await getPersonalSealImageBlobApi(item.id)
          if (blob instanceof Blob && blob.size > 0) {
            return {
              item,
              blob,
              previewUrl: URL.createObjectURL(blob)
            }
          }
        } catch {
          // 个别图片拉取失败静默跳过
        }
        return null
      })
    )
    savedSeals.value = loaded.filter((entry): entry is { item: SealItem; blob: Blob; previewUrl: string } => entry !== null)
  } catch {
    savedSeals.value = []
  }
}

/** 为合同签署弹窗选用已保存印章或签名 */
async function selectSavedSealForSign(entry: { item: SealItem; blob: Blob; previewUrl: string }) {
  try {
    const dataUrl = await blobToDataUrl(entry.blob)
    if (!dataUrl) {
      return
    }

    // 先清空实时画板再写入已选印章，避免空值事件覆盖选中态
    signPadRef.value?.clearSignature()
    selectedSignSealId.value = entry.item.id
    signPreviewDataUrl.value = dataUrl
  } catch {
    ElMessage.warning("读取已保存印章失败，请直接使用手写板签名")
  }
}

/** 处理合同签署手写板变更 */
function handleSignPadChange(url: string) {
  if (url) {
    selectedSignSealId.value = null
    signPreviewDataUrl.value = url
    return
  }
  if (!selectedSignSealId.value) {
    signPreviewDataUrl.value = ""
  }
}

/** 为变更或解除决定弹窗选用已保存印章或签名 */
async function selectSavedSealForDecide(entry: { item: SealItem; blob: Blob; previewUrl: string }) {
  try {
    const dataUrl = await blobToDataUrl(entry.blob)
    if (!dataUrl) {
      return
    }

    // 先清空实时画板再写入已选印章，避免空值事件覆盖选中态
    decidePadRef.value?.clearSignature()
    selectedDecideSealId.value = entry.item.id
    decideSignatureUrl.value = dataUrl
  } catch {
    ElMessage.warning("读取已保存印章失败，请直接使用手写板签名")
  }
}

/** 处理变更或解除决定手写板变更 */
function handleDecidePadChange(url: string) {
  if (url) {
    selectedDecideSealId.value = null
    decideSignatureUrl.value = url
    return
  }
  if (!selectedDecideSealId.value) {
    decideSignatureUrl.value = ""
  }
}

/** 打开手写签署弹窗 */
function openSignDialog() {
  signComment.value = ""
  signPreviewDataUrl.value = ""
  selectedSignSealId.value = null
  signDialogVisible.value = true
  nextTick(() => {
    signPadRef.value?.resizeCanvas()
  })
}

/** 提交手写签名并触发定稿上链 */
async function handleConfirmSign() {
  const sig = signPadRef.value?.getSignatureDataUrl() || signPreviewDataUrl.value
  if (!sig) {
    ElMessage.warning("请先在手写板中完成签名")
    return
  }

  signing.value = true
  try {
    const res = await signPersonalContractApi(contractId.value, {
      signatureImageBase64: sig,
      signComment: signComment.value.trim() || undefined
    })
    const blockNumber = res.data?.blockchainRecord?.blockNumber
    ElMessage.success(
      blockNumber !== undefined && blockNumber !== null
        ? `签署完成并已上链存证（区块 #${blockNumber}）`
        : "签署完成，已完成定稿存证"
    )
    signDialogVisible.value = false
    await loadOverview()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    signing.value = false
  }
}

/** 取消未定稿的个人合同 */
async function handleCancelContract() {
  try {
    await ElMessageBox.confirm("确认取消当前未定稿个人合同？取消后邀请链接将立即失效。", "取消合同", {
      type: "warning"
    })
  } catch {
    return
  }

  try {
    await cancelPersonalContractApi(contractId.value)
    ElMessage.success("合同已取消")
    await loadOverview()
  } catch {
    // 拦截器已统一提示错误
  }
}

/** 打开重新生成邀请链接弹窗 */
function openRegenerateDialog() {
  regenForm.bindPhone = activeInvite.value?.bindPhone || ""
  regenForm.expectedNameHint = activeInvite.value?.expectedNameHint || detail.value?.expectedNameHint || ""
  regenForm.expireHours = 168
  regenDialogVisible.value = true
}

/** 调用重新生成邀请链接接口并刷新二维码 */
async function handleRegenerateInvite() {
  const phone = regenForm.bindPhone.trim()
  if (phone && !/^1\d{10}$/.test(phone)) {
    ElMessage.warning("限定手机号格式不正确，请输入 11 位手机号码")
    return
  }

  regenerating.value = true
  try {
    await regeneratePersonalInviteApi(contractId.value, {
      bindPhone: phone || undefined,
      expectedNameHint: regenForm.expectedNameHint.trim() || undefined,
      expireHours: regenForm.expireHours || 168
    })
    ElMessage.success("已重新生成邀请链接与二维码，旧链接已失效")
    regenDialogVisible.value = false
    await loadOverview()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    regenerating.value = false
  }
}

/** 打开发起变更或解除协议弹窗 */
function openAmendDialog() {
  amendType.value = "AMENDMENT"
  amendReason.value = ""
  amendDiffSummary.value = ""
  amendDialogVisible.value = true
}

/** 提交变更或解除协议请求 */
async function handleCreateAmendment() {
  if (!amendReason.value.trim()) {
    ElMessage.warning("请填写发起原因")
    return
  }

  amending.value = true
  try {
    await createPersonalAmendmentApi(contractId.value, {
      amendmentType: amendType.value,
      reason: amendReason.value.trim(),
      diffSummaryJson: amendDiffSummary.value.trim() || undefined
    })
    ElMessage.success(`已发起${amendType.value === "TERMINATION" ? "解除" : "变更"}协议，等待对方确认`)
    amendDialogVisible.value = false
    await loadOverview()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    amending.value = false
  }
}

/** 打开处理变更或解除协议弹窗 */
function openDecideDialog(target?: PersonalAmendmentItem | null) {
  const item = target || pendingAmendment.value
  if (!item) {
    ElMessage.warning("未找到待处理的变更或解除协议")
    return
  }
  decidingAmendment.value = item
  decideValue.value = "ACCEPTED"
  decideComment.value = ""
  decideSignatureUrl.value = ""
  selectedDecideSealId.value = null
  decideDialogVisible.value = true
  nextTick(() => {
    decidePadRef.value?.resizeCanvas()
  })
}

/** 提交对变更或解除协议的同意或拒绝决定 */
async function handleConfirmDecide() {
  if (!decidingAmendment.value) {
    return
  }

  let signatureImageBase64: string | undefined
  if (decideValue.value === "ACCEPTED") {
    const sig = decidePadRef.value?.getSignatureDataUrl() || decideSignatureUrl.value
    if (!sig) {
      ElMessage.warning("同意变更/解除协议前请先完成手写签名")
      return
    }
    signatureImageBase64 = sig
  }

  deciding.value = true
  try {
    await decidePersonalAmendmentApi(decidingAmendment.value.id, {
      decision: decideValue.value,
      signatureImageBase64,
      comment: decideComment.value.trim() || undefined
    })
    ElMessage.success(decideValue.value === "ACCEPTED" ? "已同意并完成链上存证" : "已拒绝该项协议请求")
    decideDialogVisible.value = false
    await loadOverview()
  } catch {
    // 拦截器已统一提示错误
  } finally {
    deciding.value = false
  }
}

/** 加载双版本差异对比弹窗中单侧 PDF 文件流 */
async function loadDiffSidePdf(side: "left" | "right", versionNo: number) {
  if (!contractId.value || !versionNo) {
    return
  }
  if (side === "left") {
    diffLeftLoading.value = true
    diffLeftError.value = ""
    try {
      diffLeftBlob.value = await fetchPersonalVersionPdfBlobApi(contractId.value, versionNo)
    } catch (error) {
      diffLeftBlob.value = null
      diffLeftError.value = error instanceof Error ? error.message : "加载左侧版本失败"
    } finally {
      diffLeftLoading.value = false
    }
    return
  }
  diffRightLoading.value = true
  diffRightError.value = ""
  try {
    diffRightBlob.value = await fetchPersonalVersionPdfBlobApi(contractId.value, versionNo)
  } catch (error) {
    diffRightBlob.value = null
    diffRightError.value = error instanceof Error ? error.message : "加载右侧版本失败"
  } finally {
    diffRightLoading.value = false
  }
}

/** 打开双版本差异对比弹窗并默认对比首尾版本 */
function openDiffDialog() {
  if (sortedVersions.value.length < 2) {
    return
  }
  diffLeftVersionNo.value = sortedVersions.value[0].versionNo
  diffRightVersionNo.value = sortedVersions.value[sortedVersions.value.length - 1].versionNo
  diffDialogVisible.value = true
  loadDiffSidePdf("left", diffLeftVersionNo.value)
  loadDiffSidePdf("right", diffRightVersionNo.value)
}

watch(inviteUrl, () => {
  renderInlineQr()
})

watch(decideValue, (val) => {
  if (val === "ACCEPTED" && decideDialogVisible.value) {
    nextTick(() => {
      decidePadRef.value?.resizeCanvas()
    })
  }
})

onMounted(() => {
  loadSavedSeals()
  loadOverview()
})

onBeforeUnmount(() => {
  revokeSavedSealUrls()
})
</script>

<template>
  <div class="app-container detail-page">
    <el-breadcrumb separator="/" class="mb-3">
      <el-breadcrumb-item :to="{ path: '/personal/contracts' }">
        个人签约
      </el-breadcrumb-item>
      <el-breadcrumb-item>{{ detail?.title || `个人协议 #${contractId}` }}</el-breadcrumb-item>
    </el-breadcrumb>

    <div class="top-bar">
      <div class="top-left">
        <el-button :icon="ArrowLeft" @click="router.push('/personal/contracts')">
          返回
        </el-button>
        <h2 class="title">
          {{ detail?.title || `个人协议 #${contractId}` }}
        </h2>
        <StatusTag v-if="detail?.status" kind="contract" :value="detail.status" />
        <el-tag v-if="myRole" size="small" :type="myRole === 'PARTY_A' ? 'primary' : 'success'" effect="light">
          我方：{{ formatPersonalRoleLabel(myRole) }}
        </el-tag>
      </div>

      <div class="top-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadOverview">
          刷新
        </el-button>
        <el-button
          v-if="canSign"
          type="primary"
          :icon="EditPen"
          @click="openSignDialog"
        >
          {{ myRole === "PARTY_B" ? "乙方手写签署并上链" : "手写签署并上链" }}
        </el-button>
        <el-button
          v-if="pendingAmendmentCanDecide"
          type="warning"
          :icon="EditPen"
          @click="openDecideDialog(pendingAmendment)"
        >
          处理变更/解除协议
        </el-button>
        <el-button
          v-if="canAmend"
          type="primary"
          plain
          :icon="Edit"
          @click="openAmendDialog"
        >
          发起变更 / 解除协议
        </el-button>
        <el-button
          v-if="canCancel"
          type="danger"
          plain
          :icon="Delete"
          @click="handleCancelContract"
        >
          取消未定稿合同
        </el-button>
      </div>
    </div>

    <div v-if="detail" class="meta-strip">
      <span>类型：<strong>{{ formatPersonalContractType(detail.contractType) }}</strong></span>
      <span class="meta-dot">·</span>
      <span>编号：<span class="mono-text">{{ detail.contractNo }}</span></span>
      <span class="meta-dot">·</span>
      <span>有效期：<strong>{{ detail.effectiveDate || "-" }} 至 {{ detail.expireDate || "-" }}</strong></span>
      <span class="meta-dot">·</span>
      <span>签约迭代：<strong>共 {{ iterations.length || 1 }} 次<template v-if="activeIteration">（当前 #{{ activeIteration.seq }} · {{ activeIteration.label }}）</template></strong></span>
    </div>

    <el-alert
      v-if="pendingAmendment"
      type="warning"
      show-icon
      :closable="false"
      class="mb-3"
    >
      <template #title>
        <div class="amend-alert-row">
          <span>
            当前存在待处理的<strong>{{ formatAmendmentType(pendingAmendment.amendmentType) }}</strong>：{{ pendingAmendment.reason || "请及时核对处理" }}
          </span>
          <el-button
            v-if="pendingAmendmentCanDecide"
            type="warning"
            size="small"
            @click="openDecideDialog(pendingAmendment)"
          >
            立即处理
          </el-button>
        </div>
      </template>
    </el-alert>

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-3"
      :title="`无法加载个人合同详情：${loadError}`"
    />

    <div v-loading="loading" class="workbench-grid">
      <!-- 左栏：合同 PDF 正文预览 -->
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
                    @click="openDiffDialog"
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

      <!-- 右栏：常驻粘性验签、邀请码、签署进度与版本链 -->
      <aside class="right-rail">
        <!-- 卡片 1：安全验签 -->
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
              :loading="verifying"
              @click="handleLiveVerify"
            >
              {{ verifyStep === 3 && verifyResult?.verifyResult === 'MATCHED' ? '再次实时验签' : '一键实时验签' }}
            </el-button>
            <el-button
              size="small"
              type="primary"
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
              <span>查询链上存证记录并交叉比对</span>
            </div>
            <div
              v-if="verifyStep === 3 && verifyResult"
              class="verify-step"
              :class="{ 'is-done': verifyResult.verifyResult === 'MATCHED', 'is-fail': verifyResult.verifyResult !== 'MATCHED' }"
            >
              <span>{{ verifyResult.verifyResult === 'MATCHED' ? '✓' : '!' }}</span>
              <span>
                {{
                  verifyResult.verifyResult === "MATCHED"
                    ? "指纹完全一致，文件未经篡改"
                    : (verifyResult.detailMessage || "文件指纹未通过核验")
                }}
              </span>
            </div>
            <div v-if="verifyError" class="verify-err">
              {{ verifyError }}
            </div>
          </div>
        </div>

        <!-- 卡片 2：甲方专属对方邀请卡片 -->
        <div v-if="showInviteCard" class="rail-card">
          <div class="rail-card-head">
            <span class="rail-card-title">乙方邀请二维码</span>
            <el-button
              link
              type="primary"
              size="small"
              :icon="Share"
              @click="openRegenerateDialog"
            >
              重新生成链接
            </el-button>
          </div>

          <div v-if="inviteUrl" class="invite-inline-box">
            <canvas ref="qrCanvasRef" class="inline-qr-canvas" />
            <div class="invite-meta-list">
              <div v-if="activeInvite?.bindPhoneMasked || detail?.bindPhoneMasked">
                限定手机号：<span class="mono-text">{{ activeInvite?.bindPhoneMasked || detail?.bindPhoneMasked }}</span>
              </div>
              <div v-if="activeInvite?.expectedNameHint || detail?.expectedNameHint">
                对象提示：{{ activeInvite?.expectedNameHint || detail?.expectedNameHint }}
              </div>
              <div v-if="activeInvite?.expireAt || detail?.inviteExpireAt">
                有效期至：{{ activeInvite?.expireAt || detail?.inviteExpireAt }}
              </div>
            </div>
            <div class="invite-btn-grid">
              <el-button
                type="primary"
                size="small"
                :icon="CopyDocument"
                @click="copyToClipboard(inviteUrl, '签约邀请链接')"
              >
                复制链接
              </el-button>
              <el-button
                size="small"
                :icon="Download"
                :disabled="!qrDataUrl"
                @click="handleDownloadInlineQr"
              >
                下载二维码
              </el-button>
            </div>
          </div>
          <div v-else class="invite-empty-tip">
            当前暂无可用邀请链接，可点击右上角「重新生成链接」创建新二维码。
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
          @diff="openDiffDialog"
        />

        <!-- 卡片 5：变更与解除记录 -->
        <div v-if="amendments.length > 0" class="rail-card">
          <div class="rail-card-head">
            <span class="rail-card-title">变更 / 解除记录 ({{ amendments.length }})</span>
          </div>
          <div class="amend-list">
            <div v-for="item in amendments" :key="item.id" class="amend-item">
              <div class="amend-item-top">
                <span class="amend-item-type">{{ formatAmendmentType(item.amendmentType) }}</span>
                <StatusTag kind="amendment" :value="item.status" />
              </div>
              <div class="amend-item-reason">
                {{ item.reason || item.title || "-" }}
              </div>
              <div class="amend-item-foot">
                <span>{{ item.createdAt || "-" }}</span>
                <el-button
                  v-if="item.canDecide"
                  link
                  type="warning"
                  size="small"
                  @click="openDecideDialog(item)"
                >
                  去处理
                </el-button>
              </div>
            </div>
          </div>
        </div>
      </aside>
    </div>

    <!-- 复用区块链存证证书弹窗 -->
    <EvidenceCertificateDialog
      v-model="certDialogVisible"
      :contract="certContractAdapter"
      :blockchain-record="certEvidenceAdapter"
      :evidence-history="certHistoryAdapter"
      :template-hash="templateHashValue"
      :final-file-hash="finalFileHashValue"
    />

    <!-- 内联双 PDF 差异对比弹窗（直接调用个人下载 API） -->
    <el-dialog
      v-model="diffDialogVisible"
      title="双版本协议差异对比"
      width="92%"
      top="3vh"
      append-to-body
      destroy-on-close
    >
      <el-alert
        v-if="diffLeftMeta && diffRightMeta"
        :type="isDiffSameHash ? 'success' : 'info'"
        show-icon
        :closable="false"
        class="mb-3"
        :title="isDiffSameHash
          ? `v${diffLeftVersionNo} 与 v${diffRightVersionNo} 文件数字指纹完全一致，内容无变化。`
          : `v${diffLeftVersionNo} 与 v${diffRightVersionNo} 文件数字指纹不同，系双方签署或变更修订所致，链上存证完整。`"
      />
      <div class="diff-grid">
        <div class="diff-pane">
          <div class="diff-pane-head">
            <div class="diff-select-wrap">
              <span class="diff-side-tag">对比前</span>
              <el-select
                v-model="diffLeftVersionNo"
                size="small"
                class="diff-select"
                @change="(val) => loadDiffSidePdf('left', Number(val))"
              >
                <el-option
                  v-for="v in sortedVersions"
                  :key="`left-${v.id}`"
                  :label="`v${v.versionNo} · ${formatVersionStage(v.versionStage, v.isFinal)}`"
                  :value="v.versionNo"
                />
              </el-select>
            </div>
            <button
              v-if="diffLeftMeta?.fileHash"
              type="button"
              class="hash-chip diff-hash-btn"
              :title="diffLeftMeta.fileHash"
              @click="copyToClipboard(diffLeftMeta.fileHash, `v${diffLeftVersionNo} 文件指纹`)"
            >
              指纹 {{ formatShortHash(diffLeftMeta.fileHash, 8, 6) }}
            </button>
          </div>
          <div class="diff-pdf-wrap">
            <PdfPreviewer
              :source="diffLeftBlob"
              :file-name="`${detail?.contractNo || '个人协议'}_v${diffLeftVersionNo}.pdf`"
              :loading="diffLeftLoading"
              :error-message="diffLeftError"
              @retry="loadDiffSidePdf('left', diffLeftVersionNo)"
            />
          </div>
        </div>

        <div class="diff-pane">
          <div class="diff-pane-head">
            <div class="diff-select-wrap">
              <span class="diff-side-tag diff-side-tag--after">对比后</span>
              <el-select
                v-model="diffRightVersionNo"
                size="small"
                class="diff-select"
                @change="(val) => loadDiffSidePdf('right', Number(val))"
              >
                <el-option
                  v-for="v in sortedVersions"
                  :key="`right-${v.id}`"
                  :label="`v${v.versionNo} · ${formatVersionStage(v.versionStage, v.isFinal)}`"
                  :value="v.versionNo"
                />
              </el-select>
            </div>
            <button
              v-if="diffRightMeta?.fileHash"
              type="button"
              class="hash-chip diff-hash-btn"
              :title="diffRightMeta.fileHash"
              @click="copyToClipboard(diffRightMeta.fileHash, `v${diffRightVersionNo} 文件指纹`)"
            >
              指纹 {{ formatShortHash(diffRightMeta.fileHash, 8, 6) }}
            </button>
          </div>
          <div class="diff-pdf-wrap">
            <PdfPreviewer
              :source="diffRightBlob"
              :file-name="`${detail?.contractNo || '个人协议'}_v${diffRightVersionNo}.pdf`"
              :loading="diffRightLoading"
              :error-message="diffRightError"
              @retry="loadDiffSidePdf('right', diffRightVersionNo)"
            />
          </div>
        </div>
      </div>
    </el-dialog>

    <!-- 手写签署弹窗 -->
    <el-dialog v-model="signDialogVisible" title="手写签署并上链存证" width="560px" destroy-on-close>
      <div v-if="savedSeals.length > 0" class="saved-seal-strip">
        <div class="saved-seal-label">
          选用已保存印章/签名
        </div>
        <div class="saved-seal-list">
          <button
            v-for="entry in savedSeals"
            :key="entry.item.id"
            type="button"
            class="saved-seal-chip"
            :class="{ 'is-active': selectedSignSealId === entry.item.id }"
            @click="selectSavedSealForSign(entry)"
          >
            <img :src="entry.previewUrl" :alt="entry.item.sealName" class="saved-seal-thumb">
            <span class="saved-seal-name">{{ entry.item.sealName }}</span>
          </button>
        </div>
        <div v-if="selectedSignSealId && signPreviewDataUrl" class="saved-seal-tip">
          已选用已保存印章/签名；直接在下方手写板落笔可改为实时签名。
        </div>
      </div>
      <SignaturePad ref="signPadRef" :height="205" @change="handleSignPadChange" />
      <el-form label-position="top" class="mt-3">
        <el-form-item label="签署备注（选填）">
          <el-input v-model="signComment" maxlength="200" placeholder="如：本人已阅读并同意全部协议条款" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="signDialogVisible = false">
          取消
        </el-button>
        <el-button
          type="primary"
          :loading="signing"
          :disabled="!signPreviewDataUrl"
          @click="handleConfirmSign"
        >
          确认签署并上链
        </el-button>
      </template>
    </el-dialog>

    <!-- 发起变更 / 解除协议弹窗 -->
    <el-dialog v-model="amendDialogVisible" title="发起变更 / 解除协议" width="520px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="协议类型" required>
          <el-radio-group v-model="amendType">
            <el-radio-button value="AMENDMENT">
              变更补充协议
            </el-radio-button>
            <el-radio-button value="TERMINATION">
              提前解除协议
            </el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="发起原因" required>
          <el-input
            v-model="amendReason"
            maxlength="200"
            placeholder="请简要说明变更或解除原因"
          />
        </el-form-item>
        <el-form-item label="条款变更摘要（选填）">
          <el-input
            v-model="amendDiffSummary"
            type="textarea"
            :rows="3"
            placeholder="可填写新约定金额、租期或解除结算说明"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="amendDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="amending" @click="handleCreateAmendment">
          确认发起
        </el-button>
      </template>
    </el-dialog>

    <!-- 处理变更 / 解除协议弹窗 -->
    <el-dialog v-model="decideDialogVisible" title="处理变更 / 解除协议" width="560px" destroy-on-close>
      <template v-if="decidingAmendment">
        <div class="decide-summary">
          <div><strong>类型：</strong>{{ formatAmendmentType(decidingAmendment.amendmentType) }}</div>
          <div><strong>原因：</strong>{{ decidingAmendment.reason || "-" }}</div>
          <div v-if="decidingAmendment.diffSummaryJson || decidingAmendment.changeSummary">
            <strong>摘要：</strong>{{ decidingAmendment.diffSummaryJson || decidingAmendment.changeSummary }}
          </div>
        </div>

        <el-form label-position="top" class="mt-3">
          <el-form-item label="处理决定" required>
            <el-radio-group v-model="decideValue">
              <el-radio-button value="ACCEPTED">
                同意并手写签署
              </el-radio-button>
              <el-radio-button value="REJECTED">
                拒绝此申请
              </el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="decideValue === 'ACCEPTED'" label="手写签名确认" required>
            <div class="decide-sign-wrap">
              <div v-if="savedSeals.length > 0" class="saved-seal-strip">
                <div class="saved-seal-label">
                  选用已保存印章/签名
                </div>
                <div class="saved-seal-list">
                  <button
                    v-for="entry in savedSeals"
                    :key="entry.item.id"
                    type="button"
                    class="saved-seal-chip"
                    :class="{ 'is-active': selectedDecideSealId === entry.item.id }"
                    @click="selectSavedSealForDecide(entry)"
                  >
                    <img :src="entry.previewUrl" :alt="entry.item.sealName" class="saved-seal-thumb">
                    <span class="saved-seal-name">{{ entry.item.sealName }}</span>
                  </button>
                </div>
                <div v-if="selectedDecideSealId && decideSignatureUrl" class="saved-seal-tip">
                  已选用已保存印章/签名；直接在下方手写板落笔可改为实时签名。
                </div>
              </div>
              <SignaturePad ref="decidePadRef" :height="190" @change="handleDecidePadChange" />
            </div>
          </el-form-item>

          <el-form-item label="处理意见（选填）">
            <el-input
              v-model="decideComment"
              type="textarea"
              :rows="2"
              placeholder="可填写补充说明或拒绝理由"
            />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="decideDialogVisible = false">
          取消
        </el-button>
        <el-button
          :type="decideValue === 'ACCEPTED' ? 'primary' : 'danger'"
          :loading="deciding"
          @click="handleConfirmDecide"
        >
          {{ decideValue === "ACCEPTED" ? "确认同意并上链" : "确认拒绝" }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 重新生成邀请链接弹窗 -->
    <el-dialog v-model="regenDialogVisible" title="重新生成乙方邀请链接" width="460px" destroy-on-close>
      <el-alert
        type="info"
        show-icon
        :closable="false"
        class="mb-3"
        title="重新生成后，旧的邀请链接与二维码将立即作废失效。"
      />
      <el-form label-position="top">
        <el-form-item label="限定乙方手机号（选填）">
          <el-input v-model="regenForm.bindPhone" maxlength="11" placeholder="填写 11 位手机号防转发冒签" />
        </el-form-item>
        <el-form-item label="预期签署人提示（选填）">
          <el-input v-model="regenForm.expectedNameHint" maxlength="40" placeholder="如：张*三" />
        </el-form-item>
        <el-form-item label="有效期（小时）">
          <el-input-number v-model="regenForm.expireHours" :min="1" :max="720" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="regenDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="regenerating" @click="handleRegenerateInvite">
          立即重新生成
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

.amend-alert-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  width: 100%;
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

.rail-card {
  border-radius: var(--z-radius);
  padding: 14px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
}

.rail-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  gap: 8px;
}

.rail-card-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--z-ink);
}

.invite-inline-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.inline-qr-canvas {
  border: 1px solid var(--z-paper-border);
  border-radius: 6px;
  padding: 6px;
  background-color: var(--z-paper-bg);
}

.invite-meta-list {
  width: 100%;
  font-size: 12px;
  color: var(--z-ink-secondary);
  line-height: 1.6;
}

.invite-btn-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  width: 100%;
}

.invite-empty-tip {
  font-size: 12px;
  color: var(--z-ink-muted);
  line-height: 1.5;
}

.amend-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.amend-item {
  padding: 8px 10px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
}

.amend-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.amend-item-type {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--z-ink);
}

.amend-item-reason {
  margin-top: 4px;
  font-size: 12px;
  color: var(--z-ink-secondary);
}

.amend-item-foot {
  margin-top: 6px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
  color: var(--z-ink-muted);
}

.diff-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;

  @media (max-width: 1024px) {
    grid-template-columns: 1fr;
  }
}

.diff-pane {
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--z-border);
  border-radius: var(--z-radius);
  padding: 10px;
  background-color: var(--z-bg);
}

.diff-pdf-wrap {
  height: min(680px, calc(100vh - 240px));
  max-height: min(680px, calc(100vh - 240px));
  min-height: 360px;
  overflow: hidden;
}

.diff-pane-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.diff-select-wrap {
  display: flex;
  align-items: center;
  flex: 1 1 200px;
  min-width: 0;
  gap: 8px;
}

.diff-select {
  flex: 1 1 150px;
  min-width: 130px;
  max-width: 220px;
}

.diff-side-tag {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 4px;
  background-color: var(--z-muted);
  color: var(--z-ink-secondary);
  border: 1px solid var(--z-border);

  &--after {
    background-color: var(--z-accent-soft);
    color: var(--z-accent-text);
    border-color: var(--z-accent-border);
  }
}

.diff-hash-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.decide-summary {
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
  font-size: 12.5px;
  line-height: 1.7;
  color: var(--z-ink-secondary);
}

.decide-sign-wrap {
  width: 100%;
}

.saved-seal-strip {
  margin-bottom: 10px;
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
  line-height: 1.4;
}

.saved-seal-label {
  margin-bottom: 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--z-ink-secondary);
}

.saved-seal-list {
  display: flex;
  align-items: center;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 2px;
}

.saved-seal-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px 4px 6px;
  border-radius: 6px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  color: var(--z-ink);
  font-size: 12px;
  cursor: pointer;
  flex-shrink: 0;
  transition: border-color 0.14s ease, background-color 0.14s ease;

  &:hover {
    border-color: var(--z-brand);
  }

  &.is-active {
    border-color: var(--z-brand);
    background-color: var(--z-accent-soft);
    color: var(--z-accent-text);
    font-weight: 600;
  }
}

.saved-seal-thumb {
  width: 30px;
  height: 30px;
  object-fit: contain;
  border-radius: 4px;
  border: 1px solid var(--z-paper-border);
  background-color: var(--z-paper-bg);
}

.saved-seal-name {
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.saved-seal-tip {
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--z-accent-text);
}
</style>
