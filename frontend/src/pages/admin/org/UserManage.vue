<script lang="ts" setup>
import type { CreateMemberPayload } from "@@/apis/org"
import type { DepartmentItem, MemberStatus, OrgMemberItem, RoleItem } from "@@/types/domain"
import {
  createMemberApi,
  getDepartmentListApi,
  getMembersApi,
  getRolesApi,
  updateMemberRolesApi,
  updateMemberStatusApi
} from "@@/apis/org"
import StatusTag from "@@/components/StatusTag/index.vue"
import { Plus, Refresh, Search, Setting } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const userStore = useUserStore()

const VALID_MEMBER_STATUSES = new Set<MemberStatus>(["ACTIVE", "LEFT", "SUSPENDED", "PENDING_APPROVAL"])

const loading = ref(false)
const loadError = ref("")
const keyword = ref("")
const statusFilter = ref<MemberStatus | "">("")
const deptFilter = ref<number | undefined>(undefined)

const members = ref<OrgMemberItem[]>([])
const departments = ref<DepartmentItem[]>([])
const roles = ref<RoleItem[]>([])

const createVisible = ref(false)
const submitting = ref(false)
const form = reactive<CreateMemberPayload>({
  username: "",
  password: "",
  realName: "",
  employeeNo: "",
  deptId: undefined,
  phone: "",
  email: "",
  roleIds: []
})

const roleDialogVisible = ref(false)
const editingMember = ref<OrgMemberItem | null>(null)
const editingRoleIds = ref<number[]>([])
const savingRoles = ref(false)

const deptMap = computed(() => {
  const map = new Map<number, string>()
  for (const d of departments.value) {
    map.set(d.id, d.deptName)
  }
  return map
})

const filteredMembers = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  if (!term) {
    return members.value
  }
  return members.value.filter(item =>
    (item.username || "").toLowerCase().includes(term)
    || (item.realName || "").toLowerCase().includes(term)
    || (item.employeeNo || "").toLowerCase().includes(term)
    || (item.phone || "").toLowerCase().includes(term)
  )
})

/** 加载部门与角色字典 */
async function loadOptions() {
  const [deptRes, roleRes] = await Promise.all([
    getDepartmentListApi().catch(() => ({ data: [] as DepartmentItem[] })),
    getRolesApi().catch(() => ({ data: [] as RoleItem[] }))
  ])
  departments.value = Array.isArray(deptRes.data) ? deptRes.data : []
  roles.value = Array.isArray(roleRes.data) ? roleRes.data : []
}

/** 加载当前组织成员列表 */
async function loadMembers() {
  loading.value = true
  loadError.value = ""
  try {
    const res = await getMembersApi({
      status: statusFilter.value || undefined,
      deptId: deptFilter.value,
      keyword: keyword.value.trim() || undefined
    })
    members.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    members.value = []
    loadError.value = error instanceof Error ? error.message : "加载组织成员列表失败"
  } finally {
    loading.value = false
  }
}

/** 打开新增组织成员弹窗 */
function openCreateDialog() {
  form.username = ""
  form.password = ""
  form.realName = ""
  form.employeeNo = ""
  form.deptId = deptFilter.value
  form.phone = ""
  form.email = ""
  const employeeRole = roles.value.find(r => r.roleCode === "EMPLOYEE")
  form.roleIds = employeeRole ? [employeeRole.id] : []
  createVisible.value = true
}

/** 提交新建或添加组织成员 */
async function handleCreateMember() {
  if (!form.username?.trim() || !form.realName?.trim()) {
    ElMessage.warning("请填写用户名和真实姓名")
    return
  }

  submitting.value = true
  try {
    await createMemberApi({
      username: form.username.trim(),
      password: form.password || undefined,
      realName: form.realName.trim(),
      employeeNo: form.employeeNo?.trim() || undefined,
      deptId: form.deptId ?? null,
      phone: form.phone?.trim() || undefined,
      email: form.email?.trim() || undefined,
      roleIds: form.roleIds
    })
    ElMessage.success("组织成员已添加")
    createVisible.value = false
    loadMembers()
  } catch {
    // 拦截器已统一提示
  } finally {
    submitting.value = false
  }
}

/** 变更成员在职状态（ACTIVE / LEFT / SUSPENDED / PENDING_APPROVAL） */
async function handleStatusChange(row: OrgMemberItem, status: MemberStatus) {
  try {
    await updateMemberStatusApi(row.id, status)
    ElMessage.success(status === "ACTIVE" ? "成员已设为在职 / 审批通过" : `成员状态已更新为 ${status}`)
    loadMembers()
  } catch {
    // 拦截器已统一提示
  }
}

/** 读取成员真实状态（兼容 memberStatus 与历史 status 字段） */
function getMemberStatus(row: OrgMemberItem): string {
  return String(row.memberStatus || row.status || "")
}

/** 打开成员多角色分配弹窗 */
function openRoleDialog(row: OrgMemberItem) {
  editingMember.value = row
  if (Array.isArray(row.roleIds) && row.roleIds.length > 0) {
    editingRoleIds.value = [...row.roleIds]
  } else if (Array.isArray(row.roleCodes) && row.roleCodes.length > 0) {
    const codeSet = new Set(row.roleCodes)
    editingRoleIds.value = roles.value.filter(r => codeSet.has(r.roleCode)).map(r => r.id)
  } else {
    editingRoleIds.value = []
  }
  roleDialogVisible.value = true
}

/** 保存成员多角色绑定 */
async function handleSaveRoles() {
  if (!editingMember.value) {
    return
  }

  savingRoles.value = true
  try {
    await updateMemberRolesApi(editingMember.value.id, editingRoleIds.value)
    ElMessage.success("成员角色已更新")
    roleDialogVisible.value = false
    loadMembers()
  } catch {
    // 拦截器已统一提示
  } finally {
    savingRoles.value = false
  }
}

/** 读取路由 query 中的 memberStatus 并同步到筛选条件 */
function applyRouteMemberStatus(): boolean {
  const raw = Array.isArray(route.query.memberStatus)
    ? route.query.memberStatus[0]
    : route.query.memberStatus
  const normalized = typeof raw === "string" ? raw.trim().toUpperCase() : ""
  const nextStatus = VALID_MEMBER_STATUSES.has(normalized as MemberStatus)
    ? (normalized as MemberStatus)
    : ""
  if (statusFilter.value === nextStatus) {
    return false
  }
  statusFilter.value = nextStatus
  return true
}

watch(
  () => route.query.memberStatus,
  () => {
    if (applyRouteMemberStatus()) {
      loadMembers()
    }
  }
)

onMounted(() => {
  applyRouteMemberStatus()
  loadOptions()
  loadMembers()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          组织成员管理
        </h2>
        <p class="page-subtitle">
          当前组织：{{ userStore.currentOrgName || "-" }}（#{{ userStore.currentOrgId ?? "-" }}）· 支持离职回收（LEFT）与多角色授权
        </p>
      </div>
    </div>

    <el-card shadow="never">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="keyword"
            placeholder="筛选用户名 / 姓名 / 工号 / 手机号"
            clearable
            style="width: 240px"
            @keyup.enter="loadMembers"
          />
          <el-select v-model="deptFilter" placeholder="部门筛选" clearable style="width: 170px" @change="loadMembers">
            <el-option v-for="d in departments" :key="d.id" :label="d.deptName" :value="d.id" />
          </el-select>
          <el-select v-model="statusFilter" placeholder="成员状态" clearable style="width: 165px" @change="loadMembers">
            <el-option label="待审批 (PENDING_APPROVAL)" value="PENDING_APPROVAL" />
            <el-option label="在职启用 (ACTIVE)" value="ACTIVE" />
            <el-option label="已离职存档 (LEFT)" value="LEFT" />
            <el-option label="已暂停 (SUSPENDED)" value="SUSPENDED" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="loadMembers">
            查询
          </el-button>
          <el-button :icon="Refresh" @click="loadMembers">
            刷新
          </el-button>
        </div>
        <el-button
          v-permission="['org:member:manage', 'org:manage']"
          type="primary"
          :icon="Plus"
          @click="openCreateDialog"
        >
          新增成员
        </el-button>
      </div>

      <el-alert
        v-if="loadError"
        type="warning"
        show-icon
        :closable="false"
        class="mb-3"
        :title="`暂未拉取到成员数据：${loadError}`"
      />

      <el-table v-loading="loading" :data="filteredMembers" stripe empty-text="暂无组织成员数据">
        <el-table-column prop="id" label="成员ID" width="80" />
        <el-table-column prop="username" label="用户名" width="130" />
        <el-table-column prop="realName" label="姓名" width="110" />
        <el-table-column label="成员角色" min-width="190">
          <template #default="{ row }">
            <div class="role-wrap">
              <el-tag
                v-for="rName in (row.roleNames?.length ? row.roleNames : row.roleCodes || [])"
                :key="rName"
                size="small"
                effect="light"
              >
                {{ rName }}
              </el-tag>
              <span v-if="!row.roleNames?.length && !row.roleCodes?.length" class="text-muted">未分配</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="employeeNo" label="工号" width="115" />
        <el-table-column label="部门" width="130">
          <template #default="{ row }">
            {{ row.deptName || (row.deptId ? (deptMap.get(row.deptId) || `部门 #${row.deptId}`) : "-") }}
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column label="成员状态" width="115">
          <template #default="{ row }">
            <StatusTag kind="member" :value="getMemberStatus(row as OrgMemberItem)" />
          </template>
        </el-table-column>
        <el-table-column prop="joinedAt" label="加入时间" width="165">
          <template #default="{ row }">
            {{ row.joinedAt || row.createdAt || "-" }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="getMemberStatus(row as OrgMemberItem) === 'PENDING_APPROVAL'"
              v-permission="['org:member:manage', 'org:manage']"
              link
              type="success"
              @click="handleStatusChange(row as OrgMemberItem, 'ACTIVE')"
            >
              通过审批
            </el-button>
            <el-button
              v-permission="['org:role:assign', 'org:manage']"
              link
              type="primary"
              :icon="Setting"
              @click="openRoleDialog(row as OrgMemberItem)"
            >
              角色
            </el-button>
            <el-dropdown
              v-permission="['org:member:manage', 'org:manage']"
              trigger="click"
              @command="(cmd) => handleStatusChange(row as OrgMemberItem, cmd as MemberStatus)"
            >
              <el-button link type="warning" class="ml-2">
                变更状态
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="ACTIVE">
                    恢复在职 (ACTIVE)
                  </el-dropdown-item>
                  <el-dropdown-item command="SUSPENDED">
                    暂停权限 (SUSPENDED)
                  </el-dropdown-item>
                  <el-dropdown-item command="LEFT" divided>
                    办理离职存档 (LEFT)
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createVisible" title="新增组织成员" width="520px">
      <el-form label-width="96px">
        <el-form-item label="用户名" required>
          <el-input v-model="form.username" placeholder="已有账号直接关联，新账号自动创建" />
        </el-form-item>
        <el-form-item label="真实姓名" required>
          <el-input v-model="form.realName" placeholder="员工或管理员姓名" />
        </el-form-item>
        <el-form-item label="初始密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="新建全局账号时必填（至少 6 位）"
          />
        </el-form-item>
        <el-form-item label="分配角色">
          <el-select v-model="form.roleIds" multiple placeholder="选择组织角色" class="w-full">
            <el-option v-for="r in roles" :key="r.id" :label="`${r.roleName} (${r.roleCode})`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属部门">
          <el-select v-model="form.deptId" clearable placeholder="选择部门（选填）" class="w-full">
            <el-option v-for="d in departments" :key="d.id" :label="d.deptName" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="员工工号">
          <el-input v-model="form.employeeNo" placeholder="如 EMP2026001（选填）" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="form.phone" placeholder="联系手机号" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" placeholder="联系邮箱" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreateMember">
          保存
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="roleDialogVisible" title="分配成员多角色" width="460px">
      <div v-if="editingMember" class="mb-3">
        成员：<strong>{{ editingMember.realName || editingMember.username }}</strong>
      </div>
      <el-checkbox-group v-model="editingRoleIds" class="role-checkbox-list">
        <el-checkbox v-for="r in roles" :key="r.id" :value="r.id" border>
          {{ r.roleName }} ({{ r.roleCode }})
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="roleDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="savingRoles" @click="handleSaveRoles">
          保存角色
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}

.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
}

.page-subtitle {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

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

.role-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.role-checkbox-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.text-muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
