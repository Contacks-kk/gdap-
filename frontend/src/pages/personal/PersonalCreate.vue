<script lang="ts" setup>
import type {
  PersonalContractDetailPayload,
  PersonalContractItem,
  PersonalContractType,
  PersonalSignFieldType,
  PersonalTemplateItem
} from "@@/apis/personal"
import type { SignFieldItem, SealItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createPersonalContractApi,
  fetchPersonalTemplatePdfBlobApi,
  formatPersonalContractType,
  getPersonalSealImageBlobApi,
  getPersonalSealsApi,
  getPersonalTemplatesApi,
  PERSONAL_CONTRACT_TYPE_OPTIONS
} from "@@/apis/personal"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import PdfSignFieldOverlay from "@@/components/PdfSignFieldOverlay/index.vue"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import { copyToClipboard } from "@@/utils/crypto"
import {
  ArrowLeft,
  ArrowRight,
  Check,
  CircleCheckFilled,
  CopyDocument,
  Delete,
  Download,
  EditPen,
  UploadFilled
} from "@element-plus/icons-vue"
import QRCode from "qrcode"

const ALLOWED_EXTENSIONS = [".pdf", ".png", ".jpg", ".jpeg"]
const MAX_FILE_SIZE_BYTES = 20 * 1024 * 1024

const route = useRoute()
const router = useRouter()

const step = ref<0 | 1 | 2>(0)
const submittedSuccess = ref(false)
const submitting = ref(false)

const sourceMode = ref<"UPLOAD" | "TEMPLATE">("UPLOAD")
const templatesLoading = ref(false)
const templates = ref<PersonalTemplateItem[]>([])
const selectedTemplateId = ref<number | undefined>(undefined)
const templateFileLoading = ref(false)
const saveAsTemplate = ref(false)
const templateName = ref("")
const autoFilledTitle = ref("")

const selectedFile = ref<File | null>(null)
const imagePreviewUrl = ref("")

let templateFetchSeq = 0

const form = reactive<{
  title: string
  contractType: PersonalContractType
  effectiveDate: string
  expireDate: string
  bindPhone: string
  expectedNameHint: string
  expireHours: number
  remark: string
}>({
  title: "",
  contractType: "RENTAL",
  effectiveDate: "",
  expireDate: "",
  bindPhone: "",
  expectedNameHint: "",
  expireHours: 168,
  remark: ""
})

const fields = ref<SignFieldItem[]>([])
const drawTool = ref<PersonalSignFieldType | null>("PARTY_A_SIGN")
const selectedFieldId = ref<string | null>(null)
const step2PdfRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)
const step3PdfRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)

const signatureDialogVisible = ref(false)
const signaturePadRef = ref<InstanceType<typeof SignaturePad> | null>(null)
const signatureDataUrl = ref("")
const dialogSignatureDataUrl = ref("")
const savedSeals = ref<Array<{ item: SealItem; blob: Blob; previewUrl: string }>>([])
const selectedSavedSealId = ref<number | null>(null)

const createdContractId = ref<number | null>(null)
const createdContractNo = ref("")
const createdTitle = ref("")
const createdExpireAt = ref("")
const createdInviteUrl = ref("")
const createdInviteToken = ref("")
const successQrCanvasRef = ref<HTMLCanvasElement | null>(null)
const successQrDataUrl = ref("")

const isPdfFile = computed(() => {
  const file = selectedFile.value
  if (!file) {
    return false
  }
  if (file.type === "application/pdf") {
    return true
  }
  return file.name.toLowerCase().endsWith(".pdf")
})

const partyAFields = computed(() => {
  return fields.value.filter(item => item.fieldType === "PARTY_A_SIGN")
})

const partyBFields = computed(() => {
  return fields.value.filter(item => item.fieldType === "PARTY_B_SIGN")
})

const hasBothRequiredFields = computed(() => {
  return partyAFields.value.length > 0 && partyBFields.value.length > 0
})

const expireDaysText = computed(() => {
  const hours = Number(form.expireHours || 0)
  if (hours <= 0) {
    return "-"
  }
  const days = (hours / 24).toFixed(hours % 24 === 0 ? 0 : 1)
  return `约 ${days} 天`
})

/** 解析模板中的签名框 JSON 字符串 */
function parseSignFieldsJson(raw?: string | null): SignFieldItem[] {
  if (!raw) {
    return []
  }
  try {
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      return []
    }
    return parsed as SignFieldItem[]
  } catch {
    return []
  }
}

/** 加载当前用户的个人常用模板列表 */
async function loadTemplates() {
  templatesLoading.value = true
  try {
    const res = await getPersonalTemplatesApi()
    templates.value = Array.isArray(res.data) ? res.data : []
  } catch {
    templates.value = []
  } finally {
    templatesLoading.value = false
  }
}

/** 清空当前选中的原件预览与签名框状态 */
function clearSelectedDocument() {
  revokeImagePreviewUrl()
  selectedFile.value = null
  fields.value = []
  selectedFieldId.value = null
  signatureDataUrl.value = ""
}

/** 切换上传新文件或使用已有模板来源模式 */
function handleSourceModeChange(nextMode: "UPLOAD" | "TEMPLATE") {
  templateFetchSeq += 1
  templateFileLoading.value = false
  clearSelectedDocument()
  if (nextMode === "TEMPLATE" && selectedTemplateId.value) {
    handleSelectTemplate(selectedTemplateId.value)
  }
}

/** 选择个人常用模板并拉取原件文件与默认签名框 */
async function handleSelectTemplate(templateId?: number) {
  templateFetchSeq += 1
  const currentSeq = templateFetchSeq
  clearSelectedDocument()
  if (!templateId) {
    templateFileLoading.value = false
    return
  }

  const tpl = templates.value.find(item => item.id === templateId)
  if (!tpl) {
    templateFileLoading.value = false
    return
  }

  templateFileLoading.value = true
  try {
    const blob = await fetchPersonalTemplatePdfBlobApi(templateId)
    if (currentSeq !== templateFetchSeq) {
      return
    }

    const mimeType = blob.type || "application/pdf"
    const fileName = tpl.sourceFileName || `${tpl.templateName || "模板原件"}.pdf`
    const file = new File([blob], fileName, {
      type: mimeType
    })
    selectedFile.value = file

    if (mimeType.startsWith("image/")) {
      imagePreviewUrl.value = URL.createObjectURL(file)
    }

    // 仅在标题为空或仍为上次自动填充值时用模板名称回填
    if (!form.title.trim() || form.title.trim() === autoFilledTitle.value) {
      form.title = tpl.templateName || ""
      autoFilledTitle.value = tpl.templateName || ""
    }

    const matchedType = PERSONAL_CONTRACT_TYPE_OPTIONS.find(opt => opt.value === tpl.category)
    if (matchedType) {
      form.contractType = matchedType.value
    }

    fields.value = parseSignFieldsJson(tpl.signFieldsJson)
    if (hasBothRequiredFields.value) {
      drawTool.value = null
    } else {
      drawTool.value = partyAFields.value.length === 0 ? "PARTY_A_SIGN" : "PARTY_B_SIGN"
    }
  } catch (error) {
    if (currentSeq !== templateFetchSeq) {
      return
    }
    ElMessage.error(error instanceof Error ? error.message : "加载模板原件失败")
  } finally {
    if (currentSeq === templateFetchSeq) {
      templateFileLoading.value = false
    }
  }
}

/** 勾选同时保存为常用模板时自动默认模板名称 */
function handleSaveAsTemplateChange(checked: boolean | string | number) {
  if (checked && !templateName.value.trim()) {
    templateName.value = form.title.trim()
  }
}

/** 释放本地图片预览 ObjectURL，避免内存泄漏 */
function revokeImagePreviewUrl() {
  if (imagePreviewUrl.value) {
    URL.revokeObjectURL(imagePreviewUrl.value)
    imagePreviewUrl.value = ""
  }
}

/** 构造兼容 hash 与 history 路由模式的个人签约邀请完整链接 */
function buildPersonalInviteUrl(token: string, directUrl?: string | null): string {
  if (directUrl && /^https?:\/\//i.test(directUrl)) {
    return directUrl
  }
  if (!token) {
    return ""
  }
  const resolved = router.resolve({
    path: `/personal/sign/${encodeURIComponent(token)}`
  })
  const rawHref = resolved.href.replace(/#+/g, "#")
  const normalizedHref = rawHref.startsWith("/") ? rawHref : `/${rawHref}`
  const basePath = window.location.pathname.replace(/\/+$/, "")

  // hash 模式下保留部署子路径并避免重复 #
  if (normalizedHref.startsWith("/#")) {
    return `${window.location.origin}${basePath}${normalizedHref}`
  }
  return `${window.location.origin}${normalizedHref}`
}

/** 校验并捕获用户选择的 PDF 或图片协议文件 */
function handleFileChange(uploadFile: UploadFile) {
  const raw = uploadFile.raw
  if (!raw) {
    return
  }

  const lowerName = raw.name.toLowerCase()
  const isAllowedExt = ALLOWED_EXTENSIONS.some(ext => lowerName.endsWith(ext))
  if (!isAllowedExt) {
    ElMessage.warning("仅支持上传 PDF、PNG、JPG、JPEG 格式的协议文件")
    return
  }

  if (raw.size > MAX_FILE_SIZE_BYTES) {
    ElMessage.warning("协议文件大小不能超过 20MB")
    return
  }

  revokeImagePreviewUrl()
  selectedFile.value = raw
  fields.value = []
  selectedFieldId.value = null
  signatureDataUrl.value = ""

  if (!raw.type.includes("pdf") && !lowerName.endsWith(".pdf")) {
    imagePreviewUrl.value = URL.createObjectURL(raw)
  }

  if (!form.title.trim() || form.title.trim() === autoFilledTitle.value) {
    const inferredTitle = raw.name.replace(/\.[^.]+$/, "")
    form.title = inferredTitle
    autoFilledTitle.value = inferredTitle
  }
}

/** 移除已选协议文件并清空相关预览与框选数据 */
function handleFileRemove() {
  revokeImagePreviewUrl()
  selectedFile.value = null
  fields.value = []
  selectedFieldId.value = null
  signatureDataUrl.value = ""
}

/** 校验第 1 步信息并进入框选签署区域步骤 */
function goToStep2() {
  if (sourceMode.value === "TEMPLATE") {
    if (!selectedTemplateId.value) {
      ElMessage.warning("请先选择一个个人常用模板")
      return
    }
    if (templateFileLoading.value) {
      ElMessage.warning("正在加载模板原件，请稍候")
      return
    }
    if (!selectedFile.value) {
      ElMessage.warning("模板原件尚未加载成功，请重新选择模板")
      return
    }
  } else if (!selectedFile.value) {
    ElMessage.warning("请先上传 PDF / PNG / JPG 格式的协议文件")
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning("请填写协议标题")
    return
  }
  if (form.effectiveDate && form.expireDate && form.expireDate < form.effectiveDate) {
    ElMessage.warning("协议到期日期不能早于生效日期")
    return
  }
  const phone = form.bindPhone.trim()
  if (phone && !/^1\d{10}$/.test(phone)) {
    ElMessage.warning("限定手机号格式不正确，请输入 11 位手机号码")
    return
  }
  step.value = 1
  if (!hasBothRequiredFields.value) {
    drawTool.value = partyAFields.value.length === 0 ? "PARTY_A_SIGN" : "PARTY_B_SIGN"
  }
}

/** 校验第 2 步双方签名框并进入甲方落笔预览步骤 */
function goToStep3() {
  if (partyAFields.value.length === 0) {
    ElMessage.warning("请至少框选 1 个「甲方本人签名框」")
    return
  }
  if (partyBFields.value.length === 0) {
    ElMessage.warning("请至少框选 1 个「乙方对方签名框」")
    return
  }
  step.value = 2
  nextTick(() => {
    if (partyAFields.value[0]) {
      step3PdfRef.value?.goToPage(partyAFields.value[0].page)
    }
  })
}

/** 完成单次画框后自动切换至下一待画角色或退出绘制态 */
function handleDrawComplete() {
  if (drawTool.value === "PARTY_A_SIGN" && partyBFields.value.length === 0) {
    drawTool.value = "PARTY_B_SIGN"
    return
  }
  drawTool.value = null
}

/** 跳转到指定签名框所在页码并高亮 */
function focusField(field: SignFieldItem) {
  selectedFieldId.value = field.fieldId
  if (isPdfFile.value) {
    step2PdfRef.value?.goToPage(field.page)
  }
}

/** 删除已绘制的签名框 */
function removeField(fieldId: string) {
  fields.value = fields.value.filter(item => item.fieldId !== fieldId)
  if (selectedFieldId.value === fieldId) {
    selectedFieldId.value = null
  }
}

/** 计算签名框在预览画布上的百分比定位样式 */
function getFieldBoxStyle(field: SignFieldItem) {
  return {
    left: `${(field.xRatio * 100).toFixed(3)}%`,
    top: `${(field.yRatio * 100).toFixed(3)}%`,
    width: `${(field.wRatio * 100).toFixed(3)}%`,
    height: `${(field.hRatio * 100).toFixed(3)}%`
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

/** 静默加载当前用户已启用的个人印章与签名，失败不阻塞实时手写签署 */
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

/** 选用已保存的个人印章或签名并转为 DataURL */
async function selectSavedSeal(entry: { item: SealItem; blob: Blob; previewUrl: string }) {
  try {
    const dataUrl = await blobToDataUrl(entry.blob)
    if (!dataUrl) {
      return
    }

    // 先清空实时画板再写入已选印章，避免清空触发的空值事件覆盖选择状态
    signaturePadRef.value?.clearSignature()
    selectedSavedSealId.value = entry.item.id
    dialogSignatureDataUrl.value = dataUrl
  } catch {
    ElMessage.warning("读取已保存印章失败，请直接使用手写板签名")
  }
}

/** 处理手写板笔迹变更并与已选印章状态互斥 */
function handleDialogPadChange(dataUrl: string) {
  if (dataUrl) {
    selectedSavedSealId.value = null
    dialogSignatureDataUrl.value = dataUrl
    return
  }
  if (!selectedSavedSealId.value) {
    dialogSignatureDataUrl.value = ""
  }
}

/** 打开甲方手写签名弹窗 */
function openSignatureDialog() {
  selectedSavedSealId.value = null
  dialogSignatureDataUrl.value = ""
  signatureDialogVisible.value = true
  nextTick(() => {
    signaturePadRef.value?.resizeCanvas()
  })
}

/** 确认弹窗中的手写签名或已选印章并在第 3 步实时嵌入甲方签名框 */
function confirmSignature() {
  const dataUrl = signaturePadRef.value?.getSignatureDataUrl() || dialogSignatureDataUrl.value
  if (!dataUrl) {
    ElMessage.warning("请先在手写板内书写签名，或选用上方已保存印章/签名")
    return
  }
  signatureDataUrl.value = dataUrl
  signatureDialogVisible.value = false

  // 自动跳转至甲方签名框所在页方便核对落笔位置
  if (isPdfFile.value && partyAFields.value[0]) {
    nextTick(() => {
      step3PdfRef.value?.goToPage(partyAFields.value[0].page)
    })
  }
  ElMessage.success("签名已嵌入甲方签名框，核对无误后即可提交发起")
}

/** 解析创建成功接口返回的兼容合同与邀请信息 */
function extractCreatedSummary(data: PersonalContractDetailPayload | PersonalContractItem | undefined) {
  if (!data) {
    return null
  }
  if ("contract" in data && data.contract) {
    const invite = data.activeInvite || data.contract.activeInvite
    return {
      id: data.contract.id,
      contractNo: data.contract.contractNo || "",
      title: data.contract.title || form.title.trim(),
      token: invite?.inviteToken || invite?.token || data.contract.inviteToken || "",
      inviteUrl: invite?.inviteUrl || data.contract.inviteUrl || "",
      expireAt: invite?.expireAt || data.contract.inviteExpireAt || ""
    }
  }
  const item = data as PersonalContractItem
  const invite = item.activeInvite
  return {
    id: item.id,
    contractNo: item.contractNo || "",
    title: item.title || form.title.trim(),
    token: invite?.inviteToken || invite?.token || item.inviteToken || "",
    inviteUrl: invite?.inviteUrl || item.inviteUrl || "",
    expireAt: invite?.expireAt || item.inviteExpireAt || ""
  }
}

/** 渲染创建成功页的邀请二维码 */
async function renderSuccessQr(url: string) {
  if (!url) {
    return
  }
  await nextTick()
  try {
    if (successQrCanvasRef.value) {
      await QRCode.toCanvas(successQrCanvasRef.value, url, {
        width: 240,
        margin: 2
      })
    }
    successQrDataUrl.value = await QRCode.toDataURL(url, {
      width: 360,
      margin: 2
    })
  } catch {
    ElMessage.warning("二维码渲染失败，请直接复制邀请链接发送给对方")
  }
}

/** 组装 multipart 表单并提交发起个人签约 */
async function handleSubmit() {
  if (sourceMode.value === "TEMPLATE") {
    if (!selectedTemplateId.value) {
      ElMessage.warning("缺少已选模板，请返回第 1 步重新选择")
      return
    }
  } else if (!selectedFile.value) {
    ElMessage.warning("缺少协议文件，请返回第 1 步重新上传")
    return
  }
  if (!hasBothRequiredFields.value) {
    ElMessage.warning("请确认已同时框选甲方与乙方签名框")
    return
  }
  if (!signatureDataUrl.value) {
    ElMessage.warning("请先完成甲方本人手写签名")
    openSignatureDialog()
    return
  }

  submitting.value = true
  try {
    const formData = new FormData()
    if (sourceMode.value === "TEMPLATE" && selectedTemplateId.value) {
      formData.append("templateId", String(selectedTemplateId.value))
    } else if (selectedFile.value) {
      formData.append("file", selectedFile.value)
      if (saveAsTemplate.value) {
        formData.append("saveAsTemplate", "true")
        formData.append("templateName", templateName.value.trim() || form.title.trim())
      }
    }
    formData.append("title", form.title.trim())
    formData.append("contractType", form.contractType)
    if (form.effectiveDate) {
      formData.append("effectiveDate", form.effectiveDate)
    }
    if (form.expireDate) {
      formData.append("expireDate", form.expireDate)
    }
    if (form.bindPhone.trim()) {
      formData.append("bindPhone", form.bindPhone.trim())
    }
    if (form.expectedNameHint.trim()) {
      formData.append("expectedNameHint", form.expectedNameHint.trim())
    }
    formData.append("expireHours", String(form.expireHours || 168))
    if (form.remark.trim()) {
      formData.append("remark", form.remark.trim())
    }
    formData.append("signFieldsJson", JSON.stringify(fields.value))
    formData.append("signatureImageBase64", signatureDataUrl.value)

    // 提交后生成甲方已签版本及乙方专属邀请链接
    const res = await createPersonalContractApi(formData)
    const summary = extractCreatedSummary(res.data)
    if (!summary) {
      throw new Error("创建个人签约响应为空")
    }

    createdContractId.value = summary.id
    createdContractNo.value = summary.contractNo
    createdTitle.value = summary.title
    createdExpireAt.value = summary.expireAt
    createdInviteToken.value = summary.token
    createdInviteUrl.value = buildPersonalInviteUrl(summary.token, summary.inviteUrl)
    submittedSuccess.value = true

    ElMessage.success("个人签约已发起，请将二维码或链接发送给乙方")
    await renderSuccessQr(createdInviteUrl.value)
  } catch {
    // 拦截器已统一提示错误
  } finally {
    submitting.value = false
  }
}

/** 下载成功面板中的邀请二维码 PNG */
function handleDownloadSuccessQr() {
  if (!successQrDataUrl.value) {
    return
  }
  const link = document.createElement("a")
  link.href = successQrDataUrl.value
  link.download = `personal_invite_${createdContractNo.value || createdContractId.value || "code"}.png`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

/** 获取指定页码下的签名框清单（用于第 3 步叠加预览） */
function getFieldsForPage(page: number): SignFieldItem[] {
  return fields.value.filter(item => item.page === page)
}

/** 格式化签名框类型的中文短标签 */
function formatFieldTypeLabel(fieldType: SignFieldItem["fieldType"]): string {
  if (fieldType === "PARTY_A_SIGN") {
    return "甲方签名"
  }
  return "乙方签名"
}

const selectedTemplateItem = computed(() => {
  if (!selectedTemplateId.value) {
    return null
  }
  return templates.value.find(item => item.id === selectedTemplateId.value) || null
})

onMounted(async () => {
  loadSavedSeals()
  await loadTemplates()
  const rawQueryId = Array.isArray(route.query.templateId)
    ? route.query.templateId[0]
    : route.query.templateId
  const queryTemplateId = typeof rawQueryId === "string" && /^\d+$/.test(rawQueryId)
    ? Number(rawQueryId)
    : null
  if (!queryTemplateId) {
    return
  }

  const matched = templates.value.find(item => item.id === queryTemplateId)
  if (!matched) {
    ElMessage.warning("未找到指定的个人模板，请重新选择或上传新文件")
    return
  }
  sourceMode.value = "TEMPLATE"
  selectedTemplateId.value = matched.id
  await handleSelectTemplate(matched.id)
})

onBeforeUnmount(() => {
  revokeImagePreviewUrl()
  revokeSavedSealUrls()
})
</script>

<template>
  <div class="app-container personal-create-page">
    <div class="page-header">
      <div>
        <div class="header-title-row">
          <el-button :icon="ArrowLeft" @click="router.push('/personal/contracts')">
            返回列表
          </el-button>
          <h2 class="page-title">
            发起个人签约
          </h2>
        </div>
        <p class="page-subtitle">
          上传协议原件、框选甲乙签名位置并完成甲方手写落笔，自动生成乙方专属认领二维码
        </p>
      </div>
    </div>

    <el-card v-if="!submittedSuccess" shadow="never" class="steps-card mb-4">
      <el-steps :active="step" finish-status="success" align-center>
        <el-step title="上传协议与约束" description="上传文件并设置防冒签信息" />
        <el-step title="框选签署位置" description="划定甲方与乙方签名框" />
        <el-step title="落笔预览并提交" description="甲方手写签字并生成二维码" />
      </el-steps>
    </el-card>

    <!-- 成功面板 -->
    <el-card v-if="submittedSuccess" shadow="never" class="success-card">
      <div class="success-body">
        <el-icon :size="48" color="var(--z-success-dot)">
          <CircleCheckFilled />
        </el-icon>
        <h3 class="success-title">
          个人签约已发起，等待乙方认领签署
        </h3>
        <p class="success-sub">
          <strong>{{ createdTitle }}</strong>
          <span v-if="createdContractNo" class="mono-text"> · {{ createdContractNo }}</span>
        </p>
        <p v-if="createdExpireAt" class="success-expire">
          邀请链接有效期至：{{ createdExpireAt }}
        </p>

        <div v-if="createdInviteUrl" class="success-qr-panel">
          <canvas ref="successQrCanvasRef" class="qr-canvas" />
          <div class="qr-url mono-text">
            {{ createdInviteUrl }}
          </div>
          <div class="qr-btn-row">
            <el-button
              type="primary"
              :icon="CopyDocument"
              @click="copyToClipboard(createdInviteUrl, '签约邀请链接')"
            >
              一键复制邀请链接
            </el-button>
            <el-button plain :icon="Download" :disabled="!successQrDataUrl" @click="handleDownloadSuccessQr">
              下载二维码 PNG
            </el-button>
          </div>
        </div>
        <el-alert
          v-else
          type="info"
          show-icon
          :closable="false"
          title="合同已创建，暂未返回邀请链接，请进入详情页查看或重新生成。"
          class="mb-4"
        />

        <div class="success-nav-row">
          <el-button
            v-if="createdContractId"
            type="primary"
            @click="router.replace(`/personal/contracts/${createdContractId}`)"
          >
            查看合同详情
          </el-button>
          <el-button @click="router.replace('/personal/contracts')">
            返回个人签约列表
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 第 1 步：上传文件与填写基础信息 -->
    <el-card v-else-if="step === 0" shadow="never">
      <div class="step1-grid">
        <div class="upload-pane">
          <div class="section-heading">
            协议原件来源（必选）
          </div>
          <el-radio-group
            v-model="sourceMode"
            class="source-toggle"
            @change="value => handleSourceModeChange(value as 'UPLOAD' | 'TEMPLATE')"
          >
            <el-radio-button value="UPLOAD">
              上传新文件
            </el-radio-button>
            <el-radio-button value="TEMPLATE">
              使用已有模板
            </el-radio-button>
          </el-radio-group>

          <template v-if="sourceMode === 'UPLOAD'">
            <el-upload
              drag
              :auto-upload="false"
              :limit="1"
              accept=".pdf,.png,.jpg,.jpeg"
              :on-change="handleFileChange"
              :on-remove="handleFileRemove"
              class="w-full"
            >
              <el-icon class="el-icon--upload">
                <UploadFilled />
              </el-icon>
              <div class="el-upload__text">
                拖拽协议文件至此，或 <em>点击上传</em>
              </div>
              <template #tip>
                <div class="upload-tip">
                  支持 PDF、PNG、JPG、JPEG 格式，单文件最大 20MB。图片将在服务端自动转为标准 PDF 参与签署与存证。
                </div>
              </template>
            </el-upload>
            <div v-if="selectedFile" class="selected-file-chip">
              <span class="file-name">{{ selectedFile.name }}</span>
              <span class="file-size tabular-nums">{{ (selectedFile.size / 1024).toFixed(1) }} KB</span>
            </div>

            <div class="save-template-box">
              <el-checkbox v-model="saveAsTemplate" @change="handleSaveAsTemplateChange">
                同时保存为我的常用模板
              </el-checkbox>
              <el-input
                v-if="saveAsTemplate"
                v-model="templateName"
                maxlength="100"
                class="mt-2"
                :placeholder="form.title.trim() || '请输入模板名称（默认使用协议标题）'"
              />
            </div>
          </template>

          <template v-else>
            <div v-loading="templateFileLoading" class="template-picker-box">
              <el-select
                v-model="selectedTemplateId"
                filterable
                clearable
                :loading="templatesLoading"
                placeholder="请选择个人常用模板"
                class="w-full"
                @change="value => handleSelectTemplate(value as number | undefined)"
              >
                <el-option
                  v-for="tpl in templates"
                  :key="tpl.id"
                  :label="`${tpl.templateName}（${formatPersonalContractType(tpl.category)}）`"
                  :value="tpl.id"
                />
              </el-select>
              <div v-if="templates.length === 0 && !templatesLoading" class="upload-tip">
                暂无个人常用模板，可切换至「上传新文件」并勾选同时保存为模板。
              </div>
              <div v-if="selectedTemplateItem" class="selected-template-meta">
                <div class="tpl-meta-row">
                  <span>模板编码</span>
                  <span class="mono-text">{{ selectedTemplateItem.templateCode }}</span>
                </div>
                <div class="tpl-meta-row">
                  <span>默认类别</span>
                  <span>{{ formatPersonalContractType(selectedTemplateItem.category) }}</span>
                </div>
                <div class="tpl-meta-row">
                  <span>预置签名框</span>
                  <span class="tabular-nums">{{ fields.length }} 处（下一步可微调）</span>
                </div>
              </div>
            </div>
          </template>
        </div>

        <el-form label-position="top" class="meta-form">
          <el-form-item label="协议标题" required>
            <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="例如：2026 年小区房屋租赁合同" />
          </el-form-item>

          <el-row :gutter="12">
            <el-col :xs="24" :sm="12">
              <el-form-item label="协议类型" required>
                <el-select v-model="form.contractType" class="w-full">
                  <el-option
                    v-for="opt in PERSONAL_CONTRACT_TYPE_OPTIONS"
                    :key="opt.value"
                    :label="opt.label"
                    :value="opt.value"
                  />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="邀请链接有效期（小时）">
                <div class="expire-row">
                  <el-input-number v-model="form.expireHours" :min="1" :max="720" class="flex-1" />
                  <span class="expire-hint">{{ expireDaysText }}</span>
                </div>
              </el-form-item>
            </el-col>
          </el-row>

          <el-row :gutter="12">
            <el-col :xs="24" :sm="12">
              <el-form-item label="生效日期（选填）">
                <el-date-picker
                  v-model="form.effectiveDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="选择生效日期"
                  class="w-full"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="到期日期（选填）">
                <el-date-picker
                  v-model="form.expireDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="选择到期日期"
                  class="w-full"
                />
              </el-form-item>
            </el-col>
          </el-row>

          <el-row :gutter="12">
            <el-col :xs="24" :sm="12">
              <el-form-item label="限定乙方手机号（选填 · 防转发冒签）">
                <el-input
                  v-model="form.bindPhone"
                  maxlength="11"
                  placeholder="填写后仅匹配该手机号的账号可认领"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="预期签署人提示（选填）">
                <el-input
                  v-model="form.expectedNameHint"
                  maxlength="40"
                  placeholder="例如：张*三 / 承租方"
                />
              </el-form-item>
            </el-col>
          </el-row>

          <el-form-item label="备注说明（选填）">
            <el-input
              v-model="form.remark"
              type="textarea"
              :rows="2"
              maxlength="300"
              placeholder="选填，如押金条款提示或交接说明"
            />
          </el-form-item>
        </el-form>
      </div>

      <div class="wizard-footer">
        <el-button @click="router.push('/personal/contracts')">
          取消
        </el-button>
        <el-button type="primary" :icon="ArrowRight" @click="goToStep2">
          下一步：框选签署位置
        </el-button>
      </div>
    </el-card>

    <!-- 第 2 步：在原件上框选 PARTY_A_SIGN 和 PARTY_B_SIGN -->
    <el-card v-else-if="step === 1" shadow="never">
      <div class="editor-layout">
        <div class="editor-doc-pane">
          <PdfPreviewer
            v-if="isPdfFile"
            ref="step2PdfRef"
            :source="selectedFile"
            :file-name="selectedFile?.name || '个人协议.pdf'"
          >
            <template #overlay="{ page }">
              <PdfSignFieldOverlay
                v-model:fields="fields"
                v-model:selected-field-id="selectedFieldId"
                :current-page="page"
                mode="edit"
                :draw-tool="drawTool"
                @draw-complete="handleDrawComplete"
              />
            </template>
          </PdfPreviewer>

          <div v-else class="image-previewer">
            <div class="image-toolbar">
              <span>{{ selectedFile?.name || "协议图片" }}（单页图片预览）</span>
            </div>
            <div class="image-viewport">
              <div class="image-stage">
                <img :src="imagePreviewUrl" alt="协议图片预览" class="preview-img">
                <div class="image-overlay-layer">
                  <PdfSignFieldOverlay
                    v-model:fields="fields"
                    v-model:selected-field-id="selectedFieldId"
                    :current-page="1"
                    mode="edit"
                    :draw-tool="drawTool"
                    @draw-complete="handleDrawComplete"
                  />
                </div>
              </div>
            </div>
          </div>
        </div>

        <aside class="editor-side-pane">
          <div class="side-section-title">
            1. 选择签名框工具
          </div>
          <div class="tool-buttons">
            <el-button
              class="party-tool-btn party-tool-btn--a"
              :class="{ 'is-selected': drawTool === 'PARTY_A_SIGN' }"
              @click="drawTool = drawTool === 'PARTY_A_SIGN' ? null : 'PARTY_A_SIGN'"
            >
              + 甲方本人签名框（必选）
            </el-button>
            <el-button
              class="party-tool-btn party-tool-btn--b"
              :class="{ 'is-selected': drawTool === 'PARTY_B_SIGN' }"
              @click="drawTool = drawTool === 'PARTY_B_SIGN' ? null : 'PARTY_B_SIGN'"
            >
              + 乙方对方签名框（必选）
            </el-button>
          </div>
          <p class="side-hint">
            {{
              drawTool
                ? `已激活「${drawTool === 'PARTY_A_SIGN' ? '甲方签名框' : '乙方签名框'}」：请在左侧文件空白处拖动绘制矩形（或轻点快速放置）。`
                : "可直接拖动已有框调整位置，拖拽右下角控制点调整尺寸。"
            }}
          </p>

          <div class="side-section-title mt-4">
            2. 已划定区域（{{ fields.length }}）
          </div>
          <div class="required-badges">
            <span class="req-badge" :class="{ 'is-ready': partyAFields.length > 0 }">
              甲方：{{ partyAFields.length }} 处
            </span>
            <span class="req-badge" :class="{ 'is-ready': partyBFields.length > 0 }">
              乙方：{{ partyBFields.length }} 处
            </span>
          </div>

          <div v-if="fields.length === 0" class="empty-fields">
            暂未划定签名框，请先画定甲方与乙方签名区域
          </div>
          <div v-else class="field-list">
            <div
              v-for="item in fields"
              :key="item.fieldId"
              class="field-list-row"
              :class="{ 'is-active': selectedFieldId === item.fieldId }"
            >
              <button
                type="button"
                class="field-list-item"
                @click="focusField(item)"
              >
                <el-tag
                  size="small"
                  :class="item.fieldType === 'PARTY_A_SIGN' ? 'party-tag-a' : 'party-tag-b'"
                  effect="plain"
                >
                  {{ formatFieldTypeLabel(item.fieldType) }}
                </el-tag>
                <span class="field-item-label">第 {{ item.page }} 页</span>
              </button>
              <el-button
                link
                type="danger"
                :icon="Delete"
                @click="removeField(item.fieldId)"
              />
            </div>
          </div>

          <div class="side-actions">
            <el-button class="w-full" @click="step = 0">
              上一步
            </el-button>
            <el-button
              type="primary"
              class="w-full mt-2"
              :disabled="!hasBothRequiredFields"
              @click="goToStep3"
            >
              下一步：甲方手写签字
            </el-button>
          </div>
        </aside>
      </div>
    </el-card>

    <!-- 第 3 步：甲方手写签名嵌入预览与提交 -->
    <el-card v-else shadow="never">
      <div class="editor-layout">
        <div class="editor-doc-pane">
          <PdfPreviewer
            v-if="isPdfFile"
            ref="step3PdfRef"
            :source="selectedFile"
            :file-name="selectedFile?.name || '个人协议.pdf'"
          >
            <template #overlay="{ page }">
              <div class="preview-overlay-layer">
                <template v-for="item in getFieldsForPage(page)" :key="item.fieldId">
                  <button
                    v-if="item.fieldType === 'PARTY_A_SIGN'"
                    type="button"
                    class="preview-sign-box is-party-a"
                    :class="{ 'is-signed': Boolean(signatureDataUrl) }"
                    :style="getFieldBoxStyle(item)"
                    aria-label="点击签入甲方签名"
                    @click="openSignatureDialog()"
                  >
                    <img
                      v-if="signatureDataUrl"
                      :src="signatureDataUrl"
                      alt="甲方手写签名"
                      class="sig-img"
                    >
                    <span v-else class="preview-box-label">
                      点击此处签入甲方签名
                    </span>
                  </button>
                  <div
                    v-else
                    class="preview-sign-box is-party-b"
                    :style="getFieldBoxStyle(item)"
                  >
                    <span class="preview-box-label">
                      待乙方扫码认领后签署
                    </span>
                  </div>
                </template>
              </div>
            </template>
          </PdfPreviewer>

          <div v-else class="image-previewer">
            <div class="image-toolbar">
              <span>{{ selectedFile?.name || "协议图片" }}（落笔效果预览）</span>
            </div>
            <div class="image-viewport">
              <div class="image-stage">
                <img :src="imagePreviewUrl" alt="协议落笔预览" class="preview-img">
                <div class="preview-overlay-layer">
                  <template v-for="item in getFieldsForPage(1)" :key="item.fieldId">
                    <button
                      v-if="item.fieldType === 'PARTY_A_SIGN'"
                      type="button"
                      class="preview-sign-box is-party-a"
                      :class="{ 'is-signed': Boolean(signatureDataUrl) }"
                      :style="getFieldBoxStyle(item)"
                      aria-label="点击签入甲方签名"
                      @click="openSignatureDialog()"
                    >
                      <img
                        v-if="signatureDataUrl"
                        :src="signatureDataUrl"
                        alt="甲方手写签名"
                        class="sig-img"
                      >
                      <span v-else class="preview-box-label">
                        点击此处签入甲方签名
                      </span>
                    </button>
                    <div
                      v-else
                      class="preview-sign-box is-party-b"
                      :style="getFieldBoxStyle(item)"
                    >
                      <span class="preview-box-label">
                        待乙方扫码认领后签署
                      </span>
                    </div>
                  </template>
                </div>
              </div>
            </div>
          </div>
        </div>

        <aside class="editor-side-pane">
          <div class="side-section-title">
            协议摘要确认
          </div>
          <div class="summary-card">
            <div class="summary-row">
              <span>标题</span>
              <strong>{{ form.title }}</strong>
            </div>
            <div class="summary-row">
              <span>类型</span>
              <span>{{ formatPersonalContractType(form.contractType) }}</span>
            </div>
            <div v-if="form.effectiveDate || form.expireDate" class="summary-row">
              <span>有效期</span>
              <span>{{ form.effectiveDate || "-" }} 至 {{ form.expireDate || "-" }}</span>
            </div>
            <div v-if="form.bindPhone.trim()" class="summary-row">
              <span>限定手机号</span>
              <span class="mono-text">{{ form.bindPhone.trim() }}</span>
            </div>
            <div v-if="form.expectedNameHint.trim()" class="summary-row">
              <span>对方提示</span>
              <span>{{ form.expectedNameHint.trim() }}</span>
            </div>
            <div class="summary-row">
              <span>邀请时效</span>
              <span>{{ form.expireHours }} 小时（{{ expireDaysText }}）</span>
            </div>
          </div>

          <div class="side-section-title mt-4">
            甲方本人手写签名
          </div>
          <div v-if="signatureDataUrl" class="sig-thumb-box">
            <img :src="signatureDataUrl" alt="甲方签名缩略图" class="sig-thumb-img">
          </div>
          <el-button
            :type="signatureDataUrl ? 'default' : 'primary'"
            :icon="EditPen"
            class="w-full"
            @click="openSignatureDialog"
          >
            {{ signatureDataUrl ? "重新手写签名" : "打开手写板签名" }}
          </el-button>

          <div class="side-actions">
            <el-button class="w-full" @click="step = 1">
              上一步：调整框选
            </el-button>
            <el-button
              type="primary"
              class="w-full mt-2"
              :icon="Check"
              :loading="submitting"
              :disabled="!signatureDataUrl"
              @click="handleSubmit"
            >
              确认发起并生成二维码
            </el-button>
          </div>
        </aside>
      </div>
    </el-card>

    <el-dialog v-model="signatureDialogVisible" title="甲方本人手写签名" width="560px" destroy-on-close>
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
            :class="{ 'is-active': selectedSavedSealId === entry.item.id }"
            @click="selectSavedSeal(entry)"
          >
            <img :src="entry.previewUrl" :alt="entry.item.sealName" class="saved-seal-thumb">
            <span class="saved-seal-name">{{ entry.item.sealName }}</span>
          </button>
        </div>
        <div v-if="selectedSavedSealId && dialogSignatureDataUrl" class="saved-seal-tip">
          已选用已保存印章/签名；直接在下方手写板落笔可改为实时签名。
        </div>
      </div>
      <SignaturePad ref="signaturePadRef" :height="210" @change="handleDialogPadChange" />
      <template #footer>
        <el-button @click="signatureDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" @click="confirmSignature">
          确认嵌入签名框
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.header-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.steps-card {
  :deep(.el-card__body) {
    padding: 18px 24px;
  }
}

.step1-grid {
  display: grid;
  grid-template-columns: minmax(280px, 420px) minmax(0, 1fr);
  gap: 24px;

  @media (max-width: 960px) {
    grid-template-columns: 1fr;
  }
}

.section-heading {
  margin-bottom: 10px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--z-ink);
}

.source-toggle {
  margin-bottom: 12px;
}

.save-template-box {
  margin-top: 14px;
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
}

.template-picker-box {
  padding: 14px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
}

.selected-template-meta {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--z-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tpl-meta-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12.5px;
  color: var(--z-ink-muted);

  span:last-child {
    color: var(--z-ink);
  }
}

.upload-tip {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--z-ink-muted);
}

.selected-file-chip {
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 12.5px;

  .file-name {
    font-weight: 600;
    color: var(--z-ink);
    word-break: break-all;
  }

  .file-size {
    color: var(--z-ink-muted);
    flex-shrink: 0;
  }
}

.expire-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.expire-hint {
  font-size: 12px;
  color: var(--z-ink-muted);
  white-space: nowrap;
}

.wizard-footer {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--z-border);
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}

.editor-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 310px;
  gap: 16px;
  min-height: 600px;

  @media (max-width: 1024px) {
    grid-template-columns: 1fr;
    min-height: auto;
  }
}

.editor-doc-pane {
  min-width: 0;
  height: 100%;
}

.image-previewer {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--z-border);
  border-radius: 8px;
  overflow: hidden;
  background-color: var(--z-surface);
  height: 100%;
}

.image-toolbar {
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
  border-bottom: 1px solid var(--z-border);
  background-color: var(--z-muted);
}

.image-viewport {
  flex: 1;
  min-height: 460px;
  max-height: 680px;
  overflow: auto;
  padding: 18px;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  background-color: var(--z-canvas-bg);
}

.image-stage {
  position: relative;
  display: inline-block;
  line-height: 0;
  max-width: 100%;
}

.preview-img {
  display: block;
  max-width: 100%;
  height: auto;
  background-color: var(--z-paper-bg);
  border: 1px solid var(--z-paper-border);
  border-radius: 4px;
  box-shadow: 0 4px 16px rgba(15, 23, 42, 0.12);
}

.image-overlay-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.editor-side-pane {
  display: flex;
  flex-direction: column;
  padding: 14px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
}

.side-section-title {
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
}

.tool-buttons {
  display: flex;
  flex-direction: column;
  gap: 8px;

  .el-button {
    margin-left: 0;
  }
}

.party-tool-btn {
  &--a.is-selected {
    background-color: var(--z-party-a-soft);
    border-color: var(--z-party-a-border);
    color: var(--z-party-a);
    font-weight: 600;
  }

  &--b.is-selected {
    background-color: var(--z-party-b-soft);
    border-color: var(--z-party-b-border);
    color: var(--z-party-b);
    font-weight: 600;
  }
}

.party-tag-a {
  --el-tag-bg-color: var(--z-party-a-soft);
  --el-tag-border-color: var(--z-party-a-border);
  --el-tag-text-color: var(--z-party-a);
}

.party-tag-b {
  --el-tag-bg-color: var(--z-party-b-soft);
  --el-tag-border-color: var(--z-party-b-border);
  --el-tag-text-color: var(--z-party-b);
}

.side-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--z-ink-muted);
}

.required-badges {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}

.req-badge {
  flex: 1;
  text-align: center;
  padding: 4px 8px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-warn-border);
  background-color: var(--z-warn-bg);
  color: var(--z-warn-fg);
  font-size: 12px;
  font-weight: 600;

  &.is-ready {
    border-color: var(--z-success-border);
    background-color: var(--z-success-bg);
    color: var(--z-success-fg);
  }
}

.empty-fields {
  padding: 16px 10px;
  font-size: 12px;
  text-align: center;
  color: var(--z-ink-muted);
  border: 1px dashed var(--z-border);
  border-radius: var(--z-radius-sm);
}

.field-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.field-list-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 6px 8px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);

  &.is-active {
    border-color: var(--z-brand);
    background-color: var(--z-accent-soft);
  }
}

.field-list-item {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px;
  border: none;
  background: transparent;
  text-align: left;
  cursor: pointer;

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: 2px;
    border-radius: 4px;
  }
}

.field-item-label {
  font-size: 12px;
  color: var(--z-ink-secondary);
}

.summary-card {
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.summary-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--z-ink-muted);

  strong,
  span:last-child {
    color: var(--z-ink);
    text-align: right;
    word-break: break-word;
  }
}

.sig-thumb-box {
  margin-bottom: 10px;
  padding: 10px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-paper-border);
  background-color: var(--z-paper-bg);
  display: flex;
  align-items: center;
  justify-content: center;
}

.sig-thumb-img {
  max-width: 100%;
  max-height: 76px;
  object-fit: contain;
}

.preview-overlay-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.preview-sign-box {
  position: absolute;
  box-sizing: border-box;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 2px 4px;
  pointer-events: auto;
  line-height: 1.2;

  &.is-party-a {
    border: 1.5px dashed var(--z-party-a-border);
    background-color: var(--z-party-a-soft);
    color: var(--z-party-a);
    cursor: pointer;

    &:focus-visible {
      outline: 2px solid var(--z-brand);
      outline-offset: 2px;
    }
  }

  &.is-party-b {
    border: 1.5px dashed var(--z-party-b-border);
    background-color: var(--z-party-b-soft);
    color: var(--z-party-b);
    pointer-events: none;
  }

  &.is-signed {
    border-style: solid;
    border-width: 1px;
    border-color: var(--z-border-strong);
    background-color: var(--z-paper-bg);
  }
}

.preview-box-label {
  font-size: 11px;
  font-weight: 600;
  text-align: center;
}

.sig-img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
}

.side-actions {
  margin-top: auto;
  padding-top: 16px;
  border-top: 1px solid var(--z-border);

  .el-button {
    margin-left: 0;
  }
}

.success-card {
  max-width: 640px;
  margin: 12px auto 0;
}

.success-body {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 16px 8px;
}

.saved-seal-strip {
  margin-bottom: 12px;
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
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

.success-title {
  margin: 14px 0 6px;
  font-size: 20px;
  font-weight: 600;
  color: var(--z-ink);
}

.success-sub {
  margin: 0;
  font-size: 14px;
  color: var(--z-ink-secondary);
}

.success-expire {
  margin: 6px 0 18px;
  font-size: 12.5px;
  color: var(--z-ink-muted);
}

.success-qr-panel {
  width: 100%;
  max-width: 440px;
  padding: 18px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.qr-canvas {
  border: 1px solid var(--z-paper-border);
  border-radius: 8px;
  padding: 8px;
  background-color: var(--z-paper-bg);
}

.qr-url {
  width: 100%;
  padding: 8px 10px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  color: var(--z-ink-secondary);
  word-break: break-all;
}

.qr-btn-row,
.success-nav-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
}
</style>
