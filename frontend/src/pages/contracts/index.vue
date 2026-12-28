<script lang="ts" setup>
import type {
  ContractAmendmentItem,
  ContractItem,
  ContractSignerPairItem,
  SealItem,
  SignTaskItem
} from "@@/types/domain"
import { createAmendmentApi, getAmendmentsApi, sealAmendmentApi } from "@@/apis/amendments"
import {
  getContractDetailApi,
  getContractListApi,
  getContractSignerPairsApi
} from "@@/apis/contracts"
import { getMySignTasksApi, sealSignTaskApi } from "@@/apis/employee"
import { getSealsApi } from "@@/apis/seals"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import {
  Edit,
  EditPen,
  FolderOpened,
  Plus,
  Promotion,
  Refresh,
  Search,
  Stamp,
  View
} from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const keyword = ref("")
const statusFilter = ref("")
const activeTab = ref<"pairs" | "todo" | "sealAmend">("pairs")

const loading = ref(false)
const loadError = ref("")
const signerPairs = ref<ContractSignerPairItem[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const todoLoading = ref(false)
const myTasks = ref<SignTaskItem[]>([])
const taskContractMap = ref<Map<number, ContractItem>>(new Map())

const sealAmendLoading = ref(false)
const pendingSealContracts = ref<ContractItem[]>([])
const allContractsForAmend = ref<ContractItem[]>([])
const amendments = ref<ContractAmendmentItem[]>([])
const amendmentStatusFilter = ref("")
const seals = ref<SealItem[]>([])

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
const createAmendPresetLabel = ref("")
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

const isManagerView = computed(() => {
  return userStore.hasActiveOrg && userStore.permissions.includes("contract:view_all")
})

const canLaunchContract = computed(() => {
  return userStore.hasActiveOrg && userStore.permissions.includes("contract:launch")
})

const canViewOriginals = computed(() => {
  if (!userStore.hasActiveOrg) {
    return false
  }
  const allowed = ["template:view", "template:draft", "template:publish", "contract:view_all"]
  return allowed.some(code => userStore.permissions.includes(code))
})

const canSeal = computed(() => {
  return userStore.hasActiveOrg && userStore.permissions.includes("seal:company_stamp")
})

const canAmend = computed(() => {
  return userStore.hasActiveOrg && userStore.permissions.includes("contract:amend")
})

const CONTRACT_STATUS_LABELS: Record<string, string> = {
  DRAFT: "草稿",
  PENDING_SEAL: "待企业盖章",
  PENDING_EMPLOYEE_SIGN: "待员工签署",
  SIGNED: "已签署",
  ON_CHAIN: "已上链存证",
  REJECTED: "已拒签",
  EXPIRED: "已过期",
  REVOKED: "已撤销"
}

const EMPLOYEE_DECISION_LABELS: Record<string, string> = {
  ACCEPTED: "已同意",
  APPROVED: "已同意",
  REJECTED: "已拒绝",
  PENDING: "待处理",
  PENDING_EMPLOYEE: "待处理",
  PENDING_SEAL: "待盖章"
}

/** 将合同状态枚举转换为中文业务标签 */
function formatContractStatusLabel(status?: string | null): string {
  if (!status) {
    return "未知状态"
  }
  return CONTRACT_STATUS_LABELS[status.toUpperCase()] || "处理中"
}

/** 将员工变更决策枚举转换为中文业务标签 */
function formatEmployeeDecisionLabel(decision?: string | null): string {
  if (!decision) {
    return "待处理"
  }
  return EMPLOYEE_DECISION_LABELS[decision.toUpperCase()] || "待处理"
}

const amendContractOptions = computed(() => {
  const options = allContractsForAmend.value.map(item => ({
    id: item.id,
    label: `${item.contractNo} · ${item.title}（${formatContractStatusLabel(item.status)}）`
  }))
  const presetId = createAmendForm.contractId
  if (presetId && !options.some(opt => opt.id === presetId)) {
    options.unshift({
      id: presetId,
      label: createAmendPresetLabel.value || `合同 #${presetId}`
    })
  }
  return options
})

/** 获取签约人头像占位首字符 */
function getAvatarInitial(name?: string | null, username?: string | null): string {
  return (name || username || "签").trim().slice(0, 1).toUpperCase()
}

/** 格式化签约人部门与工号副行文本 */
function formatSignerSubline(row: ContractSignerPairItem): string {
  return [row.deptName, row.employeeNo].filter(Boolean).join(" · ")
}

/** 格式化迭代次数下的变更与多份记录副行文本 */
function formatIterationSubline(row: ContractSignerPairItem): string {
  const parts: string[] = []
  if ((row.amendmentCount || 0) > 0) {
    parts.push(`含 ${row.amendmentCount} 次变更`)
  }
  if ((row.contractCount || 1) > 1) {
    parts.push(`共 ${row.contractCount} 份记录`)
  }
  return parts.join(" · ")
}

/** 解析待处理任务角标文案与色阶 */
function resolvePendingTaskMeta(taskType?: string | null): {
  label: string
  type: "warning" | "primary" | "danger" | "info"
} {
  if (taskType === "SEAL_STAMP") {
    return {
      label: "待盖章",
      type: "warning"
    }
  }
  if (taskType === "AMENDMENT_CONFIRM") {
    return {
      label: "待变更",
      type: "danger"
    }
  }
  if (taskType === "EMPLOYEE_SIGN") {
    return {
      label: "待签",
      type: "primary"
    }
  }
  return {
    label: "待处理",
    type: "info"
  }
}

/** 加载当前活跃组织的签约记录扁平分页列表 */
async function loadSignerPairs() {
  if (!userStore.hasActiveOrg || !userStore.currentOrgId) {
    signerPairs.value = []
    total.value = 0
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await getContractSignerPairsApi({
      keyword: keyword.value.trim() || undefined,
      status: statusFilter.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    const payload = res.data
    signerPairs.value = Array.isArray(payload?.records) ? payload.records : []
    total.value = Number(payload?.total ?? signerPairs.value.length)
  } catch (error) {
    signerPairs.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载签约记录失败"
  } finally {
    loading.value = false
  }
}

/** 按筛选条件重置页码并查询签约记录 */
function handleSearch() {
  pageNum.value = 1
  if (activeTab.value !== "pairs") {
    activeTab.value = "pairs"
  }
  loadSignerPairs()
}

/** 加载当前用户的待处理任务（签署 / 变更确认 / 盖章） */
async function loadMyPendingTasks() {
  if (!userStore.hasActiveOrg) {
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
  if (!isManagerView.value || !userStore.hasActiveOrg) {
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
  await loadSignerPairs()
  if (!userStore.hasActiveOrg) {
    return
  }
  await loadMyPendingTasks()
  if (isManagerView.value) {
    await loadSealAndAmendments()
  }
}

/** 切换 Tab 时按需刷新数据 */
function handleTabChange() {
  if (activeTab.value === "pairs") {
    loadSignerPairs()
  } else if (activeTab.value === "todo") {
    loadMyPendingTasks()
  } else if (activeTab.value === "sealAmend") {
    loadSealAndAmendments()
  }
}

/** 将印章类型枚举映射为中文标签 */
function formatSealTypeLabel(sealType?: string | null): string {
  const map: Record<string, string> = {
    OFFICIAL: "企业公章",
    CONTRACT: "合同专用章",
    LEGAL_REP: "法人名章",
    PERSONAL_SIGN: "手写签名章"
  }
  if (!sealType) {
    return "印章"
  }
  return map[sealType.toUpperCase()] || "印章"
}

/** 跳转到合同详情与存证历史页 */
function goContractDetail(contractId: number) {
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
function openCreateAmendDialog(row?: ContractSignerPairItem) {
  createAmendForm.contractId = row?.contractId
  createAmendPresetLabel.value = row ? `${row.contractNo} · ${row.title}（${formatContractStatusLabel(row.status)}）` : ""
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
    loadSignerPairs()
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
    if (nextOrgId) {
      activeTab.value = "pairs"
      pageNum.value = 1
      loadAllActiveTabData()
    }
  }
)

onMounted(async () => {
  if (!userStore.isOrgsLoaded) {
    await userStore.fetchMyOrgs().catch(() => undefined)
  }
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
          扁平查看签约记录与个人待办，直达合同详情、企业盖章与变更协议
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
          v-if="canViewOriginals"
          :icon="FolderOpened"
          @click="router.push('/contracts/originals')"
        >
          原件管理
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="!userStore.hasActiveOrg"
      type="info"
      show-icon
      :closable="false"
      class="mb-4"
      title="当前账号暂无活跃工作组织，可通过顶部切换器创建新组织或使用邀请码加入。"
    />

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载合同数据异常：${loadError}`"
    />

    <el-card v-if="userStore.hasActiveOrg" shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="搜索姓名 / @账号 / 模板名称 / 合同编号"
            clearable
            class="toolbar-input"
            :prefix-icon="Search"
            @keyup.enter="handleSearch"
            @clear="handleSearch"
          />
          <el-select
            v-model="statusFilter"
            placeholder="合同状态"
            clearable
            class="toolbar-select"
            @change="handleSearch"
          >
            <el-option label="草稿" value="DRAFT" />
            <el-option label="待企业盖章" value="PENDING_SEAL" />
            <el-option label="待员工签署" value="PENDING_EMPLOYEE_SIGN" />
            <el-option label="已签署" value="SIGNED" />
            <el-option label="已上链存证" value="ON_CHAIN" />
            <el-option label="已拒签" value="REJECTED" />
            <el-option label="已过期" value="EXPIRED" />
            <el-option label="已撤销" value="REVOKED" />
          </el-select>
          <el-button :icon="Search" @click="handleSearch">
            查询
          </el-button>
        </div>
        <el-button :icon="Refresh" :loading="loading || todoLoading || sealAmendLoading" @click="loadAllActiveTabData">
          刷新
        </el-button>
      </div>

      <el-tabs v-model="activeTab" class="flush-tabs" @tab-change="handleTabChange">
        <el-tab-pane label="签约记录" name="pairs">
          <el-table
            v-loading="loading"
            :data="signerPairs"
            class="contracts-table"
            empty-text="暂无签约记录"
            @row-click="(row: ContractSignerPairItem) => goContractDetail(row.contractId)"
          >
            <el-table-column label="签约人" min-width="200">
              <template #default="{ row }">
                <div class="signer-cell">
                  <el-avatar
                    :size="32"
                    :src="resolvePublicAssetUrl(row.employeeAvatarUrl) || undefined"
                    class="signer-avatar"
                  >
                    {{ getAvatarInitial(row.employeeName, row.employeeUsername) }}
                  </el-avatar>
                  <div class="signer-info">
                    <div class="signer-line">
                      <span class="signer-name">{{ row.employeeName || row.employeeUsername || "-" }}</span>
                      <span v-if="row.employeeUsername" class="signer-username">@{{ row.employeeUsername }}</span>
                    </div>
                    <span v-if="formatSignerSubline(row as ContractSignerPairItem)" class="muted-text">
                      {{ formatSignerSubline(row as ContractSignerPairItem) }}
                    </span>
                  </div>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="合同模板 / 编号" min-width="220">
              <template #default="{ row }">
                <div class="link-cell" :title="row.contractNo">
                  <span class="orig-name">{{ row.templateName || row.title || "-" }}</span>
                  <span class="orig-code mono-text">{{ row.templateCode || row.contractNo || "-" }}</span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="状态与存证" width="165">
              <template #default="{ row }">
                <div class="status-cell">
                  <StatusTag kind="contract" :value="row.status" />
                  <el-tag
                    v-if="row.pendingTaskType"
                    size="small"
                    effect="plain"
                    :type="resolvePendingTaskMeta(row.pendingTaskType).type"
                  >
                    {{ resolvePendingTaskMeta(row.pendingTaskType).label }}
                  </el-tag>
                  <span v-else-if="row.chainStatus === 'CONFIRMED'" class="chain-subtle-label">
                    已上链
                  </span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="迭代 / 变更" width="125">
              <template #default="{ row }">
                <div class="iter-cell">
                  <span class="iter-main tabular-nums">{{ row.iterationCount || 1 }} 次迭代</span>
                  <span v-if="formatIterationSubline(row as ContractSignerPairItem)" class="muted-text">
                    {{ formatIterationSubline(row as ContractSignerPairItem) }}
                  </span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="最近动态" width="165">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.updatedAt || row.createdAt || "-" }}</span>
              </template>
            </el-table-column>

            <el-table-column label="操作" width="175" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="canAmend && (row.status === 'SIGNED' || row.status === 'ON_CHAIN')"
                  link
                  type="primary"
                  :icon="Edit"
                  @click.stop="openCreateAmendDialog(row as ContractSignerPairItem)"
                >
                  发起变更
                </el-button>
                <el-button
                  link
                  type="primary"
                  :icon="View"
                  @click.stop="goContractDetail(row.contractId)"
                >
                  查看详情
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="total > 0" class="table-pager">
            <el-pagination
              v-model:current-page="pageNum"
              v-model:page-size="pageSize"
              :page-sizes="[10, 20, 50]"
              :total="total"
              layout="total, sizes, prev, pager, next"
              @current-change="loadSignerPairs"
              @size-change="handleSearch"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane
          v-if="userStore.hasActiveOrg"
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
          v-if="isManagerView"
          :label="`待办盖章与变更 (${pendingSealContracts.length + amendments.length})`"
          name="sealAmend"
        >
          <div v-loading="sealAmendLoading" class="tab-padded">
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
                  class="toolbar-select"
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
                  @click="openCreateAmendDialog()"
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
              :label="`${seal.sealName}（${formatSealTypeLabel(seal.sealType)}）`"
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
              v-for="item in amendContractOptions"
              :key="item.id"
              :label="item.label"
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
            {{ formatEmployeeDecisionLabel(currentAmendment.employeeDecision) }}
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

.flush-tabs {
  :deep(.el-tabs__header) {
    margin: 0;
    padding: 0 16px;
  }
}

.tab-padded {
  padding: 16px;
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

.signer-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.signer-avatar {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  background-color: var(--z-avatar-bg);
  color: var(--z-avatar-fg);
}

.signer-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.signer-line {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px;
}

.signer-name {
  font-weight: 600;
  color: var(--z-ink);
}

.signer-username {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.status-cell {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.chain-subtle-label {
  font-size: 11.5px;
  color: var(--z-success-fg);
}

.iter-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.iter-main {
  font-weight: 500;
  color: var(--z-ink);
}

:deep(.contracts-table) {
  tbody tr {
    cursor: pointer;
  }
}

.sub-section-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
