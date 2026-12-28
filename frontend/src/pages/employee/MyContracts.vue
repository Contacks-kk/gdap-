<script lang="ts" setup>
import type { ContractAmendmentItem, ContractItem, SignTaskItem, SignTaskStatus } from "@@/types/domain"
import { employeeDecisionAmendmentApi, getAmendmentsApi } from "@@/apis/amendments"
import { getContractListApi } from "@@/apis/contracts"
import { getMySignTasksApi } from "@@/apis/employee"
import SignaturePad from "@@/components/SignaturePad/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { openNotificationDrawer } from "@@/composables/useNotificationStream"
import { Bell, Check, Close, EditPen, Refresh, View } from "@element-plus/icons-vue"

const router = useRouter()

const activeTab = ref<"PENDING" | "COMPLETED" | "ALL" | "AMENDMENTS">("PENDING")
const loading = ref(false)
const loadError = ref("")
const keyword = ref("")
const tasks = ref<SignTaskItem[]>([])
const contractMap = ref<Map<number, ContractItem>>(new Map())

const amendmentsLoading = ref(false)
const amendments = ref<ContractAmendmentItem[]>([])

const decisionDialogVisible = ref(false)
const decisionSubmitting = ref(false)
const targetAmendment = ref<ContractAmendmentItem | null>(null)
const decisionType = ref<"ACCEPTED" | "REJECTED">("ACCEPTED")
const decisionComment = ref("")
const decisionSigUrl = ref("")

interface EnrichedSignTask extends SignTaskItem {
  contract?: ContractItem
}

const enrichedTasks = computed<EnrichedSignTask[]>(() => {
  const term = keyword.value.trim().toLowerCase()
  return tasks.value
    .map(task => ({
      ...task,
      contract: contractMap.value.get(task.contractId)
    }))
    .filter((item) => {
      if (!term) {
        return true
      }
      return item.taskNo.toLowerCase().includes(term)
        || String(item.contractId).includes(term)
        || (item.contract?.contractNo || "").toLowerCase().includes(term)
        || (item.contract?.title || "").toLowerCase().includes(term)
    })
})

const EMPLOYEE_DECISION_LABELS: Record<string, string> = {
  ACCEPTED: "已同意",
  APPROVED: "已同意",
  REJECTED: "已拒绝",
  PENDING: "待处理",
  PENDING_EMPLOYEE: "待处理",
  PENDING_SEAL: "待盖章"
}

/** 将变更决定枚举映射为中文业务标签 */
function formatEmployeeDecisionLabel(decision?: string | null): string {
  if (!decision) {
    return "待处理"
  }
  return EMPLOYEE_DECISION_LABELS[decision.toUpperCase()] || "待处理"
}

/** 加载当前用户的签署任务及关联合同基础信息 */
async function loadMyTasks() {
  loading.value = true
  loadError.value = ""
  try {
    const statusParam: SignTaskStatus | undefined = activeTab.value === "ALL" || activeTab.value === "AMENDMENTS"
      ? undefined
      : activeTab.value

    const [taskRes, contractRes] = await Promise.all([
      getMySignTasksApi({
        taskStatus: statusParam
      }),
      getContractListApi({
        pageNum: 1,
        pageSize: 100
      }).catch(() => ({ data: { records: [] as ContractItem[] } }))
    ])

    tasks.value = Array.isArray(taskRes.data) ? taskRes.data : []

    const nextMap = new Map<number, ContractItem>()
    for (const c of contractRes.data?.records || []) {
      nextMap.set(c.id, c)
    }
    contractMap.value = nextMap
  } catch (error) {
    tasks.value = []
    loadError.value = error instanceof Error ? error.message : "加载我的签署任务失败"
  } finally {
    loading.value = false
  }
}

/** 加载当前用户的合同变更确认协议列表 */
async function loadAmendments() {
  amendmentsLoading.value = true
  loadError.value = ""
  try {
    const res = await getAmendmentsApi()
    amendments.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    amendments.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同变更确认列表失败"
  } finally {
    amendmentsLoading.value = false
  }
}

/** 切换标签页时加载对应数据 */
function handleTabChange() {
  if (activeTab.value === "AMENDMENTS") {
    loadAmendments()
  } else {
    loadMyTasks()
  }
}

/** 刷新当前标签数据 */
function handleRefresh() {
  handleTabChange()
}

/** 进入合同在线预览与手写签名页面 */
function openSignWorkspace(row: EnrichedSignTask) {
  router.push({
    path: `/employee/sign/${row.contractId}`,
    query: {
      taskId: String(row.id)
    }
  })
}

/** 打开变更协议同意/拒绝确认弹窗 */
function openDecisionDialog(row: ContractAmendmentItem, type: "ACCEPTED" | "REJECTED") {
  targetAmendment.value = row
  decisionType.value = type
  decisionComment.value = ""
  decisionSigUrl.value = ""
  decisionDialogVisible.value = true
}

/** 提交员工对变更协议的决定 */
async function submitAmendmentDecision() {
  if (!targetAmendment.value) {
    return
  }
  if (decisionType.value === "REJECTED" && !decisionComment.value.trim()) {
    ElMessage.warning("拒绝变更时请填写异议说明")
    return
  }

  decisionSubmitting.value = true
  try {
    await employeeDecisionAmendmentApi(targetAmendment.value.id, {
      decision: decisionType.value,
      comment: decisionComment.value.trim() || undefined,
      signatureImageBase64: decisionType.value === "ACCEPTED" ? (decisionSigUrl.value || undefined) : undefined
    })
    ElMessage.success(decisionType.value === "ACCEPTED" ? "已同意变更协议并提交存证" : "已拒绝变更协议")
    decisionDialogVisible.value = false
    loadAmendments()
  } catch {
    // 拦截器已统一提示
  } finally {
    decisionSubmitting.value = false
  }
}

onMounted(() => {
  loadMyTasks()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          我的劳动合同与变更确认
        </h2>
        <p class="page-subtitle">
          查阅分配给本人的顺序签署任务与合同变更协议，完成在线审阅、手写签名与链上存证确认
        </p>
      </div>
      <el-button :icon="Bell" @click="openNotificationDrawer">
        站内通知信箱
      </el-button>
    </div>

    <el-card shadow="never" class="table-flush-card">
      <el-tabs v-model="activeTab" class="flush-tabs" @tab-change="handleTabChange">
        <el-tab-pane label="待我签署" name="PENDING" />
        <el-tab-pane label="已完成签署" name="COMPLETED" />
        <el-tab-pane label="全部任务" name="ALL" />
        <el-tab-pane label="变更确认" name="AMENDMENTS" />
      </el-tabs>

      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-if="activeTab !== 'AMENDMENTS'"
            v-model="keyword"
            placeholder="筛选任务编号 / 合同编号 / 合同标题"
            clearable
            class="toolbar-input"
          />
        </div>
        <el-button :icon="Refresh" :loading="loading || amendmentsLoading" @click="handleRefresh">
          刷新
        </el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mx-4 mt-3"
        :title="`暂未拉取到数据：${loadError}`"
      />

      <el-table
        v-if="activeTab !== 'AMENDMENTS'"
        v-loading="loading"
        :data="enrichedTasks"
        stripe
        empty-text="当前分类下暂无签署任务"
      >
        <el-table-column prop="taskNo" label="任务编号" min-width="155" show-overflow-tooltip />
        <el-table-column label="任务类型" width="95">
          <template #default="{ row }">
            <el-tag
              size="small"
              effect="plain"
              :type="row.taskType === 'AMENDMENT_CONFIRM' ? 'warning' : (row.taskType === 'SEAL_STAMP' ? 'info' : 'success')"
            >
              {{ row.taskType === 'AMENDMENT_CONFIRM' ? '变更确认' : (row.taskType === 'SEAL_STAMP' ? '企业盖章' : '合同签署') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="合同编号" min-width="155" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono-text">{{ row.contract?.contractNo || `合同 #${row.contractId}` }}</span>
          </template>
        </el-table-column>
        <el-table-column label="合同标题" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.contract?.title || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="顺位" width="66">
          <template #default="{ row }">
            #{{ row.signOrder }}
          </template>
        </el-table-column>
        <el-table-column label="任务状态" width="105">
          <template #default="{ row }">
            <StatusTag kind="task" :value="row.taskStatus" />
          </template>
        </el-table-column>
        <el-table-column label="合同状态" width="110">
          <template #default="{ row }">
            <StatusTag v-if="row.contract?.status" kind="contract" :value="row.contract.status" />
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="dueAt" label="签署截止" width="152">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.dueAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="completedAt" label="完成时间" width="152">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.completedAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="136" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.taskStatus === 'PENDING'"
              type="primary"
              size="small"
              :icon="EditPen"
              @click="openSignWorkspace(row as EnrichedSignTask)"
            >
              预览并签署
            </el-button>
            <el-button
              v-else
              link
              type="primary"
              :icon="View"
              @click="openSignWorkspace(row as EnrichedSignTask)"
            >
              查看详情与存证
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-table
        v-else
        v-loading="amendmentsLoading"
        :data="amendments"
        stripe
        empty-text="暂无待确认或历史的合同变更协议"
      >
        <el-table-column prop="amendmentNo" label="变更编号" width="170">
          <template #default="{ row }">
            {{ row.amendmentNo || `AMD-#${row.id}` }}
          </template>
        </el-table-column>
        <el-table-column label="关联合同" width="165">
          <template #default="{ row }">
            {{ row.contractNo || `#${row.contractId}` }}
          </template>
        </el-table-column>
        <el-table-column prop="title" label="变更标题" min-width="190" show-overflow-tooltip />
        <el-table-column prop="changeSummary" label="变更摘要" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.changeSummary || row.reason || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="协议状态" width="125">
          <template #default="{ row }">
            <StatusTag kind="amendment" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="我的决定" width="100">
          <template #default="{ row }">
            {{ formatEmployeeDecisionLabel(row.employeeDecision) }}
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="发起时间" width="165" />
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'SEALED' || row.status === 'PENDING_EMPLOYEE' || row.decision === 'PENDING_EMPLOYEE'">
              <el-button
                type="success"
                size="small"
                :icon="Check"
                @click="openDecisionDialog(row as ContractAmendmentItem, 'ACCEPTED')"
              >
                同意
              </el-button>
              <el-button
                type="danger"
                plain
                size="small"
                :icon="Close"
                @click="openDecisionDialog(row as ContractAmendmentItem, 'REJECTED')"
              >
                拒绝
              </el-button>
            </template>
            <span v-else class="text-muted">已处理</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog
      v-model="decisionDialogVisible"
      :title="decisionType === 'ACCEPTED' ? '同意合同变更协议' : '拒绝合同变更协议'"
      width="540px"
    >
      <div v-if="targetAmendment" class="mb-3">
        <strong>{{ targetAmendment.title }}</strong>
        <div class="amend-desc">
          {{ targetAmendment.changeSummary || targetAmendment.reason || "请确认本次变更内容" }}
        </div>
      </div>

      <template v-if="decisionType === 'ACCEPTED'">
        <div class="mb-2 text-sm">
          手写签名（选填，若签署将附入变更存证）：
        </div>
        <SignaturePad :height="170" @change="(url) => decisionSigUrl = url" />
      </template>

      <el-form label-position="top" class="mt-3">
        <el-form-item :label="decisionType === 'REJECTED' ? '拒绝理由（必填）' : '确认备注（选填）'">
          <el-input
            v-model="decisionComment"
            type="textarea"
            :rows="3"
            placeholder="请输入说明"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="decisionDialogVisible = false">
          取消
        </el-button>
        <el-button
          :type="decisionType === 'ACCEPTED' ? 'success' : 'danger'"
          :loading="decisionSubmitting"
          @click="submitAmendmentDecision"
        >
          {{ decisionType === 'ACCEPTED' ? '确认同意变更并上链' : '确认拒绝' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.flush-tabs {
  :deep(.el-tabs__header) {
    margin: 0;
    padding: 0 16px;
  }
}

.amend-desc {
  margin-top: 4px;
  font-size: 13px;
  color: var(--z-ink-muted);
}

.text-muted {
  font-size: 12px;
  color: var(--z-ink-muted);
}
</style>
