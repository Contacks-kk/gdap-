<script lang="ts" setup>
import type { ContractItem } from "@@/types/domain"
import { fetchContractVersionPdfBlobApi, getMyContractHistoryApi } from "@@/apis/contracts"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Download, Refresh, View } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const activeTab = ref<"orgs" | "contracts">("orgs")
const loading = ref(false)
const loadError = ref("")
const historyContracts = ref<ContractItem[]>([])
const downloadingId = ref<number | null>(null)

/** 刷新历史离职组织清单与跨组织个人已签署合同存档 */
async function loadArchiveData() {
  loading.value = true
  loadError.value = ""
  try {
    const [, historyRes] = await Promise.all([
      userStore.fetchMyOrgs().catch(() => undefined),
      getMyContractHistoryApi({
        pageNum: 1,
        pageSize: 100
      })
    ])

    const raw = historyRes.data
    if (Array.isArray(raw)) {
      historyContracts.value = raw
    } else if (raw && Array.isArray(raw.records)) {
      historyContracts.value = raw.records
    } else {
      historyContracts.value = []
    }
  } catch (error) {
    historyContracts.value = []
    loadError.value = error instanceof Error ? error.message : "加载个人历史合同档案失败"
  } finally {
    loading.value = false
  }
}

/** 跳转到历史已签署合同只读详情页 */
function goContractDetail(row: ContractItem) {
  if (row.orgId) {
    router.push({
      path: `/contracts/detail/${row.id}`,
      query: {
        orgId: String(row.orgId)
      }
    })
    return
  }
  router.push(`/contracts/detail/${row.id}`)
}

/** 下载历史已签署合同定稿 PDF（只读跨组织接口） */
async function handleDownloadContract(row: ContractItem) {
  downloadingId.value = row.id
  try {
    const versionNo = row.currentVersionNo || 1
    const blob = await fetchContractVersionPdfBlobApi(row.id, versionNo, {
      skipOrgHeader: true
    })
    const url = URL.createObjectURL(blob)
    const link = document.createElement("a")
    link.href = url
    link.download = `${row.contractNo || `contract_${row.id}`}_v${versionNo}.pdf`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "下载归档 PDF 失败")
  } finally {
    downloadingId.value = null
  }
}

onMounted(() => {
  loadArchiveData()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          历史组织与个人签署存档
        </h2>
        <p class="page-subtitle">
          仅展示您已离职的历史组织及本人曾签署的劳动合同只读归档，不提供任何原组织模板库或内部协作权限。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="loadArchiveData">
        刷新存档
      </el-button>
    </div>

    <el-alert
      type="info"
      show-icon
      :closable="false"
      class="mb-4"
      title="数据隔离说明：离职后您的成员状态标记为「已离职」，无法再进入原组织切换工作台、模板库或管理面板，但可永久查阅和下载个人签署的定稿合同凭证。"
    />

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载历史合同存档异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane :label="`历史所属组织 (${userStore.historicalOrgs.length})`" name="orgs">
          <el-table :data="userStore.historicalOrgs" stripe empty-text="暂无已离职历史组织记录">
            <el-table-column prop="orgId" label="组织 ID" width="90" />
            <el-table-column prop="orgName" label="历史组织名称" min-width="200" />
            <el-table-column prop="deptName" label="原所属部门" width="150">
              <template #default="{ row }">
                {{ row.deptName || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="历史角色" min-width="160">
              <template #default="{ row }">
                <el-tag
                  v-for="rName in (row.roleNames?.length ? row.roleNames : row.roleCodes || [])"
                  :key="rName"
                  size="small"
                  type="info"
                  class="mr-1"
                >
                  {{ rName }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="成员状态" width="120">
              <template #default="{ row }">
                <StatusTag kind="member" :value="row.memberStatus || 'LEFT'" />
              </template>
            </el-table-column>
            <el-table-column prop="joinedAt" label="加入时间" width="165">
              <template #default="{ row }">
                {{ row.joinedAt || "-" }}
              </template>
            </el-table-column>
            <el-table-column prop="leftAt" label="离职时间" width="165">
              <template #default="{ row }">
                {{ row.leftAt || "-" }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`个人已签合同归档 (${historyContracts.length})`" name="contracts">
          <el-table :data="historyContracts" stripe empty-text="暂无个人历史签署合同归档">
            <el-table-column prop="orgName" label="所属组织" min-width="160">
              <template #default="{ row }">
                {{ row.orgName || (row.orgId ? `组织 #${row.orgId}` : "-") }}
              </template>
            </el-table-column>
            <el-table-column prop="contractNo" label="合同编号" min-width="155" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="mono-text">{{ row.contractNo }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="合同标题" min-width="160" show-overflow-tooltip />
            <el-table-column label="版本" width="62">
              <template #default="{ row }">
                v{{ row.currentVersionNo || 1 }}
              </template>
            </el-table-column>
            <el-table-column label="合同状态" width="110">
              <template #default="{ row }">
                <StatusTag kind="contract" :value="row.status" />
              </template>
            </el-table-column>
            <el-table-column label="存证状态" width="102">
              <template #default="{ row }">
                <StatusTag kind="evidence" :value="row.chainStatus" />
              </template>
            </el-table-column>
            <el-table-column label="定稿哈希" width="148">
              <template #default="{ row }">
                <button
                  v-if="row.finalFileHash"
                  type="button"
                  class="hash-chip hash-copy-btn"
                  title="点击复制完整定稿哈希"
                  @click="copyToClipboard(row.finalFileHash, '定稿哈希')"
                >
                  {{ formatShortHash(row.finalFileHash, 6, 5) }}
                </button>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="152">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.createdAt || "-" }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="156" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button
                    link
                    type="primary"
                    :icon="View"
                    @click="goContractDetail(row as ContractItem)"
                  >
                    查看详情
                  </el-button>
                  <el-button
                    link
                    type="primary"
                    :icon="Download"
                    :loading="downloadingId === row.id"
                    @click="handleDownloadContract(row as ContractItem)"
                  >
                    下载PDF
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<style lang="scss" scoped>
.hash-copy-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
</style>
