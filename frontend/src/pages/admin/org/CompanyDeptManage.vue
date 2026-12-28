<script lang="ts" setup>
import type { CreateOrganizationPayload, SaveDepartmentPayload } from "@@/apis/org"
import type { DepartmentItem } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import {
  createDepartmentApi,
  createOrganizationApi,
  getDepartmentListApi,
  updateDepartmentApi,
  uploadOrgLogoApi
} from "@@/apis/org"
import { Edit, Plus, Refresh, Upload } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const userStore = useUserStore()

const activeTab = ref<"departments" | "organizations">("departments")

// 部门管理状态
const deptLoading = ref(false)
const deptError = ref("")
const deptKeyword = ref("")
const deptList = ref<DepartmentItem[]>([])

const deptDialogVisible = ref(false)
const deptEditingId = ref<number | null>(null)
const deptSubmitting = ref(false)
const logoUploading = ref(false)
const deptForm = reactive<SaveDepartmentPayload>({
  parentId: null,
  deptName: "",
  deptCode: "",
  leaderName: "",
  sortOrder: 0,
  status: 1
})

// 新建组织状态
const orgDialogVisible = ref(false)
const orgSubmitting = ref(false)
const orgForm = reactive<CreateOrganizationPayload>({
  orgName: "",
  unifiedSocialCreditCode: "",
  legalRepresentative: "",
  contactPhone: "",
  contactEmail: "",
  address: ""
})

const filteredDepartments = computed(() => {
  const term = deptKeyword.value.trim().toLowerCase()
  if (!term) {
    return deptList.value
  }
  return deptList.value.filter(item =>
    item.deptName.toLowerCase().includes(term)
    || item.deptCode.toLowerCase().includes(term)
    || (item.leaderName || "").toLowerCase().includes(term)
  )
})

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

/** 汇总组织成员角色中文显示名称 */
function resolveOrgRoleLabels(roleNames?: string[] | null, roleCodes?: string[] | null) {
  if (roleNames && roleNames.length > 0) {
    return roleNames
  }
  if (roleCodes && roleCodes.length > 0) {
    return roleCodes.map(code => ROLE_CODE_LABELS[code] || code)
  }
  return []
}

/** 加载当前组织的部门架构列表 */
async function loadDepartments() {
  deptLoading.value = true
  deptError.value = ""
  try {
    const res = await getDepartmentListApi()
    deptList.value = Array.isArray(res.data) ? res.data : []
  } catch (error) {
    deptList.value = []
    deptError.value = error instanceof Error ? error.message : "加载部门列表失败"
  } finally {
    deptLoading.value = false
  }
}

/** 打开新建部门弹窗 */
function openCreateDeptDialog() {
  deptEditingId.value = null
  deptForm.parentId = null
  deptForm.deptName = ""
  deptForm.deptCode = ""
  deptForm.leaderName = ""
  deptForm.sortOrder = 0
  deptForm.status = 1
  deptDialogVisible.value = true
}

/** 打开编辑部门弹窗 */
function openEditDeptDialog(row: DepartmentItem) {
  deptEditingId.value = row.id
  deptForm.parentId = row.parentId ?? null
  deptForm.deptName = row.deptName
  deptForm.deptCode = row.deptCode
  deptForm.leaderName = row.leaderName || ""
  deptForm.sortOrder = row.sortOrder ?? 0
  deptForm.status = Number(row.status) === 0 ? 0 : 1
  deptDialogVisible.value = true
}

/** 保存新增或更新的部门信息 */
async function submitDepartment() {
  if (!deptForm.deptName.trim() || !deptForm.deptCode.trim()) {
    ElMessage.warning("请填写部门名称和部门编码")
    return
  }

  deptSubmitting.value = true
  try {
    const payload: SaveDepartmentPayload = {
      parentId: deptForm.parentId,
      deptName: deptForm.deptName.trim(),
      deptCode: deptForm.deptCode.trim(),
      leaderName: deptForm.leaderName?.trim() || undefined,
      sortOrder: deptForm.sortOrder ?? 0,
      status: deptForm.status ?? 1
    }

    if (deptEditingId.value) {
      await updateDepartmentApi(deptEditingId.value, payload)
      ElMessage.success("部门信息已更新")
    } else {
      await createDepartmentApi(payload)
      ElMessage.success("部门已创建")
    }

    deptDialogVisible.value = false
    loadDepartments()
  } catch {
    // 拦截器已提示错误
  } finally {
    deptSubmitting.value = false
  }
}

/** 打开创建新组织弹窗 */
function openCreateOrgDialog() {
  orgForm.orgName = ""
  orgForm.unifiedSocialCreditCode = ""
  orgForm.legalRepresentative = ""
  orgForm.contactPhone = ""
  orgForm.contactEmail = ""
  orgForm.address = ""
  orgDialogVisible.value = true
}

/** 提交新建组织并可选切换进入 */
async function submitCreateOrg() {
  if (
    !orgForm.orgName?.trim()
    || !orgForm.unifiedSocialCreditCode.trim()
    || !orgForm.legalRepresentative.trim()
  ) {
    ElMessage.warning("请填写组织名称、统一社会信用代码和法定代表人")
    return
  }

  orgSubmitting.value = true
  try {
    const res = await createOrganizationApi({
      orgName: orgForm.orgName.trim(),
      unifiedSocialCreditCode: orgForm.unifiedSocialCreditCode.trim(),
      legalRepresentative: orgForm.legalRepresentative.trim(),
      contactPhone: orgForm.contactPhone?.trim() || undefined,
      contactEmail: orgForm.contactEmail?.trim() || undefined,
      address: orgForm.address?.trim() || undefined
    })
    ElMessage.success("新组织已创建，您已自动成为该组织所有者")
    orgDialogVisible.value = false
    await userStore.fetchMyOrgs()

    const newOrgId = res.data?.orgId || res.data?.id
    if (newOrgId) {
      await userStore.switchOrg(newOrgId)
    }
  } catch {
    // 拦截器已提示错误
  } finally {
    orgSubmitting.value = false
  }
}

/** 上传并更新当前组织 Logo */
async function handleLogoUpload(file: UploadFile) {
  const raw = file.raw
  if (!raw) {
    return
  }
  if (raw.size > 2 * 1024 * 1024) {
    ElMessage.warning("组织 Logo 图片不能超过 2MB")
    return
  }

  logoUploading.value = true
  try {
    await uploadOrgLogoApi(raw)
    await userStore.fetchMyOrgs()
    ElMessage.success("组织 Logo 已更新")
  } catch {
    // 拦截器已统一提示
  } finally {
    logoUploading.value = false
  }
}

onMounted(() => {
  loadDepartments()
})
</script>

<template>
  <div class="app-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">
          组织与部门管理
        </h2>
        <p class="page-subtitle">
          当前工作组织：{{ userStore.currentOrgName || "-" }} · 管理品牌标识、部门层级与关联组织
        </p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreateOrgDialog">
        创建新组织
      </el-button>
    </div>

    <el-card shadow="never" class="mb-4">
      <div class="org-logo-bar">
        <div class="org-logo-left">
          <img
            v-if="userStore.currentOrgLogoUrl"
            :src="userStore.currentOrgLogoUrl"
            alt="组织 Logo"
            class="org-logo-preview"
          >
          <div v-else class="org-logo-fallback">
            {{ (userStore.currentOrgName || "组").slice(0, 1) }}
          </div>
          <div>
            <div class="org-logo-title">
              {{ userStore.currentOrgName || "当前组织" }} · 品牌 Logo
            </div>
            <div class="org-logo-desc">
              支持 PNG / JPG / WEBP（≤ 2MB），上传至对象存储公开桶并同步至组织切换器与选组织页。
            </div>
          </div>
        </div>
        <el-upload
          v-permission="['org:manage']"
          action="#"
          :auto-upload="false"
          :show-file-list="false"
          accept="image/png,image/jpeg,image/webp"
          :on-change="handleLogoUpload"
        >
          <el-button plain :icon="Upload" :loading="logoUploading">
            {{ userStore.currentOrgLogoUrl ? "更换 Logo" : "上传 Logo" }}
          </el-button>
        </el-upload>
      </div>
    </el-card>

    <el-card shadow="never">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="当前组织部门架构" name="departments">
          <div class="toolbar">
            <div class="toolbar-filters">
              <el-input
                v-model="deptKeyword"
                placeholder="筛选部门名称 / 编码 / 负责人"
                clearable
                class="toolbar-input"
              />
              <el-button :icon="Refresh" :loading="deptLoading" @click="loadDepartments">
                刷新
              </el-button>
            </div>
            <el-button
              v-permission="['org:manage']"
              type="primary"
              :icon="Plus"
              @click="openCreateDeptDialog"
            >
              新增部门
            </el-button>
          </div>

          <el-alert
            v-if="deptError"
            type="warning"
            show-icon
            :closable="false"
            class="mb-3"
            :title="`暂未拉取到部门数据：${deptError}`"
          />

          <el-table v-loading="deptLoading" :data="filteredDepartments" stripe empty-text="暂无部门架构数据">
            <el-table-column prop="id" label="编号" width="68">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.id }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="deptName" label="部门名称" min-width="150" />
            <el-table-column prop="deptCode" label="部门编码" width="130">
              <template #default="{ row }">
                <span class="mono-text">{{ row.deptCode }}</span>
              </template>
            </el-table-column>
            <el-table-column label="所属组织" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">
                {{ userStore.currentOrgName || `组织 #${row.orgId || row.companyId || userStore.currentOrgId}` }}
              </template>
            </el-table-column>
            <el-table-column prop="leaderName" label="负责人" width="110" />
            <el-table-column prop="sortOrder" label="排序" width="70">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.sortOrder ?? 0 }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="84">
              <template #default="{ row }">
                <el-tag :type="Number(row.status) === 0 ? 'info' : 'success'" size="small">
                  {{ Number(row.status) === 0 ? "停用" : "正常" }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="155">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.createdAt || "-" }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-permission="['org:manage']"
                  link
                  type="primary"
                  :icon="Edit"
                  @click="openEditDeptDialog(row as DepartmentItem)"
                >
                  编辑
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane :label="`我参与的活跃组织 (${userStore.activeOrgs.length})`" name="organizations">
          <el-table :data="userStore.activeOrgs" stripe empty-text="暂无活跃组织">
            <el-table-column prop="orgId" label="编号" width="74">
              <template #default="{ row }">
                <span class="tabular-nums">{{ row.orgId }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="orgName" label="组织名称" min-width="190" show-overflow-tooltip />
            <el-table-column prop="unifiedSocialCreditCode" label="统一社会信用代码" min-width="175">
              <template #default="{ row }">
                <span class="mono-text">{{ row.unifiedSocialCreditCode || "-" }}</span>
              </template>
            </el-table-column>
            <el-table-column label="我的角色" min-width="160">
              <template #default="{ row }">
                <el-tag
                  v-for="rName in resolveOrgRoleLabels(row.roleNames, row.roleCodes)"
                  :key="rName"
                  size="small"
                  class="mr-1"
                >
                  {{ rName }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="当前组织" width="100" fixed="right">
              <template #default="{ row }">
                <el-tag v-if="row.orgId === userStore.currentOrgId" type="success" size="small">
                  当前所在
                </el-tag>
                <el-button v-else link type="primary" @click="userStore.switchOrg(row.orgId)">
                  切换
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="deptDialogVisible" :title="deptEditingId ? '编辑部门信息' : '新增部门'" width="480px">
      <el-form label-width="100px">
        <el-form-item label="部门名称" required>
          <el-input v-model="deptForm.deptName" placeholder="例如：研发中心 / 人力资源部" />
        </el-form-item>
        <el-form-item label="部门编码" required>
          <el-input v-model="deptForm.deptCode" placeholder="例如：DEPT-RD-01" />
        </el-form-item>
        <el-form-item label="上级部门">
          <el-select v-model="deptForm.parentId" clearable placeholder="无（顶级部门）" class="w-full">
            <el-option
              v-for="d in deptList.filter(item => item.id !== deptEditingId)"
              :key="d.id"
              :label="d.deptName"
              :value="d.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-input v-model="deptForm.leaderName" placeholder="部门负责人姓名" />
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="deptForm.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item v-if="deptEditingId" label="状态">
          <el-radio-group v-model="deptForm.status">
            <el-radio :value="1">
              正常
            </el-radio>
            <el-radio :value="0">
              停用
            </el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="deptDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="deptSubmitting" @click="submitDepartment">
          保存
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="orgDialogVisible" title="创建新组织" width="520px">
      <el-form label-width="120px">
        <el-form-item label="组织名称" required>
          <el-input v-model="orgForm.orgName" placeholder="请输入企业或组织全称" />
        </el-form-item>
        <el-form-item label="社会信用代码" required>
          <el-input v-model="orgForm.unifiedSocialCreditCode" placeholder="18 位统一社会信用代码" />
        </el-form-item>
        <el-form-item label="法定代表人" required>
          <el-input v-model="orgForm.legalRepresentative" placeholder="法定代表人姓名" />
        </el-form-item>
        <el-form-item label="联系电话">
          <el-input v-model="orgForm.contactPhone" placeholder="选填" />
        </el-form-item>
        <el-form-item label="联系邮箱">
          <el-input v-model="orgForm.contactEmail" placeholder="选填" />
        </el-form-item>
        <el-form-item label="办公地址">
          <el-input v-model="orgForm.address" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="orgDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="orgSubmitting" @click="submitCreateOrg">
          创建并切换进入
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.org-logo-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.org-logo-left {
  display: flex;
  align-items: center;
  gap: 14px;
}

.org-logo-preview,
.org-logo-fallback {
  width: 48px;
  height: 48px;
  border-radius: var(--z-radius);
  object-fit: cover;
  border: 1px solid var(--z-border);
  flex-shrink: 0;
}

.org-logo-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: var(--z-avatar-bg);
  color: var(--z-avatar-fg);
  font-size: 18px;
  font-weight: 700;
}

.org-logo-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.org-logo-desc {
  margin-top: 2px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}
</style>
