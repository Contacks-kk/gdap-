<script lang="ts" setup>
import type { CreateRolePayload } from "@@/apis/org"
import type { OrgMemberItem, PermissionItem, RoleItem } from "@@/types/domain"
import {
  createRoleApi,
  getMembersApi,
  getPermissionsApi,
  getRolesApi,
  updateMemberRolesApi,
  updateRolePermissionsApi
} from "@@/apis/org"
import StatusTag from "@@/components/StatusTag/index.vue"
import { Check, Plus, Refresh, Setting } from "@element-plus/icons-vue"

const activeTab = ref<"matrix" | "members">("matrix")
const loading = ref(false)
const loadError = ref("")

const permissions = ref<PermissionItem[]>([])
const roles = ref<RoleItem[]>([])
const members = ref<OrgMemberItem[]>([])

const selectedRoleId = ref<number | null>(null)
const checkedPermissionIds = ref<number[]>([])
const savingPermissions = ref(false)

const createRoleVisible = ref(false)
const creatingRole = ref(false)
const roleForm = reactive<CreateRolePayload>({
  roleCode: "",
  roleName: "",
  description: ""
})

const assignDialogVisible = ref(false)
const assigningMember = ref<OrgMemberItem | null>(null)
const selectedMemberRoleIds = ref<number[]>([])
const savingMemberRoles = ref(false)

const selectedRole = computed(() => {
  return roles.value.find(r => r.id === selectedRoleId.value) || null
})

const MODULE_LABELS: Record<string, string> = {
  AUTH: "认证授权",
  ORG: "组织与成员",
  INVITE: "邀请管理",
  TEMPLATE: "合同模板",
  CONTRACT: "合同管理",
  AMENDMENT: "合同变更",
  SIGN: "电子签署",
  BLOCKCHAIN: "链上存证",
  VERIFY: "文件验真",
  AUDIT: "审计日志",
  DASHBOARD: "数据看板",
  SEAL: "印章管理",
  OTHER: "其他权限"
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

/** 映射权限模块为中文分组名称 */
function formatModuleName(moduleName?: string | null) {
  if (!moduleName) {
    return "其他权限"
  }
  return MODULE_LABELS[moduleName] || moduleName
}

/** 读取成员真实状态（兼容 memberStatus 与历史 status 字段） */
function getMemberStatus(row: OrgMemberItem): string {
  return String(row.memberStatus || row.status || "")
}

/** 汇总成员角色中文展示名称 */
function resolveMemberRoleLabels(roleNames?: string[] | null, roleCodes?: string[] | null) {
  if (roleNames && roleNames.length > 0) {
    return roleNames
  }
  if (roleCodes && roleCodes.length > 0) {
    return roleCodes.map(code => ROLE_CODE_LABELS[code] || code)
  }
  return []
}

const groupedPermissions = computed(() => {
  const map = new Map<string, PermissionItem[]>()
  for (const perm of permissions.value) {
    const groupKey = perm.moduleName || perm.permissionCode.split(":")[0]?.toUpperCase() || "OTHER"
    const bucket = map.get(groupKey) || []
    bucket.push(perm)
    map.set(groupKey, bucket)
  }
  return Array.from(map.entries()).map(([moduleName, items]) => ({
    moduleName,
    items
  }))
})

/** 加载权限点字典、组织角色列表与成员清单 */
async function loadAll() {
  loading.value = true
  loadError.value = ""
  try {
    const [permRes, roleRes, memberRes] = await Promise.all([
      getPermissionsApi(),
      getRolesApi(),
      getMembersApi().catch(() => ({ data: [] as OrgMemberItem[] }))
    ])

    permissions.value = Array.isArray(permRes.data) ? permRes.data : []
    roles.value = Array.isArray(roleRes.data) ? roleRes.data : []
    members.value = Array.isArray(memberRes.data) ? memberRes.data : []

    if (roles.value.length > 0) {
      const stillExists = roles.value.find(r => r.id === selectedRoleId.value)
      selectRole(stillExists || roles.value[0])
    } else {
      selectedRoleId.value = null
      checkedPermissionIds.value = []
    }
  } catch (error) {
    loadError.value = error instanceof Error ? error.message : "加载角色与权限数据失败"
  } finally {
    loading.value = false
  }
}

/** 选中某个角色并回显其已绑定的权限 ID */
function selectRole(role: RoleItem) {
  selectedRoleId.value = role.id
  if (Array.isArray(role.permissionIds) && role.permissionIds.length > 0) {
    checkedPermissionIds.value = [...role.permissionIds]
    return
  }

  // 兼容后端仅返回 permissionCodes 的情况
  if (Array.isArray(role.permissionCodes) && role.permissionCodes.length > 0) {
    const codeSet = new Set(role.permissionCodes)
    checkedPermissionIds.value = permissions.value
      .filter(p => codeSet.has(p.permissionCode))
      .map(p => p.id)
    return
  }

  checkedPermissionIds.value = []
}

/** 保存当前角色勾选的权限集合 */
async function handleSaveRolePermissions() {
  if (!selectedRole.value) {
    return
  }

  savingPermissions.value = true
  try {
    await updateRolePermissionsApi(selectedRole.value.id, checkedPermissionIds.value)
    ElMessage.success(`已保存角色「${selectedRole.value.roleName}」的权限配置`)
    await loadAll()
  } catch {
    // 错误已由拦截器统一提示
  } finally {
    savingPermissions.value = false
  }
}

/** 打开创建自定义角色弹窗 */
function openCreateRoleDialog() {
  roleForm.roleCode = ""
  roleForm.roleName = ""
  roleForm.description = ""
  createRoleVisible.value = true
}

/** 提交新建组织自定义角色 */
async function handleCreateRole() {
  if (!roleForm.roleCode.trim() || !roleForm.roleName.trim()) {
    ElMessage.warning("请填写角色编码和角色名称")
    return
  }

  creatingRole.value = true
  try {
    const res = await createRoleApi({
      roleCode: roleForm.roleCode.trim().toUpperCase(),
      roleName: roleForm.roleName.trim(),
      description: roleForm.description?.trim() || undefined,
      permissionIds: []
    })
    ElMessage.success("自定义角色已创建")
    createRoleVisible.value = false
    await loadAll()
    if (res.data?.id) {
      const created = roles.value.find(r => r.id === res.data.id)
      if (created) {
        selectRole(created)
      }
    }
  } catch {
    // 错误已由拦截器统一提示
  } finally {
    creatingRole.value = false
  }
}

/** 打开成员多角色分配弹窗 */
function openAssignRoles(member: OrgMemberItem) {
  assigningMember.value = member
  if (Array.isArray(member.roleIds) && member.roleIds.length > 0) {
    selectedMemberRoleIds.value = [...member.roleIds]
  } else if (Array.isArray(member.roleCodes) && member.roleCodes.length > 0) {
    const codeSet = new Set(member.roleCodes)
    selectedMemberRoleIds.value = roles.value
      .filter(r => codeSet.has(r.roleCode))
      .map(r => r.id)
  } else {
    selectedMemberRoleIds.value = []
  }
  assignDialogVisible.value = true
}

/** 保存成员多角色绑定 */
async function handleSaveMemberRoles() {
  if (!assigningMember.value) {
    return
  }

  savingMemberRoles.value = true
  try {
    await updateMemberRolesApi(assigningMember.value.id, selectedMemberRoleIds.value)
    ElMessage.success("成员角色分配已更新")
    assignDialogVisible.value = false
    await loadAll()
  } catch {
    // 错误已由拦截器统一提示
  } finally {
    savingMemberRoles.value = false
  }
}

/** 快捷全选或取消全选某个权限分组 */
function toggleGroup(groupItems: PermissionItem[]) {
  const groupIds = groupItems.map(i => i.id)
  const allSelected = groupIds.every(id => checkedPermissionIds.value.includes(id))
  if (allSelected) {
    checkedPermissionIds.value = checkedPermissionIds.value.filter(id => !groupIds.includes(id))
  } else {
    const merged = new Set([...checkedPermissionIds.value, ...groupIds])
    checkedPermissionIds.value = Array.from(merged)
  }
}

onMounted(() => {
  loadAll()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          角色与权限矩阵
        </h2>
        <p class="page-subtitle">
          维护组织内自定义角色、精细化 RBAC 权限点矩阵及成员多角色分配
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadAll">
          刷新
        </el-button>
        <el-button
          v-permission="['org:role:assign', 'org:manage']"
          type="primary"
          :icon="Plus"
          @click="openCreateRoleDialog"
        >
          新建自定义角色
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="warning"
      show-icon
      :closable="false"
      class="mb-4"
      :title="`加载权限数据异常：${loadError}`"
    />

    <el-card v-loading="loading" shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="角色与权限矩阵" name="matrix">
          <div class="matrix-layout">
            <div class="role-sidebar">
              <div class="panel-heading">
                组织角色列表 ({{ roles.length }})
              </div>
              <el-empty v-if="roles.length === 0" description="暂无角色" :image-size="60" />
              <button
                v-for="role in roles"
                :key="role.id"
                type="button"
                class="role-list-item"
                :class="{ 'is-selected': role.id === selectedRoleId }"
                :aria-pressed="role.id === selectedRoleId"
                @click="selectRole(role)"
              >
                <div class="role-item-head">
                  <span class="role-item-name">{{ role.roleName }}</span>
                  <el-tag v-if="role.isSystem" size="small" type="info" effect="plain">
                    预置
                  </el-tag>
                </div>
                <div class="role-item-code">
                  {{ role.roleCode }}
                </div>
              </button>
            </div>

            <div class="perm-panel">
              <div v-if="selectedRole" class="perm-head">
                <div>
                  <div class="perm-role-title">
                    {{ selectedRole.roleName }}
                    <el-tag size="small" class="ml-2">
                      {{ selectedRole.roleCode }}
                    </el-tag>
                  </div>
                  <div class="perm-role-desc">
                    {{ selectedRole.description || "勾选该角色在当前组织内可执行的精确权限码" }}
                  </div>
                </div>
                <el-button
                  v-permission="['org:role:assign', 'org:manage']"
                  type="primary"
                  :icon="Check"
                  :loading="savingPermissions"
                  @click="handleSaveRolePermissions"
                >
                  保存权限配置
                </el-button>
              </div>

              <div v-if="selectedRole" class="perm-groups">
                <el-checkbox-group v-model="checkedPermissionIds">
                  <div v-for="group in groupedPermissions" :key="group.moduleName" class="perm-group-card">
                    <div class="perm-group-head">
                      <span class="group-title">{{ formatModuleName(group.moduleName) }}</span>
                      <el-button link type="primary" size="small" @click="toggleGroup(group.items)">
                        全选 / 反选
                      </el-button>
                    </div>
                    <div class="perm-items">
                      <el-checkbox
                        v-for="perm in group.items"
                        :key="perm.id"
                        :value="perm.id"
                        border
                        class="perm-checkbox"
                      >
                        <div class="perm-text">
                          <span class="perm-name">{{ perm.permissionName }}</span>
                          <span class="perm-code">{{ perm.permissionCode }}</span>
                        </div>
                      </el-checkbox>
                    </div>
                  </div>
                </el-checkbox-group>
              </div>
              <el-empty v-else description="请在左侧选择一个角色查看权限矩阵" />
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane :label="`成员多角色分配 (${members.length})`" name="members">
          <el-table :data="members" stripe empty-text="暂无组织成员">
            <el-table-column prop="id" label="编号" width="72">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.id }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="realName" label="姓名" width="110" show-overflow-tooltip>
              <template #default="{ row }">
                {{ row.realName || row.username || "-" }}
              </template>
            </el-table-column>
            <el-table-column prop="username" label="账号" width="120" show-overflow-tooltip />
            <el-table-column prop="deptName" label="部门" width="130" show-overflow-tooltip>
              <template #default="{ row }">
                {{ row.deptName || "-" }}
              </template>
            </el-table-column>
            <el-table-column label="成员状态" width="108">
              <template #default="{ row }">
                <StatusTag kind="member" :value="getMemberStatus(row as OrgMemberItem)" />
              </template>
            </el-table-column>
            <el-table-column label="当前持有角色" min-width="200">
              <template #default="{ row }">
                <div class="role-chip-wrap">
                  <el-tag
                    v-for="rName in resolveMemberRoleLabels(row.roleNames, row.roleCodes)"
                    :key="rName"
                    size="small"
                    effect="light"
                  >
                    {{ rName }}
                  </el-tag>
                  <span v-if="resolveMemberRoleLabels(row.roleNames, row.roleCodes).length === 0" class="text-muted">未分配角色</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="115" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-permission="['org:role:assign', 'org:manage']"
                  link
                  type="primary"
                  :icon="Setting"
                  @click="openAssignRoles(row as OrgMemberItem)"
                >
                  分配角色
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="createRoleVisible" title="新建组织自定义角色" width="480px">
      <el-form label-width="96px">
        <el-form-item label="角色编码" required>
          <el-input v-model="roleForm.roleCode" placeholder="例如：LEGAL_COUNSEL" />
        </el-form-item>
        <el-form-item label="角色名称" required>
          <el-input v-model="roleForm.roleName" placeholder="例如：法务合规专员" />
        </el-form-item>
        <el-form-item label="角色说明">
          <el-input v-model="roleForm.description" type="textarea" :rows="3" placeholder="选填，描述角色职责范围" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createRoleVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="creatingRole" @click="handleCreateRole">
          创建
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="assignDialogVisible" title="分配成员多角色" width="480px">
      <div v-if="assigningMember" class="mb-3">
        当前成员：<strong>{{ assigningMember.realName || assigningMember.username }}</strong>
      </div>
      <el-checkbox-group v-model="selectedMemberRoleIds" class="assign-role-list">
        <el-checkbox
          v-for="role in roles"
          :key="role.id"
          :value="role.id"
          border
        >
          {{ role.roleName }}
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="assignDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="savingMemberRoles" @click="handleSaveMemberRoles">
          保存分配
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.matrix-layout {
  display: grid;
  grid-template-columns: 256px minmax(0, 1fr);
  gap: 18px;

  @media (max-width: 900px) {
    grid-template-columns: 1fr;
  }
}

.role-sidebar {
  border-right: 1px solid var(--z-border);
  padding-right: 14px;

  @media (max-width: 900px) {
    border-right: none;
    border-bottom: 1px solid var(--z-border);
    padding-right: 0;
    padding-bottom: 14px;
  }
}

.panel-heading {
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink-muted);
  margin-bottom: 10px;
}

.role-list-item {
  display: block;
  width: 100%;
  text-align: left;
  font: inherit;
  color: var(--z-ink);
  background-color: var(--z-surface);
  padding: 10px 12px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  margin-bottom: 8px;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease, box-shadow 0.15s ease;

  &:hover {
    background-color: var(--z-muted);
    border-color: var(--z-border-strong);
  }

  &:focus-visible {
    outline: none;
    border-color: var(--z-brand);
    box-shadow: 0 0 0 3px var(--z-focus-ring);
  }

  &.is-selected {
    border-color: var(--z-brand);
    background-color: var(--z-accent-soft);
  }
}

.role-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.role-item-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.role-item-code {
  margin-top: 2px;
  font-size: 11px;
  color: var(--z-ink-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}

.perm-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 14px;
}

.perm-role-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--z-ink);
}

.perm-role-desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.perm-groups {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.perm-group-card {
  padding: 12px 14px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  margin-bottom: 12px;
}

.perm-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.group-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
}

.perm-items {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.perm-checkbox {
  height: auto;
  padding: 8px 12px;
  margin-right: 0;
}

.perm-text {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.perm-name {
  font-size: 13px;
  font-weight: 500;
  color: var(--z-ink);
}

.perm-code {
  font-size: 11px;
  color: var(--z-ink-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}

.role-chip-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.assign-role-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.text-muted {
  font-size: 12px;
  color: var(--z-ink-muted);
}
</style>
