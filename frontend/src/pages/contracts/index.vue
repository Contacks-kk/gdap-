<script lang="ts" setup>
import type {
  ContractAmendmentItem,
  ContractItem,
  ContractOriginalSummaryItem,
  ContractTemplateItem,
  SealItem,
  SignTaskItem,
  TemplateDetailPayload,
  TemplateVersionItem
} from "@@/types/domain"
import { createAmendmentApi, getAmendmentsApi, sealAmendmentApi } from "@@/apis/amendments"
import {
  getContractDetailApi,
  getContractListApi,
  getContractOriginalsApi
} from "@@/apis/contracts"
import { getMySignTasksApi, sealSignTaskApi } from "@@/apis/employee"
import { getSealsApi } from "@@/apis/seals"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import {
  EditPen,
  Plus,
  Promotion,
  Refresh,
  Search,
  Stamp,
  User,
  View
} from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"
import OriginalUploadDialog from "./components/OriginalUploadDialog.vue"
import OriginalVersionDrawer from "./components/OriginalVersionDrawer.vue"
import SignFieldEditorDialog from "./components/SignFieldEditorDialog.vue"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const selectedOrgKey = ref("")
const keyword = ref("")
const activeTab = ref<"originals" | "todo" | "sealAmend">("originals")

const loading = ref(false)
const loadError = ref("")
const originals = ref<ContractOriginalSummaryItem[]>([])

const todoLoading = ref(false)
const myTasks = ref<SignTaskItem[]>([])
const taskContractMap = ref<Map<number, ContractItem>>(new Map())

const sealAmendLoading = ref(false)
const pendingSealContracts = ref<ContractItem[]>([])
const allContractsForAmend = ref<ContractItem[]>([])
const amendments = ref<ContractAmendmentItem[]>([])
const amendmentStatusFilter = ref("")
const seals = ref<SealItem[]>([])

// 原件上传、版本抽屉、画框编辑器状态
const uploadDialogVisible = ref(false)
const versionDrawerVisible = ref(false)
const versionDrawerTemplateId = ref<number | null>(null)
const versionDrawerRef = ref<InstanceType<typeof OriginalVersionDrawer> | null>(null)

const editorVisible = ref(false)
const editorTemplate = ref<ContractTemplateItem | null>(null)
const editorVersion = ref<TemplateVersionItem | null>(null)
const editorReadonly = ref(false)

// 企业盖章弹窗状态（支持合同与变更协议共用或区分）
const sealDialogVisible = ref(false)
const sealTargetType = ref<"CONTRACT" | "AMENDMENT">("CONTRACT")
const sealTargetTaskId = ref<number | null>(null)
const sealTargetAmendmentId = ref<number | null>(null)
const sealTargetLabel = ref("")
const selectedSealId = ref<number | undefined>(undefined)
const sealComment = ref("")
const sealing = ref(false)

// 发起变更弹窗状态
const createAmendVisible = ref(false)
const creatingAmend = ref(false)
const createAmendForm = reactive({
  contractId: undefined as number | undefined,
  title: "",
  reason: "",
  changeSummary: "",
  contentHtml: ""
})

// 变更详情抽屉状态
const amendDetailVisible = ref(false)
const currentAmendment = ref<ContractAmendmentItem | null>(null)

const historicalOrgId = computed<number | null>(() => {
  if (!selectedOrgKey.value.startsWith("hist:")) {
    return null
  }
  const parsed = Number(selectedOrgKey.value.slice(5))
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
})

const isHistoricalMode = computed(() => historicalOrgId.value !== null)

const selectedHistoricalOrgName = computed(() => {
  if (!historicalOrgId.value) {
    return ""
  }
  const matched = userStore.historicalOrgs.find(item => item.orgId === historicalOrgId.value)
  return matched?.orgName || `历史组织 #${historicalOrgId.value}`
})

const hasManagerPermission = computed(() => {
  if (isHistoricalMode.value || !userStore.hasActiveOrg) {
    return false
  }
  return userStore.permissions.includes("contract:view_all")
})

const isManagerView = computed(() => {
  if (isHistoricalMode.value || !userStore.hasActiveOrg) {
    return false
  }
  if (hasManagerPermission.value) {
    return true
  }
  return originals.value.some(item => item.managerView === true)
})

const canLaunchContract = computed(() => {
  return !isHistoricalMode.value
    && userStore.hasActiveOrg
    && userStore.permissions.includes("contract:launch")
})

const canManageOriginal = computed(() => {
  return !isHistoricalMode.value
    && userStore.hasActiveOrg
    && (userStore.permissions.includes("template:draft") || userStore.permissions.includes("template:publish"))
})

const canSeal = computed(() => {
  return !isHistoricalMode.value
    && userStore.hasActiveOrg
    && userStore.permissions.includes("seal:company_stamp")
})

const canAmend = computed(() => {
  return !isHistoricalMode.value
    && userStore.hasActiveOrg
    && userStore.permissions.includes("contract:amend")
})

/** 初始化组织筛选下拉的默认选中项 */
function syncSelectedOrgKey() {
  const queryOrgId = typeof route.query.orgId === "string" && /^\d+$/.test(route.query.orgId)
    ? Number(route.query.orgId)
    : null

  if (queryOrgId) {
    const inHist = userStore.historicalOrgs.some(item => item.orgId === queryOrgId)
    if (inHist) {
      selectedOrgKey.value = `hist:${queryOrgId}`
      return
    }
  }

  if (userStore.currentOrgId) {
    selectedOrgKey.value = `active:${userStore.currentOrgId}`
    return
  }

  if (userStore.activeOrgs.length > 0) {
    selectedOrgKey.value = `active:${userStore.activeOrgs[0].orgId}`
    return
  }

  if (userStore.historicalOrgs.length > 0) {
    selectedOrgKey.value = `hist:${userStore.historicalOrgs[0].orgId}`
    return
  }

  selectedOrgKey.value = ""
}

/** 切换顶部【组织】筛选下拉 */
async function handleOrgFilterChange(nextKey: string) {
  if (!nextKey) {
    return
  }

  if (nextKey.startsWith("active:")) {
    const targetOrgId = Number(nextKey.slice(7))
    if (!Number.isInteger(targetOrgId) || targetOrgId <= 0) {
      return
    }

    // 切换活跃组织时同步全局会话、权限码与顶部组织切换器
    if (targetOrgId !== userStore.currentOrgId) {
      try {
        await userStore.switchOrg(targetOrgId, {
          targetPath: "/contracts"
        })
        ElMessage.success(`已切换至「${userStore.currentOrgName}」`)
      } catch {
        syncSelectedOrgKey()
        return
      }
    }
    activeTab.value = "originals"
    await loadAllActiveTabData()
    return
  }

  if (nextKey.startsWith("hist:")) {
    activeTab.value = "originals"
    await loadOriginals()
  }
}

/** 加载合同管理一级列表（按合同原件聚合） */
async function loadOriginals() {
  if (!selectedOrgKey.value && !userStore.currentOrgId) {
    originals.value = []
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await getContractOriginalsApi({
      keyword: keyword.value.trim() || undefined,
      orgId: historicalOrgId.value || undefined
    })
    originals.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    originals.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同原件列表失败"
  } finally {
    loading.value = false
  }
}

/** 加载当前用户的待处理任务（签署 / 变更确认 / 盖章） */
async function loadMyPendingTasks() {
  if (isHistoricalMode.value || !userStore.hasActiveOrg) {
    myTasks.value = []
    return
  }

  todoLoading.value = true
  try {
    const [taskRes, contractRes] = await Promise.all([
      getMySignTasksApi({
        taskStatus: "PENDING"
      }),
      getContractListApi({
        pageNum: 1,
        pageSize: 100
      }).catch(() => ({ data: { records: [] as ContractItem[] } }))
    ])

    myTasks.value = Array.isArray(taskRes.data) ? taskRes.data : []
    const nextMap = new Map<number, ContractItem>()
    for (const item of contractRes.data?.records || []) {
      nextMap.set(item.id, item)
    }
    taskContractMap.value = nextMap
  } catch {
    myTasks.value = []
  } finally {
    todoLoading.value = false
  }
}

/** 加载管理端待企业盖章合同与变更协议列表 */
async function loadSealAndAmendments() {
  if (!isManagerView.value || isHistoricalMode.value) {
    pendingSealContracts.value = []
    amendments.value = []
    return
  }

  sealAmendLoading.value = true
  try {
    const [sealContractsRes, allContractsRes, amendRes, sealsRes] = await Promise.all([
      getContractListApi({
        pageNum: 1,
        pageSize: 50,
        status: "PENDING_SEAL"
      }).catch(() => ({ data: { records: [] as ContractItem[] } })),
      getContractListApi({
        pageNum: 1,
        pageSize: 100
      }).catch(() => ({ data: { records: [] as ContractItem[] } })),
      getAmendmentsApi({
        decision: amendmentStatusFilter.value || undefined
      }).catch(() => ({ data: [] as ContractAmendmentItem[] })),
      getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])

    pendingSealContracts.value = sealContractsRes.data?.records || []
    allContractsForAmend.value = allContractsRes.data?.records || []
    amendments.value = Array.isArray(amendRes.data) ? amendRes.data : []
    seals.value = Array.isArray(sealsRes.data) ? sealsRes.data : []
  } finally {
    sealAmendLoading.value = false
  }
}

/** 刷新当前选项卡及关联计数数据 */
async function loadAllActiveTabData() {
  await loadOriginals()
  if (isHistoricalMode.value || !userStore.hasActiveOrg) {
    return
  }
  await loadMyPendingTasks()
  if (isManagerView.value) {
    await loadSealAndAmendments()
  }
}

/** 切换 Tab 时按需刷新数据 */
function handleTabChange() {
  if (activeTab.value === "originals") {
    loadOriginals()
  } else if (activeTab.value === "todo") {
    loadMyPendingTasks()
  } else if (activeTab.value === "sealAmend") {
    loadSealAndAmendments()
  }
}

/** 上传新合同原件完成后刷新列表并直接进入签名框编辑器 */
function handleOriginalCreated(payload: TemplateDetailPayload) {
  loadOriginals()
  if (payload.template && payload.latestVersion && payload.latestVersion.sourceType === "FILE") {
    editorTemplate.value = payload.template
    editorVersion.value = payload.latestVersion
    editorReadonly.value = false
    editorVisible.value = true
  } else if (payload.template) {
    openVersionDrawer(payload.template.id)
  }
}

/** 打开原件版本与画框抽屉 */
function openVersionDrawer(templateId: number) {
  versionDrawerTemplateId.value = templateId
  versionDrawerVisible.value = true
}

/** 从版本抽屉打开画框编辑器 */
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

/** 点击合同原件行的跳转行为：管理端进人员列表，员工/历史只读进个人详情 */
function handleOriginalRowClick(row: ContractOriginalSummaryItem) {
  if (isManagerView.value && !isHistoricalMode.value) {
    router.push(`/contracts/originals/${row.templateId}/participants`)
    return
  }

  if (row.myContractId) {
    goContractDetail(row.myContractId)
  }
}

/** 跳转到合同三级详情与存证历史页 */
function goContractDetail(contractId: number) {
  if (historicalOrgId.value) {
    router.push({
      path: `/contracts/detail/${contractId}`,
      query: {
        orgId: String(historicalOrgId.value)
      }
    })
    return
  }
  router.push(`/contracts/detail/${contractId}`)
}

/** 跳转到签约执行工作台 */
function goSignWorkspace(contractId: number, taskId?: number | null) {
  router.push({
    path: `/employee/sign/${contractId}`,
    query: taskId
      ? {
          taskId: String(taskId)
        }
      : undefined
  })
}

/** 跳转至发起签约页（可选预选合同原件） */
function goLaunchSigning(templateId?: number) {
  router.push({
    path: "/contracts/launch",
    query: templateId
      ? {
          templateId: String(templateId)
        }
      : undefined
  })
}

/** 准备企业印章选项并弹出盖章窗口（针对待盖章合同） */
async function openContractSealDialog(contract: ContractItem) {
  try {
    const [detailRes, sealRes] = await Promise.all([
      getContractDetailApi(contract.id),
      seals.value.length > 0 ? Promise.resolve({ data: seals.value }) : getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []

    const tasks = detailRes.data?.tasks || []
    const sealTask = tasks.find(t => t.taskStatus === "PENDING" && t.taskType === "SEAL_STAMP")
      || tasks.find(t => t.taskStatus === "PENDING")
    if (!sealTask) {
      ElMessage.warning("未找到该合同对应的待盖章任务，请进入详情页核查")
      return
    }

    const defaultSeal = seals.value.find(s => s.isDefault) || seals.value[0]
    sealTargetType.value = "CONTRACT"
    sealTargetTaskId.value = sealTask.id
    sealTargetAmendmentId.value = null
    sealTargetLabel.value = `${contract.contractNo} · ${contract.title}`
    selectedSealId.value = defaultSeal?.id
    sealComment.value = ""
    sealDialogVisible.value = true
  } catch {
    // 拦截器已统一提示
  }
}

/** 弹出企业盖章窗口（针对待盖章变更协议） */
async function openAmendmentSealDialog(row: ContractAmendmentItem) {
  if (seals.value.length === 0) {
    const sealRes = await getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []
  }
  const defaultSeal = seals.value.find(s => s.isDefault) || seals.value[0]
  sealTargetType.value = "AMENDMENT"
  sealTargetTaskId.value = null
  sealTargetAmendmentId.value = row.id
  sealTargetLabel.value = row.amendmentNo || `变更协议 #${row.id}`
  selectedSealId.value = defaultSeal?.id
  sealComment.value = ""
  sealDialogVisible.value = true
}

/** 执行企业盖章确认 */
async function handleConfirmSeal() {
  sealing.value = true
  try {
    if (sealTargetType.value === "CONTRACT" && sealTargetTaskId.value) {
      const res = await sealSignTaskApi(sealTargetTaskId.value, {
        sealId: selectedSealId.value,
        stampPage: 1,
        signComment: sealComment.value.trim() || undefined
      })
      ElMessage.success(`企业盖章成功（生成版本 v${res.data?.versionNo ?? "-"}）`)
    } else if (sealTargetType.value === "AMENDMENT" && sealTargetAmendmentId.value) {
      await sealAmendmentApi(sealTargetAmendmentId.value, {
        sealId: selectedSealId.value,
        comment: sealComment.value.trim() || undefined
      })
      ElMessage.success("变更协议已完成企业盖章，等待员工确认")
    }
    sealDialogVisible.value = false
    await loadAllActiveTabData()
  } catch {
    // 拦截器已统一提示
  } finally {
    sealing.value = false
  }
}

/** 打开发起合同变更弹窗 */
function openCreateAmendDialog() {
  createAmendForm.contractId = undefined
  createAmendForm.title = ""
  createAmendForm.reason = ""
  createAmendForm.changeSummary = ""
  createAmendForm.contentHtml = ""
  createAmendVisible.value = true
}

/** 提交新建合同变更协议 */
async function handleCreateAmendment() {
  if (!createAmendForm.contractId || !createAmendForm.reason.trim()) {
    ElMessage.warning("请选择目标合同并填写变更原因")
    return
  }

  creatingAmend.value = true
  try {
    await createAmendmentApi(createAmendForm.contractId, {
      reason: createAmendForm.reason.trim(),
      diffSummaryJson: createAmendForm.changeSummary.trim() || undefined,
      contentSummary: createAmendForm.contentHtml.trim() || createAmendForm.title.trim() || undefined
    })
    ElMessage.success("变更协议草稿已发起")
    createAmendVisible.value = false
    await loadSealAndAmendments()
    loadOriginals()
  } catch {
    // 拦截器已统一提示
  } finally {
    creatingAmend.value = false
  }
}

/** 查看变更协议详情抽屉 */
function openAmendDetail(row: ContractAmendmentItem) {
  currentAmendment.value = row
  amendDetailVisible.value = true
}

/** 渲染待办任务类型标签文案与色阶 */
function resolveTaskTypeMeta(taskType?: string): { label: string; type: "warning" | "info" | "success" } {
  if (taskType === "AMENDMENT_CONFIRM") {
    return {
      label: "变更确认",
      type: "warning"
    }
  }
  if (taskType === "SEAL_STAMP") {
    return {
      label: "企业盖章",
      type: "info"
    }
  }
  return {
    label: "合同签署",
    type: "success"
  }
}

watch(
  () => userStore.currentOrgId,
  (nextOrgId) => {
    if (nextOrgId && !isHistoricalMode.value) {
      selectedOrgKey.value = `active:${nextOrgId}`
      loadAllActiveTabData()
    }
  }
)

onMounted(async () => {
  if (!userStore.isOrgsLoaded) {
    await userStore.fetchMyOrgs().catch(() => undefined)
  }
  syncSelectedOrgKey()
  await loadAllActiveTabData()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          合同管理
        </h2>
        <p class="page-subtitle">
          统一管理合同原件、签署人员进度、个人待办、企业盖章与历史归档
        </p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="canLaunchContract"
          type="primary"
          :icon="Promotion"
          @click="goLaunchSigning()"
        >
          发起签约
        </el-button>
        <el-button
          v-if="canManageOriginal"
          :icon="Plus"
          @click="uploadDialogVisible = true"
        >
          新增合同原件
        </el-button>
      </div>
    </div>

    <el-card shadow="never" class="mb-4">
      <div class="filter-bar">
        <div class="filter-left">
          <el-select
            v-model="selectedOrgKey"
            placeholder="选择组织"
            style="width: 240px"
            @change="handleOrgFilterChange"
          >
            <el-option-group v-if="userStore.activeOrgs.length > 0" label="活跃组织">
              <el-option
                v-for="org in userStore.activeOrgs"
                :key="`active:${org.orgId}`"
                :label="org.orgName"
                :value="`active:${org.orgId}`"
              />
            </el-option-group>
            <el-option-group v-if="userStore.historicalOrgs.length > 0" label="历史离职组织（只读）">
              <el-option
                v-for="org in userStore.historicalOrgs"
                :key="`hist:${org.orgId}`"
                :label="`${org.orgName}（已离职）`"
                :value="`hist:${org.orgId}`"
              />
            </el-option-group>
          </el-select>

          <el-input
            v-model="keyword"
            placeholder="搜索原件名称 / 编码 / 性质"
            clearable
            style="width: 260px"
            @keyup.enter="loadOriginals"
            @clear="loadOriginals"
          />
          <el-button :icon="Search" @click="loadOriginals">
            查询
          </el-button>
          <el-button :icon="Refresh" :loading="loading || todoLoading || sealAmendLoading" @click="loadAllActiveTabData">
            刷新
          </el-button>
        </div>
        <div v-if="isHistoricalMode" class="readonly-pill">
          只读历史归档模式
        </div>
      </div>
    </el-card>

    <el-alert
      v-if="isHistoricalMode"
      type="info"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`正在查阅历史离职组织「${selectedHistoricalOrgName}」的个人合同归档（只读，仅展示本人曾参与签署的记录）。`"
    />

    <el-alert
      v-if="!selectedOrgKey && !userStore.hasActiveOrg"
      type="info"
      show-icon
      :closable="false"
      class="mb-4"
      title="当前账号暂无活跃组织或历史离职组织记录，可通过顶部切换器创建新组织或使用邀请码加入。"
    />

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载合同数据异常：${loadError}`"
    />

    <el-card v-if="selectedOrgKey || userStore.hasActiveOrg" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane :label="isManagerView ? '合同原件' : '我的合同原件'" name="originals">
          <!-- 管理者视图：按合同原件聚合 -->
          <el-table
            v-if="isManagerView"
            v-loading="loading"
            :data="originals"
            stripe
            empty-text="暂无合同原件，点击右上角「新增合同原件」开始"
            @row-click="handleOriginalRowClick"
          >
            <el-table-column label="合同原件名称" min-width="210">
              <template #default="{ row }">
                <div class="link-cell" @click.stop="router.push(`/contracts/originals/${row.templateId}/participants`)">
                  <span class="orig-name">{{ row.templateName }}</span>
                  <span class="orig-code mono-text">{{ row.templateCode }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="category" label="性质 / 类别" width="120">
              <template #default="{ row }">
                {{ row.category || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="版本" width="125">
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
            <el-table-column label="签名框" width="80">
              <template #default="{ row }">
                {{ row.signFieldCount ?? 0 }} 个
              </template>
            </el-table-column>
            <el-table-column label="已签 / 总份数" width="115">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.signedMemberCount ?? 0 }} / {{ row.totalContracts ?? 0 }}</span>
              </template>
            </el-table-column>
            <el-table-column label="待办汇总" min-width="190">
              <template #default="{ row }">
                <div class="badge-group">
                  <el-tag v-if="row.pendingSealCount" size="small" type="warning">
                    待盖章 {{ row.pendingSealCount }}
                  </el-tag>
                  <el-tag v-if="row.pendingSignCount" size="small" type="primary">
                    待签 {{ row.pendingSignCount }}
                  </el-tag>
                  <el-tag v-if="row.pendingAmendmentCount" size="small" type="danger">
                    待变更 {{ row.pendingAmendmentCount }}
                  </el-tag>
                  <span v-if="!row.pendingSealCount && !row.pendingSignCount && !row.pendingAmendmentCount" class="muted-text">
                    无待办
                  </span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="最近动态" width="165">
              <template #default="{ row }">
                {{ row.latestActivityAt || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <el-button
                  link
                  type="primary"
                  :icon="User"
                  @click.stop="router.push(`/contracts/originals/${row.templateId}/participants`)"
                >
                  人员列表
                </el-button>
                <el-button
                  link
                  type="primary"
                  @click.stop="openVersionDrawer(row.templateId)"
                >
                  版本与画框
                </el-button>
                <el-button
                  v-if="canLaunchContract && row.latestPublishedVersionId"
                  link
                  type="success"
                  @click.stop="goLaunchSigning(row.templateId)"
                >
                  发起签约
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <!-- 员工或历史只读视图：仅展示本人已签/待签原件 -->
          <el-table
            v-else
            v-loading="loading"
            :data="originals"
            stripe
            :empty-text="isHistoricalMode ? '您在该历史组织暂无签署记录' : '暂无与您相关的合同原件'"
            @row-click="handleOriginalRowClick"
          >
            <el-table-column label="合同原件名称" min-width="210">
              <template #default="{ row }">
                <div class="link-cell" @click.stop="row.myContractId && goContractDetail(row.myContractId)">
                  <span class="orig-name">{{ row.templateName }}</span>
                  <span class="orig-code mono-text">{{ row.templateCode }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="category" label="性质 / 类别" width="120">
              <template #default="{ row }">
                {{ row.category || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="我的合同编号" width="180">
              <template #default="{ row }">
                <span class="mono-text">{{ row.myContractNo || (row.myContractId ? `#${row.myContractId}` : "-") }}</span>
              </template>
            </el-table-column>
            <el-table-column label="版本" width="80">
              <template #default="{ row }">
                v{{ row.myCurrentVersionNo ?? row.latestPublishedVersionNo ?? 1 }}
              </template>
            </el-table-column>
            <el-table-column label="状态" width="130">
              <template #default="{ row }">
                <StatusTag v-if="row.myContractStatus" kind="contract" :value="row.myContractStatus" />
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="变更次数" width="90">
              <template #default="{ row }">
                {{ row.myAmendmentCount ?? 0 }} 次
              </template>
            </el-table-column>
            <el-table-column label="最近动态" width="165">
              <template #default="{ row }">
                {{ row.latestActivityAt || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="!isHistoricalMode && row.myPendingTaskId && row.myContractId"
                  type="primary"
                  size="small"
                  :icon="EditPen"
                  @click.stop="goSignWorkspace(row.myContractId, row.myPendingTaskId)"
                >
                  {{ row.myPendingTaskType === "AMENDMENT_CONFIRM" ? "去确认变更" : "去签署" }}
                </el-button>
                <el-button
                  v-if="row.myContractId"
                  link
                  type="primary"
                  :icon="View"
                  @click.stop="goContractDetail(row.myContractId)"
                >
                  查看历史
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane
          v-if="!isHistoricalMode && userStore.hasActiveOrg"
          :label="`待我处理 (${myTasks.length})`"
          name="todo"
        >
          <el-table
            v-loading="todoLoading"
            :data="myTasks"
            stripe
            empty-text="当前组织下暂无待我处理的任务"
          >
            <el-table-column prop="taskNo" label="任务编号" width="185" />
            <el-table-column label="任务类型" width="110">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="resolveTaskTypeMeta(row.taskType).type">
                  {{ resolveTaskTypeMeta(row.taskType).label }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="合同编号" width="180">
              <template #default="{ row }">
                <span class="mono-text">{{ taskContractMap.get(row.contractId)?.contractNo || `合同 #${row.contractId}` }}</span>
              </template>
            </el-table-column>
            <el-table-column label="合同标题" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                {{ taskContractMap.get(row.contractId)?.title || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="顺位" width="75">
              <template #default="{ row }">
                #{{ row.signOrder }}
              </template>
            </el-table-column>
            <el-table-column label="任务状态" width="120">
              <template #default="{ row }">
                <StatusTag kind="task" :value="row.taskStatus" />
              </template>
            </el-table-column>
            <el-table-column prop="dueAt" label="截止时间" width="165">
              <template #default="{ row }">
                {{ row.dueAt || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="160" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="row.taskType === 'SEAL_STAMP'"
                  type="warning"
                  size="small"
                  :icon="Stamp"
                  @click="goContractDetail(row.contractId)"
                >
                  前往盖章
                </el-button>
                <el-button
                  v-else
                  type="primary"
                  size="small"
                  :icon="EditPen"
                  @click="goSignWorkspace(row.contractId, row.id)"
                >
                  {{ row.taskType === "AMENDMENT_CONFIRM" ? "去确认" : "去签署" }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane
          v-if="isManagerView && !isHistoricalMode"
          :label="`待办盖章与变更 (${pendingSealContracts.length + amendments.length})`"
          name="sealAmend"
        >
          <div v-loading="sealAmendLoading">
            <div class="sub-section-head">
              <h3 class="sub-section-title">
                待企业盖章合同（{{ pendingSealContracts.length }}）
              </h3>
            </div>
            <el-table
              :data="pendingSealContracts"
              stripe
              class="mb-6"
              empty-text="暂无待企业盖章合同"
            >
              <el-table-column prop="contractNo" label="合同编号" width="185" />
              <el-table-column prop="title" label="合同标题" min-width="200" show-overflow-tooltip />
              <el-table-column prop="contractType" label="合同性质" width="130">
                <template #default="{ row }">
                  {{ row.contractType || "-" }}
                </template>
              </el-table-column>
              <el-table-column label="状态" width="125">
                <template #default="{ row }">
                  <StatusTag kind="contract" :value="row.status" />
                </template>
              </el-table-column>
              <el-table-column prop="updatedAt" label="更新时间" width="165" />
              <el-table-column label="操作" width="170" fixed="right">
                <template #default="{ row }">
                  <el-button
                    v-if="canSeal"
                    link
                    type="warning"
                    :icon="Stamp"
                    @click="openContractSealDialog(row as ContractItem)"
                  >
                    企业盖章
                  </el-button>
                  <el-button link type="primary" @click="goContractDetail(row.id)">
                    详情
                  </el-button>
                </template>
              </el-table-column>
            </el-table>

            <div class="sub-section-head">
              <h3 class="sub-section-title">
                变更协议记录（{{ amendments.length }}）
              </h3>
              <div class="sub-section-actions">
                <el-select
                  v-model="amendmentStatusFilter"
                  placeholder="协议状态筛选"
                  clearable
                  style="width: 165px"
                  @change="loadSealAndAmendments"
                >
                  <el-option label="草稿" value="DRAFT" />
                  <el-option label="待企业盖章" value="PENDING_SEAL" />
                  <el-option label="待员工确认" value="PENDING_EMPLOYEE" />
                  <el-option label="企业已盖章" value="SEALED" />
                  <el-option label="已生效上链" value="APPROVED" />
                  <el-option label="员工已拒绝" value="REJECTED" />
                </el-select>
                <el-button
                  v-if="canAmend"
                  type="primary"
                  size="small"
                  :icon="Plus"
                  @click="openCreateAmendDialog"
                >
                  发起变更
                </el-button>
              </div>
            </div>
            <el-table :data="amendments" stripe empty-text="暂无变更协议记录">
              <el-table-column label="变更编号" width="165">
                <template #default="{ row }">
                  {{ row.amendmentNo || `AMD-#${row.id}` }}
                </template>
              </el-table-column>
              <el-table-column label="关联合同" width="150">
                <template #default="{ row }">
                  <el-button link type="primary" @click="goContractDetail(row.contractId)">
                    {{ row.contractNo || `#${row.contractId}` }}
                  </el-button>
                </template>
              </el-table-column>
              <el-table-column label="变更标题 / 原因" min-width="200" show-overflow-tooltip>
                <template #default="{ row }">
                  {{ row.title || row.reason || "-" }}
                </template>
              </el-table-column>
              <el-table-column label="版本演进" width="135">
                <template #default="{ row }">
                  <span v-if="row.baseVersionNo || row.newVersionNo">
                    v{{ row.baseVersionNo ?? "-" }} → v{{ row.newVersionNo ?? "-" }}
                  </span>
                  <span v-else-if="row.baseVersionId || row.proposedVersionId">
                    #{{ row.baseVersionId ?? "-" }} → #{{ row.proposedVersionId ?? "-" }}
                  </span>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <el-table-column label="协议状态" width="125">
                <template #default="{ row }">
                  <StatusTag kind="amendment" :value="row.decision || row.status" />
                </template>
              </el-table-column>
              <el-table-column label="前序存证 ID" width="145">
                <template #default="{ row }">
                  <span class="mono-text">{{ formatShortHash(row.prevEvidenceId || undefined, 8, 6) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="createdAt" label="发起时间" width="165" />
              <el-table-column label="操作" width="170" fixed="right">
                <template #default="{ row }">
                  <el-button
                    v-if="canSeal && (row.status === 'DRAFT' || row.status === 'PENDING_SEAL' || row.decision === 'PENDING_SEAL')"
                    link
                    type="warning"
                    :icon="Stamp"
                    @click="openAmendmentSealDialog(row as ContractAmendmentItem)"
                  >
                    企业盖章
                  </el-button>
                  <el-button link type="primary" @click="openAmendDetail(row as ContractAmendmentItem)">
                    详情
                  </el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>
      </el-tabs>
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

    <el-dialog v-model="sealDialogVisible" title="使用组织电子印章盖章" width="460px">
      <div class="mb-3 muted-text">
        盖章目标：{{ sealTargetLabel }}
      </div>
      <el-form label-position="top">
        <el-form-item label="选择组织电子印章">
          <el-select v-model="selectedSealId" clearable placeholder="使用组织默认印章" class="w-full">
            <el-option
              v-for="seal in seals"
              :key="seal.id"
              :label="`${seal.sealName} (${seal.sealType || '印章'})`"
              :value="seal.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="盖章备注（选填）">
          <el-input v-model="sealComment" placeholder="如：组织确认加盖合同专用章" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sealDialogVisible = false">
          取消
        </el-button>
        <el-button type="warning" :loading="sealing" @click="handleConfirmSeal">
          确认盖章
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="createAmendVisible" title="发起合同变更协议" width="580px">
      <el-form label-width="100px">
        <el-form-item label="目标合同" required>
          <el-select v-model="createAmendForm.contractId" filterable placeholder="选择要变更的合同" class="w-full">
            <el-option
              v-for="item in allContractsForAmend"
              :key="item.id"
              :label="`${item.contractNo} · ${item.title} (${item.status})`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="变更标题">
          <el-input v-model="createAmendForm.title" placeholder="例如：2026 年度补充协议" />
        </el-form-item>
        <el-form-item label="变更原因" required>
          <el-input v-model="createAmendForm.reason" placeholder="例如：条款调整或岗位变化" />
        </el-form-item>
        <el-form-item label="变更摘要">
          <el-input v-model="createAmendForm.changeSummary" type="textarea" :rows="2" placeholder="简述本次补充条款内容" />
        </el-form-item>
        <el-form-item label="补充条款正文">
          <el-input v-model="createAmendForm.contentHtml" type="textarea" :rows="4" placeholder="输入补充协议正文或 HTML（选填）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createAmendVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creatingAmend" @click="handleCreateAmendment">
          提交草稿
        </el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="amendDetailVisible" title="变更协议详情" size="520px">
      <template v-if="currentAmendment">
        <div class="mb-3 badge-group">
          <StatusTag kind="amendment" :value="currentAmendment.decision || currentAmendment.status" />
          <ChainModeBadge v-if="currentAmendment.chainMode" :mode="currentAmendment.chainMode" />
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="变更编号">
            {{ currentAmendment.amendmentNo || `#${currentAmendment.id}` }}
          </el-descriptions-item>
          <el-descriptions-item label="关联合同">
            {{ currentAmendment.contractNo || `#${currentAmendment.contractId}` }} {{ currentAmendment.contractTitle || "" }}
          </el-descriptions-item>
          <el-descriptions-item label="变更标题">
            {{ currentAmendment.title || currentAmendment.reason || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="变更原因 / 摘要">
            {{ currentAmendment.reason || "-" }} / {{ currentAmendment.changeSummary || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="版本演进">
            v{{ currentAmendment.baseVersionNo ?? "-" }} → v{{ currentAmendment.newVersionNo ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="员工决策">
            {{ currentAmendment.employeeDecision || "待处理" }}
            <span v-if="currentAmendment.employeeComment"> · {{ currentAmendment.employeeComment }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="前序存证 ID">
            <span class="mono-text">{{ currentAmendment.prevEvidenceId || "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="协议文件哈希">
            <span class="mono-text">{{ currentAmendment.fileHash || "-" }}</span>
            <el-button
              v-if="currentAmendment.fileHash"
              link
              type="primary"
              size="small"
              @click="copyToClipboard(currentAmendment.fileHash, '协议文件哈希')"
            >
              复制
            </el-button>
          </el-descriptions-item>
          <el-descriptions-item label="交易哈希">
            <span class="mono-text">{{ currentAmendment.txHash || "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="区块高度">
            {{ currentAmendment.blockNumber ?? "-" }}
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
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
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.filter-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.readonly-pill {
  padding: 4px 10px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 500;
  color: var(--z-ink-muted);
  background-color: var(--z-muted);
  border: 1px solid var(--z-border);
}

.link-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  cursor: pointer;
}

.orig-name {
  font-weight: 600;
  color: var(--z-ink);
}

.orig-code {
  font-size: 11px;
  color: var(--z-ink-muted);
}

.badge-group {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.muted-text {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.sub-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}

.sub-section-title {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.sub-section-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
