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
    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="keyword"
            placeholder="筛选：存证号 / 前序存证 / 合同 ID / 哈希"
            clearable
            style="width: 280px"
          />
          <el-select v-model="bizTypeFilter" placeholder="业务类型 (bizType)" clearable style="width: 175px" @change="handleBizFilterChange">
            <el-option label="合同签署 (CONTRACT_SIGN)" value="CONTRACT_SIGN" />
            <el-option label="模板发布 (TEMPLATE_PUBLISH)" value="TEMPLATE_PUBLISH" />
            <el-option label="合同变更 (CONTRACT_AMEND)" value="CONTRACT_AMEND" />
          </el-select>
          <el-select v-model="chainModeFilter" placeholder="存证模式" clearable style="width: 155px">
            <el-option label="FISCO 真实上链" value="FISCO" />
            <el-option label="LOCAL 本地仿真" value="LOCAL" />
          </el-select>
          <el-select v-model="statusFilter" placeholder="存证状态" clearable style="width: 150px">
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
        class="mb-3"
        :title="`暂未拉取到链上存证数据：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredList" stripe empty-text="暂无链上存证记录">
        <el-table-column prop="evidenceId" label="存证编号" width="175" />
        <el-table-column label="组织" width="125" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.orgName || (row.orgId ? `#${row.orgId}` : "-") }}
          </template>
        </el-table-column>
        <el-table-column label="业务类型" width="145">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">
              {{ row.bizType || "CONTRACT_SIGN" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="关联合同" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push(`/contracts/detail/${row.contractId}`)">
              #{{ row.contractId }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="前序存证 ID" width="145">
          <template #default="{ row }">
            <span class="mono-text">{{ formatShortHash(row.prevEvidenceId || undefined, 8, 5) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="存证模式" width="145">
          <template #default="{ row }">
            <ChainModeBadge :mode="row.chainMode" />
          </template>
        </el-table-column>
        <el-table-column prop="blockNumber" label="区块高度" width="100" />
        <el-table-column label="交易哈希" min-width="155">
          <template #default="{ row }">
            <el-button link type="primary" @click="copyToClipboard(row.txHash, '交易哈希')">
              <span class="mono-text">{{ formatShortHash(row.txHash) }}</span>
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <StatusTag kind="evidence" :value="row.chainStatus" />
          </template>
        </el-table-column>
        <el-table-column prop="anchoredAt" label="存证时间" width="165" />
        <el-table-column label="操作" width="95" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as EvidenceItem)">
              凭证详情
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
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
            {{ currentEvidence.bizType || "CONTRACT_SIGN" }}
          </el-tag>
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="所属组织">
            {{ currentEvidence.orgName || "-" }} (orgId: {{ currentEvidence.orgId ?? "-" }})
          </el-descriptions-item>
          <el-descriptions-item label="存证编号 (evidenceId)">
            {{ currentEvidence.evidenceId }}
          </el-descriptions-item>
          <el-descriptions-item label="前序存证 ID (prevEvidenceId)">
            <span class="mono-text">{{ currentEvidence.prevEvidenceId || "创世节点（无前序）" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="关联合同 ID / 版本 ID">
            合同 #{{ currentEvidence.contractId }} · 版本 ID #{{ currentEvidence.versionId }}
          </el-descriptions-item>
          <el-descriptions-item label="区块链网络 / 群组">
            {{ currentEvidence.networkName || "-" }} (Group {{ currentEvidence.groupId ?? "-" }})
          </el-descriptions-item>
          <el-descriptions-item label="智能合约地址">
            <span class="mono-text">{{ currentEvidence.contractAddress || "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="存证状态 (chainStatus)">
            <StatusTag kind="evidence" :value="currentEvidence.chainStatus" />
          </el-descriptions-item>
          <el-descriptions-item label="区块高度 (blockNumber)">
            {{ currentEvidence.blockNumber }}
          </el-descriptions-item>
          <el-descriptions-item label="纯上链 / 接口总耗时">
            {{ currentEvidence.pureChainMs ?? "-" }} ms / {{ currentEvidence.totalApiMs ?? "-" }} ms
          </el-descriptions-item>
          <el-descriptions-item v-if="currentEvidence.templateHash" label="关联模板哈希 (templateHash)">
            <div class="mono-text">
              {{ currentEvidence.templateHash }}
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="文件哈希 (fileHash)">
            <div class="mono-text">
              {{ currentEvidence.fileHash }}
            </div>
            <el-button link type="primary" size="small" @click="copyToClipboard(currentEvidence.fileHash, '文件哈希')">
              复制文件哈希
            </el-button>
          </el-descriptions-item>
          <el-descriptions-item label="交易哈希 (txHash)">
            <div class="mono-text">
              {{ currentEvidence.txHash }}
            </div>
            <el-button link type="primary" size="small" @click="copyToClipboard(currentEvidence.txHash, '交易哈希')">
              复制交易哈希
            </el-button>
          </el-descriptions-item>
          <el-descriptions-item label="存证时间">
            {{ currentEvidence.anchoredAt }}
          </el-descriptions-item>
          <el-descriptions-item v-if="currentEvidence.rawReceipt" label="原始回执 (rawReceipt)">
            <pre class="receipt-pre">{{ currentEvidence.rawReceipt }}</pre>
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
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

.receipt-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
