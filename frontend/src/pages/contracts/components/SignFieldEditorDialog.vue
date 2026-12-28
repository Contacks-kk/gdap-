<script lang="ts" setup>
import type { ContractTemplateItem, SignFieldItem, TemplateVersionItem } from "@@/types/domain"
import {
  downloadTemplateVersionApi,
  getTemplateDetailApi,
  getTemplateVersionsApi,
  publishTemplateVersionApi,
  saveTemplateSignFieldsApi
} from "@@/apis/templates"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import PdfSignFieldOverlay from "@@/components/PdfSignFieldOverlay/index.vue"
import { Delete } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

interface Props {
  modelValue: boolean
  template: ContractTemplateItem | null
  version: TemplateVersionItem | null
  readonly?: boolean
}

const props = defineProps<Props>()

const emit = defineEmits<{
  (e: "update:modelValue", value: boolean): void
  (e: "saved", version: TemplateVersionItem): void
  (e: "published", version: TemplateVersionItem): void
}>()

const userStore = useUserStore()

const visible = computed({
  get: () => props.modelValue,
  set: value => emit("update:modelValue", value)
})

const canPublish = computed(() => {
  return userStore.permissions.includes("template:publish")
})

const loading = ref(false)
const saving = ref(false)
const publishing = ref(false)
const pdfBlob = ref<Blob | null>(null)
const pdfError = ref("")
const activeVersion = ref<TemplateVersionItem | null>(null)
const activeTemplate = ref<ContractTemplateItem | null>(null)
const fields = ref<SignFieldItem[]>([])
const drawTool = ref<"EMPLOYEE_SIGN" | "COMPANY_SEAL" | null>(null)
const selectedId = ref<string | null>(null)
const pdfRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)

const isReadonly = computed(() => {
  if (props.readonly) {
    return true
  }
  const status = String(activeVersion.value?.publishStatus || activeVersion.value?.status || "")
  return status !== "DRAFT"
})

const employeeSignFieldCount = computed(() => {
  return fields.value.filter(item => item.fieldType === "EMPLOYEE_SIGN").length
})

/** 解析版本内保存的签名框 JSON 字符串 */
function parseSignFieldsJson(raw?: string | null): SignFieldItem[] {
  if (!raw) {
    return []
  }
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

/** 加载原件版本元数据与 PDF 预览二进制流 */
async function loadEditorData() {
  if (!props.template && !props.version) {
    return
  }

  const tplId = props.template?.id || props.version?.templateId
  if (!tplId) {
    return
  }

  loading.value = true
  pdfError.value = ""
  pdfBlob.value = null
  try {
    let targetVersion = props.version
    if (!targetVersion) {
      const [detailRes, verRes] = await Promise.all([
        getTemplateDetailApi(tplId).catch(() => null),
        getTemplateVersionsApi(tplId)
      ])
      if (detailRes?.data?.template) {
        activeTemplate.value = detailRes.data.template
      }
      const list = Array.isArray(verRes.data) ? verRes.data : []
      targetVersion = list[0] || null
    } else {
      activeTemplate.value = props.template
    }

    if (!targetVersion) {
      pdfError.value = "未找到可预览的合同原件版本"
      return
    }

    activeVersion.value = targetVersion
    fields.value = parseSignFieldsJson(targetVersion.signFieldsJson)
    selectedId.value = null
    drawTool.value = isReadonly.value ? null : "EMPLOYEE_SIGN"

    const blob = await downloadTemplateVersionApi(tplId, targetVersion.id)
    pdfBlob.value = blob
  } catch (error) {
    pdfError.value = error instanceof Error ? error.message : "加载合同原件 PDF 预览失败"
  } finally {
    loading.value = false
  }
}

/** 完成单次矩形绘制后退出绘制态以方便拖动微调 */
function handleDrawComplete() {
  drawTool.value = null
}

/** 跳转到指定签名框所在页码并高亮 */
function focusField(field: SignFieldItem) {
  selectedId.value = field.fieldId
  pdfRef.value?.goToPage(field.page)
}

/** 移除指定签名或公章框 */
function removeField(fieldId: string) {
  fields.value = fields.value.filter(item => item.fieldId !== fieldId)
  if (selectedId.value === fieldId) {
    selectedId.value = null
  }
}

/** 保存草稿态版本的归一化签名框坐标 */
async function handleSaveFields(silentSuccess = false): Promise<boolean> {
  const tplId = activeTemplate.value?.id || props.template?.id || activeVersion.value?.templateId
  if (!tplId || !activeVersion.value) {
    return false
  }

  saving.value = true
  try {
    const res = await saveTemplateSignFieldsApi(tplId, activeVersion.value.id, fields.value)
    if (res.data) {
      activeVersion.value = res.data
      emit("saved", res.data)
    }
    if (!silentSuccess) {
      ElMessage.success("签署区域坐标已保存")
    }
    return true
  } catch {
    return false
  } finally {
    saving.value = false
  }
}

/** 保存签名框坐标并发布上链锚定 */
async function handleSaveAndPublish() {
  const tplId = activeTemplate.value?.id || props.template?.id || activeVersion.value?.templateId
  if (!tplId || !activeVersion.value) {
    return
  }
  if (employeeSignFieldCount.value === 0) {
    ElMessage.warning("发布前请至少框选 1 个「员工签名框」")
    return
  }

  const saved = await handleSaveFields(true)
  if (!saved) {
    return
  }

  publishing.value = true
  try {
    const res = await publishTemplateVersionApi(tplId, activeVersion.value.id)
    ElMessage.success(`合同原件版本 v${activeVersion.value.versionNo} 已发布并完成链上锚定`)
    visible.value = false
    if (res.data) {
      emit("published", res.data)
    }
  } catch {
    // 拦截器已统一提示错误
  } finally {
    publishing.value = false
  }
}

watch(
  () => [props.modelValue, props.version?.id, props.template?.id],
  ([isOpen]) => {
    if (isOpen) {
      loadEditorData()
    }
  }
)
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="`${isReadonly ? '预览' : '配置'}签署区域 · ${activeTemplate?.templateName || template?.templateName || ''} v${activeVersion?.versionNo ?? '-'}`"
    width="92%"
    top="3vh"
    destroy-on-close
  >
    <div class="editor-layout">
      <div class="editor-pdf-pane">
        <PdfPreviewer
          ref="pdfRef"
          :source="pdfBlob"
          :file-name="activeVersion?.sourceFileName || activeVersion?.templateFileName || '合同原件.pdf'"
          :loading="loading"
          :error-message="pdfError"
          @retry="loadEditorData"
        >
          <template #overlay="{ page }">
            <PdfSignFieldOverlay
              v-model:fields="fields"
              v-model:selected-field-id="selectedId"
              :current-page="page"
              :mode="isReadonly ? 'preview' : 'edit'"
              :draw-tool="isReadonly ? null : drawTool"
              @draw-complete="handleDrawComplete"
            />
          </template>
        </PdfPreviewer>
      </div>

      <aside class="editor-side-pane">
        <el-alert
          v-if="isReadonly"
          type="info"
          :closable="false"
          show-icon
          title="当前原件版本已发布上链并锁定，仅支持只读预览。"
        />
        <template v-else>
          <div class="side-section-title">
            1. 选择画框工具
          </div>
          <div class="tool-buttons">
            <el-button
              :type="drawTool === 'EMPLOYEE_SIGN' ? 'primary' : 'default'"
              @click="drawTool = drawTool === 'EMPLOYEE_SIGN' ? null : 'EMPLOYEE_SIGN'"
            >
              + 员工签名框（必选）
            </el-button>
            <el-button
              :type="drawTool === 'COMPANY_SEAL' ? 'danger' : 'default'"
              @click="drawTool = drawTool === 'COMPANY_SEAL' ? null : 'COMPANY_SEAL'"
            >
              + 企业公章框（可选）
            </el-button>
          </div>
          <p class="side-hint">
            {{
              drawTool
                ? `已激活「${drawTool === "COMPANY_SEAL" ? "企业公章框" : "员工签名框"}」：请在左侧 PDF 空白处拖动画出矩形区域（或轻点放置默认框）。`
                : "提示：可直接拖动已有框调整位置，拖拽右下角控制点调整大小。"
            }}
          </p>
        </template>

        <div class="side-section-title mt-4">
          2. 已划定区域（{{ fields.length }}）
        </div>
        <div v-if="fields.length === 0" class="empty-fields">
          暂未划定任何签名或公章区域
        </div>
        <div v-else class="field-list">
          <div
            v-for="item in fields"
            :key="item.fieldId"
            class="field-list-row"
            :class="{ 'is-active': selectedId === item.fieldId }"
          >
            <button
              type="button"
              class="field-list-item"
              @click="focusField(item)"
            >
              <el-tag
                size="small"
                :type="item.fieldType === 'COMPANY_SEAL' ? 'danger' : 'success'"
                effect="plain"
              >
                {{ item.fieldType === "COMPANY_SEAL" ? "公章" : "签名" }}
              </el-tag>
              <span class="field-item-label">{{ item.label }} · 第 {{ item.page }} 页</span>
            </button>
            <el-button
              v-if="!isReadonly"
              link
              type="danger"
              :icon="Delete"
              @click="removeField(item.fieldId)"
            />
          </div>
        </div>

        <div v-if="!isReadonly" class="editor-actions">
          <el-button :loading="saving" class="w-full" @click="handleSaveFields(false)">
            保存草稿坐标
          </el-button>
          <el-button
            v-if="canPublish"
            type="primary"
            class="w-full mt-2"
            :loading="publishing"
            :disabled="employeeSignFieldCount === 0"
            @click="handleSaveAndPublish"
          >
            保存并发布上链锚定
          </el-button>
        </div>
      </aside>
    </div>
  </el-dialog>
</template>

<style lang="scss" scoped>
.editor-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 16px;
  height: 76vh;

  @media (max-width: 960px) {
    grid-template-columns: 1fr;
    height: auto;
  }
}

.editor-pdf-pane {
  min-width: 0;
  height: 100%;
  min-height: 420px;
  overflow: hidden;

  @media (max-width: 960px) {
    height: 60vh;
    min-height: 420px;
  }
}

.editor-side-pane {
  display: flex;
  flex-direction: column;
  padding: 14px;
  border-radius: 8px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  overflow-y: auto;
}

.side-section-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
  margin-bottom: 8px;
}

.tool-buttons {
  display: flex;
  flex-direction: column;
  gap: 8px;

  .el-button {
    margin-left: 0;
  }
}

.side-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--z-ink-muted);
}

.empty-fields {
  padding: 16px 10px;
  font-size: 12px;
  text-align: center;
  color: var(--z-ink-muted);
  border: 1px dashed var(--z-border);
  border-radius: 6px;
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
  transition: border-color 0.15s ease, background-color 0.15s ease;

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
  gap: 6px;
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
  color: var(--z-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.editor-actions {
  margin-top: auto;
  padding-top: 16px;
  border-top: 1px solid var(--z-border);

  .el-button {
    margin-left: 0;
  }
}
</style>
