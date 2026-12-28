<script lang="ts" setup>
import type { CreateOrganizationPayload } from "@@/apis/org"
import type { OrgSummaryItem } from "@@/types/domain"
import { createOrganizationApi } from "@@/apis/org"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import {
  Clock,
  Key,
  OfficeBuilding,
  Plus,
  Refresh,
  Right,
  StarFilled,
  SwitchButton,
  User
} from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const enteringPersonal = ref(false)
const enteringOrgId = ref<number | null>(null)
const setAsDefault = ref(false)

const createDialogVisible = ref(false)
const createSubmitting = ref(false)
const createForm = reactive<CreateOrganizationPayload>({
  orgName: "",
  unifiedSocialCreditCode: "",
  legalRepresentative: "",
  contactPhone: "",
  contactEmail: "",
  address: ""
})

const joinDialogVisible = ref(false)
const inviteInput = ref("")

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

/** 汇总组织角色中文展示名称 */
function resolveOrgRoleLabels(roleNames?: string[] | null, roleCodes?: string[] | null) {
  if (roleNames && roleNames.length > 0) {
    return roleNames
  }
  if (roleCodes && roleCodes.length > 0) {
    return roleCodes.map(code => ROLE_CODE_LABELS[code] || code)
  }
  return []
}

/** 刷新当前用户的活跃与历史组织清单 */
async function refreshOrgs() {
  loading.value = true
  try {
    await userStore.fetchMyOrgs()
  } catch {
    ElMessage.warning("刷新组织列表失败，请稍后重试")
  } finally {
    loading.value = false
  }
}

/** 进入个人签约空间并在勾选时设为下次默认登录空间 */
async function handleEnterPersonalSpace() {
  enteringPersonal.value = true
  try {
    if (setAsDefault.value) {
      await userStore.setDefaultWorkspace("PERSONAL")
    }

    await userStore.enterPersonalWorkspace({
      targetPath: "/personal/contracts"
    })
    ElMessage.success("已进入个人签约空间")
  } catch {
    // 拦截器已提示错误
  } finally {
    enteringPersonal.value = false
  }
}

/** 进入指定组织并在勾选时设为下次默认登录工作空间 */
async function handleEnterOrg(org: OrgSummaryItem) {
  enteringOrgId.value = org.orgId
  try {
    if (setAsDefault.value) {
      await userStore.setDefaultWorkspace("ORG", org.orgId)
    }

    await userStore.switchOrg(org.orgId, {
      replace: true
    })
    ElMessage.success(`已进入「${org.orgName}」`)
  } catch {
    // 拦截器已提示错误
  } finally {
    enteringOrgId.value = null
  }
}

/** 提交创建新组织并立即切入 */
async function submitCreateOrg() {
  if (!createForm.orgName?.trim() || !createForm.unifiedSocialCreditCode.trim() || !createForm.legalRepresentative.trim()) {
    ElMessage.warning("请填写组织名称、统一社会信用代码和法定代表人")
    return
  }

  createSubmitting.value = true
  try {
    const res = await createOrganizationApi({
      orgName: createForm.orgName.trim(),
      unifiedSocialCreditCode: createForm.unifiedSocialCreditCode.trim(),
      legalRepresentative: createForm.legalRepresentative.trim(),
      contactPhone: createForm.contactPhone?.trim() || undefined,
      contactEmail: createForm.contactEmail?.trim() || undefined,
      address: createForm.address?.trim() || undefined
    })

    createDialogVisible.value = false
    await userStore.fetchMyOrgs()

    const newOrgId = res.data?.orgId || res.data?.id
    if (newOrgId) {
      if (setAsDefault.value) {
        await userStore.setDefaultWorkspace("ORG", newOrgId)
      }
      await userStore.switchOrg(newOrgId, {
        replace: true
      })
    }
    ElMessage.success("新组织创建成功")
  } catch {
    // 拦截器已提示错误
  } finally {
    createSubmitting.value = false
  }
}

/** 解析邀请码或完整链接后跳往邀请接收页 */
function handleJoinByInvite() {
  const raw = inviteInput.value.trim()
  if (!raw) {
    ElMessage.warning("请输入邀请码或邀请链接")
    return
  }

  let token = raw
  const match = raw.match(/\/invite\/([^/?#]+)/i)
  if (match && match[1]) {
    token = decodeURIComponent(match[1])
  }

  joinDialogVisible.value = false
  inviteInput.value = ""
  router.push(`/invite/${encodeURIComponent(token)}`)
}

/** 进入不绑定组织的个人验真工作台 */
async function handleEnterPersonal() {
  await userStore.enterPersonalWorkspace({
    targetPath: "/verifier/workbench"
  })
}

/** 跳转至历史组织与已签合同归档 */
async function handleGoHistory() {
  await userStore.enterPersonalWorkspace({
    targetPath: "/personal/history"
  })
}

onMounted(() => {
  refreshOrgs()
})
</script>

<template>
  <div class="select-org-page">
    <div class="topbar">
      <div class="brand">
        <el-icon color="var(--z-brand)" :size="20">
          <OfficeBuilding />
        </el-icon>
        <span>工作空间选择</span>
      </div>
      <div class="topbar-right">
        <span class="user-greeting">当前账号：{{ userStore.realName || userStore.username }}</span>
        <el-button :icon="Refresh" size="small" :loading="loading" @click="refreshOrgs">
          刷新列表
        </el-button>
        <el-button :icon="SwitchButton" size="small" plain @click="userStore.logout">
          退出登录
        </el-button>
      </div>
    </div>

    <div class="content-shell">
      <div class="header-row">
        <div>
          <h1 class="page-title">
            选择本次要进入的工作空间
          </h1>
          <p class="page-desc">
            每个浏览器标签页独立维护工作空间上下文（个人签约空间或组织工作台），互不串扰；也可查阅历史组织存档。
          </p>
        </div>
        <el-checkbox v-model="setAsDefault" border>
          设为下次默认登录空间
        </el-checkbox>
      </div>

      <div v-loading="loading" class="org-grid">
        <el-card
          shadow="never"
          class="org-card personal-space-card"
          :class="{ 'is-current': !userStore.hasActiveOrg && userStore.workspaceMode === 'PERSONAL' }"
        >
          <div class="org-card-top">
            <div class="org-card-title-row">
              <span class="personal-badge-icon">
                <el-icon :size="15">
                  <User />
                </el-icon>
              </span>
              <span class="org-card-name">个人签约空间</span>
              <el-tag
                v-if="userStore.defaultWorkspaceType === 'PERSONAL'"
                type="warning"
                size="small"
                effect="plain"
              >
                <el-icon class="mr-1">
                  <StarFilled />
                </el-icon>默认
              </el-tag>
            </div>
            <el-tag size="small" type="primary" effect="plain">
              个人签约空间
            </el-tag>
          </div>

          <div class="org-card-meta">
            <div>独立于任何企业或组织工作台</div>
            <div>适用于房屋租赁、借款、买卖交易与个人劳务等点对点签约场景</div>
            <div class="role-tags">
              <el-tag size="small" effect="light" type="warning">
                甲乙双方手写签署
              </el-tag>
              <el-tag size="small" effect="light" type="info">
                链上存证
              </el-tag>
            </div>
          </div>

          <div class="org-card-footer">
            <el-button
              type="primary"
              class="w-full"
              :icon="Right"
              :loading="enteringPersonal"
              @click="handleEnterPersonalSpace"
            >
              进入个人签约空间
            </el-button>
          </div>
        </el-card>

        <el-card
          v-for="org in userStore.activeOrgs"
          :key="org.orgId"
          shadow="never"
          class="org-card"
          :class="{ 'is-current': org.orgId === userStore.currentOrgId }"
        >
          <div class="org-card-top">
            <div class="org-card-title-row">
              <img
                v-if="org.logoUrl"
                :src="resolvePublicAssetUrl(org.logoUrl)"
                alt=""
                class="org-card-logo"
              >
              <span class="org-card-name">{{ org.orgName }}</span>
              <el-tag
                v-if="userStore.defaultWorkspaceType !== 'PERSONAL' && org.orgId === userStore.defaultOrgId"
                type="warning"
                size="small"
                effect="plain"
              >
                <el-icon class="mr-1">
                  <StarFilled />
                </el-icon>默认
              </el-tag>
            </div>
            <el-badge
              v-if="org.pendingSignCount && org.pendingSignCount > 0"
              :value="org.pendingSignCount"
              type="danger"
            >
              <el-tag size="small" type="danger" effect="plain">
                待签
              </el-tag>
            </el-badge>
          </div>

          <div class="org-card-meta">
            <div>组织工作台</div>
            <div v-if="org.unifiedSocialCreditCode">
              信用代码：<span class="mono-text">{{ org.unifiedSocialCreditCode }}</span>
            </div>
            <div v-if="org.deptName">
              所在部门：{{ org.deptName }}
            </div>
            <div class="role-tags">
              <el-tag
                v-for="rName in resolveOrgRoleLabels(org.roleNames, org.roleCodes)"
                :key="rName"
                size="small"
                effect="light"
              >
                {{ rName }}
              </el-tag>
            </div>
          </div>

          <div class="org-card-footer">
            <el-button
              type="primary"
              class="w-full"
              :icon="Right"
              :loading="enteringOrgId === org.orgId"
              @click="handleEnterOrg(org)"
            >
              进入组织工作台
            </el-button>
          </div>
        </el-card>

        <button type="button" class="action-card" @click="createDialogVisible = true">
          <el-icon :size="28" color="var(--z-brand)">
            <Plus />
          </el-icon>
          <div class="action-title">
            创建新组织
          </div>
          <div class="action-desc">
            创建企业主体并自动成为组织所有者
          </div>
        </button>

        <button type="button" class="action-card" @click="joinDialogVisible = true">
          <el-icon :size="26" color="var(--z-ink-secondary)">
            <Key />
          </el-icon>
          <div class="action-title">
            输入邀请码加入
          </div>
          <div class="action-desc">
            粘贴邀请码或邀请链接加入已有组织
          </div>
        </button>
      </div>

      <div class="bottom-links">
        <el-button plain @click="handleEnterPersonal">
          进入个人验真工作台
        </el-button>
        <el-button plain :icon="Clock" @click="handleGoHistory">
          查看历史组织存档（{{ userStore.historicalOrgs.length }}）
        </el-button>
      </div>
    </div>

    <el-dialog v-model="createDialogVisible" title="创建新组织" width="520px">
      <el-form label-width="120px">
        <el-form-item label="组织名称" required>
          <el-input v-model="createForm.orgName" placeholder="请输入企业或组织全称" />
        </el-form-item>
        <el-form-item label="统一社会信用代码" required>
          <el-input v-model="createForm.unifiedSocialCreditCode" placeholder="18 位统一社会信用代码" />
        </el-form-item>
        <el-form-item label="法定代表人" required>
          <el-input v-model="createForm.legalRepresentative" placeholder="法定代表人姓名" />
        </el-form-item>
        <el-form-item label="联系电话">
          <el-input v-model="createForm.contactPhone" placeholder="选填" />
        </el-form-item>
        <el-form-item label="联系邮箱">
          <el-input v-model="createForm.contactEmail" placeholder="选填" />
        </el-form-item>
        <el-form-item label="注册地址">
          <el-input v-model="createForm.address" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" :loading="createSubmitting" @click="submitCreateOrg">
          创建并进入
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="joinDialogVisible" title="输入邀请码加入组织" width="440px">
      <el-form label-position="top">
        <el-form-item label="邀请码或邀请链接" required>
          <el-input
            v-model="inviteInput"
            placeholder="请输入邀请 token 或完整 /invite/xxx 链接"
            clearable
            @keyup.enter="handleJoinByInvite"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="joinDialogVisible = false">
          取消
        </el-button>
        <el-button type="primary" @click="handleJoinByInvite">
          前往预览与接受
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.select-org-page {
  min-height: 100vh;
  background-color: var(--z-bg);
}

.topbar {
  height: 52px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background-color: var(--z-surface);
  border-bottom: 1px solid var(--z-border);
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--z-ink);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.user-greeting {
  font-size: 13px;
  color: var(--z-ink-secondary);
}

.content-shell {
  max-width: 1080px;
  margin: 0 auto;
  padding: 40px 24px 56px;
}

.header-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: 24px;
}

.page-title {
  margin: 0;
  font-size: 22px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--z-ink);
}

.page-desc {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--z-ink-muted);
}

.org-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
  gap: 14px;
}

.org-card {
  display: flex;
  flex-direction: column;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;

  &:hover {
    border-color: var(--z-border-strong);
  }

  &.is-current {
    border-color: var(--z-brand);
    box-shadow: 0 0 0 1px var(--z-brand);
  }
}

.personal-space-card {
  border-color: var(--z-accent-border);
  background-color: var(--z-drawer-head-tint);
}

.personal-badge-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 4px;
  color: var(--z-brand);
  background-color: var(--z-accent-soft);
  border: 1px solid var(--z-accent-border);
  flex-shrink: 0;
}

.org-card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}

.org-card-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.org-card-logo {
  width: 24px;
  height: 24px;
  border-radius: 4px;
  object-fit: cover;
  border: 1px solid var(--z-border);
  flex-shrink: 0;
}

.org-card-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--z-ink);
}

.org-card-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
  color: var(--z-ink-muted);
  min-height: 78px;
}

.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.org-card-footer {
  margin-top: 16px;
}

.action-card {
  width: 100%;
  font: inherit;
  color: inherit;
  padding: 24px 18px;
  border-radius: var(--z-radius);
  border: 1px dashed var(--z-border-strong);
  background-color: transparent;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  text-align: center;
  min-height: 196px;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease, box-shadow 0.15s ease;

  &:hover {
    border-color: var(--z-brand);
    background-color: var(--z-accent-soft);
  }

  &:focus-visible {
    outline: none;
    border-color: var(--z-brand);
    background-color: var(--z-accent-soft);
    box-shadow: 0 0 0 3px var(--z-focus-ring);
  }
}

.action-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.action-desc {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.bottom-links {
  margin-top: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
}
</style>
