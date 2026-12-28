<script lang="ts" setup>
import type {
  PersonalContractType,
  PersonalSignFieldType,
  PersonalTemplateItem
} from "@@/apis/personal"
import type { SignFieldItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createPersonalTemplateApi,
  fetchPersonalTemplatePdfBlobApi,
  PERSONAL_CONTRACT_TYPE_OPTIONS,
  updatePersonalTemplateApi
} from "@@/apis/personal"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import PdfSignFieldOverlay from "@@/components/PdfSignFieldOverlay/index.vue"
import {
  ArrowRight,
  Check,
  Delete,
  UploadFilled
} from "@element-plus/icons-vue"

const ALLOWED_EXTENSIONS = [".pdf", ".png", ".jpg", ".jpeg"]
const MAX_FILE_SIZE_BYTES = 20 * 1024 * 1024

interface Props {
  modelValue: boolean
  template?: PersonalTemplateItem | null
}

const props = withDefaults(defineProps<Props>(), {
  template: null
})

const emit = defineEmits<{
  "update:modelValue": [value: boolean]
  "saved": [item: PersonalTemplateItem | undefined]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit("update:modelValue", value)
})

const isEditMode = computed(() => Boolean(props.template?.id))

const step = ref<0 | 1>(0)
const submitting = ref(false)
const previewLoading = ref(false)
const previewError = ref("")

const form = reactive<{
  templateName: string
  category: PersonalContractType
}>({
  templateName: "",
  category: "RENTAL"
})

const uploadFileList = ref<UploadFile[]>([])
const previewSource = ref<Blob | File | null>(null)
const previewFileName = ref("模板原件.pdf")
const imagePreviewUrl = ref("")
const isPdfPreview = ref(true)

const fields = ref<SignFieldItem[]>([])
const drawTool = ref<PersonalSignFieldType | null>("PARTY_A_SIGN")
const selectedFieldId = ref<string | null>(null)
const pdfPreviewRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)

let previewFetchSeq = 0

const partyAFields = computed(() => {
  return fields.value.filter(item => item.fieldType === "PARTY_A_SIGN")
})

const partyBFields = computed(() => {
  return fields.value.filter(item => item.fieldType === "PARTY_B_SIGN")
})

const hasBothRequiredFields = computed(() => {
  return partyAFields.value.length > 0 && partyBFields.value.length > 0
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

/** 释放本地图片预览 URL */
function revokeImagePreviewUrl() {
  if (imagePreviewUrl.value) {
    URL.revokeObjectURL(imagePreviewUrl.value)
    imagePreviewUrl.value = ""
  }
}

/** 重置弹窗表单、文件与预览状态 */
function resetState() {
  previewFetchSeq += 1
  revokeImagePreviewUrl()
  step.value = 0
  submitting.value = false
  previewLoading.value = false
  previewError.value = ""
  form.templateName = ""
  form.category = "RENTAL"
  uploadFileList.value = []
  previewSource.value = null
  previewFileName.value = "模板原件.pdf"
  isPdfPreview.value = true
  fields.value = []
  drawTool.value = "PARTY_A_SIGN"
  selectedFieldId.value = null
}

/** 加载编辑模式下的已有模板原件文件流 */
async function loadEditTemplateFile(template: PersonalTemplateItem) {
  const currentSeq = ++previewFetchSeq
  previewLoading.value = true
  previewError.value = ""
  revokeImagePreviewUrl()
  previewSource.value = null
  try {
    const blob = await fetchPersonalTemplatePdfBlobApi(template.id)
    if (currentSeq !== previewFetchSeq) {
      return
    }

    const fileName = template.sourceFileName || `${template.templateName || "模板原件"}.pdf`
    previewFileName.value = fileName
    if (blob.type.startsWith("image/")) {
      isPdfPreview.value = false
      imagePreviewUrl.value = URL.createObjectURL(blob)
      previewSource.value = blob
    } else {
      isPdfPreview.value = true
      previewSource.value = blob
    }
  } catch (error) {
    if (currentSeq !== previewFetchSeq) {
      return
    }
    previewError.value = error instanceof Error ? error.message : "加载模板原件文件失败"
  } finally {
    if (currentSeq === previewFetchSeq) {
      previewLoading.value = false
    }
  }
}

/** 同步弹窗打开时的初始数据 */
function initializeDialog() {
  resetState()
  if (!props.template) {
    return
  }

  const matchedCategory = PERSONAL_CONTRACT_TYPE_OPTIONS.find(
    opt => opt.value === props.template?.category
  )
  form.templateName = props.template.templateName || ""
  form.category = matchedCategory ? matchedCategory.value : "OTHER"
  previewFileName.value = props.template.sourceFileName || `${props.template.templateName || "模板原件"}.pdf`
  fields.value = parseSignFieldsJson(props.template.signFieldsJson)
  if (hasBothRequiredFields.value) {
    drawTool.value = null
  } else {
    drawTool.value = partyAFields.value.length === 0 ? "PARTY_A_SIGN" : "PARTY_B_SIGN"
  }

  // 编辑模式预拉取后端原件文件流供第 2 步调整签名框
  loadEditTemplateFile(props.template)
}

/** 校验并接收新建模式下上传的原件文件 */
function handleFileChange(uploadFile: UploadFile) {
  const raw = uploadFile.raw
  if (!raw) {
    return
  }

  const lowerName = raw.name.toLowerCase()
  const isAllowedExt = ALLOWED_EXTENSIONS.some(ext => lowerName.endsWith(ext))
  if (!isAllowedExt) {
    ElMessage.warning("仅支持上传 PDF、PNG、JPG、JPEG 格式的原件文件")
    uploadFileList.value = []
    return
  }

  if (raw.size > MAX_FILE_SIZE_BYTES) {
    ElMessage.warning("原件文件大小不能超过 20MB")
    uploadFileList.value = []
    return
  }

  revokeImagePreviewUrl()
  uploadFileList.value = [uploadFile]
  previewSource.value = raw
  previewFileName.value = raw.name
  fields.value = []
  selectedFieldId.value = null
  drawTool.value = "PARTY_A_SIGN"

  if (!raw.type.includes("pdf") && !lowerName.endsWith(".pdf")) {
    isPdfPreview.value = false
    imagePreviewUrl.value = URL.createObjectURL(raw)
  } else {
    isPdfPreview.value = true
  }

  if (!form.templateName.trim()) {
    form.templateName = raw.name.replace(/\.[^.]+$/, "")
  }
}

/** 移除新建模式下已选的原件文件 */
function handleFileRemove() {
  revokeImagePreviewUrl()
  uploadFileList.value = []
  previewSource.value = null
  previewFileName.value = "模板原件.pdf"
  isPdfPreview.value = true
  fields.value = []
  selectedFieldId.value = null
}

/** 校验第 1 步信息并进入签名框画定步骤 */
function goToStep2() {
  if (!form.templateName.trim()) {
    ElMessage.warning("请填写模板名称")
    return
  }
  if (!isEditMode.value && !previewSource.value) {
    ElMessage.warning("请先上传 PDF / PNG / JPG 格式的模板原件文件")
    return
  }
  step.value = 1
  if (!hasBothRequiredFields.value) {
    drawTool.value = partyAFields.value.length === 0 ? "PARTY_A_SIGN" : "PARTY_B_SIGN"
  }
}

/** 完成单次画框后自动切换至下一个必画角色或退出绘制态 */
function handleDrawComplete() {
  if (drawTool.value === "PARTY_A_SIGN" && partyBFields.value.length === 0) {
    drawTool.value = "PARTY_B_SIGN"
    return
  }
  drawTool.value = null
}

/** 定位并高亮指定签名框 */
function focusField(field: SignFieldItem) {
  selectedFieldId.value = field.fieldId
  if (isPdfPreview.value) {
    pdfPreviewRef.value?.goToPage(field.page)
  }
}

/** 删除指定签名框 */
function removeField(fieldId: string) {
  fields.value = fields.value.filter(item => item.fieldId !== fieldId)
  if (selectedFieldId.value === fieldId) {
    selectedFieldId.value = null
  }
}

/** 格式化签名框类型标签文本 */
function formatFieldTypeLabel(fieldType: SignFieldItem["fieldType"]): string {
  if (fieldType === "PARTY_A_SIGN") {
    return "甲方签名"
  }
  return "乙方签名"
}

/** 提交新建或编辑个人常用模板请求 */
async function handleSubmit() {
  if (!form.templateName.trim()) {
    ElMessage.warning("请填写模板名称")
    return
  }
  if (!hasBothRequiredFields.value) {
    ElMessage.warning("请至少分别框选 1 个「甲方签名框」和 1 个「乙方签名框」")
    return
  }

  submitting.value = true
  try {
    const signFieldsJson = JSON.stringify(fields.value)

    if (isEditMode.value && props.template) {
      const res = await updatePersonalTemplateApi(props.template.id, {
        templateName: form.templateName.trim(),
        category: form.category,
        signFieldsJson
      })
      ElMessage.success("模板已更新")
      visible.value = false
      emit("saved", res.data)
      return
    }

    if (!(previewSource.value instanceof File)) {
      ElMessage.warning("缺少模板原件文件，请返回上一步重新上传")
      return
    }

    // 新建模式以 multipart 上传原件与归一化签名框定义
    const formData = new FormData()
    formData.append("file", previewSource.value)
    formData.append("templateName", form.templateName.trim())
    formData.append("category", form.category)
    formData.append("signFieldsJson", signFieldsJson)

    const res = await createPersonalTemplateApi(formData)
    ElMessage.success("个人常用模板已创建")
    visible.value = false
    emit("saved", res.data)
  } catch {
    // 拦截器已统一提示
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (opened) => {
    if (opened) {
      initializeDialog()
    } else {
      resetState()
    }
  }
)

onBeforeUnmount(() => {
  revokeImagePreviewUrl()
})
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="isEditMode ? '编辑个人模板' : '新增个人模板'"
    :width="step === 0 ? '580px' : 'min(1120px, 95vw)'"
    top="4vh"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-steps :active="step" finish-status="success" align-center class="dialog-steps">
      <el-step title="基本信息与原件" />
      <el-step :title="isEditMode ? '调整签名框' : '框选签署位置'" />
    </el-steps>

    <div v-if="step === 0" class="step-body">
      <el-form label-position="top">
        <el-form-item label="模板名称" required>
          <el-input
            v-model="form.templateName"
            maxlength="100"
            show-word-limit
            placeholder="例如：标准房屋租赁协议模板"
          />
        </el-form-item>

        <el-form-item label="模板类别" required>
          <el-select v-model="form.category" class="w-full">
            <el-option
              v-for="opt in PERSONAL_CONTRACT_TYPE_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item v-if="!isEditMode" label="模板原件文件" required>
          <el-upload
            drag
            :auto-upload="false"
            :limit="1"
            :file-list="uploadFileList"
            accept=".pdf,.png,.jpg,.jpeg"
            :on-change="handleFileChange"
            :on-remove="handleFileRemove"
            class="w-full"
          >
            <el-icon class="el-icon--upload">
              <UploadFilled />
            </el-icon>
            <div class="el-upload__text">
              拖拽原件文件至此，或 <em>点击上传</em>
            </div>
            <template #tip>
              <div class="upload-tip">
                支持 PDF、PNG、JPG、JPEG 格式，单文件最大 20MB。
              </div>
            </template>
          </el-upload>
        </el-form-item>

        <template v-else>
          <el-alert
            type="info"
            show-icon
            :closable="false"
            title="如需更换原件文件，请新建模板"
            class="mb-3"
          />
          <div class="edit-file-meta">
            <span class="meta-label">当前原件：</span>
            <span class="meta-value">{{ previewFileName }}</span>
            <span class="meta-count">· 已配置 {{ fields.length }} 个签名框</span>
          </div>
        </template>
      </el-form>
    </div>

    <div v-else v-loading="previewLoading" class="editor-layout">
      <div class="editor-doc-pane">
        <el-alert
          v-if="previewError"
          type="warning"
          show-icon
          :closable="false"
          :title="`原件预览加载失败：${previewError}`"
          class="mb-3"
        >
          <template #default>
            <el-button
              v-if="props.template"
              link
              type="primary"
              @click="loadEditTemplateFile(props.template)"
            >
              重新加载
            </el-button>
          </template>
        </el-alert>

        <PdfPreviewer
          v-if="isPdfPreview"
          ref="pdfPreviewRef"
          :source="previewSource"
          :file-name="previewFileName"
          :loading="previewLoading"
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
            <span>{{ previewFileName }}（单页图片预览）</span>
          </div>
          <div class="image-viewport">
            <div class="image-stage">
              <img :src="imagePreviewUrl" alt="模板原件预览" class="preview-img">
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
      </aside>
    </div>

    <template #footer>
      <template v-if="step === 0">
        <el-button @click="visible = false">
          取消
        </el-button>
        <el-button
          v-if="isEditMode && hasBothRequiredFields"
          :loading="submitting"
          @click="handleSubmit"
        >
          保存修改
        </el-button>
        <el-button type="primary" :icon="ArrowRight" @click="goToStep2">
          {{ isEditMode ? "下一步：调整签署位置" : "下一步：框选签署位置" }}
        </el-button>
      </template>
      <template v-else>
        <el-button @click="step = 0">
          上一步
        </el-button>
        <el-button
          type="primary"
          :icon="Check"
          :loading="submitting"
          :disabled="!hasBothRequiredFields || previewLoading"
          @click="handleSubmit"
        >
          {{ isEditMode ? "保存模板修改" : "保存模板" }}
        </el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style lang="scss" scoped>
.dialog-steps {
  margin-bottom: 18px;
}

.step-body {
  padding: 0 4px;
}

.upload-tip {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--z-ink-muted);
}

.edit-file-meta {
  padding: 10px 12px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
  font-size: 12.5px;
  color: var(--z-ink-secondary);
}

.meta-label {
  color: var(--z-ink-muted);
}

.meta-value {
  font-weight: 600;
  color: var(--z-ink);
  word-break: break-all;
}

.meta-count {
  margin-left: 4px;
  color: var(--z-ink-muted);
}

.editor-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 290px;
  gap: 16px;
  min-height: 520px;

  @media (max-width: 960px) {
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
  min-height: 420px;
  max-height: 600px;
  overflow: auto;
  padding: 16px;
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
  max-height: 300px;
  overflow-y: auto;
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
</style>
