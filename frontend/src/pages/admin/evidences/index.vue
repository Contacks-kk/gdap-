<script lang="ts" setup>
import type { ChainMode, EvidenceItem, EvidenceStatus } from "@@/types/domain"
import { getEvidenceListApi } from "@@/apis/evidences"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Refresh } from "@element-plus/icons-vue"

const router = useRouter()

const loading = ref(false)
const loadError = ref("")
const keyword = ref("")
const chainModeFilter = ref<ChainMode | "">("")
const bizTypeFilter = ref("")
const statusFilter = ref<EvidenceStatus | "">("")
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const list = ref<EvidenceItem[]>([])

const drawerVisible = ref(false)
const currentEvidence = ref<EvidenceItem | null>(null)

const BIZ_TYPE_LABELS: Record<string, string> = {
  CONTRACT_SIGN: "合同签署",
  TEMPLATE_PUBLISH: "模板发布",
  CONTRACT_AMEND: "合同变更"
}

/** 映射存证业务类型为中文名称 */
function formatBizType(bizType?: string | null) {
  if (!bizType) {
    return "合同签署"
  }
  return BIZ_TYPE_LABELS[bizType] || bizType
}

const filteredList = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return list.value.filter((item) => {
    if (chainModeFilter.value && item.chainMode !== chainModeFilter.value) {
      return false
    }
    if (statusFilter.value && item.chainStatus !== statusFilter.value) {
      return false
    }
    if (!term) {
      return true
    }
    return item.evidenceId.toLowerCase().includes(term)
      || String(item.contractId).includes(term)
      || (item.bizType || "").toLowerCase().includes(term)
      || (item.prevEvidenceId || "").toLowerCase().includes(term)
      || item.fileHash.toLowerCase().includes(term)
      || item.txHash.toLowerCase().includes(term)
  })
})

/** 加载链上存证分页记录 */
async function loadEvidences() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getEvidenceListApi({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      bizType: bizTypeFilter.value || undefined
    })
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    list.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载链上存证记录失败"
  } finally {
    loading.value = false
  }
}

/** 切换业务类型过滤时重置页码 */
function handleBizFilterChange() {
  pageNum.value = 1
  loadEvidences()
}

/** 打开存证凭证详情抽屉 */
function openDetail(row: EvidenceItem) {
  currentEvidence.value = row
  drawerVisible.value = true
}

onMounted(() => {
  loadEvidences()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          链上存证管理
        </h2>
        <p class="page-subtitle">
          浏览与检索合同签署、模板发布及变更协议的区块链存证凭证与回执详情
        </p>
      </div>
    </div>

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="筛选：存证编号 / 前序存证 / 合同编号 / 哈希"
            clearable
            class="toolbar-input"
          />
          <el-select v-model="bizTypeFilter" placeholder="业务类型" clearable class="toolbar-select" @change="handleBizFilterChange">
            <el-option label="合同签署" value="CONTRACT_SIGN" />
            <el-option label="模板发布" value="TEMPLATE_PUBLISH" />
            <el-option label="合同变更" value="CONTRACT_AMEND" />
          </el-select>
          <el-select v-model="chainModeFilter" placeholder="存证模式" clearable class="toolbar-select">
            <el-option label="联盟链上链" value="FISCO" />
            <el-option label="本地仿真" value="LOCAL" />
          </el-select>
          <el-select v-model="statusFilter" placeholder="存证状态" clearable class="toolbar-select">
            <el-option label="已上链确认" value="CONFIRMED" />
            <el-option label="上链处理中" value="PENDING" />
            <el-option label="存证失败" value="FAILED" />
          </el-select>
          <el-button :icon="Refresh" :loading="loading" @click="loadEvidences">
            刷新
          </el-button>
        </div>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mx-4 mt-3"
        :title="`暂未拉取到链上存证数据：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredList" stripe empty-text="暂无链上存证记录">
        <el-table-column prop="evidenceId" label="存证编号" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono-text">{{ row.evidenceId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所属组织" width="110" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.orgName || (row.orgId ? `组织 #${row.orgId}` : "-") }}
          </template>
        </el-table-column>
        <el-table-column label="业务类型" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">
              {{ formatBizType(row.bizType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="关联合同" width="80">
          <template #default="{ row }">
            <el-button link type="primary" class="tabular-nums" @click="router.push(`/contracts/detail/${row.contractId}`)">
              #{{ row.contractId }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="前序存证" width="126">
          <template #default="{ row }">
            <span v-if="row.prevEvidenceId" class="hash-chip">{{ formatShortHash(row.prevEvidenceId, 6, 4) }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="存证模式" width="118">
          <template #default="{ row }">
            <ChainModeBadge :mode="row.chainMode" />
          </template>
        </el-table-column>
        <el-table-column prop="blockNumber" label="区块高度" width="80">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.blockNumber ?? "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="交易哈希" min-width="132">
          <template #default="{ row }">
            <el-button link type="primary" @click="copyToClipboard(row.txHash, '交易哈希')">
              <span class="hash-chip">{{ formatShortHash(row.txHash) }}</span>
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="存证状态" width="104">
          <template #default="{ row }">
            <StatusTag kind="evidence" :value="row.chainStatus" />
          </template>
        </el-table-column>
        <el-table-column prop="anchoredAt" label="存证时间" width="150">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.anchoredAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="84" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as EvidenceItem)">
              凭证详情
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="table-pager">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadEvidences"
        />
      </div>
    </el-card>

    <el-drawer v-model="drawerVisible" title="区块链存证凭证详情" size="560px">
      <template v-if="currentEvidence">
        <div class="mb-4 flex-row">
          <ChainModeBadge :mode="currentEvidence.chainMode" />
          <el-tag effect="plain" size="small">
            {{ formatBizType(currentEvidence.bizType) }}
          </el-tag>
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="所属组织">
            {{ currentEvidence.orgName || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="存证编号">
            <span class="mono-text">{{ currentEvidence.evidenceId }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="前序存证">
            <span v-if="currentEvidence.prevEvidenceId" class="hash-chip hash-chip--wrap">{{ currentEvidence.prevEvidenceId }}</span>
            <span v-else>创世节点（无前序存证）</span>
          </el-descriptions-item>
          <el-descriptions-item label="关联对象">
            <span class="tabular-nums">合同 #{{ currentEvidence.contractId }} · 版本 #{{ currentEvidence.versionId }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="区块链网络">
            {{ currentEvidence.networkName || "-" }}（群组 {{ currentEvidence.groupId ?? "-" }}）
          </el-descriptions-item>
          <el-descriptions-item label="智能合约地址">
            <span class="mono-text hash-wrap">{{ currentEvidence.contractAddress || "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="存证状态">
            <StatusTag kind="evidence" :value="currentEvidence.chainStatus" />
          </el-descriptions-item>
          <el-descriptions-item label="区块高度">
            <span class="tabular-nums">{{ currentEvidence.blockNumber }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="链上 / 接口耗时">
            <span class="tabular-nums">{{ currentEvidence.pureChainMs ?? "-" }} ms / {{ currentEvidence.totalApiMs ?? "-" }} ms</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="currentEvidence.templateHash" label="原件哈希">
            <div class="hash-detail-row">
              <span
                class="hash-chip hash-chip--wrap"
                @click="copyToClipboard(currentEvidence.templateHash, '原件哈希')"
              >
                {{ currentEvidence.templateHash }}
              </span>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="文件哈希">
            <div class="hash-detail-row">
              <span
                class="hash-chip hash-chip--wrap"
                @click="copyToClipboard(currentEvidence.fileHash, '文件哈希')"
              >
                {{ currentEvidence.fileHash }}
              </span>
              <el-button link type="primary" size="small" @click="copyToClipboard(currentEvidence.fileHash, '文件哈希')">
                复制文件哈希
              </el-button>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="交易哈希">
            <div class="hash-detail-row">
              <span
                class="hash-chip hash-chip--wrap"
                @click="copyToClipboard(currentEvidence.txHash, '交易哈希')"
              >
                {{ currentEvidence.txHash }}
              </span>
              <el-button link type="primary" size="small" @click="copyToClipboard(currentEvidence.txHash, '交易哈希')">
                复制交易哈希
              </el-button>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="存证时间">
            <span class="tabular-nums">{{ currentEvidence.anchoredAt }}</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="currentEvidence.rawReceipt" label="链上回执详情">
            <pre class="receipt-pre">{{ currentEvidence.rawReceipt }}</pre>
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
  </div>
</template>

<style lang="scss" scoped>
.flex-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.hash-detail-row {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.hash-chip--wrap {
  white-space: normal;
  word-break: break-all;
  cursor: pointer;
}

.hash-wrap {
  word-break: break-all;
}

.receipt-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  color: var(--z-ink-secondary);
}
</style>
