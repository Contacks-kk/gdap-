<script lang="ts" setup>
import type { ContractSignerPayload, CreateContractPayload } from "@@/apis/contracts"
import type {
  ContractBatchItem,
  ContractItem,
  ContractStatus,
  ContractTemplateItem,
  OrgMemberItem,
  TemplateVersionItem
} from "@@/types/domain"
import {
  batchLaunchContractsApi,
  createContractApi,
  getContractBatchesApi,
  getContractListApi,
  revokeContractApi,
  submitContractForSigningApi
} from "@@/apis/contracts"
import { getMembersApi } from "@@/apis/org"
import { getTemplateListApi, getTemplateVersionsApi } from "@@/apis/templates"
import StatusTag from "@@/components/StatusTag/index.vue"
import { formatShortHash } from "@@/utils/crypto"
import { Delete, Files, Plus, Refresh, Search } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const loadError = ref("")
const keyword = ref("")
const statusFilter = ref<ContractStatus | "">("")
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const contractList = ref<ContractItem[]>([])

const templateOptions = ref<ContractTemplateItem[]>([])
const memberOptions = ref<OrgMemberItem[]>([])

const publishedVersions = ref<TemplateVersionItem[]>([])
const batchVersions = ref<TemplateVersionItem[]>([])

const createVisible = ref(false)
const creating = ref(false)
const createForm = reactive<{
  title: string
  templateId?: number
  templateVersionId?: number
  contractType: string
  effectiveDate: string
  expireDate: string
  contentSummary: string
  remark: string
  signers: ContractSignerPayload[]
}>({
  title: "",
  templateId: undefined,
  templateVersionId: undefined,
  contractType: "FIXED_TERM",
  effectiveDate: "",
  expireDate: "",
  contentSummary: "",
  remark: "",
  signers: []
})

const batchVisible = ref(false)
const batchSubmitting = ref(false)
const batchForm = reactive({
  batchTitle: "",
  templateId: undefined as number | undefined,
  templateVersionId: undefined as number | undefined,
  contractType: "FIXED_TERM",
  effectiveDate: "",
  expireDate: "",
  contentSummary: "",
  remark: "",
  employerUserId: undefined as number | undefined,
  memberUserIds: [] as number[],
  autoSubmit: true
})

const batchesDrawerVisible = ref(false)
const batchesLoading = ref(false)
const batches = ref<ContractBatchItem[]>([])

/** 加载劳动合同分页列表 */
async function loadContracts() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getContractListApi({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value.trim() || undefined,
      status: statusFilter.value || undefined
    })
    contractList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    contractList.value = []
    total.value = 0
    loadError.value = error instanceof Error ? error.message : "加载劳动合同列表失败"
  } finally {
    loading.value = false
  }
}

/** 加载创建合同所需的模板与组织成员选项 */
async function loadReferenceOptions() {
  const [tplRes, memberRes] = await Promise.all([
    getTemplateListApi().catch(() => ({ data: [] as ContractTemplateItem[] })),
    getMembersApi({ status: "ACTIVE" }).catch(() => ({ data: [] as OrgMemberItem[] }))
  ])
  templateOptions.value = Array.isArray(tplRes.data) ? tplRes.data : []
  memberOptions.value = Array.isArray(memberRes.data) ? memberRes.data : []
}

/** 加载模板下已发布的版本清单 */
async function fetchPublishedVersions(templateId?: number): Promise<TemplateVersionItem[]> {
  if (!templateId) {
    return []
  }
  try {
    const res = await getTemplateVersionsApi(templateId)
    const list = Array.isArray(res.data) ? res.data : []

    // 兼容后端 publishStatus 字段与历史 status 字段
    return list.filter(v => String(v.publishStatus || v.status || "") === "PUBLISHED")
  } catch {
    return []
  }
}

/** 单份发起时切换模板后加载已发布版本 */
async function handleCreateTemplateChange(templateId?: number) {
  createForm.templateVersionId = undefined
  publishedVersions.value = await fetchPublishedVersions(templateId)
  if (publishedVersions.value.length > 0) {
    createForm.templateVersionId = publishedVersions.value[0].id
  }
}

/** 批量发起时切换模板后加载已发布版本 */
async function handleBatchTemplateChange(templateId?: number) {
  batchForm.templateVersionId = undefined
  batchVersions.value = await fetchPublishedVersions(templateId)
  if (batchVersions.value.length > 0) {
    batchForm.templateVersionId = batchVersions.value[0].id
  }
}

/** 根据所选成员自动补全签署方姓名、角色与手机号 */
function handleSignerUserChange(signer: ContractSignerPayload, userId?: number) {
  if (!userId) {
    return
  }
  const matched = memberOptions.value.find(u => u.userId === userId)
  if (!matched) {
    return
  }
  signer.signerName = matched.realName || matched.username || ""
  signer.signerPhone = matched.phone || ""
}

/** 添加一个顺序签署人行 */
function addSignerRow() {
  createForm.signers.push({
    userId: undefined,
    signerRole: createForm.signers.length === 0 ? "EMPLOYER" : "EMPLOYEE",
    signerName: "",
    signerPhone: "",
    signOrder: createForm.signers.length + 1,
    signDeadline: ""
  })
}

/** 移除签署人行并重排 signOrder */
function removeSignerRow(index: number) {
  createForm.signers.splice(index, 1)
  createForm.signers.forEach((item, idx) => {
    item.signOrder = idx + 1
  })
}

/** 打开单份发起草稿合同弹窗 */
function openCreateDialog() {
  createForm.title = ""
  createForm.templateId = undefined
  createForm.templateVersionId = undefined
  publishedVersions.value = []
  createForm.contractType = "FIXED_TERM"
  createForm.effectiveDate = ""
  createForm.expireDate = ""
  createForm.contentSummary = ""
  createForm.remark = ""
  createForm.signers = [
    {
      userId: userStore.profile?.userId,
      signerRole: "EMPLOYER",
      signerName: userStore.realName || "",
      signerPhone: userStore.profile?.phone || "",
      signOrder: 1,
      signDeadline: ""
    },
    {
      userId: undefined,
      signerRole: "EMPLOYEE",
      signerName: "",
      signerPhone: "",
      signOrder: 2,
      signDeadline: ""
    }
  ]
  createVisible.value = true
}

/** 提交新建草稿合同 */
async function submitCreateContract() {
  if (!createForm.title.trim()) {
    ElMessage.warning("请填写合同标题")
    return
  }
  if (createForm.signers.length === 0) {
    ElMessage.warning("至少需要配置一名签署人")
    return
  }

  for (const signer of createForm.signers) {
    if (!signer.signerName.trim() || !signer.signerRole.trim()) {
      ElMessage.warning(`请完整填写第 ${signer.signOrder} 顺位签署人姓名与角色`)
      return
    }
  }

  creating.value = true
  try {
    const payload: CreateContractPayload = {
      title: createForm.title.trim(),
      templateId: createForm.templateId,
      templateVersionId: createForm.templateVersionId,
      contractType: createForm.contractType || "FIXED_TERM",
      effectiveDate: createForm.effectiveDate || undefined,
      expireDate: createForm.expireDate || undefined,
      contentSummary: createForm.contentSummary.trim() || undefined,
      remark: createForm.remark.trim() || undefined,
      signers: createForm.signers.map((item, idx) => ({
        userId: item.userId,
        signerRole: item.signerRole.trim().toUpperCase(),
        signerName: item.signerName.trim(),
        signerPhone: item.signerPhone?.trim() || undefined,
        signOrder: idx + 1,
        signDeadline: item.signDeadline || undefined
      }))
    }

    await createContractApi(payload)
    ElMessage.success("草稿劳动合同已创建")
    createVisible.value = false
    loadContracts()
  } catch {
    // 拦截器已统一提示
  } finally {
    creating.value = false
  }
}

/** 打开批量发起合同弹窗 */
function openBatchDialog() {
  batchForm.batchTitle = ""
  batchForm.templateId = undefined
  batchForm.templateVersionId = undefined
  batchVersions.value = []
  batchForm.contractType = "FIXED_TERM"
  batchForm.effectiveDate = ""
  batchForm.expireDate = ""
  batchForm.contentSummary = ""
  batchForm.remark = ""
  batchForm.employerUserId = userStore.profile?.userId
  batchForm.memberUserIds = []
  batchForm.autoSubmit = true
  batchVisible.value = true
}

/** 提交批量发起劳动合同任务 */
async function submitBatchLaunch() {
  if (!batchForm.templateId || !batchForm.templateVersionId) {
    ElMessage.warning("请选择合同模板及已发布版本")
    return
  }
  if (batchForm.memberUserIds.length === 0) {
    ElMessage.warning("请至少选择一名目标签署员工")
    return
  }

  batchSubmitting.value = true
  try {
    const items = batchForm.memberUserIds.map((uid) => {
      const matched = memberOptions.value.find(m => m.userId === uid)
      return {
        employeeMemberId: matched?.id,
        employeeUserId: uid,
        employeeName: matched?.realName || matched?.username || `员工#${uid}`,
        employeePhone: matched?.phone || undefined,
        effectiveDate: batchForm.effectiveDate || undefined,
        expireDate: batchForm.expireDate || undefined,
        remark: batchForm.remark.trim() || undefined
      }
    })
    const res = await batchLaunchContractsApi({
      templateVersionId: batchForm.templateVersionId,
      title: batchForm.batchTitle.trim() || "批量劳动合同签署批次",
      contractType: batchForm.contractType,
      effectiveDate: batchForm.effectiveDate || undefined,
      expireDate: batchForm.expireDate || undefined,
      remark: batchForm.remark.trim() || undefined,
      autoSubmit: batchForm.autoSubmit,
      items
    })
    ElMessage.success(`批量发起成功：共 ${res.data?.totalCount ?? batchForm.memberUserIds.length} 份`)
    batchVisible.value = false
    loadContracts()
  } catch {
    // 拦截器已统一提示
  } finally {
    batchSubmitting.value = false
  }
}

/** 查看批量发起批次历史记录 */
async function openBatchesDrawer() {
  batchesDrawerVisible.value = true
  batchesLoading.value = true
  try {
    const res = await getContractBatchesApi({
      pageNum: 1,
      pageSize: 50
    })
    const raw = res.data
    if (Array.isArray(raw)) {
      batches.value = raw
    } else if (raw && Array.isArray(raw.records)) {
      batches.value = raw.records
    } else {
      batches.value = []
    }
  } catch {
    batches.value = []
  } finally {
    batchesLoading.value = false
  }
}

/** 提交草稿合同发起顺序签署 */
async function handleSubmitSigning(row: ContractItem) {
  try {
    await ElMessageBox.confirm(
      `确认提交合同《${row.title}》(${row.contractNo}) 发起顺序签署？`,
      "发起顺序签署",
      {
        type: "info",
        confirmButtonText: "确认发起",
        cancelButtonText: "取消"
      }
    )
  } catch {
    return
  }

  try {
    await submitContractForSigningApi(row.id)
    ElMessage.success("合同已提交进入签署流程")
    loadContracts()
  } catch {
    // 拦截器已统一提示
  }
}

/** 撤销尚未上链定稿的合同 */
async function handleRevoke(row: ContractItem) {
  try {
    await ElMessageBox.confirm(
      `确认撤销合同《${row.title}》(${row.contractNo})？撤销后未完成签署任务将被取消。`,
      "撤销合同确认",
      {
        type: "warning",
        confirmButtonText: "确认撤销",
        cancelButtonText: "取消"
      }
    )
  } catch {
    return
  }

  try {
    await revokeContractApi(row.id)
    ElMessage.success("合同已撤销")
    loadContracts()
  } catch {
    // 拦截器已统一提示
  }
}

/** 重置页码并查询 */
function handleSearch() {
  pageNum.value = 1
  loadContracts()
}

/** 跳转至合同详情、版本与存证链页面 */
function goDetail(id: number) {
  router.push(`/contracts/detail/${id}`)
}

onMounted(() => {
  loadContracts()
  loadReferenceOptions()
})
</script>

<template>
  <div class="app-container">
    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="keyword"
            placeholder="搜索合同编号 / 合同标题"
            clearable
            style="width: 240px"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="statusFilter" placeholder="合同状态" clearable style="width: 150px" @change="handleSearch">
            <el-option label="草稿 (DRAFT)" value="DRAFT" />
            <el-option label="待签署 (PENDING_SIGN)" value="PENDING_SIGN" />
            <el-option label="部分签署 (PARTIALLY_SIGNED)" value="PARTIALLY_SIGNED" />
            <el-option label="已签署 (SIGNED)" value="SIGNED" />
            <el-option label="已上链 (ON_CHAIN)" value="ON_CHAIN" />
            <el-option label="已拒签 (REJECTED)" value="REJECTED" />
            <el-option label="已撤销 (REVOKED)" value="REVOKED" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">
            查询
          </el-button>
          <el-button :icon="Refresh" @click="loadContracts">
            刷新
          </el-button>
        </div>
        <div class="toolbar-right">
          <el-button :icon="Files" @click="openBatchesDrawer">
            批次记录
          </el-button>
          <el-button
            v-permission="['contract:launch']"
            type="success"
            plain
            :icon="Plus"
            @click="openBatchDialog"
          >
            批量发起
          </el-button>
          <el-button
            v-permission="['contract:launch']"
            type="primary"
            :icon="Plus"
            @click="openCreateDialog"
          >
            发起劳动合同
          </el-button>
        </div>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mb-3"
        :title="`暂未拉取到合同数据：${loadError}`"
      />

      <el-table v-loading="loading" :data="contractList" stripe empty-text="暂无劳动合同数据">
        <el-table-column prop="contractNo" label="合同编号" width="185" />
        <el-table-column prop="title" label="合同标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="contractType" label="合同类型" width="120" />
        <el-table-column label="模板版本" width="90">
          <template #default="{ row }">
            {{ row.templateVersionNo ? `v${row.templateVersionNo}` : "-" }}
          </template>
        </el-table-column>
        <el-table-column label="当前版本" width="80">
          <template #default="{ row }">
            v{{ row.currentVersionNo || 1 }}
          </template>
        </el-table-column>
        <el-table-column label="合同状态" width="120">
          <template #default="{ row }">
            <StatusTag kind="contract" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="存证状态" width="110">
          <template #default="{ row }">
            <StatusTag kind="evidence" :value="row.chainStatus" />
          </template>
        </el-table-column>
        <el-table-column label="定稿哈希" width="150">
          <template #default="{ row }">
            <span class="mono-text">{{ formatShortHash(row.finalFileHash || undefined, 8, 5) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="165" />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="goDetail(row.id)">
              详情/存证链
            </el-button>
            <el-button
              v-if="row.status === 'DRAFT'"
              v-permission="['contract:launch']"
              link
              type="success"
              @click="handleSubmitSigning(row as ContractItem)"
            >
              提交签署
            </el-button>
            <el-button
              v-if="row.status !== 'SIGNED' && row.status !== 'ON_CHAIN' && row.status !== 'REVOKED' && row.chainStatus !== 'CONFIRMED'"
              v-permission="['contract:revoke']"
              link
              type="danger"
              @click="handleRevoke(row as ContractItem)"
            >
              撤销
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
          @current-change="loadContracts"
        />
      </div>
    </el-card>

    <el-dialog v-model="createVisible" title="发起新劳动合同（草稿）" width="760px">
      <el-form label-width="110px">
        <el-form-item label="合同标题" required>
          <el-input v-model="createForm.title" placeholder="例如：2026 年度全日制劳动合同（研发岗）" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="合同模板">
              <el-select
                v-model="createForm.templateId"
                placeholder="选择模板（选填）"
                clearable
                class="w-full"
                @change="handleCreateTemplateChange"
              >
                <el-option
                  v-for="tpl in templateOptions"
                  :key="tpl.id"
                  :label="`${tpl.templateName} (${tpl.templateCode})`"
                  :value="tpl.id"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="已发布版本">
              <el-select
                v-model="createForm.templateVersionId"
                placeholder="选择已发布锚定版本"
                clearable
                class="w-full"
                :disabled="!createForm.templateId"
              >
                <el-option
                  v-for="v in publishedVersions"
                  :key="v.id"
                  :label="`v${v.versionNo} · ${v.versionTag || '已发布'}`"
                  :value="v.id"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="合同类型">
              <el-select v-model="createForm.contractType" class="w-full">
                <el-option label="固定期限" value="FIXED_TERM" />
                <el-option label="无固定期限" value="OPEN_ENDED" />
                <el-option label="实习协议" value="INTERNSHIP" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="生效日期">
              <el-date-picker v-model="createForm.effectiveDate" type="date" value-format="YYYY-MM-DD" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="到期日期">
              <el-date-picker v-model="createForm.expireDate" type="date" value-format="YYYY-MM-DD" class="w-full" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="合同摘要">
          <el-input v-model="createForm.contentSummary" type="textarea" :rows="2" placeholder="用于生成初稿 PDF 正文摘要" />
        </el-form-item>
        <el-form-item label="备注说明">
          <el-input v-model="createForm.remark" placeholder="补充备注（选填）" />
        </el-form-item>

        <el-divider content-position="left">
          顺序签署人配置（signOrder 按 1..N 严格顺序执行）
        </el-divider>

        <div class="signer-list">
          <div v-for="(signer, idx) in createForm.signers" :key="idx" class="signer-row">
            <el-tag size="small" effect="plain">
              #{{ signer.signOrder }}
            </el-tag>
            <el-select
              v-model="signer.userId"
              placeholder="选择组织成员"
              clearable
              filterable
              style="width: 195px"
              @change="(val) => handleSignerUserChange(signer, val)"
            >
              <el-option
                v-for="m in memberOptions"
                :key="m.userId"
                :label="`${m.realName || m.username} (${m.username || m.userId})`"
                :value="m.userId"
              />
            </el-select>
            <el-select v-model="signer.signerRole" style="width: 120px">
              <el-option label="EMPLOYER" value="EMPLOYER" />
              <el-option label="EMPLOYEE" value="EMPLOYEE" />
              <el-option label="WITNESS" value="WITNESS" />
            </el-select>
            <el-input v-model="signer.signerName" placeholder="签署人姓名" style="width: 120px" />
            <el-date-picker
              v-model="signer.signDeadline"
              type="datetime"
              value-format="YYYY-MM-DD HH:mm:ss"
              placeholder="截止时间（选填）"
              style="width: 175px"
            />
            <el-button
              type="danger"
              link
              :icon="Delete"
              :disabled="createForm.signers.length <= 1"
              @click="removeSignerRow(idx)"
            />
          </div>
          <el-button type="primary" plain size="small" :icon="Plus" @click="addSignerRow">
            添加下一顺位签署人
          </el-button>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creating" @click="submitCreateContract">
          创建草稿合同
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="batchVisible" title="基于已发布模板批量发起劳动合同" width="640px">
      <el-form label-width="115px">
        <el-form-item label="批次名称">
          <el-input v-model="batchForm.batchTitle" placeholder="例如：2026 春季入职劳动合同批次" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="合同模板" required>
              <el-select v-model="batchForm.templateId" placeholder="选择模板" class="w-full" @change="handleBatchTemplateChange">
                <el-option v-for="tpl in templateOptions" :key="tpl.id" :label="tpl.templateName" :value="tpl.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="已发布版本" required>
              <el-select v-model="batchForm.templateVersionId" placeholder="选择已发布版本" class="w-full" :disabled="!batchForm.templateId">
                <el-option
                  v-for="v in batchVersions"
                  :key="v.id"
                  :label="`v${v.versionNo} · ${v.versionTag || '已发布'}`"
                  :value="v.id"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="企业签署人">
          <el-select v-model="batchForm.employerUserId" clearable filterable placeholder="默认为当前操作人" class="w-full">
            <el-option
              v-for="m in memberOptions"
              :key="m.userId"
              :label="`${m.realName || m.username} (${m.username || m.userId})`"
              :value="m.userId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="目标员工列表" required>
          <el-select
            v-model="batchForm.memberUserIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            placeholder="勾选多名在职员工"
            class="w-full"
          >
            <el-option
              v-for="m in memberOptions"
              :key="m.userId"
              :label="`${m.realName || m.username} (${m.deptName || m.username || m.userId})`"
              :value="m.userId"
            />
          </el-select>
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="生效日期">
              <el-date-picker v-model="batchForm.effectiveDate" type="date" value-format="YYYY-MM-DD" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="到期日期">
              <el-date-picker v-model="batchForm.expireDate" type="date" value-format="YYYY-MM-DD" class="w-full" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="合同摘要">
          <el-input v-model="batchForm.contentSummary" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="自动提交签署">
          <el-switch v-model="batchForm.autoSubmit" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="batchSubmitting" @click="submitBatchLaunch">
          确认批量发起
        </el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="batchesDrawerVisible" title="批量发起批次历史" size="600px">
      <el-table v-loading="batchesLoading" :data="batches" stripe empty-text="暂无批量发起记录">
        <el-table-column prop="batchNo" label="批次编号" width="165">
          <template #default="{ row }">
            {{ row.batchNo || `#${row.id}` }}
          </template>
        </el-table-column>
        <el-table-column prop="title" label="批次标题" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.title || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="成功/总数" width="100">
          <template #default="{ row }">
            {{ row.successCount }} / {{ row.totalCount }}
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small">
              {{ row.status || "DONE" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="发起时间" width="160" />
      </el-table>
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

.toolbar-left,
.toolbar-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.mono-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}

.signer-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: flex-start;
}

.signer-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border-radius: 6px;
  background-color: var(--el-fill-color-lighter);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
