<script lang="ts" setup>
import type { ContractOriginalSummaryItem, OriginalParticipantItem, SealItem } from "@@/types/domain"
import { createAmendmentApi } from "@@/apis/amendments"
import { getContractOriginalsApi, getOriginalParticipantsApi } from "@@/apis/contracts"
import { sealSignTaskApi } from "@@/apis/employee"
import { getSealsApi } from "@@/apis/seals"
import { downloadTemplateVersionApi } from "@@/apis/templates"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import StatusTag from "@@/components/StatusTag/index.vue"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { ArrowLeft, Edit, Promotion, Refresh, Stamp, View } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const templateId = computed(() => String(route.params.templateId || ""))

const loading = ref(false)
const loadError = ref("")
const originalSummary = ref<ContractOriginalSummaryItem | null>(null)
const participants = ref<OriginalParticipantItem[]>([])
const seals = ref<SealItem[]>([])

const keyword = ref("")
const statusFilter = ref("")

const previewVisible = ref(false)
const previewLoading = ref(false)
const previewError = ref("")
const previewBlob = ref<Blob | null>(null)

const sealDialogVisible = ref(false)
const sealing = ref(false)
const sealTarget = ref<OriginalParticipantItem | null>(null)
const selectedSealId = ref<number | undefined>(undefined)
const sealComment = ref("")

const amendDialogVisible = ref(false)
const amending = ref(false)
const amendTarget = ref<OriginalParticipantItem | null>(null)
const amendReason = ref("")
const amendSummary = ref("")

const canLaunch = computed(() => userStore.permissions.includes("contract:launch"))
const canSeal = computed(() => userStore.permissions.includes("seal:company_stamp"))
const canAmend = computed(() => userStore.permissions.includes("contract:amend"))

const filteredParticipants = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return participants.value.filter((item) => {
    if (statusFilter.value && item.status !== statusFilter.value) {
      return false
    }
    if (!term) {
      return true
    }
    return (item.employeeName || "").toLowerCase().includes(term)
      || (item.employeeUsername || "").toLowerCase().includes(term)
      || (item.employeeNo || "").toLowerCase().includes(term)
      || (item.deptName || "").toLowerCase().includes(term)
      || (item.contractNo || "").toLowerCase().includes(term)
  })
})

/** 加载合同原件摘要与该原件下的签署人员明细 */
async function loadData() {
  if (!templateId.value) {
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const [origRes, partRes, sealRes] = await Promise.all([
      getContractOriginalsApi().catch(() => ({ data: [] as ContractOriginalSummaryItem[] })),
      getOriginalParticipantsApi(templateId.value),
      getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])

    const origList = Array.isArray(origRes.data) ? origRes.data : []
    originalSummary.value = origList.find(item => String(item.templateId) === templateId.value) || null
    participants.value = Array.isArray(partRes.data) ? partRes.data : []
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []
  } catch (error) {
    participants.value = []
    loadError.value = error instanceof Error ? error.message : "加载签署人员列表失败"
  } finally {
    loading.value = false
  }
}

/** 预览当前合同原件已发布版本 PDF */
async function openOriginalPreview() {
  const verId = originalSummary.value?.latestPublishedVersionId
  if (!verId) {
    ElMessage.warning("该合同原件暂无已发布版本可预览")
    return
  }

  previewVisible.value = true
  previewLoading.value = true
  previewError.value = ""
  previewBlob.value = null
  try {
    const blob = await downloadTemplateVersionApi(templateId.value, verId)
    previewBlob.value = blob
  } catch (error) {
    previewError.value = error instanceof Error ? error.message : "加载原件 PDF 失败"
  } finally {
    previewLoading.value = false
  }
}

/** 获取成员头像首字符占位符 */
function getAvatarInitial(name?: string | null, username?: string | null): string {
  return (name || username || "人").trim().slice(0, 1).toUpperCase()
}

/** 将印章类型枚举映射为中文标签 */
function formatSealTypeLabel(sealType?: string | null): string {
  const map: Record<string, string> = {
    OFFICIAL: "企业公章",
    CONTRACT: "合同专用章",
    LEGAL_REP: "法人名章",
    PERSONAL_SIGN: "手写签名章"
  }
  if (!sealType) {
    return "印章"
  }
  return map[sealType.toUpperCase()] || "印章"
}

/** 点击人员行跳转到三级合同详情与修改历史页 */
function goContractDetail(contractId: number) {
  router.push({
    path: `/contracts/detail/${contractId}`,
    query: {
      from: "original",
      templateId: templateId.value
    }
  })
}

/** 打开企业盖章弹窗 */
function openSealDialog(row: OriginalParticipantItem) {
  if (!row.pendingTaskId) {
    goContractDetail(row.contractId)
    return
  }
  const defaultSeal = seals.value.find(item => item.isDefault) || seals.value[0]
  sealTarget.value = row
  selectedSealId.value = defaultSeal?.id
  sealComment.value = ""
  sealDialogVisible.value = true
}

/** 提交企业电子印章盖章 */
async function handleConfirmSeal() {
  if (!sealTarget.value?.pendingTaskId) {
    return
  }

  sealing.value = true
  try {
    const res = await sealSignTaskApi(sealTarget.value.pendingTaskId, {
      sealId: selectedSealId.value,
      stampPage: 1,
      signComment: sealComment.value.trim() || undefined
    })
    ElMessage.success(`企业盖章成功（生成版本 v${res.data?.versionNo ?? "-"}）`)
    sealDialogVisible.value = false
    loadData()
  } catch {
    // 拦截器已统一提示
  } finally {
    sealing.value = false
  }
}

/** 打开发起变更弹窗 */
function openAmendDialog(row: OriginalParticipantItem) {
  amendTarget.value = row
  amendReason.value = ""
  amendSummary.value = ""
  amendDialogVisible.value = true
}

/** 提交合同变更协议草稿 */
async function handleConfirmAmend() {
  if (!amendTarget.value) {
    return
  }
  if (!amendReason.value.trim()) {
    ElMessage.warning("请填写变更原因")
    return
  }

  amending.value = true
  try {
    await createAmendmentApi(amendTarget.value.contractId, {
      reason: amendReason.value.trim(),
      diffSummaryJson: amendSummary.value.trim() || undefined
    })
    ElMessage.success("变更协议已发起，可在「合同管理 - 待办盖章与变更」中盖章")
    amendDialogVisible.value = false
    loadData()
  } catch {
    // 拦截器已统一提示
  } finally {
    amending.value = false
  }
}

onMounted(() => {
  loadData()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <el-breadcrumb separator="/" class="mb-2">
          <el-breadcrumb-item :to="{ path: '/contracts/originals' }">
            原件管理
          </el-breadcrumb-item>
          <el-breadcrumb-item>{{ originalSummary?.templateName || `原件 #${templateId}` }}</el-breadcrumb-item>
        </el-breadcrumb>
        <h2 class="page-title">
          {{ originalSummary?.templateName || `签署人员列表 #${templateId}` }}
        </h2>
        <p class="page-subtitle">
          查看该合同原件下的全部签署人员、当前版本、变更次数与实时状态
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="ArrowLeft" @click="router.push('/contracts/originals')">
          返回原件管理
        </el-button>
        <el-button
          v-if="originalSummary?.latestPublishedVersionId"
          :icon="View"
          @click="openOriginalPreview"
        >
          预览原件
        </el-button>
        <el-button
          v-if="canLaunch && originalSummary?.latestPublishedVersionId"
          type="primary"
          :icon="Promotion"
          @click="router.push({ path: '/contracts/launch', query: { templateId } })"
        >
          发起签约
        </el-button>
      </div>
    </div>

    <el-card v-if="originalSummary" shadow="never" class="mb-4">
      <div class="summary-strip">
        <div class="summary-item">
          <span class="label">原件编码</span>
          <span class="value mono-text">{{ originalSummary.templateCode }}</span>
        </div>
        <div class="summary-item">
          <span class="label">已发布版本</span>
          <span class="value">v{{ originalSummary.latestPublishedVersionNo ?? originalSummary.latestVersionNo ?? 1 }}</span>
        </div>
        <div class="summary-item">
          <span class="label">原件哈希</span>
          <el-button
            v-if="originalSummary.latestPublishedHash"
            link
            type="primary"
            @click="copyToClipboard(originalSummary.latestPublishedHash, '原件哈希')"
          >
            <span class="mono-text">{{ formatShortHash(originalSummary.latestPublishedHash, 8, 6) }}</span>
          </el-button>
          <span v-else class="value">-</span>
        </div>
        <div class="summary-item">
          <span class="label">签名框数量</span>
          <span class="value">{{ originalSummary.signFieldCount ?? 0 }} 个</span>
        </div>
        <div class="summary-item">
          <span class="label">已签 / 总份数</span>
          <span class="value tabular-nums">{{ originalSummary.signedMemberCount ?? 0 }} / {{ originalSummary.totalContracts ?? participants.length }}</span>
        </div>
        <div class="summary-item">
          <span class="label">待盖章 / 待签 / 待变更</span>
          <span class="value tabular-nums">
            {{ originalSummary.pendingSealCount ?? 0 }} / {{ originalSummary.pendingSignCount ?? 0 }} / {{ originalSummary.pendingAmendmentCount ?? 0 }}
          </span>
        </div>
      </div>
    </el-card>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载人员明细异常：${loadError}`"
    />

    <el-card shadow="never" class="table-flush-card">
      <div class="toolbar-top">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="搜索姓名 / 账号 / 工号 / 部门 / 合同编号"
            clearable
            class="toolbar-input"
          />
          <el-select v-model="statusFilter" placeholder="合同状态" clearable class="toolbar-select">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="待企业盖章" value="PENDING_SEAL" />
            <el-option label="待员工签署" value="PENDING_EMPLOYEE_SIGN" />
            <el-option label="已上链存证" value="ON_CHAIN" />
            <el-option label="已拒签" value="REJECTED" />
            <el-option label="已过期" value="EXPIRED" />
            <el-option label="已撤销" value="REVOKED" />
          </el-select>
        </div>
        <el-button :icon="Refresh" :loading="loading" @click="loadData">
          刷新
        </el-button>
      </div>

      <el-table
        v-loading="loading"
        :data="filteredParticipants"
        class="participants-table"
        empty-text="该合同原件下暂无签署人员"
        @row-click="(row: OriginalParticipantItem) => goContractDetail(row.contractId)"
      >
        <el-table-column label="成员姓名" min-width="200">
          <template #default="{ row }">
            <div class="person-cell">
              <el-avatar
                :size="30"
                :src="resolvePublicAssetUrl(row.employeeAvatarUrl) || undefined"
                class="person-avatar"
              >
                {{ getAvatarInitial(row.employeeName, row.employeeUsername) }}
              </el-avatar>
              <div class="person-info">
                <span class="person-name">{{ row.employeeName || row.employeeUsername || "-" }}</span>
                <span v-if="row.employeeUsername" class="person-username">@{{ row.employeeUsername }}</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="employeeNo" label="工号" width="105">
          <template #default="{ row }">
            {{ row.employeeNo || "-" }}
          </template>
        </el-table-column>
        <el-table-column prop="deptName" label="部门" min-width="120">
          <template #default="{ row }">
            {{ row.deptName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="合同编号" min-width="175">
          <template #default="{ row }">
            <span class="mono-text">{{ row.contractNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <StatusTag kind="contract" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="存证状态" width="110">
          <template #default="{ row }">
            <StatusTag v-if="row.chainStatus" kind="evidence" :value="row.chainStatus" />
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="65">
          <template #default="{ row }">
            v{{ row.currentVersionNo ?? 1 }}
          </template>
        </el-table-column>
        <el-table-column label="变更次数" width="85">
          <template #default="{ row }">
            {{ row.amendmentCount ?? 0 }} 次
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="165">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.updatedAt || row.createdAt || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canSeal && (row.status === 'PENDING_SEAL' || row.pendingTaskType === 'SEAL_STAMP')"
              link
              type="warning"
              :icon="Stamp"
              @click.stop="openSealDialog(row as OriginalParticipantItem)"
            >
              企业盖章
            </el-button>
            <el-button
              v-if="canAmend && (row.status === 'ON_CHAIN' || row.status === 'SIGNED')"
              link
              type="primary"
              :icon="Edit"
              @click.stop="openAmendDialog(row as OriginalParticipantItem)"
            >
              发起变更
            </el-button>
            <el-button
              link
              type="primary"
              :icon="View"
              @click.stop="goContractDetail(row.contractId)"
            >
              查看历史
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="previewVisible" title="预览合同原件" width="84%" top="4vh" destroy-on-close>
      <div class="preview-box">
        <PdfPreviewer
          :source="previewBlob"
          :file-name="originalSummary ? `${originalSummary.templateName}.pdf` : '合同原件.pdf'"
          :loading="previewLoading"
          :error-message="previewError"
          @retry="openOriginalPreview"
        />
      </div>
    </el-dialog>

    <el-dialog v-model="sealDialogVisible" title="使用组织电子印章盖章" width="460px">
      <div class="mb-3 muted-text">
        合同编号：{{ sealTarget?.contractNo || "-" }} · 成员：{{ sealTarget?.employeeName || "-" }}
      </div>
      <el-form label-position="top">
        <el-form-item label="选择组织电子印章">
          <el-select v-model="selectedSealId" clearable placeholder="使用组织默认印章" class="w-full">
            <el-option
              v-for="seal in seals"
              :key="seal.id"
              :label="`${seal.sealName}（${formatSealTypeLabel(seal.sealType)}）`"
              :value="seal.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="盖章备注（选填）">
          <el-input v-model="sealComment" placeholder="如：组织加盖合同专用章" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sealDialogVisible = false">
          取消
        </el-button>
        <el-button type="warning" :loading="sealing" @click="handleConfirmSeal">
          确认盖章
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="amendDialogVisible" title="发起合同变更" width="520px">
      <div class="mb-3 muted-text">
        目标合同：{{ amendTarget?.contractNo || "-" }} · 成员：{{ amendTarget?.employeeName || "-" }}
      </div>
      <el-form label-position="top">
        <el-form-item label="变更原因" required>
          <el-input v-model="amendReason" placeholder="例如：条款调整或补充约定" />
        </el-form-item>
        <el-form-item label="变更摘要（选填）">
          <el-input v-model="amendSummary" type="textarea" :rows="3" placeholder="简述变更内容" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="amendDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="amending" @click="handleConfirmAmend">
          发起变更
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.summary-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 14px;
}

.summary-item {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;

  .label {
    font-size: 12px;
    color: var(--z-ink-muted);
  }

  .value {
    font-size: 14px;
    font-weight: 600;
    color: var(--z-ink);
  }
}

.person-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.person-avatar {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  background-color: var(--z-avatar-bg);
  color: var(--z-avatar-fg);
}

.person-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.3;
}

.person-name {
  font-weight: 600;
  color: var(--z-ink);
  cursor: pointer;
}

.person-username {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--z-ink-muted);
}

:deep(.participants-table) {
  tbody tr {
    cursor: pointer;
  }
}

.muted-text {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.preview-box {
  height: 74vh;
  overflow: hidden;
}
</style>
