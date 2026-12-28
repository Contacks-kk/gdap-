<script lang="ts" setup>
import type { DashboardSummary, EvidenceItem } from "@@/types/domain"
import { getDashboardSummaryApi } from "@@/apis/dashboard"
import { getEvidenceListApi } from "@@/apis/evidences"
import ChainModeBadge from "@@/components/ChainModeBadge/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { useTheme } from "@@/composables/useTheme"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { Refresh } from "@element-plus/icons-vue"
import * as echarts from "echarts"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()
const { activeThemeName } = useTheme()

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
  PENDING_SEAL: "待企业盖章",
  PENDING_SIGN: "待签署",
  PENDING_EMPLOYEE_SIGN: "待员工签署",
  PARTIALLY_SIGNED: "部分签署",
  SIGNED: "已签署",
  ON_CHAIN: "已上链存证",
  REJECTED: "已拒签",
  REVOKED: "已撤销"
}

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
  return summary.value?.orgName || userStore.currentOrgName || "当前组织"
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

  // 根据当前主题切换 Scheme A 图表配色与坐标轴对比度
  const isDark = activeThemeName.value === "dark"
  const palette = isDark
    ? {
        navy: "#3b82f6",
        blue: "#60a5fa",
        green: "#22c55e",
        amber: "#f59e0b",
        slate: "#94a3b8",
        danger: "#f87171",
        axisLabel: "#94a3b8",
        splitLine: "#243045",
        legendText: "#cbd5e1",
        tooltipBg: "#1a2438",
        tooltipBorder: "#334155",
        tooltipText: "#f1f5f9"
      }
    : {
        navy: "#1e3a5f",
        blue: "#2563eb",
        green: "#16a34a",
        amber: "#d97706",
        slate: "#64748b",
        danger: "#b91c1c",
        axisLabel: "#475569",
        splitLine: "#e2e8f0",
        legendText: "#334155",
        tooltipBg: "#ffffff",
        tooltipBorder: "#e2e8f0",
        tooltipText: "#0f172a"
      }

  if (statusChartRef.value && hasStatusBreakdown.value) {
    if (!statusChart) {
      statusChart = echarts.init(statusChartRef.value)
    }

    const statusColors: Record<string, string> = {
      DRAFT: palette.slate,
      PENDING_SEAL: palette.amber,
      PENDING_SIGN: palette.amber,
      PENDING_EMPLOYEE_SIGN: palette.blue,
      PARTIALLY_SIGNED: palette.blue,
      SIGNED: palette.green,
      ON_CHAIN: palette.navy,
      REJECTED: palette.danger,
      REVOKED: palette.slate
    }

    const entries = Object.entries(summary.value.contractStatusBreakdown || {})
    statusChart.setOption({
      tooltip: {
        trigger: "axis",
        backgroundColor: palette.tooltipBg,
        borderColor: palette.tooltipBorder,
        textStyle: {
          color: palette.tooltipText
        },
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
            color: palette.splitLine
          }
        },
        axisLabel: {
          color: palette.axisLabel,
          fontSize: 12
        },
        data: entries.map(([key]) => CONTRACT_STATUS_LABELS[key] || key)
      },
      yAxis: {
        type: "value",
        minInterval: 1,
        axisLabel: {
          color: palette.axisLabel,
          fontSize: 12
        },
        splitLine: {
          lineStyle: {
            color: palette.splitLine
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
              color: statusColors[key] || palette.blue,
              borderRadius: [4, 4, 0, 0]
            }
          }))
        }
      ]
    }, true)
  }

  if (verifyChartRef.value && summary.value.totalVerifications > 0) {
    if (!verifyChart) {
      verifyChart = echarts.init(verifyChartRef.value)
    }

    verifyChart.setOption({
      tooltip: {
        trigger: "item",
        backgroundColor: palette.tooltipBg,
        borderColor: palette.tooltipBorder,
        textStyle: {
          color: palette.tooltipText
        },
        formatter: "{b}: {c} 次 ({d}%)"
      },
      legend: {
        bottom: 0,
        textStyle: {
          color: palette.legendText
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
            color: palette.legendText,
            formatter: "{b}\n{c} 次"
          },
          data: [
            {
              name: "真实有效",
              value: summary.value.matchedVerifications,
              itemStyle: {
                color: palette.green
              }
            },
            {
              name: "疑似篡改",
              value: summary.value.tamperedVerifications,
              itemStyle: {
                color: palette.amber
              }
            },
            {
              name: "未匹配 / 异常",
              value: otherVerifications.value,
              itemStyle: {
                color: palette.blue
              }
            }
          ]
        }
      ]
    }, true)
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

// 主题切换时立即重绘图表以同步坐标轴、网格、图例与提示框配色
watch(activeThemeName, () => {
  nextTick(() => {
    renderCharts()
  })
})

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
          {{ displayOrgLabel }} · 实时监控合同签署状态分布、链上存证耗时与文件验真统计
        </p>
      </div>
      <div class="header-actions">
        <ChainModeBadge v-if="summary?.activeChainMode" :mode="summary.activeChainMode" />
        <el-tag v-if="summary" :type="summary.redisEnabled ? 'success' : 'info'" effect="plain">
          缓存状态：{{ summary.redisEnabled ? "已启用" : "本地降级" }}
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
      title="当前处于本地仿真存证模式"
      description="本地仿真存证仅用于开发与离线演示；启用联盟链实时上链后，将同步记录区块高度与交易哈希。"
    />

    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`数据概览暂不可用：${loadError}`"
      description="请确认后端服务已正常启动并可访问，或点击右上角检查服务地址配置。"
    />

    <div v-loading="loading">
      <el-row :gutter="16" class="kpi-grid">
        <el-col :xs="24" :sm="12" :lg="6">
          <el-card shadow="never" class="kpi-card kpi-card--navy">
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
              平均链上耗时
            </div>
            <div class="kpi-value text-blue">
              {{ summary ? `${summary.avgPureChainMs} ms` : "--" }}
            </div>
            <div class="kpi-foot">
              平均接口耗时：{{ summary ? `${summary.avgTotalApiMs} ms` : "--" }}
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

      <el-card shadow="never" class="mt-4 table-flush-card">
        <template #header>
          <div class="card-header">
            <span>最近链上存证记录</span>
            <el-button link type="primary" @click="router.push('/evidences')">
              查看全部存证
            </el-button>
          </div>
        </template>
        <el-table :data="recentEvidences" stripe empty-text="暂无链上存证记录">
          <el-table-column prop="evidenceId" label="存证编号" min-width="135" show-overflow-tooltip>
            <template #default="{ row }">
              <span class="mono-text">{{ row.evidenceId }}</span>
            </template>
          </el-table-column>
          <el-table-column label="业务类型" width="88">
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
          <el-table-column label="存证模式" width="118">
            <template #default="{ row }">
              <ChainModeBadge :mode="row.chainMode" />
            </template>
          </el-table-column>
          <el-table-column prop="blockNumber" label="区块高度" width="78">
            <template #default="{ row }">
              <span class="tabular-nums">{{ row.blockNumber ?? "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="交易哈希" min-width="130">
            <template #default="{ row }">
              <el-button link type="primary" @click="copyToClipboard(row.txHash, '交易哈希')">
                <span class="hash-chip">{{ formatShortHash(row.txHash) }}</span>
              </el-button>
            </template>
          </el-table-column>
          <el-table-column label="链上 / 接口耗时" width="116">
            <template #default="{ row }">
              <span class="tabular-nums">{{ row.pureChainMs ?? "-" }} / {{ row.totalApiMs ?? "-" }} ms</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="104">
            <template #default="{ row }">
              <StatusTag kind="evidence" :value="row.chainStatus" />
            </template>
          </el-table-column>
          <el-table-column prop="anchoredAt" label="存证时间" width="150">
            <template #default="{ row }">
              <span class="tabular-nums">{{ row.anchoredAt || "-" }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.kpi-card {
  border-radius: var(--z-radius);
  border-top: 3px solid var(--z-border-strong);

  &--navy {
    border-top-color: var(--z-primary);
  }

  &--green {
    border-top-color: var(--z-success-dot);
  }

  &--blue {
    border-top-color: var(--z-brand);
  }

  &--ink {
    border-top-color: var(--z-ink-secondary);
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
</style>
