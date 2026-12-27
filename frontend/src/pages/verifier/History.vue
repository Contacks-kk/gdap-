<script lang="ts" setup>
import type { VerifyRecordItem, VerifyStatus } from "@@/types/domain"
import { getVerifyRecordsApi } from "@@/apis/verifier"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Refresh, Search, UploadFilled } from "@element-plus/icons-vue"

const router = useRouter()

const loading = ref(false)
const loadError = ref("")
const contractIdInput = ref("")
const resultFilter = ref<VerifyStatus | "">("")
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const historyList = ref<VerifyRecordItem[]>([])

const drawerVisible = ref(false)
const currentRecord = ref<VerifyRecordItem | null>(null)

const filteredList = computed(() => {
  if (!resultFilter.value) {
    return historyList.value
  }
  return historyList.value.filter(item => item.verifyResult === resultFilter.value)
})

/** 查询历史合同文件验真记录 */
async function loadHistory() {
  loading.value = true
  loadError.value = ""
  try {
    const trimmedId = contractIdInput.value.trim()
    const parsedContractId = trimmedId.length > 0 && /^\d+$/.test(trimmedId) ? Number(trimmedId) : undefined

    const res = await getVerifyRecordsApi({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      contractId: parsedContractId
    })
    historyList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    historyList.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载历史验真记录失败"
  } finally {
    loading.value = false
  }
}

/** 重置页码并执行查询 */
function handleSearch() {
  pageNum.value = 1
  loadHistory()
}

/** 打开单次验真比对详情抽屉 */
function openDetail(row: VerifyRecordItem) {
  currentRecord.value = row
  drawerVisible.value = true
}

onMounted(() => {
  loadHistory()
})
</script>

<template>
  <div class="app-container">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="contractIdInput"
            placeholder="按合同 ID 精确查询（数字）"
            clearable
            style="width: 230px"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="resultFilter" placeholder="当前页结论筛选" clearable style="width: 185px">
            <el-option label="MATCHED 真实有效" value="MATCHED" />
            <el-option label="TAMPERED 疑似篡改" value="TAMPERED" />
            <el-option label="CHAIN_MISMATCH 链库不一致" value="CHAIN_MISMATCH" />
            <el-option label="NOT_FOUND 未匹配" value="NOT_FOUND" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">
            查询
          </el-button>
          <el-button :icon="Refresh" @click="loadHistory">
            刷新
          </el-button>
        </div>
        <el-button type="primary" :icon="UploadFilled" @click="router.push('/verifier/workbench')">
          发起新文件验真
        </el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mb-3"
        :title="`暂未拉取到历史验真记录：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredList" stripe empty-text="暂无历史验真记录">
        <el-table-column prop="verifiedAt" label="验真时间" width="165" />
        <el-table-column prop="uploadedFileName" label="上传文件名" min-width="180" show-overflow-tooltip />
        <el-table-column prop="contractId" label="合同 ID" width="90" />
        <el-table-column label="验真结论" width="185">
          <template #default="{ row }">
            <StatusTag kind="verify" :value="row.verifyResult" />
          </template>
        </el-table-column>
        <el-table-column label="存证模式" width="150">
          <template #default="{ row }">
            <ChainModeBadge :mode="row.chainMode" />
          </template>
        </el-table-column>
        <el-table-column label="uploadedFileHash" width="160">
          <template #default="{ row }">
            <span class="mono-text">{{ formatShortHash(row.uploadedFileHash, 8, 6) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="expectedFileHash" width="160">
          <template #default="{ row }">
            <span class="mono-text">{{ formatShortHash(row.expectedFileHash || undefined, 8, 6) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时 (纯验 / 总计)" width="145">
          <template #default="{ row }">
            {{ row.pureVerifyMs ?? "-" }} ms / {{ row.totalApiMs ?? "-" }} ms
          </template>
        </el-table-column>
        <el-table-column label="操作" width="95" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as VerifyRecordItem)">
              比对详情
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
          @current-change="loadHistory"
        />
      </div>
    </el-card>

    <el-drawer v-model="drawerVisible" title="历史文件验真比对详情" size="540px">
      <template v-if="currentRecord">
        <div class="drawer-badges">
          <StatusTag kind="verify" :value="currentRecord.verifyResult" />
          <ChainModeBadge :mode="currentRecord.chainMode" />
        </div>

        <el-descriptions :column="1" border>
          <el-descriptions-item label="记录 ID">
            #{{ currentRecord.id }}
          </el-descriptions-item>
          <el-descriptions-item label="验真文件名">
            {{ currentRecord.uploadedFileName }}
          </el-descriptions-item>
          <el-descriptions-item label="关联合同 ID / 存证记录 ID">
            合同 #{{ currentRecord.contractId ?? "-" }} · 存证 #{{ currentRecord.blockchainRecordId ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="上传文件哈希 (uploadedFileHash)">
            <div class="mono-text">
              {{ currentRecord.uploadedFileHash }}
            </div>
            <el-button link type="primary" size="small" @click="copyToClipboard(currentRecord.uploadedFileHash, 'uploadedFileHash')">
              复制
            </el-button>
          </el-descriptions-item>
          <el-descriptions-item label="预期链上哈希 (expectedFileHash)">
            <div class="mono-text">
              {{ currentRecord.expectedFileHash || "无链上记录" }}
            </div>
            <el-button
              v-if="currentRecord.expectedFileHash"
              link
              type="primary"
              size="small"
              @click="copyToClipboard(currentRecord.expectedFileHash, 'expectedFileHash')"
            >
              复制
            </el-button>
          </el-descriptions-item>
          <el-descriptions-item label="耗时 (pureVerifyMs / totalApiMs)">
            {{ currentRecord.pureVerifyMs ?? "-" }} ms / {{ currentRecord.totalApiMs ?? "-" }} ms
          </el-descriptions-item>
          <el-descriptions-item label="验真来源 / 客户端 IP">
            {{ currentRecord.verifySource || "-" }} · {{ currentRecord.clientIp || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="验真说明">
            {{ currentRecord.detailMessage || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="验真执行时间">
            {{ currentRecord.verifiedAt }}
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

.drawer-badges {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
