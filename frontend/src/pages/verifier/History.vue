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
    <div class="page-header">
      <div>
        <h2 class="page-title">
          历史验真记录
        </h2>
        <p class="page-subtitle">
          查阅历次合同文件验真结论、上传与链上哈希比对详情及校验耗时
        </p>
      </div>
      <el-button type="primary" :icon="UploadFilled" @click="router.push('/verifier/workbench')">
        发起新文件验真
      </el-button>
    </div>

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-model="contractIdInput"
            placeholder="按合同编号精确查询（数字）"
            clearable
            class="toolbar-input"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="resultFilter" placeholder="验真结论筛选" clearable class="toolbar-select">
            <el-option label="真实有效" value="MATCHED" />
            <el-option label="疑似篡改" value="TAMPERED" />
            <el-option label="链库不一致" value="CHAIN_MISMATCH" />
            <el-option label="未匹配存证" value="NOT_FOUND" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">
            查询
          </el-button>
          <el-button :icon="Refresh" @click="loadHistory">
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
        :title="`暂未拉取到历史验真记录：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredList" stripe empty-text="暂无历史验真记录">
        <el-table-column prop="verifiedAt" label="验真时间" width="155">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.verifiedAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="uploadedFileName" label="上传文件名" min-width="155" show-overflow-tooltip />
        <el-table-column prop="contractId" label="关联合同" width="84">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.contractId ? `#${row.contractId}` : "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="验真结论" min-width="150">
          <template #default="{ row }">
            <StatusTag kind="verify" :value="row.verifyResult" />
          </template>
        </el-table-column>
        <el-table-column label="存证模式" width="120">
          <template #default="{ row }">
            <ChainModeBadge :mode="row.chainMode" />
          </template>
        </el-table-column>
        <el-table-column label="上传文件哈希" width="146">
          <template #default="{ row }">
            <el-button
              v-if="row.uploadedFileHash"
              link
              type="primary"
              @click="copyToClipboard(row.uploadedFileHash, '上传文件哈希')"
            >
              <span class="hash-chip">{{ formatShortHash(row.uploadedFileHash, 6, 4) }}</span>
            </el-button>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="链上预期哈希" width="146">
          <template #default="{ row }">
            <el-button
              v-if="row.expectedFileHash"
              link
              type="primary"
              @click="copyToClipboard(row.expectedFileHash, '链上预期哈希')"
            >
              <span class="hash-chip">{{ formatShortHash(row.expectedFileHash, 6, 4) }}</span>
            </el-button>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="校验 / 总耗时" width="114">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.pureVerifyMs ?? "-" }} / {{ row.totalApiMs ?? "-" }} ms</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="84" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as VerifyRecordItem)">
              详情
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
          <el-descriptions-item label="验真记录编号">
            <span class="tabular-nums">#{{ currentRecord.id }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="验真文件名">
            {{ currentRecord.uploadedFileName }}
          </el-descriptions-item>
          <el-descriptions-item label="关联信息">
            <span class="tabular-nums">合同 #{{ currentRecord.contractId ?? "-" }} · 存证 #{{ currentRecord.blockchainRecordId ?? "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="上传文件哈希">
            <div class="hash-detail-row">
              <span
                class="hash-chip hash-chip--wrap"
                @click="copyToClipboard(currentRecord.uploadedFileHash, '上传文件哈希')"
              >
                {{ currentRecord.uploadedFileHash }}
              </span>
              <el-button link type="primary" size="small" @click="copyToClipboard(currentRecord.uploadedFileHash, '上传文件哈希')">
                复制
              </el-button>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="链上预期哈希">
            <div v-if="currentRecord.expectedFileHash" class="hash-detail-row">
              <span
                class="hash-chip hash-chip--wrap"
                @click="copyToClipboard(currentRecord.expectedFileHash, '链上预期哈希')"
              >
                {{ currentRecord.expectedFileHash }}
              </span>
              <el-button
                link
                type="primary"
                size="small"
                @click="copyToClipboard(currentRecord.expectedFileHash, '链上预期哈希')"
              >
                复制
              </el-button>
            </div>
            <span v-else>无链上记录</span>
          </el-descriptions-item>
          <el-descriptions-item label="校验 / 总耗时">
            <span class="tabular-nums">{{ currentRecord.pureVerifyMs ?? "-" }} ms / {{ currentRecord.totalApiMs ?? "-" }} ms</span>
          </el-descriptions-item>
          <el-descriptions-item label="验真来源 / 客户端地址">
            {{ currentRecord.verifySource || "-" }} · {{ currentRecord.clientIp || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="验真说明">
            {{ currentRecord.detailMessage || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="验真执行时间">
            <span class="tabular-nums">{{ currentRecord.verifiedAt }}</span>
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
  </div>
</template>

<style lang="scss" scoped>
.drawer-badges {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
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
</style>
