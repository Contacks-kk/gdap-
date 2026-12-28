<script lang="ts" setup>
import type { CreateSealPayload } from "@@/apis/seals"
import type { SealItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createPersonalSealApi,
  deletePersonalSealApi,
  getPersonalSealImageBlobApi,
  getPersonalSealsApi,
  updatePersonalSealStatusApi
} from "@@/apis/personal"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import { Delete, Plus, Refresh } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"

const loading = ref(false)
const loadError = ref("")
const seals = ref<SealItem[]>([])
const sealPreviewUrls = ref<Record<number, string>>({})

const dialogVisible = ref(false)
const submitting = ref(false)
const createSourceType = ref<"UPLOAD" | "HANDWRITTEN">("HANDWRITTEN")
const penColor = ref("#0f172a")
const signaturePadRef = ref<InstanceType<typeof SignaturePad> | null>(null)
const form = reactive<CreateSealPayload>({
  sealName: "",
  sealType: "PERSONAL_SIGN",
  sealNo: "",
  imageBase64: "",
  isDefault: false
})

/** 释放已创建的个人印章预览 Blob URL 防止内存泄漏 */
function revokeAllPreviewUrls() {
  for (const url of Object.values(sealPreviewUrls.value)) {
    URL.revokeObjectURL(url)
  }
  sealPreviewUrls.value = {}
}

/** 并发拉取个人印章与签名的鉴权真实预览图 */
async function loadSealPreviews(items: SealItem[]) {
  revokeAllPreviewUrls()
  const entries = await Promise.all(
    items.map(async (item) => {
      try {
        const blob = await getPersonalSealImageBlobApi(item.id)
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

/** 映射印章类型中文名称 */
function formatSealType(type?: string | null) {
  const map: Record<string, string> = {
    PERSONAL_SIGN: "手写签名章",
    OFFICIAL: "个人印章",
    CONTRACT: "合同专用章",
    LEGAL_REP: "名章"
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

/** 加载当前用户的个人印章与签名列表 */
async function loadSeals() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getPersonalSealsApi()
    seals.value = Array.isArray(res.data) ? res.data : []
    loadSealPreviews(seals.value)
  } catch (error) {
    seals.value = []
    loadError.value = error instanceof Error ? error.message : "加载个人印章与签名列表失败"
  } finally {
    loading.value = false
  }
}

/** 打开新建个人印章与签名弹窗 */
function openCreateDialog() {
  createSourceType.value = "HANDWRITTEN"
  penColor.value = "#0f172a"
  form.sealName = ""
  form.sealType = "PERSONAL_SIGN"
  form.sealNo = ""
  form.imageBase64 = ""
  form.isDefault = seals.value.length === 0
  dialogVisible.value = true
}

/** 切换创建方式并联动默认类型与图片数据 */
function handleSourceTypeChange(nextType: "UPLOAD" | "HANDWRITTEN") {
  form.imageBase64 = ""

  // 手写签名默认归类为手写签名章，上传图片时默认改为个人印章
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

/** 读取上传的印章或签名图片并转为 Base64 预览 */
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

/** 提交新建个人印章或手写签名 */
async function handleSubmit() {
  if (!form.sealName.trim()) {
    ElMessage.warning("请填写印章或签名名称")
    return
  }

  const finalImageBase64 = createSourceType.value === "HANDWRITTEN"
    ? (form.imageBase64 || signaturePadRef.value?.getSignatureDataUrl() || "")
    : (form.imageBase64 || "")
  if (!finalImageBase64) {
    ElMessage.warning(
      createSourceType.value === "HANDWRITTEN"
        ? "请先在手写板中书写签名"
        : "请上传透明 PNG / JPG 图片"
    )
    return
  }

  submitting.value = true
  try {
    await createPersonalSealApi({
      sealName: form.sealName.trim(),
      sealType: form.sealType || (createSourceType.value === "HANDWRITTEN" ? "PERSONAL_SIGN" : "OFFICIAL"),
      sourceType: createSourceType.value,
      sealNo: form.sealNo?.trim() || undefined,
      imageBase64: finalImageBase64,
      isDefault: form.isDefault
    })
    ElMessage.success(createSourceType.value === "HANDWRITTEN" ? "个人手写签名已保存" : "个人印章已创建")
    dialogVisible.value = false
    loadSeals()
  } catch {
    // 拦截器已提示错误
  } finally {
    submitting.value = false
  }
}

/** 切换个人印章或签名启用/停用状态 */
async function handleToggleStatus(row: SealItem) {
  const nextStatus = isSealEnabled(row.status) ? 0 : 1
  try {
    await updatePersonalSealStatusApi(row.id, nextStatus)
    ElMessage.success(nextStatus === 1 ? "已启用" : "已停用")
    loadSeals()
  } catch {
    // 拦截器已提示错误
  }
}

/** 确认并软删除指定个人印章或签名 */
async function handleDelete(row: SealItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除「${row.sealName}」？历史已签合同不受影响。`,
      "删除印章与签名",
      {
        confirmButtonText: "确认删除",
        cancelButtonText: "取消",
        type: "warning"
      }
    )
  } catch {
    return
  }

  try {
    await deletePersonalSealApi(row.id)
    ElMessage.success("已删除")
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
          维护您的个人手写签名与电子印章，在个人直签协议时可一键选用
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadSeals">
          刷新
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateDialog">
          新增印章或签名
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载印章与签名异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never">
      <el-table :data="seals" stripe empty-text="暂无个人印章或签名，点击右上角「新增印章或签名」创建">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="预览" width="120">
          <template #default="{ row }">
            <img
              v-if="sealPreviewUrls[row.id] || row.imageBase64"
              :src="sealPreviewUrls[row.id] || row.imageBase64"
              alt="印章或签名"
              class="seal-thumb"
            >
            <div v-else class="seal-placeholder">
              签名/章
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="sealName" label="名称" min-width="180" />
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
        <el-table-column label="类型" width="180">
          <template #default="{ row }">
            {{ formatSealType(row.sealType) }}
          </template>
        </el-table-column>
        <el-table-column label="默认" width="90">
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
        <el-table-column prop="createdAt" label="创建时间" width="170" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              :type="isSealEnabled(row.status) ? 'warning' : 'success'"
              @click="handleToggleStatus(row as SealItem)"
            >
              {{ isSealEnabled(row.status) ? "停用" : "启用" }}
            </el-button>
            <el-button
              link
              type="danger"
              :icon="Delete"
              @click="handleDelete(row as SealItem)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="新增个人印章或签名" width="560px" destroy-on-close>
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
            :placeholder="createSourceType === 'HANDWRITTEN' ? '例如：我的常用手写签名' : '例如：个人名章'"
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.sealType" class="w-full">
            <el-option label="手写签名章" value="PERSONAL_SIGN" />
            <el-option label="个人印章" value="OFFICIAL" />
            <el-option label="合同专用章" value="CONTRACT" />
            <el-option label="名章" value="LEGAL_REP" />
          </el-select>
        </el-form-item>
        <el-form-item label="编号">
          <el-input v-model="form.sealNo" placeholder="选填，个人印章编号或备注" />
        </el-form-item>
        <el-form-item v-if="createSourceType === 'UPLOAD'" label="图片文件" required>
          <div class="upload-wrap">
            <el-upload
              action="#"
              :auto-upload="false"
              :show-file-list="false"
              accept="image/png,image/jpeg"
              :on-change="handleImageSelect"
            >
              <el-button plain>
                上传透明 PNG / JPG 图片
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
                <el-radio-button value="#0f172a">
                  <span class="ink-dot ink-dot--black" />
                  深黑
                </el-radio-button>
                <el-radio-button value="#cf2f2f">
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
    background-color: var(--z-seal);
  }
}
</style>
