<script lang="ts" setup>
import type {
  PersonalContractFilter,
  PersonalContractItem
} from "@@/apis/personal"
import {
  formatCounterpartyStatus,
  formatPersonalContractType,
  formatPersonalRoleLabel,
  getPersonalContractsApi,
  PERSONAL_CONTRACT_TYPE_OPTIONS
} from "@@/apis/personal"
import StatusTag from "@@/components/StatusTag/index.vue"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import { copyToClipboard } from "@@/utils/crypto"
import {
  CopyDocument,
  Download,
  EditPen,
  FolderOpened,
  Grid,
  Plus,
  Promotion,
  Refresh,
  Search
} from "@element-plus/icons-vue"
import QRCode from "qrcode"

const router = useRouter()

const activeFilter = ref<PersonalContractFilter>("ALL")
const contractType = ref("")
const keyword = ref("")
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const loading = ref(false)
const loadError = ref("")
const records = ref<PersonalContractItem[]>([])

const qrVisible = ref(false)
const qrItem = ref<PersonalContractItem | null>(null)
const qrCanvasRef = ref<HTMLCanvasElement | null>(null)
const qrDataUrl = ref("")

/** 解析个人合同当前可用的邀请令牌 */
function resolveInviteToken(item: PersonalContractItem): string {
  return item.activeInvite?.inviteToken
    || item.activeInvite?.token
    || item.inviteToken
    || ""
}

/** 构造兼容 hash 与 history 路由模式的个人签约邀请完整链接 */
function buildPersonalInviteUrl(item: PersonalContractItem): string {
  const directUrl = item.activeInvite?.inviteUrl || item.inviteUrl
  if (directUrl && /^https?:\/\//i.test(directUrl)) {
    return directUrl
  }

  const token = resolveInviteToken(item)
  if (!token) {
    return ""
  }

  const resolved = router.resolve({
    path: `/personal/sign/${encodeURIComponent(token)}`
  })
  const rawHref = resolved.href.replace(/#+/g, "#")
  const normalizedHref = rawHref.startsWith("/") ? rawHref : `/${rawHref}`
  const basePath = window.location.pathname.replace(/\/+$/, "")

  // hash 模式下保留当前部署子路径并防止重复 # 符号
  if (normalizedHref.startsWith("/#")) {
    return `${window.location.origin}${basePath}${normalizedHref}`
  }
  return `${window.location.origin}${normalizedHref}`
}

/** 判断行记录是否展示二维码邀请操作 */
function canShowInviteAction(item: PersonalContractItem): boolean {
  if (item.myRole !== "PARTY_A") {
    return false
  }
  if (item.status === "ON_CHAIN" || item.status === "SIGNED" || item.status === "REVOKED") {
    return false
  }
  if (item.inviteStatus === "REVOKED" || item.inviteStatus === "CLAIMED" || item.inviteStatus === "EXPIRED") {
    return false
  }
  return Boolean(resolveInviteToken(item) || item.activeInvite?.inviteUrl || item.inviteUrl)
}

/** 判断行记录是否可立即进入签署 */
function canGoSign(item: PersonalContractItem): boolean {
  if (item.waitingForMe || item.canSign) {
    return true
  }
  return activeFilter.value === "PENDING_ME" && item.status !== "ON_CHAIN" && item.status !== "REVOKED"
}

/** 加载个人签约合同分页列表 */
async function loadContracts() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getPersonalContractsApi({
      filter: activeFilter.value,
      contractType: contractType.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })

    const data = res.data
    if (Array.isArray(data)) {
      records.value = data
      total.value = data.length
    } else if (data && Array.isArray(data.records)) {
      records.value = data.records
      total.value = Number(data.total ?? data.records.length)
    } else {
      records.value = []
      total.value = 0
    }
  } catch (error) {
    records.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载个人签约列表失败"
  } finally {
    loading.value = false
  }
}

/** 切换顶部状态筛选项并重置分页 */
function handleFilterChange() {
  pageNum.value = 1
  loadContracts()
}

/** 重置签约记录筛选条件并重新查询 */
function handleResetSearch() {
  pageNum.value = 1
  loadContracts()
}

/** 跳转至发起个人签约向导 */
function goCreate() {
  router.push("/personal/contracts/create")
}

/** 跳转至个人合同详情页 */
function goDetail(row: PersonalContractItem) {
  router.push(`/personal/contracts/${row.id}`)
}

/** 打开并渲染个人签约邀请二维码弹窗 */
async function openQrModal(row: PersonalContractItem) {
  const url = buildPersonalInviteUrl(row)
  if (!url) {
    ElMessage.warning("当前合同暂无有效邀请链接，请进入详情页重新生成")
    return
  }

  qrItem.value = row
  qrDataUrl.value = ""
  qrVisible.value = true
  await nextTick()

  // 使用 qrcode 库同时生成展示画布与可下载 PNG 数据流
  try {
    if (qrCanvasRef.value) {
      await QRCode.toCanvas(qrCanvasRef.value, url, {
        width: 240,
        margin: 2
      })
    }
    qrDataUrl.value = await QRCode.toDataURL(url, {
      width: 360,
      margin: 2
    })
  } catch {
    ElMessage.warning("二维码渲染失败，请直接复制邀请链接")
  }
}

/** 下载当前弹窗的签约邀请二维码 PNG */
function handleDownloadQr() {
  if (!qrDataUrl.value || !qrItem.value) {
    return
  }
  const link = document.createElement("a")
  link.href = qrDataUrl.value
  link.download = `personal_sign_${qrItem.value.contractNo || qrItem.value.id}.png`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

/** 获取个人合同对方头像地址 */
function resolveCounterpartyAvatar(item: PersonalContractItem): string | undefined {
  const raw = item.myRole === "PARTY_B" ? item.initiatorAvatarUrl : item.counterpartyAvatarUrl
  return resolvePublicAssetUrl(raw) || undefined
}

/** 获取个人合同对方头像首字符占位 */
function getCounterpartyInitial(item: PersonalContractItem): string {
  const name = item.myRole === "PARTY_B"
    ? (item.initiatorName || item.partyAName || item.counterpartyName)
    : (item.counterpartyName || item.partyBName)
  return (name || "对").trim().slice(0, 1).toUpperCase()
}

/** 解析对方状态标签样式 */
function resolveCounterpartyTone(item: PersonalContractItem): string {
  if (item.chainStatus === "CONFIRMED" || item.status === "ON_CHAIN") {
    return "is-done"
  }
  if (item.counterpartyUserId || item.counterpartyName || item.counterpartyStatus === "CLAIMED" || item.inviteStatus === "CLAIMED") {
    return "is-claimed"
  }
  return "is-waiting"
}

onMounted(() => {
  loadContracts()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          合同管理
        </h2>
        <p class="page-subtitle">
          个人空间 · 管理个人直签协议进度，定稿后永久上链存证
        </p>
      </div>
      <div class="header-actions">
        <el-button type="primary" :icon="Plus" @click="goCreate()">
          发起签约
        </el-button>
        <el-button :icon="FolderOpened" @click="router.push('/personal/originals')">
          原件管理
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载个人签约数据异常：${loadError}`"
    />

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
            <el-radio-group v-model="activeFilter" size="small" class="sub-filter-group" @change="handleFilterChange">
              <el-radio-button value="ALL">
                全部
              </el-radio-button>
              <el-radio-button value="PENDING_ME">
                待我签
              </el-radio-button>
              <el-radio-button value="WAITING_OTHER">
                待对方
              </el-radio-button>
              <el-radio-button value="COMPLETED">
                已上链
              </el-radio-button>
            </el-radio-group>

            <div class="toolbar-filters filter-end">
              <el-select
                v-model="contractType"
                clearable
                placeholder="协议类型"
                class="toolbar-select"
                @change="handleResetSearch"
              >
                <el-option
                  v-for="opt in PERSONAL_CONTRACT_TYPE_OPTIONS"
                  :key="opt.value"
                  :label="opt.label"
                  :value="opt.value"
                />
              </el-select>
              <el-input
                v-model="keyword"
                clearable
                placeholder="搜索标题或合同编号"
                class="toolbar-input"
                :prefix-icon="Search"
                @keyup.enter="handleResetSearch"
                @clear="handleResetSearch"
              />
              <el-button :icon="Search" @click="handleResetSearch">
                查询
              </el-button>
              <el-button :icon="Refresh" :loading="loading" @click="loadContracts">
                刷新
              </el-button>
            </div>
          </div>

          <el-table v-loading="loading" :data="records" class="personal-table">
            <template #empty>
              <el-empty description="暂无符合条件的个人签约记录" :image-size="72">
                <el-button type="primary" :icon="Promotion" @click="goCreate()">
                  发起签约
                </el-button>
              </el-empty>
            </template>

            <el-table-column label="协议标题" min-width="230">
              <template #default="{ row }">
                <button type="button" class="title-link-btn" @click="goDetail(row as PersonalContractItem)">
                  {{ row.title }}
                </button>
                <div class="row-sub mono-text">
                  {{ row.contractNo }}
                </div>
              </template>
            </el-table-column>

            <el-table-column label="类型" width="110">
              <template #default="{ row }">
                <el-tag size="small" type="info" effect="plain">
                  {{ formatPersonalContractType(row.contractType) }}
                </el-tag>
              </template>
            </el-table-column>

            <el-table-column label="我的角色" width="95">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="row.myRole === 'PARTY_A' ? 'primary' : 'success'"
                  effect="light"
                >
                  {{ formatPersonalRoleLabel(row.myRole) }}
                </el-tag>
              </template>
            </el-table-column>

            <el-table-column label="对方状态" min-width="180">
              <template #default="{ row }">
                <div class="counterparty-cell">
                  <el-avatar
                    :size="26"
                    :src="resolveCounterpartyAvatar(row as PersonalContractItem)"
                    class="counterparty-avatar"
                  >
                    {{ getCounterpartyInitial(row as PersonalContractItem) }}
                  </el-avatar>
                  <span class="counterparty-pill" :class="resolveCounterpartyTone(row as PersonalContractItem)">
                    <span class="cp-dot" />
                    <span>{{ formatCounterpartyStatus(row as PersonalContractItem) }}</span>
                  </span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="状态" width="135">
              <template #default="{ row }">
                <StatusTag kind="contract" :value="row.status" />
              </template>
            </el-table-column>

            <el-table-column label="更新时间" width="168">
              <template #default="{ row }">
                <span class="tabular-nums text-muted">{{ row.updatedAt || row.createdAt || "-" }}</span>
              </template>
            </el-table-column>

            <el-table-column label="操作" width="230" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" @click="goDetail(row as PersonalContractItem)">
                    查看详情
                  </el-button>
                  <el-button
                    v-if="canShowInviteAction(row as PersonalContractItem)"
                    link
                    type="primary"
                    :icon="Grid"
                    @click="openQrModal(row as PersonalContractItem)"
                  >
                    二维码邀请
                  </el-button>
                  <el-button
                    v-if="canGoSign(row as PersonalContractItem)"
                    link
                    type="warning"
                    :icon="EditPen"
                    @click="goDetail(row as PersonalContractItem)"
                  >
                    去签署
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="total > 0" class="table-pager">
            <el-pagination
              v-model:current-page="pageNum"
              v-model:page-size="pageSize"
              :page-sizes="[10, 20, 50]"
              :total="total"
              layout="total, sizes, prev, pager, next"
              @current-change="loadContracts"
              @size-change="handleResetSearch"
            />
          </div>
    </el-card>

    <el-dialog v-model="qrVisible" title="扫码认领并签署协议" width="420px">
      <div v-if="qrItem" class="qr-box">
        <div class="qr-meta">
          <div class="qr-title">
            {{ qrItem.title }}
          </div>
          <div class="qr-sub">
            {{ formatPersonalContractType(qrItem.contractType) }}
            <span v-if="qrItem.bindPhoneMasked || qrItem.activeInvite?.bindPhoneMasked">
              · 限定手机号 {{ qrItem.bindPhoneMasked || qrItem.activeInvite?.bindPhoneMasked }}
            </span>
          </div>
        </div>
        <div class="qr-plate">
          <canvas ref="qrCanvasRef" class="qr-canvas" />
          <span class="qr-plate-caption">请使用手机扫码认领并签署</span>
        </div>
        <div class="qr-url mono-text">
          {{ buildPersonalInviteUrl(qrItem) }}
        </div>
        <div class="qr-actions">
          <el-button
            type="primary"
            :icon="CopyDocument"
            @click="copyToClipboard(buildPersonalInviteUrl(qrItem), '签约邀请链接')"
          >
            复制邀请链接
          </el-button>
          <el-button plain :icon="Download" :disabled="!qrDataUrl" @click="handleDownloadQr">
            下载二维码
          </el-button>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sub-filter-group {
  flex-shrink: 0;
}

.filter-end {
  justify-content: flex-end;
}

.personal-table {
  width: 100%;
}

.title-link-btn {
  padding: 0;
  border: none;
  background: transparent;
  color: var(--z-ink);
  font-size: 13px;
  font-weight: 600;
  text-align: left;
  cursor: pointer;

  &:hover {
    color: var(--z-link);
  }
}

.row-sub {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--z-ink-muted);
}

.counterparty-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.counterparty-avatar {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 600;
  background-color: var(--z-avatar-bg);
  color: var(--z-avatar-fg);
}

.counterparty-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--z-ink-secondary);

  .cp-dot {
    width: 6px;
    height: 6px;
    border-radius: 999px;
    background-color: var(--z-border-strong);
    flex-shrink: 0;
  }

  &.is-waiting {
    color: var(--z-warn-fg);

    .cp-dot {
      background-color: var(--z-warn-dot);
    }
  }

  &.is-claimed {
    color: var(--z-info-fg);

    .cp-dot {
      background-color: var(--z-info-dot);
    }
  }

  &.is-done {
    color: var(--z-success-fg);

    .cp-dot {
      background-color: var(--z-success-dot);
    }
  }
}

.text-muted {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.qr-meta {
  text-align: center;
}

.qr-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--z-ink);
}

.qr-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.qr-plate {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 12px 14px 10px;
  border-radius: 10px;
  border: 1px solid var(--z-paper-border);
  background-color: var(--z-paper-bg);
}

.qr-canvas {
  display: block;
}

.qr-plate-caption {
  font-size: 11.5px;
  color: #475569;
}

.qr-url {
  width: 100%;
  padding: 8px 10px;
  border-radius: var(--z-radius-sm);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
  color: var(--z-ink-secondary);
  text-align: center;
  word-break: break-all;
}

.qr-actions {
  display: flex;
  gap: 10px;
}
</style>
