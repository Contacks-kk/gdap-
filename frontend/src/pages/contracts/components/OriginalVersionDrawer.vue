<script lang="ts" setup>
import type { ContractTemplateItem, SignFieldItem, TemplateVersionItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createTemplateVersionApi,
  downloadTemplateVersionApi,
  getTemplateDetailApi,
  getTemplateVersionsApi,
  publishTemplateVersionApi,
  uploadTemplateVersionApi
} from "@@/apis/templates"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Download, EditPen, Plus, Promotion, UploadFilled, View } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"

interface Props {
  modelValue: boolean
  templateId: number | null
}

const props = defineProps<Props>()

const emit = defineEmits<{
  (e: "update:modelValue", value: boolean): void
  (e: "open-editor", payload: { template: ContractTemplateItem; version: TemplateVersionItem; readonly: boolean }): void
  (e: "changed"): void
}>()

const userStore = useUserStore()

const visible = computed({
  get: () => props.modelValue,
  set: value => emit("update:modelValue", value)
})

const canDraft = computed(() => {
  return userStore.permissions.includes("template:draft") || userStore.permissions.includes("template:publish")
})

const canPublish = computed(() => {
  return userStore.permissions.includes("template:publish")
})

const detailLoading = ref(false)
const currentTemplate = ref<ContractTemplateItem | null>(null)
const versionList = ref<TemplateVersionItem[]>([])
const publishingId = ref<number | null>(null)

const revisionVisible = ref(false)
const revisionMode = ref<"FILE" | "HTML">("FILE")
const revisionSubmitting = ref(false)
const revisionFile = ref<File | null>(null)
const revisionForm = reactive({
  versionTag: "",
  changeSummary: "",
  contentHtml: "",
  variablesSchema: ""
})

/** 解析版本发布状态 */
function getVersionStatus(ver: TemplateVersionItem): string {
  return String(ver.publishStatus || ver.status || "")
}

/** 解析版本文件哈希 */
function getVersionHash(ver: TemplateVersionItem): string {
  return ver.templateFileHash || ver.templateHash || ver.fileHash || ""
}

/** 解析签名框 JSON 数组 */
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

/** 加载合同原件详情与全部修订版本 */
async function loadVersions() {
  if (!props.templateId) {
    return
  }

  detailLoading.value = true
  try {
    const [detailRes, verRes] = await Promise.all([
      getTemplateDetailApi(props.templateId).catch(() => null),
      getTemplateVersionsApi(props.templateId)
    ])
    if (detailRes?.data?.template) {
      currentTemplate.value = detailRes.data.template
    }
    versionList.value = Array.isArray(verRes.data) ? verRes.data : []
  } catch {
    versionList.value = []
  } finally {
    detailLoading.value = false
  }
}

/** 打开上传新修订版本弹窗 */
function openRevisionDialog() {
  if (!currentTemplate.value) {
    return
  }
  const latest = versionList.value[0]
  revisionMode.value = "FILE"
  revisionFile.value = null
  revisionForm.versionTag = ""
  revisionForm.changeSummary = ""
  revisionForm.contentHtml = latest?.contentHtml || currentTemplate.value.contentHtml || ""
  revisionForm.variablesSchema = latest?.variablesSchema || currentTemplate.value.variablesSchema || ""
  revisionVisible.value = true
}

/** 捕获选中的新版本文件 */
function handleSelectRevisionFile(uploadFile: UploadFile) {
  revisionFile.value = uploadFile.raw || null
}

/** 提交新建合同原件修订版本 */
async function handleCreateRevision() {
  if (!currentTemplate.value) {
    return
  }

  revisionSubmitting.value = true
  try {
    if (revisionMode.value === "FILE") {
      if (!revisionFile.value) {
        ElMessage.warning("请选择要上传的新版本合同原件文件")
        return
      }

      const formData = new FormData()
      if (revisionForm.changeSummary.trim()) {
        formData.append("changeSummary", revisionForm.changeSummary.trim())
      }
      formData.append("file", revisionFile.value)

      const res = await uploadTemplateVersionApi(currentTemplate.value.id, formData)
      ElMessage.success("新版本已上传，请框选签署区域")
      revisionVisible.value = false
      await loadVersions()
      emit("changed")

      if (res.data && currentTemplate.value) {
        emit("open-editor", {
          template: currentTemplate.value,
          version: res.data,
          readonly: false
        })
      }
      return
    }

    if (!revisionForm.contentHtml.trim()) {
      ElMessage.warning("请填写修订版本正文条款 HTML")
      return
    }

    await createTemplateVersionApi(currentTemplate.value.id, {
      versionTag: revisionForm.versionTag.trim() || undefined,
      changeSummary: revisionForm.changeSummary.trim() || undefined,
      contentHtml: revisionForm.contentHtml.trim(),
      variablesSchema: revisionForm.variablesSchema.trim() || undefined
    })
    ElMessage.success("草稿修订版本已创建")
    revisionVisible.value = false
    await loadVersions()
    emit("changed")
  } catch {
    // 拦截器已统一提示错误
  } finally {
    revisionSubmitting.value = false
  }
}

/** 打开签名框画框或只读预览窗口 */
function triggerOpenEditor(ver: TemplateVersionItem, readonly: boolean) {
  if (!currentTemplate.value) {
    return
  }
  emit("open-editor", {
    template: currentTemplate.value,
    version: ver,
    readonly
  })
}

/** 发布版本并提交链上哈希锚定 */
async function handlePublishVersion(ver: TemplateVersionItem) {
  if (!currentTemplate.value) {
    return
  }

  if (ver.sourceType === "FILE") {
    const fields = parseSignFieldsJson(ver.signFieldsJson)
    const hasEmpBox = fields.some(item => item.fieldType === "EMPLOYEE_SIGN")
    if (!hasEmpBox) {
      ElMessage.warning("该原件尚未框选「员工签名框」，已为您打开框选编辑器")
      triggerOpenEditor(ver, false)
      return
    }
  }

  try {
    await ElMessageBox.confirm(
      `确认发布版本 v${ver.versionNo} 并将其 SHA-256 原件哈希上链锚定？发布后文件与签名框位置将永久锁定不可篡改。`,
      "发布并上链锚定原件版本",
      {
        type: "info",
        confirmButtonText: "确认发布上链",
        cancelButtonText: "取消"
      }
    )
  } catch {
    return
  }

  publishingId.value = ver.id
  try {
    await publishTemplateVersionApi(currentTemplate.value.id, ver.id)
    ElMessage.success(`合同原件版本 v${ver.versionNo} 已发布并完成链上锚定`)
    await loadVersions()
    emit("changed")
  } catch {
    // 拦截器已统一提示错误
  } finally {
    publishingId.value = null
  }
}

/** 下载指定版本的合同原件文件 */
async function handleDownloadVersion(ver: TemplateVersionItem) {
  if (!currentTemplate.value) {
    return
  }
  try {
    const blob = await downloadTemplateVersionApi(currentTemplate.value.id, ver.id)
    const url = URL.createObjectURL(blob)
    const link = document.createElement("a")
    link.href = url
    link.download = ver.templateFileName || ver.fileName || `${currentTemplate.value.templateCode}_v${ver.versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "下载合同原件失败")
  }
}

defineExpose({
  refresh: loadVersions
})

const drawerSize = ref("min(820px, 100vw)")

/** 根据视口宽度同步抽屉响应式宽度 */
function syncDrawerSize() {
  if (typeof window === "undefined") {
    return
  }
  drawerSize.value = window.innerWidth <= 820 ? "100%" : "820px"
}

watch(
  () => [props.modelValue, props.templateId],
  ([isOpen]) => {
    if (isOpen && props.templateId) {
      syncDrawerSize()
      loadVersions()
    }
  }
)

onMounted(() => {
  syncDrawerSize()
  window.addEventListener("resize", syncDrawerSize)
})

onBeforeUnmount(() => {
  window.removeEventListener("resize", syncDrawerSize)
})
</script>

<template>
  <el-drawer v-model="visible" title="合同原件版本与画框管理" :size="drawerSize">
    <div v-loading="detailLoading">
      <template v-if="currentTemplate">
        <div class="drawer-head">
          <div>
            <div class="drawer-title">
              {{ currentTemplate.templateName }}
            </div>
            <div class="drawer-sub">
              编码：{{ currentTemplate.templateCode }} · 性质：{{ currentTemplate.category || "-" }}
            </div>
          </div>
          <el-button
            v-if="canDraft"
            type="primary"
            size="small"
            :icon="Plus"
            @click="openRevisionDialog"
          >
            上传新修订版本
          </el-button>
        </div>

        <el-table :data="versionList" stripe class="mt-3" empty-text="暂无版本记录">
          <el-table-column label="版本" width="56">
            <template #default="{ row }">
              v{{ row.versionNo }}
            </template>
          </el-table-column>
          <el-table-column label="来源" width="64">
            <template #default="{ row }">
              <el-tag size="small" effect="plain" :type="row.sourceType === 'FILE' ? 'success' : 'info'">
                {{ row.sourceType === "FILE" ? "文件" : "HTML" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" min-width="104">
            <template #default="{ row }">
              <StatusTag kind="templateVersion" :value="getVersionStatus(row as TemplateVersionItem)" />
            </template>
          </el-table-column>
          <el-table-column label="签名框" width="68">
            <template #default="{ row }">
              <span v-if="row.sourceType === 'FILE'">{{ parseSignFieldsJson(row.signFieldsJson).length }} 个</span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="原件哈希" min-width="124">
            <template #default="{ row }">
              <button
                v-if="getVersionHash(row as TemplateVersionItem)"
                type="button"
                class="hash-chip hash-copy-btn"
                title="点击复制完整原件哈希"
                @click="copyToClipboard(getVersionHash(row as TemplateVersionItem), '原件哈希')"
              >
                {{ formatShortHash(getVersionHash(row as TemplateVersionItem), 7, 5) }}
              </button>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="链上模式" width="98">
            <template #default="{ row }">
              <ChainModeBadge v-if="row.chainMode" :mode="row.chainMode" />
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="186" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="row.sourceType === 'FILE' && getVersionStatus(row as TemplateVersionItem) === 'DRAFT' && canDraft"
                link
                type="primary"
                :icon="EditPen"
                @click="triggerOpenEditor(row as TemplateVersionItem, false)"
              >
                画框定位
              </el-button>
              <el-button
                v-else-if="row.sourceType === 'FILE'"
                link
                type="info"
                :icon="View"
                @click="triggerOpenEditor(row as TemplateVersionItem, true)"
              >
                预览
              </el-button>
              <el-button
                v-if="getVersionStatus(row as TemplateVersionItem) === 'DRAFT' && canPublish"
                link
                type="success"
                :icon="Promotion"
                :loading="publishingId === row.id"
                @click="handlePublishVersion(row as TemplateVersionItem)"
              >
                发布上链
              </el-button>
              <el-button
                v-if="row.sourceType === 'FILE' || getVersionStatus(row as TemplateVersionItem) !== 'DRAFT'"
                link
                type="primary"
                :icon="Download"
                @click="handleDownloadVersion(row as TemplateVersionItem)"
              >
                下载
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </div>

    <el-dialog v-model="revisionVisible" title="上传合同原件新修订版本" width="600px" append-to-body destroy-on-close>
      <el-radio-group v-model="revisionMode" size="small" class="mb-4">
        <el-radio-button value="FILE">
          上传新版文件（推荐）
        </el-radio-button>
        <el-radio-button value="HTML">
          HTML 文本（兼容）
        </el-radio-button>
      </el-radio-group>

      <el-form label-width="105px">
        <el-form-item label="修订说明">
          <el-input v-model="revisionForm.changeSummary" placeholder="简要描述本次条款变更内容" />
        </el-form-item>

        <template v-if="revisionMode === 'FILE'">
          <el-form-item label="新版本文件" required>
            <el-upload
              drag
              :auto-upload="false"
              :limit="1"
              accept=".pdf,.png,.jpg,.jpeg,.docx,.doc,.rtf,.odt"
              :on-change="handleSelectRevisionFile"
              :on-remove="() => revisionFile = null"
              class="w-full"
            >
              <el-icon class="el-icon--upload">
                <UploadFilled />
              </el-icon>
              <div class="el-upload__text">
                拖拽新版本原件至此，或 <em>点击选取</em>
              </div>
            </el-upload>
          </el-form-item>
        </template>

        <template v-else>
          <el-form-item label="变量 Schema">
            <el-input v-model="revisionForm.variablesSchema" placeholder="变量列表或 JSON Schema（选填）" />
          </el-form-item>
          <el-form-item label="正文条款 HTML" required>
            <el-input v-model="revisionForm.contentHtml" type="textarea" :rows="7" placeholder="输入新版正文 HTML" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="revisionVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="revisionSubmitting" @click="handleCreateRevision">
          保存草稿版本
        </el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style lang="scss" scoped>
.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.drawer-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--z-ink);
}

.drawer-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.hash-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}
</style>
