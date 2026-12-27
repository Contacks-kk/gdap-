<script lang="ts" setup>
import type { ContractAmendmentItem, ContractItem, SealItem } from "@@/types/domain"
import { createAmendmentApi, getAmendmentsApi, sealAmendmentApi } from "@@/apis/amendments"
import { getContractListApi } from "@@/apis/contracts"
import { getSealsApi } from "@@/apis/seals"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Plus, Refresh, Stamp } from "@element-plus/icons-vue"

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const loadError = ref("")
const statusFilter = ref("")
const amendments = ref<ContractAmendmentItem[]>([])
const contracts = ref<ContractItem[]>([])
const seals = ref<SealItem[]>([])

const createVisible = ref(false)
const creating = ref(false)
const createForm = reactive({
  contractId: undefined as number | undefined,
  title: "",
  reason: "",
  changeSummary: "",
  contentHtml: ""
})

const sealDialogVisible = ref(false)
const sealingId = ref<number | null>(null)
const selectedSealId = ref<number | undefined>(undefined)
const sealComment = ref("")
const sealing = ref(false)

const detailVisible = ref(false)
const currentAmendment = ref<ContractAmendmentItem | null>(null)

/** 加载合同变更协议列表、可用合同与组织印章 */
async function loadData() {
  loading.value = true
  loadError.value = ""
  try {
    const [amendRes, contractRes, sealRes] = await Promise.all([
      getAmendmentsApi({
        decision: statusFilter.value || undefined
      }),
      getContractListApi({
        pageNum: 1,
        pageSize: 100
      }).catch(() => ({ data: { records: [] as ContractItem[] } })),
      getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])

    amendments.value = Array.isArray(amendRes.data) ? amendRes.data : []
    contracts.value = contractRes.data?.records || []
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []
  } catch (error) {
    amendments.value = []
    loadError.value = error instanceof Error ? error.message : "加载合同变更列表失败"
  } finally {
    loading.value = false
  }
}

/** 打开发起合同变更协议弹窗 */
function openCreateDialog(presetContractId?: number) {
  createForm.contractId = presetContractId
  createForm.title = ""
  createForm.reason = ""
  createForm.changeSummary = ""
  createForm.contentHtml = ""
  createVisible.value = true
}

/** 提交发起合同变更协议草稿 */
async function handleCreate() {
  if (!createForm.contractId || !createForm.reason.trim()) {
    ElMessage.warning("请选择目标合同并填写变更原因")
    return
  }

  creating.value = true
  try {
    await createAmendmentApi(createForm.contractId, {
      reason: createForm.reason.trim(),
      diffSummaryJson: createForm.changeSummary.trim() || undefined,
      contentSummary: createForm.contentHtml.trim() || createForm.title.trim() || undefined
    })
    ElMessage.success("合同变更协议草稿已发起")
    createVisible.value = false
    loadData()
  } catch {
    // 拦截器已提示错误
  } finally {
    creating.value = false
  }
}

/** 打开企业盖章弹窗 */
function openSealDialog(row: ContractAmendmentItem) {
  sealingId.value = row.id
  const defaultSeal = seals.value.find(s => s.isDefault) || seals.value[0]
  selectedSealId.value = defaultSeal?.id
  sealComment.value = ""
  sealDialogVisible.value = true
}

/** 执行变更协议企业盖章定稿 */
async function handleConfirmSeal() {
  if (!sealingId.value) {
    return
  }

  sealing.value = true
  try {
    await sealAmendmentApi(sealingId.value, {
      sealId: selectedSealId.value,
      comment: sealComment.value.trim() || undefined
    })
    ElMessage.success("变更协议已完成企业盖章，等待员工确认")
    sealDialogVisible.value = false
    loadData()
  } catch {
    // 拦截器已提示错误
  } finally {
    sealing.value = false
  }
}

/** 查看变更协议详情抽屉 */
function openDetail(row: ContractAmendmentItem) {
  currentAmendment.value = row
  detailVisible.value = true
}

onMounted(async () => {
  await loadData()
  const rawId = route.query.contractId
  if (typeof rawId === "string" && /^\d+$/.test(rawId)) {
    openCreateDialog(Number(rawId))
  }
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          合同变更协议管理
        </h2>
        <p class="page-subtitle">
          对已签署生效的劳动合同发起追加式变更协议、企业盖章并跟踪员工决策与链上存证链表
        </p>
      </div>
      <div class="header-actions">
        <el-select v-model="statusFilter" placeholder="协议状态筛选" clearable style="width: 165px" @change="loadData">
          <el-option label="草稿 (DRAFT)" value="DRAFT" />
          <el-option label="待员工确认 (PENDING_EMPLOYEE)" value="PENDING_EMPLOYEE" />
          <el-option label="企业已盖章 (SEALED)" value="SEALED" />
          <el-option label="已生效上链 (APPROVED)" value="APPROVED" />
          <el-option label="员工已拒绝 (REJECTED)" value="REJECTED" />
        </el-select>
        <el-button :icon="Refresh" :loading="loading" @click="loadData">
          刷新
        </el-button>
        <el-button
          v-permission="['contract:amend']"
          type="primary"
          :icon="Plus"
          @click="openCreateDialog()"
        >
          发起变更协议
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载合同变更记录异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never">
      <el-table :data="amendments" stripe empty-text="暂无合同变更协议">
        <el-table-column prop="amendmentNo" label="变更编号" width="175">
          <template #default="{ row }">
            {{ row.amendmentNo || `AMD-#${row.id}` }}
          </template>
        </el-table-column>
        <el-table-column label="原合同" width="140">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push(`/contracts/detail/${row.contractId}`)">
              {{ row.contractNo || `#${row.contractId}` }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="变更标题 / 原因" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.title || row.reason || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="版本演进" width="145">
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
        <el-table-column label="协议状态" width="130">
          <template #default="{ row }">
            <StatusTag kind="amendment" :value="row.decision || row.status" />
          </template>
        </el-table-column>
        <el-table-column label="员工决策" width="120">
          <template #default="{ row }">
            <StatusTag kind="amendment" :value="row.employeeDecision || row.decision || row.status" />
          </template>
        </el-table-column>
        <el-table-column label="前序存证 ID" width="150">
          <template #default="{ row }">
            <span class="mono-text">{{ formatShortHash(row.prevEvidenceId || undefined, 8, 6) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="发起时间" width="165" />
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'DRAFT' || row.status === 'PENDING_SEAL' || row.decision === 'PENDING_SEAL'"
              v-permission="['seal:company_stamp']"
              link
              type="warning"
              :icon="Stamp"
              @click="openSealDialog(row as ContractAmendmentItem)"
            >
              企业盖章
            </el-button>
            <el-button link type="primary" @click="openDetail(row as ContractAmendmentItem)">
              详情
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createVisible" title="发起合同变更协议" width="600px">
      <el-form label-width="105px">
        <el-form-item label="目标合同" required>
          <el-select v-model="createForm.contractId" filterable placeholder="选择要变更的劳动合同" class="w-full">
            <el-option
              v-for="c in contracts"
              :key="c.id"
              :label="`${c.contractNo} · ${c.title} (${c.status})`"
              :value="c.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="变更标题" required>
          <el-input v-model="createForm.title" placeholder="例如：2026 年度调薪补充协议" />
        </el-form-item>
        <el-form-item label="变更原因">
          <el-input v-model="createForm.reason" placeholder="例如：岗位晋升与薪资调整" />
        </el-form-item>
        <el-form-item label="变更摘要">
          <el-input v-model="createForm.changeSummary" type="textarea" :rows="2" placeholder="简述本次补充条款内容" />
        </el-form-item>
        <el-form-item label="补充条款正文">
          <el-input
            v-model="createForm.contentHtml"
            type="textarea"
            :rows="5"
            placeholder="输入补充协议正文或 HTML（选填）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creating" @click="handleCreate">
          提交草稿
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="sealDialogVisible" title="变更协议企业盖章" width="460px">
      <el-form label-position="top">
        <el-form-item label="选择组织电子印章">
          <el-select v-model="selectedSealId" clearable placeholder="使用组织默认印章" class="w-full">
            <el-option v-for="s in seals" :key="s.id" :label="`${s.sealName} (${s.sealType || '印章'})`" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="盖章说明（选填）">
          <el-input v-model="sealComment" placeholder="如：用人单位确认发起变更协议" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sealDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="sealing" @click="handleConfirmSeal">
          确认盖章
        </el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" title="合同变更协议详情" size="540px">
      <template v-if="currentAmendment">
        <div class="mb-3 flex-row">
          <StatusTag kind="amendment" :value="currentAmendment.status" />
          <ChainModeBadge v-if="currentAmendment.chainMode" :mode="currentAmendment.chainMode" />
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="变更编号">
            {{ currentAmendment.amendmentNo || `#${currentAmendment.id}` }}
          </el-descriptions-item>
          <el-descriptions-item label="原合同">
            {{ currentAmendment.contractNo || `#${currentAmendment.contractId}` }} {{ currentAmendment.contractTitle || "" }}
          </el-descriptions-item>
          <el-descriptions-item label="变更标题">
            {{ currentAmendment.title }}
          </el-descriptions-item>
          <el-descriptions-item label="变更原因 / 摘要">
            {{ currentAmendment.reason || "-" }} / {{ currentAmendment.changeSummary || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="版本演进">
            v{{ currentAmendment.baseVersionNo ?? "-" }} → v{{ currentAmendment.newVersionNo ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="员工决策">
            {{ currentAmendment.employeeDecision || "待员工处理" }}
            <span v-if="currentAmendment.employeeComment"> · {{ currentAmendment.employeeComment }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="前序存证 ID (prevEvidenceId)">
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
          <el-descriptions-item label="交易哈希 (txHash)">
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
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
}

.page-subtitle {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.flex-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
</style>
