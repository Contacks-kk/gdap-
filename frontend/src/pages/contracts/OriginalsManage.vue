<script lang="ts" setup>
import type {
  ContractOriginalSummaryItem,
  ContractTemplateItem,
  TemplateDetailPayload,
  TemplateVersionItem
} from "@@/types/domain"
import { getContractOriginalsApi } from "@@/apis/contracts"
import {
  Plus,
  Promotion,
  Refresh,
  Search,
  User
} from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"
import OriginalUploadDialog from "./components/OriginalUploadDialog.vue"
import OriginalVersionDrawer from "./components/OriginalVersionDrawer.vue"
import SignFieldEditorDialog from "./components/SignFieldEditorDialog.vue"

const router = useRouter()
const userStore = useUserStore()

const keyword = ref("")
const loading = ref(false)
const loadError = ref("")
const originals = ref<ContractOriginalSummaryItem[]>([])

const uploadDialogVisible = ref(false)
const versionDrawerVisible = ref(false)
const versionDrawerTemplateId = ref<number | null>(null)
const versionDrawerRef = ref<InstanceType<typeof OriginalVersionDrawer> | null>(null)

const editorVisible = ref(false)
const editorTemplate = ref<ContractTemplateItem | null>(null)
const editorVersion = ref<TemplateVersionItem | null>(null)
const editorReadonly = ref(false)

const canManageOriginal = computed(() => {
  return userStore.hasActiveOrg
    && (userStore.permissions.includes("template:draft") || userStore.permissions.includes("template:publish"))
})

const canLaunchContract = computed(() => {
  return userStore.hasActiveOrg && userStore.permissions.includes("contract:launch")
})

/** 加载当前活跃组织的合同原件列表 */
async function loadOriginals() {
  if (!userStore.hasActiveOrg || !userStore.currentOrgId) {
    originals.value = []
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await getContractOriginalsApi({
      keyword: keyword.value.trim() || undefined
    })
    originals.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    originals.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同原件列表失败"
  } finally {
    loading.value = false
  }
}

/** 上传新合同原件完成后刷新列表并打开签名框编辑器或版本抽屉 */
function handleOriginalCreated(payload: TemplateDetailPayload) {
  loadOriginals()

  // 文件模式新建原件后直接进入画框编辑器，减少二次点击
  if (payload.template && payload.latestVersion && payload.latestVersion.sourceType === "FILE") {
    editorTemplate.value = payload.template
    editorVersion.value = payload.latestVersion
    editorReadonly.value = false
    editorVisible.value = true
    return
  }

  if (payload.template) {
    openVersionDrawer(payload.template.id)
  }
}

/** 打开原件版本与画框抽屉 */
function openVersionDrawer(templateId: number) {
  versionDrawerTemplateId.value = templateId
  versionDrawerVisible.value = true
}

/** 从版本抽屉打开签名框编辑器 */
function handleOpenEditor(payload: {
  template: ContractTemplateItem
  version: TemplateVersionItem
  readonly: boolean
}) {
  editorTemplate.value = payload.template
  editorVersion.value = payload.version
  editorReadonly.value = payload.readonly
  editorVisible.value = true
}

/** 保存或发布签名框后刷新抽屉与列表 */
function handleEditorChanged() {
  versionDrawerRef.value?.refresh()
  loadOriginals()
}

/** 跳转至指定原件的签署人员列表 */
function goParticipants(templateId: number) {
  router.push(`/contracts/originals/${templateId}/participants`)
}

/** 跳转至发起签约页并预选当前合同原件 */
function goLaunchSigning(templateId: number) {
  router.push({
    path: "/contracts/launch",
    query: {
      templateId: String(templateId)
    }
  })
}

watch(
  () => userStore.currentOrgId,
  (nextOrgId) => {
    if (nextOrgId) {
      loadOriginals()
    }
  }
)

onMounted(async () => {
  if (!userStore.isOrgsLoaded) {
    await userStore.fetchMyOrgs().catch(() => undefined)
  }
  await loadOriginals()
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
          维护当前组织的合同原件模板、版本演进与签名框位置，发布后即可发起签约
        </p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="canManageOriginal"
          type="primary"
          :icon="Plus"
          @click="uploadDialogVisible = true"
        >
          新增合同原件
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载合同原件异常：${loadError}`"
    />

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="搜索原件名称 / 编码 / 性质"
            clearable
            class="toolbar-input"
            :prefix-icon="Search"
            @keyup.enter="loadOriginals"
            @clear="loadOriginals"
          />
          <el-button :icon="Search" @click="loadOriginals">
            查询
          </el-button>
        </div>
        <el-button :icon="Refresh" :loading="loading" @click="loadOriginals">
          刷新
        </el-button>
      </div>

      <el-table
        v-loading="loading"
        :data="originals"
        stripe
        empty-text="暂无合同原件，点击右上角「新增合同原件」开始创建"
      >
        <el-table-column label="合同原件名称 / 编码" min-width="220">
          <template #default="{ row }">
            <button type="button" class="link-cell" @click="goParticipants(row.templateId)">
              <span class="orig-name">{{ row.templateName }}</span>
              <span class="orig-code mono-text">{{ row.templateCode }}</span>
            </button>
          </template>
        </el-table-column>
        <el-table-column prop="category" label="性质 / 类别" width="130">
          <template #default="{ row }">
            {{ row.category || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="版本状态" width="145">
          <template #default="{ row }">
            <span>v{{ row.latestVersionNo ?? 1 }}</span>
            <el-tag v-if="row.latestPublishedVersionNo" type="success" size="small" class="ml-1">
              已发 v{{ row.latestPublishedVersionNo }}
            </el-tag>
            <el-tag v-else type="info" size="small" class="ml-1">
              未发布
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="签名框" width="90">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.signFieldCount ?? 0 }} 个</span>
          </template>
        </el-table-column>
        <el-table-column label="已签 / 总份数" width="120">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.signedMemberCount ?? 0 }} / {{ row.totalContracts ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近动态" width="170">
          <template #default="{ row }">
            {{ row.latestActivityAt || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              :icon="User"
              @click="goParticipants(row.templateId)"
            >
              人员列表
            </el-button>
            <el-button
              link
              type="primary"
              @click="openVersionDrawer(row.templateId)"
            >
              版本与画框
            </el-button>
            <el-button
              v-if="canLaunchContract && row.latestPublishedVersionId"
              link
              type="success"
              :icon="Promotion"
              @click="goLaunchSigning(row.templateId)"
            >
              发起签约
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <OriginalUploadDialog
      v-model="uploadDialogVisible"
      @created="handleOriginalCreated"
    />

    <OriginalVersionDrawer
      ref="versionDrawerRef"
      v-model="versionDrawerVisible"
      :template-id="versionDrawerTemplateId"
      @open-editor="handleOpenEditor"
      @changed="loadOriginals"
    />

    <SignFieldEditorDialog
      v-model="editorVisible"
      :template="editorTemplate"
      :version="editorVersion"
      :readonly="editorReadonly"
      @saved="handleEditorChanged"
      @published="handleEditorChanged"
    />
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.link-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 0;
  border: none;
  background: transparent;
  text-align: left;
  cursor: pointer;

  &:hover .orig-name {
    color: var(--z-link);
  }
}

.orig-name {
  font-weight: 600;
  color: var(--z-ink);
}

.orig-code {
  font-size: 11px;
  color: var(--z-ink-muted);
}
</style>
