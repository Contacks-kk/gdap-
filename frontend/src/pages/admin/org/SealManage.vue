<script lang="ts" setup>
import type { CreateSealPayload } from "@@/apis/seals"
import type { SealItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import { createSealApi, getSealImageBlobApi, getSealsApi, updateSealStatusApi } from "@@/apis/seals"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import { Plus, Refresh } from "@element-plus/icons-vue"

const loading = ref(false)
const loadError = ref("")
const seals = ref<SealItem[]>([])
const sealPreviewUrls = ref<Record<number, string>>({})

/** 释放已创建的印章预览 Blob URL 防止内存泄漏 */
function revokeAllPreviewUrls() {
  for (const url of Object.values(sealPreviewUrls.value)) {
    URL.revokeObjectURL(url)
  }
  sealPreviewUrls.value = {}
}

/** 并发拉取当前组织各印章的鉴权真实预览图 */
async function loadSealPreviews(items: SealItem[]) {
  revokeAllPreviewUrls()
  const entries = await Promise.all(
    items.map(async (item) => {
      try {
        const blob = await getSealImageBlobApi(item.id)
        if (blob instanceof Blob && blob.size > 0) {
          return [item.id, URL.createObjectURL(blob)] as const
        }
      } catch {
        // 个别缺失图片静默回退占位框
      }
      return null
    })
  )
  const map: Record<number, string> = {}
  for (const entry of entries) {
    if (entry) {
      map[entry[0]] = entry[1]
    }
  }
  sealPreviewUrls.value = map
}

const INK_PRESETS = {
  black: "#0f172a",
  red: "#b91c1c"
}

const dialogVisible = ref(false)
const submitting = ref(false)
const createSourceType = ref<"UPLOAD" | "HANDWRITTEN">("UPLOAD")
const penColor = ref(INK_PRESETS.black)
const signaturePadRef = ref<InstanceType<typeof SignaturePad> | null>(null)
const form = reactive<CreateSealPayload>({
  sealName: "",
  sealType: "OFFICIAL",
  sealNo: "",
  imageBase64: "",
  isDefault: false
})

/** 映射印章类型中文名称 */
function formatSealType(type?: string | null) {
  const map: Record<string, string> = {
    OFFICIAL: "公章",
    CONTRACT: "合同专用章",
    LEGAL_REP: "法定代表人章",
    PERSONAL_SIGN: "手写签名章"
  }
  if (type && map[type]) {
    return map[type]
  }
  return type || "-"
}

/** 映射印章或签名来源展示信息 */
function formatSealSource(sourceType?: string | null): { label: string; type: "primary" | "info" } {
  if (sourceType === "HANDWRITTEN") {
    return {
      label: "手写签名",
      type: "primary"
    }
  }
  return {
    label: "上传图片",
    type: "info"
  }
}

/** 判断印章状态是否处于启用态 */
function isSealEnabled(status: number | string) {
  return status === 1 || status === "ACTIVE" || status === "ENABLED"
}

/** 加载当前组织电子印章列表 */
async function loadSeals() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getSealsApi()
    seals.value = Array.isArray(res.data) ? res.data : []
    loadSealPreviews(seals.value)
  } catch (error) {
    seals.value = []
    loadError.value = error instanceof Error ? error.message : "加载组织印章列表失败"
  } finally {
    loading.value = false
  }
}

/** 打开新建电子印章与签名弹窗 */
function openCreateDialog() {
  createSourceType.value = "UPLOAD"
  penColor.value = INK_PRESETS.black
  form.sealName = ""
  form.sealType = "OFFICIAL"
  form.sealNo = ""
  form.imageBase64 = ""
  form.isDefault = seals.value.length === 0
  dialogVisible.value = true
}

/** 切换创建方式并自动联动默认类型与图片数据 */
function handleSourceTypeChange(nextType: "UPLOAD" | "HANDWRITTEN") {
  form.imageBase64 = ""

  // 手写签名默认归类为手写签名章，切回上传图片时还原为公章
  if (nextType === "HANDWRITTEN") {
    form.sealType = "PERSONAL_SIGN"
    nextTick(() => {
      signaturePadRef.value?.resizeCanvas()
    })
    return
  }

  if (form.sealType === "PERSONAL_SIGN") {
    form.sealType = "OFFICIAL"
  }
}

/** 切换手写笔墨颜色并清空当前未提交画布数据 */
function handlePenColorChange() {
  form.imageBase64 = ""
}

/** 同步手写签名画布生成的 PNG Base64 数据 */
function handlePadChange(dataUrl: string) {
  form.imageBase64 = dataUrl
}

/** 读取上传的印章 PNG/JPG 图片并转为 Base64 预览 */
function handleImageSelect(file: UploadFile) {
  const raw = file.raw
  if (!raw) {
    return
  }

  const reader = new FileReader()
  reader.onload = () => {
    form.imageBase64 = typeof reader.result === "string" ? reader.result : ""
  }
  reader.readAsDataURL(raw)
}

/** 提交新建电子印章或手写签名 */
async function handleSubmit() {
  if (!form.sealName.trim()) {
    ElMessage.warning("请填写印章或签名名称")
    return
  }

  // 手写模式下允许直接从画布兜底导出最新笔迹
  const finalImageBase64 = createSourceType.value === "HANDWRITTEN"
    ? (form.imageBase64 || signaturePadRef.value?.getSignatureDataUrl() || "")
    : (form.imageBase64 || "")
  if (!finalImageBase64) {
    ElMessage.warning(
      createSourceType.value === "HANDWRITTEN"
        ? "请先在手写板中书写签名"
        : "请上传透明 PNG / JPG 印模图片"
    )
    return
  }

  submitting.value = true
  try {
    await createSealApi({
      sealName: form.sealName.trim(),
      sealType: form.sealType || (createSourceType.value === "HANDWRITTEN" ? "PERSONAL_SIGN" : "OFFICIAL"),
      sourceType: createSourceType.value,
      sealNo: form.sealNo?.trim() || undefined,
      imageBase64: finalImageBase64,
      isDefault: form.isDefault
    })
    ElMessage.success(createSourceType.value === "HANDWRITTEN" ? "手写签名已保存" : "电子印章已创建")
    dialogVisible.value = false
    loadSeals()
  } catch {
    // 拦截器已提示错误
  } finally {
    submitting.value = false
  }
}

/** 切换印章启用/停用状态 */
async function handleToggleStatus(row: SealItem) {
  const nextStatus = isSealEnabled(row.status) ? 0 : 1
  try {
    await updateSealStatusApi(row.id, nextStatus)
    ElMessage.success(nextStatus === 1 ? "印章已启用" : "印章已停用")
    loadSeals()
  } catch {
    // 拦截器已提示错误
  }
}

onMounted(() => {
  loadSeals()
})

onBeforeUnmount(() => {
  revokeAllPreviewUrls()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          印章与签名管理
        </h2>
        <p class="page-subtitle">
          维护当前组织用于合同盖章与变更协议定稿的电子印章、手写签名与启用状态
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadSeals">
          刷新
        </el-button>
        <el-button
          v-permission="['org:seal:manage', 'org:manage']"
          type="primary"
          :icon="Plus"
          @click="openCreateDialog"
        >
          新增印章
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载印章异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never" class="table-flush-card">
      <el-table :data="seals" stripe empty-text="暂无组织电子印章">
        <el-table-column prop="id" label="编号" width="68">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="印章预览" width="120">
          <template #default="{ row }">
            <img
              v-if="sealPreviewUrls[row.id] || row.imageBase64"
              :src="sealPreviewUrls[row.id] || row.imageBase64"
              alt="印章"
              class="seal-thumb"
            >
            <div v-else class="seal-placeholder">
              电子章
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="sealName" label="印章名称" min-width="180" />
        <el-table-column label="来源" width="110">
          <template #default="{ row }">
            <el-tag
              :type="formatSealSource(row.sourceType).type"
              size="small"
              effect="plain"
            >
              {{ formatSealSource(row.sourceType).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="印章类型" width="135">
          <template #default="{ row }">
            {{ formatSealType(row.sealType) }}
          </template>
        </el-table-column>
        <el-table-column prop="sealNo" label="备案编号" width="160">
          <template #default="{ row }">
            {{ row.sealNo || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="默认章" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.isDefault" type="warning" size="small">
              默认
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="isSealEnabled(row.status) ? 'success' : 'info'" size="small">
              {{ isSealEnabled(row.status) ? "启用中" : "已停用" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="155">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.createdAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-permission="['org:seal:manage', 'org:manage']"
              link
              :type="isSealEnabled(row.status) ? 'danger' : 'success'"
              @click="handleToggleStatus(row as SealItem)"
            >
              {{ isSealEnabled(row.status) ? "停用" : "启用" }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="新增印章或签名" width="560px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="创建方式" required>
          <el-radio-group
            v-model="createSourceType"
            @change="value => handleSourceTypeChange(value as 'UPLOAD' | 'HANDWRITTEN')"
          >
            <el-radio-button value="UPLOAD">
              上传图片
            </el-radio-button>
            <el-radio-button value="HANDWRITTEN">
              手写签名
            </el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input
            v-model="form.sealName"
            :placeholder="createSourceType === 'HANDWRITTEN' ? '例如：法人手写签字' : '例如：公司合同专用章'"
          />
        </el-form-item>
        <el-form-item label="印章类型">
          <el-select v-model="form.sealType" class="w-full">
            <el-option label="公章" value="OFFICIAL" />
            <el-option label="合同专用章" value="CONTRACT" />
            <el-option label="法定代表人章" value="LEGAL_REP" />
            <el-option label="手写签名章" value="PERSONAL_SIGN" />
          </el-select>
        </el-form-item>
        <el-form-item label="印章编号">
          <el-input v-model="form.sealNo" placeholder="选填，公安备案或内部编号" />
        </el-form-item>
        <el-form-item v-if="createSourceType === 'UPLOAD'" label="印章图片" required>
          <div class="upload-wrap">
            <el-upload
              action="#"
              :auto-upload="false"
              :show-file-list="false"
              accept="image/png,image/jpeg"
              :on-change="handleImageSelect"
            >
              <el-button plain>
                上传透明 PNG / JPG 印模
              </el-button>
            </el-upload>
            <img v-if="form.imageBase64" :src="form.imageBase64" alt="印章预览" class="seal-preview-lg">
          </div>
        </el-form-item>
        <el-form-item v-else label="手写签名" required>
          <div class="pad-wrap">
            <div class="ink-toolbar">
              <span class="ink-label">墨色</span>
              <el-radio-group v-model="penColor" size="small" @change="handlePenColorChange">
                <el-radio-button :value="INK_PRESETS.black">
                  <span class="ink-dot ink-dot--black" />
                  深黑
                </el-radio-button>
                <el-radio-button :value="INK_PRESETS.red">
                  <span class="ink-dot ink-dot--red" />
                  朱红
                </el-radio-button>
              </el-radio-group>
            </div>
            <SignaturePad
              :key="penColor"
              ref="signaturePadRef"
              :height="180"
              :pen-color="penColor"
              @change="handlePadChange"
            />
          </div>
        </el-form-item>
        <el-form-item label="设为默认">
          <el-switch v-model="form.isDefault" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.seal-thumb {
  width: 64px;
  height: 64px;
  object-fit: contain;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-paper-border);
  background-color: var(--z-paper-bg);
}

.seal-placeholder {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  border: 2px dashed var(--z-seal-border);
  background-color: var(--z-seal-soft);
  color: var(--z-seal);
  font-size: 11px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.upload-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: flex-start;
}

.seal-preview-lg {
  width: 110px;
  height: 110px;
  object-fit: contain;
  border: 1px solid var(--z-paper-border);
  border-radius: var(--z-radius);
  padding: 6px;
  background-color: var(--z-paper-bg);
}

.pad-wrap {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ink-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ink-label {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.ink-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 999px;
  margin-right: 4px;
  vertical-align: middle;

  &--black {
    background-color: var(--z-ink);
  }

  &--red {
    background-color: var(--z-danger-fg);
  }
}
</style>
