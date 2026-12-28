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

const MODULE_LABELS: Record<string, string> = {
  AUTH: "认证授权",
  ORG: "组织权限",
  INVITE: "邀请管理",
  TEMPLATE: "合同模板",
  CONTRACT: "合同管理",
  AMENDMENT: "合同变更",
  SIGN: "电子签署",
  BLOCKCHAIN: "链上存证",
  VERIFY: "文件验真"
}

const BIZ_TYPE_LABELS: Record<string, string> = {
  CONTRACT_SIGN: "合同签署",
  TEMPLATE_PUBLISH: "模板发布",
  CONTRACT_AMEND: "合同变更"
}

/** 映射审计业务模块为中文名称 */
function formatModuleName(moduleName?: string | null) {
  if (!moduleName) {
    return "-"
  }
  return MODULE_LABELS[moduleName] || moduleName
}

/** 映射审计业务类型为中文名称 */
function formatBizType(bizType?: string | null) {
  if (!bizType) {
    return "-"
  }
  return BIZ_TYPE_LABELS[bizType] || bizType
}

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
    <div class="page-header">
      <div>
        <h2 class="page-title">
          系统审计日志
        </h2>
        <p class="page-subtitle">
          追踪组织操作轨迹、权限调用、链上存证与文件验真记录，支持异常排查与溯源
        </p>
      </div>
    </div>

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-select v-model="moduleFilter" placeholder="业务模块" clearable class="toolbar-select" @change="handleSearch">
            <el-option label="认证授权" value="AUTH" />
            <el-option label="组织权限" value="ORG" />
            <el-option label="邀请管理" value="INVITE" />
            <el-option label="合同模板" value="TEMPLATE" />
            <el-option label="合同管理" value="CONTRACT" />
            <el-option label="合同变更" value="AMENDMENT" />
            <el-option label="电子签署" value="SIGN" />
            <el-option label="链上存证" value="BLOCKCHAIN" />
            <el-option label="文件验真" value="VERIFY" />
          </el-select>
          <el-input
            v-model="permissionFilter"
            placeholder="权限标识（如 template:publish）"
            clearable
            class="toolbar-input"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="bizTypeFilter" placeholder="业务类型" clearable class="toolbar-select" @change="handleSearch">
            <el-option label="合同签署" value="CONTRACT_SIGN" />
            <el-option label="模板发布" value="TEMPLATE_PUBLISH" />
            <el-option label="合同变更" value="CONTRACT_AMEND" />
          </el-select>
          <el-input
            v-model="contractIdInput"
            placeholder="合同编号（数字）"
            clearable
            class="toolbar-select"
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
        class="mx-4 mt-3"
        :title="`暂未拉取到审计日志：${loadError}`"
      />

      <el-table v-loading="loading" :data="logs" stripe empty-text="暂无审计日志记录">
        <el-table-column prop="createdAt" label="操作时间" width="155">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.createdAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所属组织" width="108" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.orgName || (row.orgId ? `组织 #${row.orgId}` : "-") }}
          </template>
        </el-table-column>
        <el-table-column prop="username" label="操作账号" width="100" show-overflow-tooltip />
        <el-table-column label="权限标识" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.permissionCode" class="mono-text">{{ row.permissionCode }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="业务模块" width="90">
          <template #default="{ row }">
            {{ formatModuleName(row.moduleName) }}
          </template>
        </el-table-column>
        <el-table-column label="业务类型" width="90">
          <template #default="{ row }">
            {{ formatBizType(row.bizType) }}
          </template>
        </el-table-column>
        <el-table-column prop="actionName" label="操作动作" min-width="135" show-overflow-tooltip />
        <el-table-column prop="contractId" label="合同编号" width="80">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.contractId ? `#${row.contractId}` : "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="76">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.costMs !== undefined && row.costMs !== null ? `${row.costMs} ms` : "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="70">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">
              {{ row.success === 1 ? "成功" : "失败" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="68" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row as AuditLogItem)">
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
          @current-change="loadAuditLogs"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="审计日志明细" size="520px">
      <el-descriptions v-if="currentLog" :column="1" border>
        <el-descriptions-item label="操作时间">
          <span class="tabular-nums">{{ currentLog.createdAt }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="所属组织">
          {{ currentLog.orgName || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="链路追踪号">
          <span class="mono-text break-all">{{ currentLog.traceId || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="操作人">
          {{ currentLog.username || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="持有角色">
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
        <el-descriptions-item label="权限标识">
          <span class="mono-text break-all">{{ currentLog.permissionCode || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="业务类型">
          {{ formatBizType(currentLog.bizType) }}
        </el-descriptions-item>
        <el-descriptions-item label="业务模块 / 动作">
          {{ formatModuleName(currentLog.moduleName) }} · {{ currentLog.actionName }}
        </el-descriptions-item>
        <el-descriptions-item label="请求接口">
          <span class="mono-text break-all">{{ currentLog.requestMethod || "-" }} {{ currentLog.requestUri || "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="关联合同">
          <span class="tabular-nums">{{ currentLog.contractId ? `#${currentLog.contractId}` : "-" }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="来源地址 / 耗时">
          <span class="tabular-nums">{{ currentLog.clientIp || "-" }} · {{ currentLog.costMs ?? "-" }} ms</span>
        </el-descriptions-item>
        <el-descriptions-item label="执行结果">
          <el-tag :type="currentLog.success === 1 ? 'success' : 'danger'" size="small">
            {{ currentLog.success === 1 ? "成功" : "失败" }}（{{ currentLog.responseCode ?? "-" }}）
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="请求参数">
          <pre class="detail-pre">{{ currentLog.requestParams || "无" }}</pre>
        </el-descriptions-item>
        <el-descriptions-item v-if="currentLog.errorMessage" label="错误信息">
          <pre class="detail-pre" style="color: var(--z-danger-fg)">{{ currentLog.errorMessage }}</pre>
        </el-descriptions-item>
      </el-descriptions>
    </el-drawer>
  </div>
</template>

<style lang="scss" scoped>
.break-all {
  word-break: break-all;
}

.detail-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  color: var(--z-ink-secondary);
}
</style>
