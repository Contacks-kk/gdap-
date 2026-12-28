<script lang="ts" setup>
import type {
  ContractOriginalSummaryItem,
  OrgMemberItem,
  SealItem,
  TemplateVersionItem
} from "@@/types/domain"
import {
  batchLaunchContractsApi,
  createContractApi,
  getContractOriginalsApi,
  submitContractForSigningApi
} from "@@/apis/contracts"
import { getMembersApi } from "@@/apis/org"
import { getSealsApi } from "@@/apis/seals"
import { downloadTemplateVersionApi, getTemplateVersionsApi } from "@@/apis/templates"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"
import { ArrowLeft, Promotion, View } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const contractTypeSuggestions = [
  "入职合同",
  "实习协议",
  "保密协议",
  "兼职协议",
  "合作协议",
  "补充协议"
]

const loading = ref(false)
const submitting = ref(false)
const originals = ref<ContractOriginalSummaryItem[]>([])
const publishedVersions = ref<TemplateVersionItem[]>([])
const members = ref<OrgMemberItem[]>([])
const seals = ref<SealItem[]>([])

const selectedTemplateId = ref<number | undefined>(undefined)
const selectedVersionId = ref<number | undefined>(undefined)

const memberKeyword = ref("")
const deptFilter = ref("")
const selectedMembers = ref<OrgMemberItem[]>([])

const form = reactive({
  title: "",
  contractType: "入职合同",
  effectiveDate: "",
  expireDate: "",
  sealId: undefined as number | undefined,
  signDeadline: "",
  remark: "",
  autoSubmit: true
})

const previewVisible = ref(false)
const previewLoading = ref(false)
const previewError = ref("")
const previewBlob = ref<Blob | null>(null)

const publishedOriginals = computed(() => {
  return originals.value.filter(item => Boolean(item.latestPublishedVersionId))
})

const selectedOriginal = computed(() => {
  return originals.value.find(item => item.templateId === selectedTemplateId.value) || null
})

const selectedVersion = computed(() => {
  return publishedVersions.value.find(item => item.id === selectedVersionId.value) || null
})

const deptOptions = computed(() => {
  const set = new Set<string>()
  for (const member of members.value) {
    if (member.deptName) {
      set.add(member.deptName)
    }
  }
  return Array.from(set)
})

const filteredMembers = computed(() => {
  const term = memberKeyword.value.trim().toLowerCase()
  return members.value.filter((member) => {
    if (deptFilter.value && member.deptName !== deptFilter.value) {
      return false
    }
    if (!term) {
      return true
    }
    return (member.realName || "").toLowerCase().includes(term)
      || (member.username || "").toLowerCase().includes(term)
      || (member.employeeNo || "").toLowerCase().includes(term)
      || (member.phone || "").toLowerCase().includes(term)
  })
})

const SEAL_TYPE_LABELS: Record<string, string> = {
  OFFICIAL: "企业公章",
  CONTRACT: "合同专用章",
  LEGAL_REP: "法人名章",
  PERSONAL_SIGN: "手写签名章"
}

/** 将印章类型枚举映射为中文标签 */
function formatSealTypeLabel(sealType?: string | null): string {
  if (!sealType) {
    return "印章"
  }
  return SEAL_TYPE_LABELS[sealType.toUpperCase()] || "印章"
}

/** 解析版本哈希字符串 */
function getVersionHash(ver?: TemplateVersionItem | null): string {
  if (!ver) {
    return ""
  }
  return ver.templateFileHash || ver.templateHash || ver.fileHash || ""
}

/** 统计版本签名框数量 */
function countVersionSignFields(ver?: TemplateVersionItem | null): number {
  if (!ver?.signFieldsJson) {
    return 0
  }
  try {
    const parsed = JSON.parse(ver.signFieldsJson)
    return Array.isArray(parsed) ? parsed.length : 0
  } catch {
    return 0
  }
}

/** 加载已发布合同原件、当前组织在职成员与电子印章 */
async function loadOptions() {
  loading.value = true
  try {
    const [origRes, memberRes, sealRes] = await Promise.all([
      getContractOriginalsApi(),
      getMembersApi({
        status: "ACTIVE"
      }).catch(() => ({ data: [] as OrgMemberItem[] })),
      getSealsApi().catch(() => ({ data: [] as SealItem[] }))
    ])

    originals.value = Array.isArray(origRes.data) ? origRes.data : []
    members.value = Array.isArray(memberRes.data) ? memberRes.data : []
    seals.value = Array.isArray(sealRes.data) ? sealRes.data : []

    const defaultSeal = seals.value.find(item => item.isDefault) || seals.value[0]
    form.sealId = defaultSeal?.id

    const presetTplId = typeof route.query.templateId === "string" && /^\d+$/.test(route.query.templateId)
      ? Number(route.query.templateId)
      : undefined
    if (presetTplId && publishedOriginals.value.some(item => item.templateId === presetTplId)) {
      selectedTemplateId.value = presetTplId
      await handleTemplateChange(presetTplId)
    } else if (publishedOriginals.value.length > 0 && !selectedTemplateId.value) {
      selectedTemplateId.value = publishedOriginals.value[0].templateId
      await handleTemplateChange(publishedOriginals.value[0].templateId)
    }
  } finally {
    loading.value = false
  }
}

/** 切换合同原件后拉取其已发布版本并回填默认标题 */
async function handleTemplateChange(templateId?: number) {
  selectedVersionId.value = undefined
  publishedVersions.value = []
  if (!templateId) {
    return
  }

  const matched = originals.value.find(item => item.templateId === templateId)
  if (matched) {
    form.title = matched.templateName
    if (matched.category) {
      form.contractType = matched.category
    }
  }

  try {
    const res = await getTemplateVersionsApi(templateId)
    const list = Array.isArray(res.data) ? res.data : []
    publishedVersions.value = list.filter(
      item => String(item.publishStatus || item.status || "") === "PUBLISHED"
    )
    if (publishedVersions.value.length > 0) {
      selectedVersionId.value = matched?.latestPublishedVersionId || publishedVersions.value[0].id
    }
  } catch {
    publishedVersions.value = []
  }
}

/** 预览当前选中已发布版本的原件 PDF */
async function openVersionPreview() {
  if (!selectedTemplateId.value || !selectedVersionId.value) {
    return
  }

  previewVisible.value = true
  previewLoading.value = true
  previewError.value = ""
  previewBlob.value = null
  try {
    const blob = await downloadTemplateVersionApi(selectedTemplateId.value, selectedVersionId.value)
    previewBlob.value = blob
  } catch (error) {
    previewError.value = error instanceof Error ? error.message : "预览原件失败"
  } finally {
    previewLoading.value = false
  }
}

/** 同步勾选中的签署成员列表 */
function handleSelectionChange(rows: OrgMemberItem[]) {
  selectedMembers.value = rows
}

/** 提交发起签约（单人走单份接口，多人走批量接口） */
async function handleSubmit() {
  if (!selectedTemplateId.value || !selectedVersionId.value) {
    ElMessage.warning("请选择已发布的合同原件及版本")
    return
  }
  if (selectedMembers.value.length === 0) {
    ElMessage.warning("请至少选择 1 名当前组织在职成员")
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning("请填写合同标题")
    return
  }

  submitting.value = true
  try {
    if (selectedMembers.value.length === 1) {
      const emp = selectedMembers.value[0]
      const createRes = await createContractApi({
        title: form.title.trim(),
        templateId: selectedTemplateId.value,
        templateVersionId: selectedVersionId.value,
        contractType: form.contractType.trim() || undefined,
        effectiveDate: form.effectiveDate || undefined,
        expireDate: form.expireDate || undefined,
        remark: form.remark.trim() || undefined,
        signers: [
          {
            userId: userStore.profile?.userId,
            signerRole: "EMPLOYER",
            signerName: userStore.realName || userStore.username || "组织经办人",
            signerPhone: userStore.profile?.phone || undefined,
            signOrder: 1,
            signDeadline: form.signDeadline || undefined
          },
          {
            userId: emp.userId,
            signerRole: "EMPLOYEE",
            signerName: emp.realName || emp.username || `成员#${emp.userId}`,
            signerPhone: emp.phone || undefined,
            signOrder: 2,
            signDeadline: form.signDeadline || undefined
          }
        ]
      })

      const createdId = createRes.data?.contract?.id
      if (form.autoSubmit && createdId) {
        await submitContractForSigningApi(createdId)
        ElMessage.success("合同已发起并提交进入企业盖章流程")
      } else {
        ElMessage.success("草稿合同已创建")
      }
    } else {
      const items = selectedMembers.value.map(emp => ({
        employeeMemberId: emp.id,
        employeeUserId: emp.userId,
        employeeName: emp.realName || emp.username || `成员#${emp.userId}`,
        employeePhone: emp.phone || undefined,
        title: form.title.trim(),
        effectiveDate: form.effectiveDate || undefined,
        expireDate: form.expireDate || undefined,
        signDeadline: form.signDeadline || undefined,
        remark: form.remark.trim() || undefined
      }))

      const res = await batchLaunchContractsApi({
        templateVersionId: selectedVersionId.value,
        title: form.title.trim(),
        contractType: form.contractType.trim() || undefined,
        sealId: form.sealId,
        effectiveDate: form.effectiveDate || undefined,
        expireDate: form.expireDate || undefined,
        signDeadline: form.signDeadline || undefined,
        remark: form.remark.trim() || undefined,
        autoSubmit: form.autoSubmit,
        items
      })
      ElMessage.success(`批量发起成功，共生成 ${res.data?.totalCount ?? selectedMembers.value.length} 份签约任务`)
    }

    router.push(`/contracts/originals/${selectedTemplateId.value}/participants`)
  } catch {
    // 拦截器已统一提示错误
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  loadOptions()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <el-breadcrumb separator="/" class="mb-2">
          <el-breadcrumb-item :to="{ path: '/contracts' }">
            合同管理
          </el-breadcrumb-item>
          <el-breadcrumb-item>发起签约</el-breadcrumb-item>
        </el-breadcrumb>
        <h2 class="page-title">
          发起签约
        </h2>
        <p class="page-subtitle">
          选择已发布的合同原件与在职成员，支持单人快速发起或多人批量发起签署流程
        </p>
      </div>
      <el-button :icon="ArrowLeft" @click="router.push('/contracts')">
        返回合同管理
      </el-button>
    </div>

    <div v-loading="loading" class="launch-grid">
      <!-- 步骤 1：选择合同原件与已发布版本 -->
      <el-card shadow="never">
        <template #header>
          <span class="step-title">1. 选择已发布合同原件与版本</span>
        </template>
        <el-alert
          v-if="publishedOriginals.length === 0"
          type="warning"
          show-icon
          :closable="false"
          title="当前组织暂无已发布上链的合同原件，请先返回合同管理上传原件并完成发布。"
        />
        <el-form v-else label-position="top">
          <el-row :gutter="16">
            <el-col :xs="24" :md="12">
              <el-form-item label="合同原件" required>
                <el-select
                  v-model="selectedTemplateId"
                  filterable
                  placeholder="选择已发布合同原件"
                  class="w-full"
                  @change="handleTemplateChange"
                >
                  <el-option
                    v-for="item in publishedOriginals"
                    :key="item.templateId"
                    :label="`${item.templateName} (${item.templateCode})`"
                    :value="item.templateId"
                  />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="已发布版本" required>
                <el-select
                  v-model="selectedVersionId"
                  placeholder="选择已发布版本"
                  class="w-full"
                >
                  <el-option
                    v-for="ver in publishedVersions"
                    :key="ver.id"
                    :label="`v${ver.versionNo} · 已发布上链`"
                    :value="ver.id"
                  />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>

          <div v-if="selectedVersion" class="version-summary">
            <div class="version-meta">
              <span>原件哈希：</span>
              <el-button
                v-if="getVersionHash(selectedVersion)"
                link
                type="primary"
                @click="copyToClipboard(getVersionHash(selectedVersion), '原件哈希')"
              >
                <span class="mono-text">{{ formatShortHash(getVersionHash(selectedVersion), 10, 8) }}</span>
              </el-button>
              <span v-else>-</span>
              <span class="sep">·</span>
              <span>签名框：{{ countVersionSignFields(selectedVersion) }} 个</span>
            </div>
            <el-button
              v-if="selectedVersion.sourceType === 'FILE'"
              size="small"
              :icon="View"
              @click="openVersionPreview"
            >
              预览原件 PDF
            </el-button>
          </div>
        </el-form>
      </el-card>

      <!-- 步骤 2：勾选在职成员 -->
      <el-card shadow="never">
        <template #header>
          <div class="step-header">
            <span class="step-title">2. 选择签署成员（可单选或多选）</span>
            <el-tag size="small" :type="selectedMembers.length > 0 ? 'success' : 'info'">
              已选 {{ selectedMembers.length }} 人
            </el-tag>
          </div>
        </template>

        <div class="member-filters mb-3">
          <el-input
            v-model="memberKeyword"
            placeholder="搜索姓名 / 账号 / 工号 / 手机"
            clearable
            class="toolbar-input"
          />
          <el-select v-model="deptFilter" placeholder="按部门筛选" clearable class="toolbar-select">
            <el-option v-for="dept in deptOptions" :key="dept" :label="dept" :value="dept" />
          </el-select>
        </div>

        <el-table
          :data="filteredMembers"
          stripe
          max-height="320"
          row-key="id"
          empty-text="暂无可选择的在职成员"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="48" reserve-selection />
          <el-table-column label="姓名" width="130">
            <template #default="{ row }">
              {{ row.realName || row.username || "-" }}
            </template>
          </el-table-column>
          <el-table-column prop="username" label="账号" width="140" />
          <el-table-column prop="employeeNo" label="工号" width="120">
            <template #default="{ row }">
              {{ row.employeeNo || "-" }}
            </template>
          </el-table-column>
          <el-table-column prop="deptName" label="部门" min-width="140">
            <template #default="{ row }">
              {{ row.deptName || "-" }}
            </template>
          </el-table-column>
          <el-table-column prop="phone" label="联系电话" width="140">
            <template #default="{ row }">
              {{ row.phone || "-" }}
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 步骤 3：填写签约参数并提交 -->
      <el-card shadow="never">
        <template #header>
          <span class="step-title">3. 填写合同信息与发起设置</span>
        </template>

        <el-form label-width="115px">
          <el-row :gutter="16">
            <el-col :xs="24" :md="12">
              <el-form-item label="合同标题" required>
                <el-input v-model="form.title" placeholder="默认与所选合同原件名称一致" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="合同性质">
                <el-select
                  v-model="form.contractType"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  placeholder="选择或输入自定义合同性质"
                  class="w-full"
                >
                  <el-option v-for="item in contractTypeSuggestions" :key="item" :label="item" :value="item" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="生效日期">
                <el-date-picker
                  v-model="form.effectiveDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="选填"
                  class="w-full"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="到期日期">
                <el-date-picker
                  v-model="form.expireDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  placeholder="选填"
                  class="w-full"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="默认企业印章">
                <el-select v-model="form.sealId" clearable placeholder="选填，默认使用组织印章" class="w-full">
                  <el-option
                    v-for="seal in seals"
                    :key="seal.id"
                    :label="`${seal.sealName}（${formatSealTypeLabel(seal.sealType)}）`"
                    :value="seal.id"
                  />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12">
              <el-form-item label="签署截止时间">
                <el-date-picker
                  v-model="form.signDeadline"
                  type="datetime"
                  value-format="YYYY-MM-DD HH:mm:ss"
                  placeholder="选填"
                  class="w-full"
                />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="备注">
            <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="选填，可补充签署说明" />
          </el-form-item>
          <el-form-item label="自动提交">
            <el-switch v-model="form.autoSubmit" active-text="发起后自动提交进入企业盖章流程" />
          </el-form-item>
        </el-form>

        <div class="submit-footer">
          <div class="submit-hint">
            当前将针对「{{ selectedOriginal?.templateName || "未选择原件" }}」向
            <strong>{{ selectedMembers.length }}</strong> 名成员发起
            {{ selectedMembers.length >= 2 ? "批量签约" : "单份签约" }}。
          </div>
          <div class="submit-buttons">
            <el-button @click="router.push('/contracts')">
              取消
            </el-button>
            <el-button
              type="primary"
              :icon="Promotion"
              :loading="submitting"
              :disabled="!selectedVersionId || selectedMembers.length === 0"
              @click="handleSubmit"
            >
              确认发起签约
            </el-button>
          </div>
        </div>
      </el-card>
    </div>

    <el-dialog v-model="previewVisible" title="合同原件 PDF 预览" width="84%" top="4vh" destroy-on-close>
      <div class="preview-box">
        <PdfPreviewer
          :source="previewBlob"
          :file-name="selectedOriginal ? `${selectedOriginal.templateName}.pdf` : '合同原件.pdf'"
          :loading="previewLoading"
          :error-message="previewError"
          @retry="openVersionPreview"
        />
      </div>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.launch-grid {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.step-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.step-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.version-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 6px;
  border: 1px solid var(--z-border);
  background-color: var(--z-bg);
}

.version-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  color: var(--z-ink-muted);

  .sep {
    margin: 0 4px;
  }
}

.member-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.submit-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--z-border);
}

.submit-hint {
  font-size: 13px;
  color: var(--z-ink-muted);

  strong {
    color: var(--z-ink);
  }
}

.submit-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
}

.preview-box {
  height: 74vh;
  overflow: hidden;
}
</style>
