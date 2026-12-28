<script lang="ts" setup>
import type { CreateInvitationPayload } from "@@/apis/invitations"
import type { ContractItem, DepartmentItem, InvitationItem, RoleItem } from "@@/types/domain"
import { getContractListApi } from "@@/apis/contracts"
import { createInvitationApi, getInvitationsApi, revokeInvitationApi } from "@@/apis/invitations"
import { getDepartmentListApi, getRolesApi } from "@@/apis/org"
import { copyToClipboard } from "@@/utils/crypto"
import { CopyDocument, Delete, Download, Plus, Refresh } from "@element-plus/icons-vue"
import { ElMessageBox } from "element-plus"
import QRCode from "qrcode"

const router = useRouter()
const loading = ref(false)
const loadError = ref("")
const invitations = ref<InvitationItem[]>([])
const departments = ref<DepartmentItem[]>([])
const roles = ref<RoleItem[]>([])
const contracts = ref<ContractItem[]>([])

const createVisible = ref(false)
const submitting = ref(false)
const form = reactive<{
  inviteType: "JOIN_ORG" | "JOIN_AND_SIGN"
  deptId?: number
  roleIds: number[]
  contractId?: number
  bindPhone: string
  requireApproval: boolean
  maxUses: number
  expireAt: string
  remark: string
}>({
  inviteType: "JOIN_ORG",
  deptId: undefined,
  roleIds: [],
  contractId: undefined,
  bindPhone: "",
  requireApproval: false,
  maxUses: 10,
  expireAt: "",
  remark: ""
})

const qrVisible = ref(false)
const qrItem = ref<InvitationItem | null>(null)
const qrCanvasRef = ref<HTMLCanvasElement | null>(null)
const qrDataUrl = ref("")

/** 构造兼容 hash 与 history 路由模式的完整邀请访问链接 */
function buildInviteUrl(item: InvitationItem) {
  if (item.inviteUrl && item.inviteUrl.startsWith("http")) {
    return item.inviteUrl
  }

  const token = item.inviteToken || item.token || ""
  const resolved = router.resolve({
    name: "AcceptInvite",
    params: {
      token
    }
  })

  // 兼容 hash 模式返回 "#/invite/xxx" 与 history 模式返回 "/invite/xxx"
  const href = resolved.href.startsWith("/") ? resolved.href : `/${resolved.href}`
  return `${window.location.origin}${href}`
}

/** 映射邀请类型中文展示文本 */
function formatInviteType(item: InvitationItem) {
  const type = item.inviteType || (item.targetContractId || item.contractId ? "JOIN_AND_SIGN" : "JOIN_ORG")
  if (type === "JOIN_AND_SIGN") {
    return "入会并签约"
  }
  return "加入组织"
}

const ROLE_CODE_LABELS: Record<string, string> = {
  ORG_OWNER: "组织所有者",
  ORG_ADMIN: "组织管理员",
  HR_MANAGER: "HR 主管",
  HR_OPERATOR: "HR 经办",
  LEGAL_REVIEWER: "法务审核",
  ADMIN_HR: "企业 HR 管理员",
  EMPLOYEE: "普通员工",
  VERIFIER: "外部验真用户"
}

/** 汇总邀请记录预设角色展示列表 */
function resolveRoleLabels(item: InvitationItem) {
  if (item.presetRoleName) {
    return [item.presetRoleName]
  }
  if (item.roleNames && item.roleNames.length > 0) {
    return item.roleNames
  }
  if (item.roleCodes && item.roleCodes.length > 0) {
    return item.roleCodes.map(code => ROLE_CODE_LABELS[code] || code)
  }
  return []
}

/** 加载邀请列表与创建下拉字典 */
async function loadData() {
  loading.value = true
  loadError.value = ""
  try {
    const [invRes, deptRes, roleRes, contractRes] = await Promise.all([
      getInvitationsApi(),
      getDepartmentListApi().catch(() => ({ data: [] as DepartmentItem[] })),
      getRolesApi().catch(() => ({ data: [] as RoleItem[] })),
      getContractListApi({
        pageNum: 1,
        pageSize: 50
      }).catch(() => ({ data: { records: [] as ContractItem[] } }))
    ])

    invitations.value = Array.isArray(invRes.data) ? invRes.data : []
    departments.value = Array.isArray(deptRes.data) ? deptRes.data : []
    roles.value = Array.isArray(roleRes.data) ? roleRes.data : []
    contracts.value = contractRes.data?.records || []
  } catch (error) {
    invitations.value = []
    loadError.value = error instanceof Error ? error.message : "加载邀请记录失败"
  } finally {
    loading.value = false
  }
}

/** 打开创建邀请弹窗 */
function openCreateDialog() {
  form.inviteType = "JOIN_ORG"
  form.deptId = departments.value[0]?.id
  const employeeRole = roles.value.find(r => r.roleCode === "EMPLOYEE")
  form.roleIds = employeeRole ? [employeeRole.id] : []
  form.contractId = undefined
  form.bindPhone = ""
  form.requireApproval = false
  form.maxUses = 10
  form.expireAt = ""
  form.remark = ""
  createVisible.value = true
}

/** 提交新建邀请链接与二维码 */
async function handleCreate() {
  if (form.inviteType === "JOIN_AND_SIGN" && !form.contractId) {
    ElMessage.warning("签约邀请必须绑定目标待签合同")
    return
  }

  submitting.value = true
  try {
    const payload: CreateInvitationPayload = {
      inviteType: form.inviteType,
      presetDeptId: form.deptId ?? null,
      presetRoleId: form.roleIds.length > 0 ? form.roleIds[0] : null,
      targetContractId: form.inviteType === "JOIN_AND_SIGN" ? (form.contractId ?? null) : null,
      bindPhone: form.bindPhone.trim() || undefined,
      requireApproval: form.inviteType === "JOIN_ORG" && form.requireApproval ? 1 : 0,
      maxUses: form.inviteType === "JOIN_AND_SIGN" ? 1 : form.maxUses,
      expireAt: form.expireAt || undefined,
      remark: form.remark.trim() || undefined
    }
    const res = await createInvitationApi(payload)
    ElMessage.success("邀请链接已生成")
    createVisible.value = false
    await loadData()
    if (res.data) {
      await openQrModal(res.data)
    }
  } catch {
    // 拦截器已提示错误
  } finally {
    submitting.value = false
  }
}

/** 渲染并打开邀请二维码弹窗 */
async function openQrModal(item: InvitationItem) {
  qrItem.value = item
  qrVisible.value = true
  await nextTick()

  const url = buildInviteUrl(item)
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

/** 下载当前邀请二维码 PNG 图片 */
function handleDownloadQr() {
  if (!qrDataUrl.value || !qrItem.value) {
    return
  }
  const link = document.createElement("a")
  link.href = qrDataUrl.value
  const rawToken = qrItem.value.inviteToken || qrItem.value.token || "code"
  link.download = `invite_${rawToken.slice(0, 8)}.png`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

/** 撤销指定邀请链接 */
async function handleRevoke(row: InvitationItem) {
  try {
    await ElMessageBox.confirm("确认撤销该邀请链接？撤销后外部人员将无法通过此链接加入组织。", "撤销邀请", {
      type: "warning"
    })
  } catch {
    return
  }

  try {
    await revokeInvitationApi(row.id)
    ElMessage.success("邀请已撤销")
    loadData()
  } catch {
    // 拦截器已提示错误
  }
}

/** 映射邀请状态标签元数据与中文文案 */
function resolveInviteStatusMeta(status?: string | number): {
  label: string
  type: "success" | "info" | "warning" | "danger"
} {
  if (status === undefined || status === null || status === "" || status === "ACTIVE" || status === 1 || status === "VALID") {
    return {
      label: "有效中",
      type: "success"
    }
  }
  if (status === "REVOKED" || status === 0) {
    return {
      label: "已撤销",
      type: "info"
    }
  }
  if (status === "EXPIRED") {
    return {
      label: "已过期",
      type: "info"
    }
  }
  if (status === "EXHAUSTED") {
    return {
      label: "已用尽",
      type: "warning"
    }
  }
  return {
    label: "待处理",
    type: "warning"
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
        <h2 class="page-title">
          邀请链接与二维码管理
        </h2>
        <p class="page-subtitle">
          生成组织入职邀请或绑定待签合同的认领二维码，扫码即可注册加入并直达合同签署页
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadData">
          刷新
        </el-button>
        <el-button
          v-permission="['org:invite:create', 'org:manage']"
          type="primary"
          :icon="Plus"
          @click="openCreateDialog"
        >
          生成邀请链接 / 二维码
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载邀请记录异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never" class="table-flush-card">
      <el-table :data="invitations" stripe empty-text="暂无邀请记录">
        <el-table-column prop="id" label="编号" width="68">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="(row.inviteType === 'JOIN_AND_SIGN' || row.targetContractId) ? 'warning' : 'info'"
              effect="plain"
            >
              {{ formatInviteType(row as InvitationItem) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="默认部门" width="115" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.presetDeptName || row.deptName || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="授予角色" min-width="135">
          <template #default="{ row }">
            <el-tag
              v-for="rName in resolveRoleLabels(row as InvitationItem)"
              :key="rName"
              size="small"
              class="mr-1"
            >
              {{ rName }}
            </el-tag>
            <span v-if="resolveRoleLabels(row as InvitationItem).length === 0">-</span>
          </template>
        </el-table-column>
        <el-table-column label="关联合同" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.targetContractNo || row.targetContractTitle || (row.targetContractId ? `#${row.targetContractId}` : (row.contractNo || (row.contractId ? `#${row.contractId}` : "-"))) }}
          </template>
        </el-table-column>
        <el-table-column label="使用次数" width="96">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.usedCount ?? 0 }} / {{ row.maxUses ?? "不限" }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="expireAt" label="过期时间" width="150">
          <template #default="{ row }">
            <span class="tabular-nums">{{ row.expireAt || "长期有效" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <el-tag
              :type="resolveInviteStatusMeta(row.status).type"
              effect="light"
              size="small"
            >
              <span class="invite-status-inner">
                <span class="invite-status-dot" />
                <span>{{ resolveInviteStatusMeta(row.status).label }}</span>
              </span>
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="205" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openQrModal(row as InvitationItem)">
              二维码
            </el-button>
            <el-button
              link
              type="success"
              :icon="CopyDocument"
              @click="copyToClipboard(buildInviteUrl(row as InvitationItem), '邀请链接')"
            >
              复制链接
            </el-button>
            <el-button
              v-permission="['org:invite:create', 'org:manage']"
              link
              type="danger"
              :icon="Delete"
              @click="handleRevoke(row as InvitationItem)"
            >
              撤销
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createVisible" title="创建组织邀请链接与二维码" width="540px">
      <el-form label-width="105px">
        <el-form-item label="邀请类型">
          <el-select v-model="form.inviteType" class="w-full">
            <el-option label="普通成员加入" value="JOIN_ORG" />
            <el-option label="入会并认领签署" value="JOIN_AND_SIGN" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.inviteType === 'JOIN_ORG'" label="入会需审批">
          <el-switch v-model="form.requireApproval" />
        </el-form-item>
        <el-form-item label="绑定手机号">
          <el-input v-model="form.bindPhone" placeholder="选填，专人专码防转发冒签" />
        </el-form-item>
        <el-form-item label="分配部门">
          <el-select v-model="form.deptId" clearable placeholder="选填" class="w-full">
            <el-option v-for="d in departments" :key="d.id" :label="d.deptName" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="初始角色">
          <el-select v-model="form.roleIds" multiple placeholder="选择加入后授予的角色" class="w-full">
            <el-option v-for="r in roles" :key="r.id" :label="r.roleName" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.inviteType === 'JOIN_AND_SIGN'" label="绑定待签合同">
          <el-select v-model="form.contractId" clearable filterable placeholder="选填，接受后自动直达该合同签署页" class="w-full">
            <el-option
              v-for="c in contracts"
              :key="c.id"
              :label="`${c.contractNo} · ${c.title}`"
              :value="c.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="最大使用次数">
          <el-input-number v-model="form.maxUses" :min="1" :max="1000" :disabled="form.inviteType === 'JOIN_AND_SIGN'" />
        </el-form-item>
        <el-form-item label="过期时间">
          <el-date-picker
            v-model="form.expireAt"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            placeholder="留空则默认有效"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="选填，如：2026 春招新员工入职专用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreate">
          立即生成
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="qrVisible" title="邀请二维码与链接" width="420px">
      <div v-if="qrItem" class="qr-box">
        <div class="qr-scan-plate">
          <canvas ref="qrCanvasRef" class="qr-canvas" />
        </div>
        <div class="qr-url mono-text">
          {{ buildInviteUrl(qrItem) }}
        </div>
        <div class="qr-actions">
          <el-button
            type="primary"
            :icon="CopyDocument"
            @click="copyToClipboard(buildInviteUrl(qrItem), '邀请链接')"
          >
            复制邀请链接
          </el-button>
          <el-button plain :icon="Download" @click="handleDownloadQr">
            下载二维码 PNG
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

.invite-status-inner {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.invite-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background-color: currentColor;
  flex-shrink: 0;
}

.qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 8px 0;
}

.qr-scan-plate {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 12px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-paper-border);
  background-color: var(--z-paper-bg);
}

.qr-canvas {
  display: block;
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
