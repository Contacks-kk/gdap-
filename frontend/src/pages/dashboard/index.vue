<script lang="ts" setup>
import type { DashboardSummary, EvidenceItem } from "@@/types/domain"
import { getDashboardSummaryApi } from "@@/apis/dashboard"
import { getEvidenceListApi } from "@@/apis/evidences"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Refresh } from "@element-plus/icons-vue"
import * as echarts from "echarts"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const loadError = ref("")
const summary = ref<DashboardSummary | null>(null)
const recentEvidences = ref<EvidenceItem[]>([])

const statusChartRef = ref<HTMLDivElement | null>(null)
const verifyChartRef = ref<HTMLDivElement | null>(null)

let statusChart: echarts.ECharts | null = null
let verifyChart: echarts.ECharts | null = null

const CONTRACT_STATUS_LABELS: Record<string, string> = {
  DRAFT: "草稿",
  PENDING_SIGN: "待签署",
  PARTIALLY_SIGNED: "部分签署",
  SIGNED: "已签署",
  ON_CHAIN: "已上链存证",
  REJECTED: "已拒签",
  REVOKED: "已撤销"
}

const completedRate = computed(() => {
  if (!summary.value || summary.value.totalContracts <= 0) {
    return 0
  }
  const doneCount = summary.value.signedContracts + summary.value.onChainContracts
  return (doneCount / summary.value.totalContracts) * 100
})

const otherVerifications = computed(() => {
  if (!summary.value) {
    return 0
  }
  const remainder = summary.value.totalVerifications
    - summary.value.matchedVerifications
    - summary.value.tamperedVerifications
  return Math.max(0, remainder)
})

const hasStatusBreakdown = computed(() => {
  if (!summary.value?.contractStatusBreakdown) {
    return false
  }
  return Object.keys(summary.value.contractStatusBreakdown).length > 0
})

const displayOrgLabel = computed(() => {
  const name = summary.value?.orgName || userStore.currentOrgName
  const id = summary.value?.orgId ?? userStore.currentOrgId
  if (!name && !id) {
    return "当前组织"
  }
  return `${name || "组织"} (#${id ?? "-"})`
})

/** 拉取当前组织概览看板统计数据与最近上链存证记录 */
async function loadDashboard() {
  loading.value = true
  loadError.value = ""
  try {
    const [summaryRes, evidenceRes] = await Promise.all([
      getDashboardSummaryApi(),
      getEvidenceListApi({
        pageNum: 1,
        pageSize: 5
      }).catch(() => ({ data: { records: [] as EvidenceItem[] } }))
    ])

    summary.value = summaryRes.data || null
    recentEvidences.value = evidenceRes.data?.records || []

    await nextTick()
    renderCharts()
  } catch (error) {
    summary.value = null
    recentEvidences.value = []
    loadError.value = error instanceof Error ? error.message : "无法获取看板统计数据，请检查后端服务连接"
  } finally {
    loading.value = false
  }
}

/** 渲染合同状态分布柱状图与验真结果分布饼图 */
function renderCharts() {
  if (!summary.value) {
    return
  }

  if (statusChartRef.value && hasStatusBreakdown.value) {
    if (!statusChart) {
      statusChart = echarts.init(statusChartRef.value)
    }

    const isDark = document.documentElement.classList.contains("dark")
    const axisLabelColor = isDark ? "#8b94a3" : "#6d7279"
    const splitLineColor = isDark ? "#2a3039" : "#e2e4e8"
    const statusColors: Record<string, string> = {
      DRAFT: isDark ? "#636b78" : "#98a0a8",
      PENDING_SEAL: "#d97706",
      PENDING_SIGN: "#f38020",
      PENDING_EMPLOYEE_SIGN: "#f38020",
      PARTIALLY_SIGNED: isDark ? "#58a6ff" : "#0051c3",
      SIGNED: isDark ? "#34d399" : "#059669",
      ON_CHAIN: isDark ? "#34d399" : "#059669",
      REJECTED: isDark ? "#f04438" : "#d92d20",
      REVOKED: isDark ? "#636b78" : "#6d7279"
    }

    const entries = Object.entries(summary.value.contractStatusBreakdown || {})
    statusChart.setOption({
      tooltip: {
        trigger: "axis",
        axisPointer: {
          type: "shadow"
        }
      },
      grid: {
        top: 20,
        left: 36,
        right: 16,
        bottom: 36
      },
      xAxis: {
        type: "category",
        axisLine: {
          lineStyle: {
            color: splitLineColor
          }
        },
        axisLabel: {
          color: axisLabelColor,
          fontSize: 12
        },
        data: entries.map(([key]) => CONTRACT_STATUS_LABELS[key] || key)
      },
      yAxis: {
        type: "value",
        minInterval: 1,
        axisLabel: {
          color: axisLabelColor,
          fontSize: 12
        },
        splitLine: {
          lineStyle: {
            color: splitLineColor
          }
        }
      },
      series: [
        {
          name: "合同数量",
          type: "bar",
          barMaxWidth: 28,
          data: entries.map(([key, val]) => ({
            value: val,
            itemStyle: {
              color: statusColors[key] || (isDark ? "#f6821f" : "#f38020"),
              borderRadius: [4, 4, 0, 0]
            }
          }))
        }
      ]
    })
  }

  if (verifyChartRef.value && summary.value.totalVerifications > 0) {
    if (!verifyChart) {
      verifyChart = echarts.init(verifyChartRef.value)
    }

    const isDark = document.documentElement.classList.contains("dark")
    const legendColor = isDark ? "#b6bdc8" : "#4a4e54"
    verifyChart.setOption({
      tooltip: {
        trigger: "item",
        formatter: "{b}: {c} 次 ({d}%)"
      },
      legend: {
        bottom: 0,
        textStyle: {
          color: legendColor
        }
      },
      series: [
        {
          name: "验真分布",
          type: "pie",
          radius: ["48%", "74%"],
          center: ["50%", "44%"],
          avoidLabelOverlap: true,
          label: {
            show: true,
            color: legendColor,
            formatter: "{b}\n{c} 次"
          },
          data: [
            {
              name: "MATCHED 真实有效",
              value: summary.value.matchedVerifications,
              itemStyle: {
                color: isDark ? "#34d399" : "#059669"
              }
            },
            {
              name: "TAMPERED 疑似篡改",
              value: summary.value.tamperedVerifications,
              itemStyle: {
                color: isDark ? "#f04438" : "#d92d20"
              }
            },
            {
              name: "NOT_FOUND / 异常",
              value: otherVerifications.value,
              itemStyle: {
                color: isDark ? "#58a6ff" : "#0051c3"
              }
            }
          ]
        }
      ]
    })
  }
}

/** 窗口缩放时自适应重置图表尺寸 */
function handleResize() {
  if (statusChart) {
    statusChart.resize()
  }
  if (verifyChart) {
    verifyChart.resize()
  }
}

/** 格式化百分比数值 */
function formatPercent(value?: number) {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return "--"
  }
  return `${Number(value).toFixed(1)}%`
}

onMounted(() => {
  loadDashboard()
  window.addEventListener("resize", handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener("resize", handleResize)
  if (statusChart) {
    statusChart.dispose()
    statusChart = null
  }
  if (verifyChart) {
    verifyChart.dispose()
    verifyChart = null
  }
})
</script>

<template>
  <div class="app-container dashboard-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          数据概览看板
        </h2>
        <p class="page-subtitle">
          {{ displayOrgLabel }} · 实时监控合同签署状态分布、链上纯存证耗时与文件验真统计
        </p>
      </div>
      <div class="header-actions">
        <ChainModeBadge v-if="summary?.activeChainMode" :mode="summary.activeChainMode" />
        <el-tag v-if="summary" :type="summary.redisEnabled ? 'success' : 'info'" effect="plain">
          Redis 缓存：{{ summary.redisEnabled ? "已启用" : "本地降级" }}
        </el-tag>
        <el-button :icon="Refresh" :loading="loading" @click="loadDashboard">
          刷新看板
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="summary?.activeChainMode === 'LOCAL'"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      title="当前后端处于 LOCAL 本地仿真存证模式"
      description="仿真模式仅用于开发与离线演示，真实上链时后端将返回 activeChainMode=FISCO 并携带 FISCO BCOS 区块高度与交易哈希。"
    />

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`后端概览接口暂不可用：${loadError}`"
      description="请确认 Spring Boot 后端已启动并暴露 GET /api/dashboard/summary，或点击右上角切换 API 地址。"
    />

    <div v-loading="loading">
      <el-row :gutter="16" class="kpi-grid">
        <el-col :xs="24" :sm="12" :lg="6">
          <el-card shadow="never" class="kpi-card kpi-card--orange">
            <div class="kpi-label">
              劳动合同总量
            </div>
            <div class="kpi-value">
              {{ summary ? summary.totalContracts : "--" }}
            </div>
            <div class="kpi-foot">
              待签署 {{ summary ? summary.pendingSignContracts : "--" }} · 已签署 {{ summary ? summary.signedContracts : "--" }} · 已上链 {{ summary ? summary.onChainContracts : "--" }}
            </div>
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :lg="6">
          <el-card shadow="never" class="kpi-card kpi-card--green">
            <div class="kpi-label">
              已确认链上存证
            </div>
            <div class="kpi-value text-emerald">
              {{ summary ? summary.totalAnchoredEvidences : "--" }}
            </div>
            <div class="kpi-foot">
              签署/上链完成率 {{ formatPercent(completedRate) }}
            </div>
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :lg="6">
          <el-card shadow="never" class="kpi-card kpi-card--blue">
            <div class="kpi-label">
              平均纯上链耗时 (pureChainMs)
            </div>
            <div class="kpi-value text-blue">
              {{ summary ? `${summary.avgPureChainMs} ms` : "--" }}
            </div>
            <div class="kpi-foot">
              端到端接口均耗 (totalApiMs)：{{ summary ? `${summary.avgTotalApiMs} ms` : "--" }}
            </div>
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="12" :lg="6">
          <el-card shadow="never" class="kpi-card kpi-card--ink">
            <div class="kpi-label">
              累计文件验真次数
            </div>
            <div class="kpi-value">
              {{ summary ? summary.totalVerifications : "--" }}
            </div>
            <div class="kpi-foot">
              真实有效 {{ summary ? summary.matchedVerifications : "--" }} · 疑似篡改 {{ summary ? summary.tamperedVerifications : "--" }}
            </div>
          </el-card>
        </el-col>
      </el-row>

      <el-row
        v-if="summary && (summary.activeMemberCount !== undefined || summary.publishedTemplateCount !== undefined || summary.pendingAmendmentCount !== undefined)"
        :gutter="16"
        class="mt-3"
      >
        <el-col :xs="24" :sm="8">
          <el-card shadow="never" class="mini-kpi">
            <span>在职组织成员</span>
            <strong>{{ summary.activeMemberCount ?? "-" }}</strong>
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="8">
          <el-card shadow="never" class="mini-kpi">
            <span>已发布锚定模板</span>
            <strong>{{ summary.publishedTemplateCount ?? "-" }}</strong>
          </el-card>
        </el-col>
        <el-col :xs="24" :sm="8">
          <el-card shadow="never" class="mini-kpi">
            <span>待处理合同变更</span>
            <strong>{{ summary.pendingAmendmentCount ?? "-" }}</strong>
          </el-card>
        </el-col>
      </el-row>

      <el-row :gutter="16" class="mt-4">
        <el-col :xs="24" :lg="15">
          <el-card shadow="never">
            <template #header>
              <div class="card-header">
                <span>劳动合同生命周期状态分布</span>
              </div>
            </template>
            <div v-if="hasStatusBreakdown" ref="statusChartRef" class="chart-box" />
            <el-empty v-else description="暂无合同状态统计数据" :image-size="72" />
          </el-card>
        </el-col>
        <el-col :xs="24" :lg="9">
          <el-card shadow="never">
            <template #header>
              <div class="card-header">
                <span>第三方文件验真结果分布</span>
              </div>
            </template>
            <div
              v-if="summary && summary.totalVerifications > 0"
              ref="verifyChartRef"
              class="chart-box"
            />
            <el-empty v-else description="暂无外部验真分布数据" :image-size="72" />
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="never" class="mt-4">
        <template #header>
          <div class="card-header">
            <span>最近链上存证记录</span>
            <el-button link type="primary" @click="router.push('/evidences')">
              查看全部存证
            </el-button>
          </div>
        </template>
        <el-table :data="recentEvidences" stripe empty-text="暂无链上存证记录">
          <el-table-column prop="evidenceId" label="存证编号" width="175" />
          <el-table-column label="业务类型" width="140">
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
          <el-table-column label="存证模式" width="145">
            <template #default="{ row }">
              <ChainModeBadge :mode="row.chainMode" />
            </template>
          </el-table-column>
          <el-table-column prop="blockNumber" label="区块高度" width="100" />
          <el-table-column label="交易哈希 (txHash)" min-width="170">
            <template #default="{ row }">
              <el-button link type="primary" @click="copyToClipboard(row.txHash, '交易哈希')">
                <span class="hash-chip">{{ formatShortHash(row.txHash) }}</span>
              </el-button>
            </template>
          </el-table-column>
          <el-table-column label="耗时 (纯链 / 总计)" width="145">
            <template #default="{ row }">
              {{ row.pureChainMs ?? "-" }} ms / {{ row.totalApiMs ?? "-" }} ms
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <StatusTag kind="evidence" :value="row.chainStatus" />
            </template>
          </el-table-column>
          <el-table-column prop="anchoredAt" label="存证时间" width="165" />
        </el-table>
      </el-card>
    </div>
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
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--z-ink);
}

.page-subtitle {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--z-ink-muted);
}

.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.kpi-card {
  border-radius: var(--z-radius);
  border-top: 3px solid var(--z-border-strong);

  &--orange {
    border-top-color: var(--z-brand);
  }

  &--green {
    border-top-color: var(--z-success-dot);
  }

  &--blue {
    border-top-color: var(--z-link);
  }

  &--ink {
    border-top-color: var(--z-ink);
  }
}

.kpi-label {
  font-size: 12px;
  font-weight: 500;
  color: var(--z-ink-muted);
}

.kpi-value {
  margin: 10px 0 6px;
  font-size: 26px;
  font-weight: 600;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
  color: var(--z-ink);
}

.kpi-foot {
  font-size: 12px;
  color: var(--z-ink-muted);
  font-variant-numeric: tabular-nums;
}

.mini-kpi {
  border-radius: var(--z-radius);
  :deep(.el-card__body) {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 12px 16px;
    font-size: 13px;
    color: var(--z-ink-secondary);
  }
  strong {
    font-size: 18px;
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--z-ink);
  }
}

.text-emerald {
  color: var(--z-success-fg);
}

.text-blue {
  color: var(--z-link);
}

.text-amber {
  color: var(--z-warn-fg);
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}

.chart-box {
  width: 100%;
  height: 300px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}
</style>
