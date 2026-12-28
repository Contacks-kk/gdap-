<script lang="ts" setup>
import type { PersonalTemplateItem } from "@@/apis/personal"
import {
  deletePersonalTemplateApi,
  formatPersonalContractType,
  getPersonalTemplatesApi,
  PERSONAL_CONTRACT_TYPE_OPTIONS
} from "@@/apis/personal"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import {
  Delete,
  Edit,
  Plus,
  Promotion,
  Refresh,
  Search
} from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import PersonalTemplateDialog from "./components/PersonalTemplateDialog.vue"

const router = useRouter()

const templatesLoading = ref(false)
const templatesLoadError = ref("")
const templates = ref<PersonalTemplateItem[]>([])
const templateCategory = ref("")
const templateKeyword = ref("")
const templateDialogVisible = ref(false)
const editingTemplate = ref<PersonalTemplateItem | null>(null)

/** 加载个人常用合同原件模板列表 */
async function loadTemplates() {
  templatesLoading.value = true
  templatesLoadError.value = ""
  try {
    const res = await getPersonalTemplatesApi({
      category: templateCategory.value || undefined,
      keyword: templateKeyword.value.trim() || undefined
    })
    templates.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    templates.value = []
    templatesLoadError.value = error instanceof Error ? error.message : "加载个人模板列表失败"
  } finally {
    templatesLoading.value = false
  }
}

/** 跳转至发起个人签约向导并预选模板 */
function goCreate(templateId: number) {
  router.push({
    path: "/personal/contracts/create",
    query: {
      templateId: String(templateId)
    }
  })
}

/** 打开新增个人原件模板弹窗 */
function openCreateTemplateDialog() {
  editingTemplate.value = null
  templateDialogVisible.value = true
}

/** 打开编辑个人原件模板弹窗 */
function openEditTemplateDialog(row: PersonalTemplateItem) {
  editingTemplate.value = row
  templateDialogVisible.value = true
}

/** 模板保存完成后刷新列表 */
async function handleTemplateSaved() {
  await loadTemplates()
}

/** 确认并删除指定个人常用原件模板 */
async function handleDeleteTemplate(row: PersonalTemplateItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除模板「${row.templateName}」？已由此模板发起的历史合同不受影响。`,
      "删除模板",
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
    await deletePersonalTemplateApi(row.id)
    ElMessage.success("模板已删除")
    await loadTemplates()
  } catch {
    // 拦截器已统一提示
  }
}

/** 解析模板签名框数量 */
function resolveSignFieldCount(row: PersonalTemplateItem): number {
  if (typeof row.signFieldCount === "number") {
    return row.signFieldCount
  }
  if (!row.signFieldsJson) {
    return 0
  }
  try {
    const parsed = JSON.parse(row.signFieldsJson)
    return Array.isArray(parsed) ? parsed.length : 0
  } catch {
    return 0
  }
}

onMounted(() => {
  loadTemplates()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          原件管理
        </h2>
        <p class="page-subtitle">
          维护个人常用的合同原件模板与预置签名框，一键发起直签协议
        </p>
      </div>
      <div class="header-actions">
        <el-button type="primary" :icon="Plus" @click="openCreateTemplateDialog">
          新增原件模板
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="templatesLoadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载个人模板数据异常：${templatesLoadError}`"
    />

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-select
            v-model="templateCategory"
            clearable
            placeholder="模板类别"
            class="toolbar-select"
            @change="loadTemplates"
          >
            <el-option
              v-for="opt in PERSONAL_CONTRACT_TYPE_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
          <el-input
            v-model="templateKeyword"
            clearable
            placeholder="搜索模板名称或编码"
            class="toolbar-input"
            :prefix-icon="Search"
            @keyup.enter="loadTemplates"
            @clear="loadTemplates"
          />
          <el-button :icon="Search" @click="loadTemplates">
            查询
          </el-button>
        </div>
        <el-button :icon="Refresh" :loading="templatesLoading" @click="loadTemplates">
          刷新
        </el-button>
      </div>

      <el-table v-loading="templatesLoading" :data="templates" class="personal-table">
        <template #empty>
          <el-empty description="暂无个人常用模板，点击右上角「新增原件模板」创建" :image-size="72">
            <el-button type="primary" :icon="Plus" @click="openCreateTemplateDialog">
              新增原件模板
            </el-button>
          </el-empty>
        </template>

        <el-table-column label="模板名称 / 编码" min-width="230">
          <template #default="{ row }">
            <div class="tpl-name">
              {{ row.templateName }}
            </div>
            <div class="row-sub mono-text">
              {{ row.templateCode }}
            </div>
          </template>
        </el-table-column>

        <el-table-column label="类别" width="110">
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ formatPersonalContractType(row.category) }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="签名框" width="90">
          <template #default="{ row }">
            <span class="tabular-nums">{{ resolveSignFieldCount(row as PersonalTemplateItem) }} 个</span>
          </template>
        </el-table-column>

        <el-table-column label="文件指纹" width="175">
          <template #default="{ row }">
            <button
              v-if="row.templateFileHash"
              type="button"
              class="hash-chip hash-copy-btn"
              title="点击复制完整文件指纹"
              @click="copyToClipboard(row.templateFileHash, '模板文件指纹')"
            >
              {{ formatShortHash(row.templateFileHash, 8, 6) }}
            </button>
            <span v-else class="text-muted">-</span>
          </template>
        </el-table-column>

        <el-table-column label="已引用" width="90">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.usageCount ?? 0 }} 次</span>
          </template>
        </el-table-column>

        <el-table-column label="更新时间" width="168">
          <template #default="{ row }">
            <span class="tabular-nums text-muted">{{ row.updatedAt || row.createdAt || "-" }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button
                link
                type="primary"
                :icon="Promotion"
                @click="goCreate(row.id)"
              >
                发起签约
              </el-button>
              <el-button
                link
                type="primary"
                :icon="Edit"
                @click="openEditTemplateDialog(row as PersonalTemplateItem)"
              >
                编辑
              </el-button>
              <el-button
                link
                type="danger"
                :icon="Delete"
                @click="handleDeleteTemplate(row as PersonalTemplateItem)"
              >
                删除
              </el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <PersonalTemplateDialog
      v-model="templateDialogVisible"
      :template="editingTemplate"
      @saved="handleTemplateSaved"
    />
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.tpl-name {
  color: var(--z-ink);
  font-size: 13px;
  font-weight: 600;
}

.row-sub {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--z-ink-muted);
}

.hash-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.personal-table {
  width: 100%;
}

.text-muted {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
</style>
