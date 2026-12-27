<script lang="ts" setup>
import type { CreateTemplatePayload, CreateTemplateVersionPayload } from "@@/apis/templates"
import type { ContractTemplateItem, SignFieldItem, TemplateVersionItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createTemplateApi,
  createTemplateVersionApi,
  downloadTemplateVersionApi,
  getTemplateDetailApi,
  getTemplateListApi,
  getTemplateVersionsApi,
  publishTemplateVersionApi,
  saveTemplateSignFieldsApi,
  uploadTemplateApi,
  uploadTemplateVersionApi
} from "@@/apis/templates"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import PdfSignFieldOverlay from "@@/components/PdfSignFieldOverlay/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Delete, Download, EditPen, Plus, Promotion, Refresh, UploadFilled, View } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"

const loading = ref(false)
const loadError = ref("")
const keyword = ref("")
const statusFilter = ref<number | undefined>(undefined)
const templates = ref<ContractTemplateItem[]>([])

const dialogVisible = ref(false)
const createMode = ref<"FILE" | "HTML">("FILE")
const submitting = ref(false)
const selectedFile = ref<File | null>(null)
const form = reactive<CreateTemplatePayload & { changeSummary: string }>({
  templateCode: "",
  templateName: "",
  category: "FIXED_TERM",
  contentHtml: "",
  variablesSchema: "",
  changeSummary: ""
})

const drawerVisible = ref(false)
const detailLoading = ref(false)
const currentTemplate = ref<ContractTemplateItem | null>(null)
const versionList = ref<TemplateVersionItem[]>([])
const publishingId = ref<number | null>(null)

const revisionVisible = ref(false)
const revisionMode = ref<"FILE" | "HTML">("FILE")
const revisionSubmitting = ref(false)
const revisionFile = ref<File | null>(null)
const revisionForm = reactive<CreateTemplateVersionPayload>({
  versionTag: "",
  changeSummary: "",
  contentHtml: "",
  variablesSchema: ""
})

// 签名区域可视化画框编辑器状态
const fieldEditorVisible = ref(false)
const fieldEditorLoading = ref(false)
const fieldEditorSaving = ref(false)
const fieldEditorPublishing = ref(false)
const fieldEditorPdfBlob = ref<Blob | null>(null)
const fieldEditorPdfError = ref("")
const fieldEditorVersion = ref<TemplateVersionItem | null>(null)
const fieldEditorReadonly = ref(false)
const fieldEditorFields = ref<SignFieldItem[]>([])
const fieldEditorDrawTool = ref<"EMPLOYEE_SIGN" | "COMPANY_SEAL" | null>(null)
const fieldEditorSelectedId = ref<string | null>(null)
const editorPdfRef = ref<InstanceType<typeof PdfPreviewer> | null>(null)

const filteredTemplates = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return templates.value.filter((item) => {
    if (statusFilter.value !== undefined && Number(item.status) !== statusFilter.value) {
      return false
    }
    if (!term) {
      return true
    }
    return item.templateCode.toLowerCase().includes(term)
      || item.templateName.toLowerCase().includes(term)
      || (item.category || "").toLowerCase().includes(term)
  })
})

const employeeSignFieldCount = computed(() => {
  return fieldEditorFields.value.filter(f => f.fieldType === "EMPLOYEE_SIGN").length
})

/** 解析模板版本发布状态（兼容 publishStatus 与历史 status 字段） */
function getVersionStatus(ver: TemplateVersionItem) {
  return String(ver.publishStatus || ver.status || "")
}

/** 解析模板版本链上哈希（兼容 templateFileHash 与历史字段） */
function getVersionHash(ver: TemplateVersionItem) {
  return ver.templateFileHash || ver.templateHash || ver.fileHash || ""
}

/** 解析模板版本内存储的签名框 JSON 数组 */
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

/** 统计指定版本已配置的签名框数量 */
function countSignFields(ver: TemplateVersionItem) {
  return parseSignFieldsJson(ver.signFieldsJson).length
}

/** 加载当前组织合同模板列表 */
async function loadTemplates() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getTemplateListApi()
    templates.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    templates.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同模板列表失败"
  } finally {
    loading.value = false
  }
}

/** 打开新建合同模板弹窗（默认文件上传模式） */
function openDialog() {
  createMode.value = "FILE"
  selectedFile.value = null
  form.templateCode = ""
  form.templateName = ""
  form.category = "FIXED_TERM"
  form.contentHtml = ""
  form.variablesSchema = ""
  form.changeSummary = ""
  dialogVisible.value = true
}

/** 捕获新建模板弹窗中选择的文件 */
function handleSelectCreateFile(uploadFile: UploadFile) {
  selectedFile.value = uploadFile.raw || null
  if (selectedFile.value && !form.templateName.trim()) {
    form.templateName = selectedFile.value.name.replace(/\.[^.]+$/, "")
  }
}

/** 捕获上传新版本弹窗中选择的文件 */
function handleSelectRevisionFile(uploadFile: UploadFile) {
  revisionFile.value = uploadFile.raw || null
}

/** 提交新建合同模板（FILE 上传模式或兼容 HTML 模式） */
async function handleSubmit() {
  if (!form.templateCode.trim() || !form.templateName.trim()) {
    ElMessage.warning("请填写模板编码和模板名称")
    return
  }

  submitting.value = true
  try {
    if (createMode.value === "FILE") {
      if (!selectedFile.value) {
        ElMessage.warning("请上传合同模板文件（PDF / 图片 / Word）")
        return
      }
      const formData = new FormData()
      formData.append("templateCode", form.templateCode.trim())
      formData.append("templateName", form.templateName.trim())
      if (form.category) {
        formData.append("category", form.category)
      }
      if (form.changeSummary.trim()) {
        formData.append("changeSummary", form.changeSummary.trim())
      }
      formData.append("file", selectedFile.value)

      const res = await uploadTemplateApi(formData)
      ElMessage.success("模板文件已上传，请继续在原文件上框选员工签名区域")
      dialogVisible.value = false
      await loadTemplates()

      // 上传完成后直接进入可视化签名框编辑器
      const createdTpl = res.data?.template
      const createdVer = res.data?.latestVersion
      if (createdTpl && createdVer) {
        currentTemplate.value = createdTpl
        await openFieldEditor(createdVer, false)
      }
      return
    }

    if (!form.contentHtml.trim()) {
      ElMessage.warning("请填写正文条款 HTML 内容")
      return
    }
    await createTemplateApi({
      templateCode: form.templateCode.trim(),
      templateName: form.templateName.trim(),
      category: form.category || undefined,
      contentHtml: form.contentHtml.trim(),
      variablesSchema: form.variablesSchema?.trim() || undefined
    })
    ElMessage.success("HTML 合同模板已创建")
    dialogVisible.value = false
    loadTemplates()
  } catch {
    // 拦截器已统一提示
  } finally {
    submitting.value = false
  }
}

/** 打开模板详情与版本历史抽屉 */
async function openDetail(row: ContractTemplateItem) {
  currentTemplate.value = row
  drawerVisible.value = true
  await loadTemplateVersions(row.id)
}

/** 拉取指定模板的详情与版本历史清单 */
async function loadTemplateVersions(templateId: number) {
  detailLoading.value = true
  try {
    const [detailRes, verRes] = await Promise.all([
      getTemplateDetailApi(templateId).catch(() => null),
      getTemplateVersionsApi(templateId)
    ])

    // 后端 /templates/{id} 返回 { template, latestVersion, versions } 聚合结构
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

/** 打开创建新草稿修订版本弹窗 */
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

/** 提交新建模板草稿修订版本 */
async function handleCreateRevision() {
  if (!currentTemplate.value) {
    return
  }

  revisionSubmitting.value = true
  try {
    if (revisionMode.value === "FILE") {
      if (!revisionFile.value) {
        ElMessage.warning("请选择要上传的新版本合同文件")
        return
      }
      const formData = new FormData()
      if (revisionForm.changeSummary?.trim()) {
        formData.append("changeSummary", revisionForm.changeSummary.trim())
      }
      formData.append("file", revisionFile.value)

      const res = await uploadTemplateVersionApi(currentTemplate.value.id, formData)
      ElMessage.success("新版本文件已上传，请框选签名区域")
      revisionVisible.value = false
      await loadTemplateVersions(currentTemplate.value.id)
      loadTemplates()

      if (res.data) {
        await openFieldEditor(res.data, false)
      }
      return
    }

    if (!revisionForm.contentHtml.trim()) {
      ElMessage.warning("请填写修订版本正文条款 HTML")
      return
    }
    await createTemplateVersionApi(currentTemplate.value.id, {
      versionTag: revisionForm.versionTag?.trim() || undefined,
      changeSummary: revisionForm.changeSummary?.trim() || undefined,
      contentHtml: revisionForm.contentHtml.trim(),
      variablesSchema: revisionForm.variablesSchema?.trim() || undefined
    })
    ElMessage.success("草稿修订版本已创建")
    revisionVisible.value = false
    await loadTemplateVersions(currentTemplate.value.id)
    loadTemplates()
  } catch {
    // 拦截器已统一提示
  } finally {
    revisionSubmitting.value = false
  }
}

/** 打开 PDF 可视化签名框编辑器（已发布版本自动切为只读） */
async function openFieldEditor(ver: TemplateVersionItem, readonly?: boolean) {
  if (!currentTemplate.value) {
    return
  }

  fieldEditorVersion.value = ver
  fieldEditorReadonly.value = Boolean(readonly || getVersionStatus(ver) !== "DRAFT")
  fieldEditorFields.value = parseSignFieldsJson(ver.signFieldsJson)
  fieldEditorSelectedId.value = null
  fieldEditorDrawTool.value = fieldEditorReadonly.value ? null : "EMPLOYEE_SIGN"
  fieldEditorPdfBlob.value = null
  fieldEditorPdfError.value = ""
  fieldEditorVisible.value = true

  fieldEditorLoading.value = true
  try {
    const blob = await downloadTemplateVersionApi(currentTemplate.value.id, ver.id)
    fieldEditorPdfBlob.value = blob
  } catch (error) {
    fieldEditorPdfError.value = error instanceof Error ? error.message : "加载模板 PDF 预览流失败"
  } finally {
    fieldEditorLoading.value = false
  }
}

/** 在画框完成后自动结束绘制态，方便立即微调位置与大小 */
function handleDrawComplete() {
  fieldEditorDrawTool.value = null
}

/** 点击侧边列表项时跳转至该框所在页并高亮选中 */
function focusSignField(field: SignFieldItem) {
  fieldEditorSelectedId.value = field.fieldId
  editorPdfRef.value?.goToPage(field.page)
}

/** 从右侧清单删除指定签名框 */
function removeSignField(fieldId: string) {
  fieldEditorFields.value = fieldEditorFields.value.filter(f => f.fieldId !== fieldId)
  if (fieldEditorSelectedId.value === fieldId) {
    fieldEditorSelectedId.value = null
  }
}

/** 保存当前草稿版本的签名框坐标到后端 */
async function handleSaveSignFields(silentSuccess = false): Promise<boolean> {
  if (!currentTemplate.value || !fieldEditorVersion.value) {
    return false
  }

  fieldEditorSaving.value = true
  try {
    const res = await saveTemplateSignFieldsApi(
      currentTemplate.value.id,
      fieldEditorVersion.value.id,
      fieldEditorFields.value
    )
    if (res.data) {
      fieldEditorVersion.value = res.data
    }
    if (!silentSuccess) {
      ElMessage.success("签名区域坐标已保存")
    }
    await loadTemplateVersions(currentTemplate.value.id)
    return true
  } catch {
    return false
  } finally {
    fieldEditorSaving.value = false
  }
}

/** 在编辑器内保存签名框并直接发布上链 */
async function handleSaveAndPublishFromEditor() {
  if (!currentTemplate.value || !fieldEditorVersion.value) {
    return
  }
  if (employeeSignFieldCount.value === 0) {
    ElMessage.warning("发布前请至少在 PDF 原文上框选 1 个「员工手写签名」区域")
    return
  }

  const saved = await handleSaveSignFields(true)
  if (!saved) {
    return
  }

  fieldEditorPublishing.value = true
  try {
    await publishTemplateVersionApi(currentTemplate.value.id, fieldEditorVersion.value.id)
    ElMessage.success(`模板版本 v${fieldEditorVersion.value.versionNo} 已发布并完成链上锚定`)
    fieldEditorVisible.value = false
    await loadTemplateVersions(currentTemplate.value.id)
    loadTemplates()
  } catch {
    // 拦截器已统一提示
  } finally {
    fieldEditorPublishing.value = false
  }
}

/** 发布模板版本并提交区块链哈希锚定 */
async function handlePublishVersion(ver: TemplateVersionItem) {
  if (!currentTemplate.value) {
    return
  }

  if (ver.sourceType === "FILE") {
    const fields = parseSignFieldsJson(ver.signFieldsJson)
    const hasEmpBox = fields.some(f => f.fieldType === "EMPLOYEE_SIGN")
    if (!hasEmpBox) {
      ElMessage.warning("该模板尚未框选「员工手写签名」区域，已为您打开框选编辑器")
      await openFieldEditor(ver, false)
      return
    }
  }

  try {
    await ElMessageBox.confirm(
      `确认发布版本 v${ver.versionNo} 并将其 SHA-256 模板哈希上链锚定？发布后文件与签名框位置将永久锁定不可篡改。`,
      "发布并上链锚定模板版本",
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
    ElMessage.success(`模板版本 v${ver.versionNo} 已发布并完成链上锚定`)
    await loadTemplateVersions(currentTemplate.value.id)
    loadTemplates()
  } catch {
    // 拦截器已统一提示
  } finally {
    publishingId.value = null
  }
}

/** 下载指定模板版本归档文件 */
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
    ElMessage.error(error instanceof Error ? error.message : "下载模板版本失败")
  }
}

onMounted(() => {
  loadTemplates()
})
</script>

<template>
  <div class="app-container">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="keyword"
            placeholder="筛选模板编码 / 名称 / 类别"
            clearable
            style="width: 260px"
          />
          <el-select v-model="statusFilter" placeholder="启用状态" clearable style="width: 140px">
            <el-option label="已启用" :value="1" />
            <el-option label="已停用" :value="0" />
          </el-select>
          <el-button :icon="Refresh" :loading="loading" @click="loadTemplates">
            刷新
          </el-button>
        </div>
        <el-button
          v-permission="['template:draft', 'template:publish']"
          type="primary"
          :icon="Plus"
          @click="openDialog"
        >
          上传新合同模板
        </el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mb-3"
        :title="`暂未拉取到模板数据：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredTemplates" stripe empty-text="暂无合同模板数据">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="templateCode" label="模板编码" width="160" />
        <el-table-column prop="templateName" label="模板名称" min-width="200" />
        <el-table-column prop="category" label="合同类型" width="145" />
        <el-table-column label="当前/已发布版本" width="135">
          <template #default="{ row }">
            <span>v{{ row.latestVersionNo ?? row.versionNo ?? 1 }}</span>
            <el-tag v-if="row.latestPublishedVersionNo" type="success" size="small" class="ml-1">
              发 v{{ row.latestPublishedVersionNo }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="Number(row.status) === 0 ? 'info' : 'success'" size="small">
              {{ Number(row.status) === 0 ? "已停用" : "已启用" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="170" />
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as ContractTemplateItem)">
              版本与签名框
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="新建合同模板" width="640px">
      <el-radio-group v-model="createMode" size="small" class="mb-4">
        <el-radio-button value="FILE">
          上传合同文件（推荐）
        </el-radio-button>
        <el-radio-button value="HTML">
          HTML 文本模式（兼容）
        </el-radio-button>
      </el-radio-group>

      <el-form label-width="105px">
        <el-form-item label="模板编码" required>
          <el-input v-model="form.templateCode" placeholder="如 TPL-LABOR-STD-01" />
        </el-form-item>
        <el-form-item label="模板名称" required>
          <el-input v-model="form.templateName" placeholder="例如：标准全日制固定期限劳动合同" />
        </el-form-item>
        <el-form-item label="合同类型">
          <el-select v-model="form.category" class="w-full">
            <el-option label="固定期限劳动合同 (FIXED_TERM)" value="FIXED_TERM" />
            <el-option label="无固定期限劳动合同 (OPEN_ENDED)" value="OPEN_ENDED" />
            <el-option label="实习协议 (INTERNSHIP)" value="INTERNSHIP" />
            <el-option label="保密与竞业协议 (NDA)" value="NDA" />
          </el-select>
        </el-form-item>

        <template v-if="createMode === 'FILE'">
          <el-form-item label="模板文件" required>
            <el-upload
              drag
              :auto-upload="false"
              :limit="1"
              accept=".pdf,.png,.jpg,.jpeg,.docx,.doc,.rtf,.odt"
              :on-change="handleSelectCreateFile"
              :on-remove="() => selectedFile = null"
              class="w-full"
            >
              <el-icon class="el-icon--upload">
                <UploadFilled />
              </el-icon>
              <div class="el-upload__text">
                拖拽合同文件至此，或 <em>点击选取文件</em>
              </div>
              <template #tip>
                <div class="upload-tip">
                  支持 PDF / PNG / JPG / JPEG（免中间件直接本地存储并生成 PDF）；Word（.docx/.doc）依赖服务端安装 LibreOffice 无头转换，单文件最大 20MB。
                </div>
              </template>
            </el-upload>
          </el-form-item>
          <el-form-item label="版本说明">
            <el-input v-model="form.changeSummary" placeholder="选填，如：2026 标准版入职合同" />
          </el-form-item>
        </template>

        <template v-else>
          <el-form-item label="变量 Schema">
            <el-input
              v-model="form.variablesSchema"
              placeholder="JSON 或变量名清单（选填），如 employeeName, baseSalary, startDate"
            />
          </el-form-item>
          <el-form-item label="正文条款 HTML" required>
            <el-input
              v-model="form.contentHtml"
              type="textarea"
              :rows="7"
              placeholder="输入合同条款正文 HTML 内容"
            />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">
          {{ createMode === 'FILE' ? '上传并框选签名区域' : '保存模板' }}
        </el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" title="合同模板版本历史与发布锚定" size="780px">
      <div v-loading="detailLoading">
        <template v-if="currentTemplate">
          <div class="drawer-head">
            <div>
              <div class="drawer-title">
                {{ currentTemplate.templateName }}
              </div>
              <div class="drawer-sub">
                编码：{{ currentTemplate.templateCode }} · 类型：{{ currentTemplate.category || "-" }}
              </div>
            </div>
            <el-button
              v-permission="['template:draft', 'template:publish']"
              type="primary"
              size="small"
              :icon="Plus"
              @click="openRevisionDialog"
            >
              上传新修订版本
            </el-button>
          </div>

          <el-table :data="versionList" stripe class="mt-3" empty-text="暂无版本记录">
            <el-table-column label="版本" width="75">
              <template #default="{ row }">
                v{{ row.versionNo }}
              </template>
            </el-table-column>
            <el-table-column label="来源" width="75">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.sourceType === 'FILE' ? 'success' : 'info'">
                  {{ row.sourceType === 'FILE' ? '文件' : 'HTML' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="125">
              <template #default="{ row }">
                <StatusTag kind="templateVersion" :value="getVersionStatus(row as TemplateVersionItem)" />
              </template>
            </el-table-column>
            <el-table-column label="签名框" width="85">
              <template #default="{ row }">
                <span v-if="row.sourceType === 'FILE'">{{ countSignFields(row as TemplateVersionItem) }} 个</span>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="模板哈希 (templateHash)" width="155">
              <template #default="{ row }">
                <el-button
                  v-if="getVersionHash(row as TemplateVersionItem)"
                  link
                  type="primary"
                  @click="copyToClipboard(getVersionHash(row as TemplateVersionItem), 'templateHash')"
                >
                  <span class="mono-text">{{ formatShortHash(getVersionHash(row as TemplateVersionItem), 7, 5) }}</span>
                </el-button>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="链上模式" width="110">
              <template #default="{ row }">
                <ChainModeBadge v-if="row.chainMode" :mode="row.chainMode" />
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" min-width="210" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="row.sourceType === 'FILE' && getVersionStatus(row as TemplateVersionItem) === 'DRAFT'"
                  v-permission="['template:draft', 'template:publish']"
                  link
                  type="primary"
                  :icon="EditPen"
                  @click="openFieldEditor(row as TemplateVersionItem, false)"
                >
                  画框定位
                </el-button>
                <el-button
                  v-else-if="row.sourceType === 'FILE'"
                  link
                  type="info"
                  :icon="View"
                  @click="openFieldEditor(row as TemplateVersionItem, true)"
                >
                  预览
                </el-button>
                <el-button
                  v-if="getVersionStatus(row as TemplateVersionItem) === 'DRAFT'"
                  v-permission="['template:publish']"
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
    </el-drawer>

    <el-dialog v-model="revisionVisible" title="创建模板新草稿修订版本" width="600px">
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
                拖拽新版本文件至此，或 <em>点击选取</em>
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

    <el-dialog
      v-model="fieldEditorVisible"
      :title="`${fieldEditorReadonly ? '预览' : '配置'}签名落笔区域 · ${currentTemplate?.templateName || ''} v${fieldEditorVersion?.versionNo ?? '-'}`"
      width="92%"
      top="3vh"
      destroy-on-close
      class="field-editor-dialog"
    >
      <div class="editor-layout">
        <div class="editor-pdf-pane">
          <PdfPreviewer
            ref="editorPdfRef"
            :source="fieldEditorPdfBlob"
            :file-name="fieldEditorVersion?.sourceFileName || fieldEditorVersion?.templateFileName || '模板.pdf'"
            :loading="fieldEditorLoading"
            :error-message="fieldEditorPdfError"
            @retry="fieldEditorVersion && openFieldEditor(fieldEditorVersion, fieldEditorReadonly)"
          >
            <template #overlay="{ page }">
              <PdfSignFieldOverlay
                v-model:fields="fieldEditorFields"
                v-model:selected-field-id="fieldEditorSelectedId"
                :current-page="page"
                :mode="fieldEditorReadonly ? 'preview' : 'edit'"
                :draw-tool="fieldEditorReadonly ? null : fieldEditorDrawTool"
                @draw-complete="handleDrawComplete"
              />
            </template>
          </PdfPreviewer>
        </div>

        <aside class="editor-side-pane">
          <el-alert
            v-if="fieldEditorReadonly"
            type="info"
            :closable="false"
            show-icon
            title="当前版本已发布上链并锁定，签名框位置仅支持只读预览。"
          />
          <template v-else>
            <div class="side-section-title">
              1. 选择画框工具
            </div>
            <div class="tool-buttons">
              <el-button
                :type="fieldEditorDrawTool === 'EMPLOYEE_SIGN' ? 'primary' : 'default'"
                @click="fieldEditorDrawTool = fieldEditorDrawTool === 'EMPLOYEE_SIGN' ? null : 'EMPLOYEE_SIGN'"
              >
                + 员工签名框（必选）
              </el-button>
              <el-button
                :type="fieldEditorDrawTool === 'COMPANY_SEAL' ? 'danger' : 'default'"
                @click="fieldEditorDrawTool = fieldEditorDrawTool === 'COMPANY_SEAL' ? null : 'COMPANY_SEAL'"
              >
                + 企业公章框（可选）
              </el-button>
            </div>
            <p class="side-hint">
              {{
                fieldEditorDrawTool
                  ? `已激活「${fieldEditorDrawTool === 'COMPANY_SEAL' ? '企业公章框' : '员工签名框'}」绘制工具：请在左侧 PDF 空白处按住拖动画出矩形区域（或轻点放置默认框）。`
                  : "提示：可直接拖动已有框调整位置，拖拽右下角小方块调整大小。"
              }}
            </p>
          </template>

          <div class="side-section-title mt-4">
            2. 已划分区域（{{ fieldEditorFields.length }}）
          </div>
          <div v-if="fieldEditorFields.length === 0" class="empty-fields">
            暂未划定任何签名或公章区域
          </div>
          <div v-else class="field-list">
            <div
              v-for="item in fieldEditorFields"
              :key="item.fieldId"
              class="field-list-item"
              :class="{ 'is-active': fieldEditorSelectedId === item.fieldId }"
              @click="focusSignField(item)"
            >
              <div class="field-item-info">
                <el-tag
                  size="small"
                  :type="item.fieldType === 'COMPANY_SEAL' ? 'danger' : 'success'"
                  effect="plain"
                >
                  {{ item.fieldType === 'COMPANY_SEAL' ? '公章' : '签名' }}
                </el-tag>
                <span class="field-item-label">{{ item.label }} · 第 {{ item.page }} 页</span>
              </div>
              <el-button
                v-if="!fieldEditorReadonly"
                link
                type="danger"
                :icon="Delete"
                @click.stop="removeSignField(item.fieldId)"
              />
            </div>
          </div>

          <div v-if="!fieldEditorReadonly" class="editor-actions">
            <el-button
              :loading="fieldEditorSaving"
              class="w-full"
              @click="handleSaveSignFields(false)"
            >
              保存草稿坐标
            </el-button>
            <el-button
              v-permission="['template:publish']"
              type="primary"
              class="w-full mt-2"
              :loading="fieldEditorPublishing"
              :disabled="employeeSignFieldCount === 0"
              @click="handleSaveAndPublishFromEditor"
            >
              保存并发布上链锚定
            </el-button>
          </div>
        </aside>
      </div>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}

.toolbar-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.drawer-title {
  font-size: 16px;
  font-weight: 700;
}

.drawer-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.upload-tip {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--z-ink-muted);
}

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
  overflow: hidden;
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

.field-list-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 6px;
  border: 1px solid var(--z-border);
  cursor: pointer;
  transition: border-color 0.15s ease;

  &.is-active {
    border-color: var(--z-ink);
    background-color: var(--z-muted);
  }
}

.field-item-info {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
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

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}
</style>
