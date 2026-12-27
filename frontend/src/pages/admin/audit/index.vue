<script lang="ts" setup>
import type { AuditLogItem } from "@@/types/domain"
import { getAuditLogListApi } from "@@/apis/audit"
import StatusTag from "@@/components/StatusTag/index.vue"
import { Refresh, Search } from "@element-plus/icons-vue"

const loading = ref(false)
const loadError = ref("")
const moduleFilter = ref("")
const permissionFilter = ref("")
const bizTypeFilter = ref("")
const contractIdInput = ref("")
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const logs = ref<AuditLogItem[]>([])

const detailVisible = ref(false)
const currentLog = ref<AuditLogItem | null>(null)

/** 查询系统安全与业务审计日志 */
async function loadAuditLogs() {
  loading.value = true
  loadError.value = ""
  try {
    const trimmedId = contractIdInput.value.trim()
    const parsedContractId = trimmedId.length > 0 && /^\d+$/.test(trimmedId) ? Number(trimmedId) : undefined

    const res = await getAuditLogListApi({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      moduleName: moduleFilter.value || undefined,
      permissionCode: permissionFilter.value.trim() || undefined,
      bizType: bizTypeFilter.value || undefined,
      contractId: parsedContractId
    })
    logs.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    logs.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载审计日志失败"
  } finally {
    loading.value = false
  }
}

/** 重置页码并按筛选条件查询 */
function handleSearch() {
  pageNum.value = 1
  loadAuditLogs()
}

/** 打开单条审计日志详情抽屉 */
function openDetail(row: AuditLogItem) {
  currentLog.value = row
  detailVisible.value = true
}

onMounted(() => {
  loadAuditLogs()
})
</script>

<template>
  <div class="app-container">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-select v-model="moduleFilter" placeholder="业务模块" clearable style="width: 165px" @change="handleSearch">
            <el-option label="认证授权 (AUTH)" value="AUTH" />
            <el-option label="组织权限 (ORG)" value="ORG" />
            <el-option label="邀请管理 (INVITE)" value="INVITE" />
            <el-option label="合同模板 (TEMPLATE)" value="TEMPLATE" />
            <el-option label="合同管理 (CONTRACT)" value="CONTRACT" />
            <el-option label="合同变更 (AMENDMENT)" value="AMENDMENT" />
            <el-option label="电子签署 (SIGN)" value="SIGN" />
            <el-option label="链上存证 (BLOCKCHAIN)" value="BLOCKCHAIN" />
            <el-option label="文件验真 (VERIFY)" value="VERIFY" />
          </el-select>
          <el-input
            v-model="permissionFilter"
            placeholder="权限码（如 template:publish）"
            clearable
            style="width: 210px"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="bizTypeFilter" placeholder="业务类型 (bizType)" clearable style="width: 165px" @change="handleSearch">
            <el-option label="CONTRACT_SIGN" value="CONTRACT_SIGN" />
            <el-option label="TEMPLATE_PUBLISH" value="TEMPLATE_PUBLISH" />
            <el-option label="CONTRACT_AMEND" value="CONTRACT_AMEND" />
          </el-select>
          <el-input
            v-model="contractIdInput"
            placeholder="合同 ID（数字）"
            clearable
            style="width: 145px"
            @keyup.enter="handleSearch"
          />
          <el-button type="primary" :icon="Search" @click="handleSearch">
            查询
          </el-button>
          <el-button :icon="Refresh" @click="loadAuditLogs">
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
        :title="`暂未拉取到审计日志：${loadError}`"
      />

      <el-table v-loading="loading" :data="logs" stripe empty-text="暂无审计日志记录">
        <el-table-column prop="createdAt" label="操作时间" width="165" />
        <el-table-column label="组织" width="120" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.orgName || (row.orgId ? `#${row.orgId}` : "-") }}
          </template>
        </el-table-column>
        <el-table-column prop="username" label="操作账号" width="115" />
        <el-table-column label="权限码" width="165" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.permissionCode" class="mono-text">{{ row.permissionCode }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="moduleName" label="业务模块" width="110" />
        <el-table-column prop="bizType" label="bizType" width="135">
          <template #default="{ row }">
            {{ row.bizType || "-" }}
          </template>
        </el-table-column>
        <el-table-column prop="actionName" label="操作动作" min-width="155" show-overflow-tooltip />
        <el-table-column prop="contractId" label="合同 ID" width="85" />
        <el-table-column label="耗时" width="85">
          <template #default="{ row }">
            {{ row.costMs !== undefined && row.costMs !== null ? `${row.costMs} ms` : "-" }}
          </template>
        </el-table-column>
        <el-table-column label="结果" width="75">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">
              {{ row.success === 1 ? "成功" : "失败" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as AuditLogItem)">
              详情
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
          @current-change="loadAuditLogs"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="审计日志明细" size="520px">
      <el-descriptions v-if="currentLog" :column="1" border>
        <el-descriptions-item label="操作时间">
          {{ currentLog.createdAt }}
        </el-descriptions-item>
        <el-descriptions-item label="所属组织">
          {{ currentLog.orgName || "-" }} (orgId: {{ currentLog.orgId ?? "-" }})
        </el-descriptions-item>
        <el-descriptions-item label="Trace ID">
          <span class="mono-text">{{ currentLog.traceId || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="操作人">
          {{ currentLog.username || "-" }} (ID: {{ currentLog.userId ?? "-" }})
        </el-descriptions-item>
        <el-descriptions-item label="角色">
          <template v-if="currentLog.roleCodes && currentLog.roleCodes.length > 0">
            <StatusTag
              v-for="r in currentLog.roleCodes"
              :key="r"
              kind="role"
              :value="r"
              class="mr-1"
            />
          </template>
          <StatusTag v-else kind="role" :value="currentLog.roleCode" />
        </el-descriptions-item>
        <el-descriptions-item label="权限码 (permissionCode)">
          <span class="mono-text">{{ currentLog.permissionCode || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="业务类型 (bizType)">
          {{ currentLog.bizType || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="业务模块 / 动作">
          {{ currentLog.moduleName }} · {{ currentLog.actionName }}
        </el-descriptions-item>
        <el-descriptions-item label="请求接口">
          <span class="mono-text">{{ currentLog.requestMethod || "-" }} {{ currentLog.requestUri || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="关联合同 ID">
          {{ currentLog.contractId ?? "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="来源 IP / 耗时">
          {{ currentLog.clientIp || "-" }} · {{ currentLog.costMs ?? "-" }} ms
        </el-descriptions-item>
        <el-descriptions-item label="执行结果 / 状态码">
          <el-tag :type="currentLog.success === 1 ? 'success' : 'danger'" size="small">
            {{ currentLog.success === 1 ? "成功" : "失败" }} ({{ currentLog.responseCode ?? "-" }})
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="请求参数">
          <pre class="detail-pre">{{ currentLog.requestParams || "无" }}</pre>
        </el-descriptions-item>
        <el-descriptions-item v-if="currentLog.errorMessage" label="错误信息">
          <pre class="detail-pre text-red-600">{{ currentLog.errorMessage }}</pre>
        </el-descriptions-item>
      </el-descriptions>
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

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}

.detail-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}
</style>
