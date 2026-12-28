<script lang="ts" setup>
import type { CreateOrganizationPayload } from "@@/apis/org"
import type { OrgSummaryItem } from "@@/types/domain"
import { createOrganizationApi } from "@@/apis/org"
import { resolvePublicAssetUrl } from "@@/utils/asset-url"
import {
  ArrowDown,
  Check,
  Clock,
  Key,
  OfficeBuilding,
  Plus,
  Star,
  StarFilled,
  User
} from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const switchingPersonal = ref(false)
const switchingOrgId = ref<number | null>(null)
const pinningKey = ref<"PERSONAL" | number | null>(null)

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

const isInPersonalMode = computed(() => {
  return !userStore.hasActiveOrg
})

const isPersonalDefault = computed(() => {
  return userStore.defaultWorkspaceType === "PERSONAL"
})

const ROLE_LABEL_MAP: Record<string, string> = {
  ORG_OWNER: "组织所有者",
  ORG_ADMIN: "组织管理员",
  HR_MANAGER: "HR 主管",
  HR_OPERATOR: "HR 经办",
  LEGAL_REVIEWER: "法务审核",
  ADMIN_HR: "企业 HR 管理员",
  EMPLOYEE: "组织员工",
  VERIFIER: "外部验真用户"
}

const displayOrgName = computed(() => {
  if (userStore.hasActiveOrg) {
    return userStore.currentOrgName || userStore.currentOrgSummary?.orgName || "当前组织"
  }
  return "个人空间"
})

/** 将组织成员角色代码映射为中文展示名称，避免暴露内部枚举 */
function formatOrgRoleLabel(org: OrgSummaryItem): string {
  if (org.roleNames && org.roleNames.length > 0) {
    return org.roleNames.join(" / ")
  }
  if (org.roleCodes && org.roleCodes.length > 0) {
    return org.roleCodes.map(code => ROLE_LABEL_MAP[code] || code).join(" / ")
  }
  return "组织成员"
}

const displayRoleLabel = computed(() => {
  if (!userStore.hasActiveOrg) {
    return "个人签约"
  }
  return userStore.primaryRoleName || "成员"
})

/** 判断指定组织是否为当前默认登录工作空间 */
function isOrgDefault(org: OrgSummaryItem): boolean {
  return userStore.defaultWorkspaceType !== "PERSONAL" && userStore.defaultOrgId === org.orgId
}

/** 切换至个人签约工作空间 */
async function handleSelectPersonal() {
  if (isInPersonalMode.value && route.path.startsWith("/personal/contracts")) {
    return
  }

  switchingPersonal.value = true
  try {
    await userStore.enterPersonalWorkspace({
      targetPath: "/personal/contracts"
    })
    ElMessage.success("已切换至「个人空间（个人签约）」")
  } catch {
    // 错误已由拦截器提示
  } finally {
    switchingPersonal.value = false
  }
}

/** 设置或取消默认登录个人空间 */
async function handleToggleDefaultPersonal() {
  const nextType = isPersonalDefault.value ? "ORG" : "PERSONAL"
  const nextOrgId = nextType === "ORG" ? (userStore.defaultOrgId ?? null) : undefined
  pinningKey.value = "PERSONAL"
  try {
    await userStore.setDefaultWorkspace(nextType, nextOrgId)
    ElMessage.success(nextType === "PERSONAL" ? "已将「个人空间」设为默认登录空间" : "已取消默认登录个人空间")
  } catch {
    // 错误已由拦截器提示
  } finally {
    pinningKey.value = null
  }
}

/** 切换至选中的工作组织 */
async function handleSelectOrg(org: OrgSummaryItem) {
  if (org.orgId === userStore.currentOrgId) {
    return
  }

  switchingOrgId.value = org.orgId
  try {
    await userStore.switchOrg(org.orgId)
    ElMessage.success(`已切换至「${org.orgName}」`)
  } catch {
    // 错误已由拦截器提示
  } finally {
    switchingOrgId.value = null
  }
}

/** 设置或取消默认登录组织 */
async function handleToggleDefaultOrg(org: OrgSummaryItem) {
  const nextDefault = isOrgDefault(org) ? null : org.orgId
  pinningKey.value = org.orgId
  try {
    await userStore.setDefaultWorkspace("ORG", nextDefault)
    ElMessage.success(nextDefault ? `已将「${org.orgName}」设为默认登录组织` : "已取消默认登录组织")
  } catch {
    // 错误已由拦截器提示
  } finally {
    pinningKey.value = null
  }
}

/** 跳转历史组织存档页面 */
function goHistoricalOrgs() {
  router.push("/personal/history")
}

/** 打开创建新组织弹窗 */
function openCreateDialog() {
  createForm.orgName = ""
  createForm.unifiedSocialCreditCode = ""
  createForm.legalRepresentative = ""
  createForm.contactPhone = ""
  createForm.contactEmail = ""
  createForm.address = ""
  createDialogVisible.value = true
}

/** 提交创建新组织并自动切换进入 */
async function submitCreateOrg() {
  if (!createForm.orgName?.trim() || !createForm.unifiedSocialCreditCode.trim() || !createForm.legalRepresentative.trim()) {
    ElMessage.warning("请填写组织名称、统一社会信用代码与法定代表人")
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

    ElMessage.success("新组织已创建")
    createDialogVisible.value = false

    // 刷新组织列表并自动切入新建组织
    await userStore.fetchMyOrgs()
    const newOrgId = res.data?.orgId || res.data?.id
    if (newOrgId) {
      await userStore.switchOrg(newOrgId)
    }
  } catch {
    // 拦截器已统一提示
  } finally {
    createSubmitting.value = false
  }
}

/** 从输入的邀请码或完整链接中解析出 token 并跳转 */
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
</script>

<template>
  <div class="org-switcher-wrap">
    <el-dropdown trigger="click" placement="bottom-start" popper-class="org-switcher-popper">
      <button type="button" class="org-trigger" aria-label="切换工作空间">
        <img
          v-if="userStore.hasActiveOrg && userStore.currentOrgLogoUrl"
          :src="userStore.currentOrgLogoUrl"
          alt="Logo"
          class="org-logo-mini"
        >
        <el-icon v-else-if="isInPersonalMode" class="org-icon">
          <User />
        </el-icon>
        <el-icon v-else class="org-icon">
          <OfficeBuilding />
        </el-icon>
        <span class="org-name">{{ displayOrgName }}</span>
        <el-tag size="small" :type="userStore.hasActiveOrg ? 'primary' : 'warning'" effect="plain">
          {{ displayRoleLabel }}
        </el-tag>
        <el-icon class="arrow-icon">
          <ArrowDown />
        </el-icon>
      </button>

      <template #dropdown>
        <div class="switcher-panel">
          <div class="switcher-header">
            <span>切换工作空间</span>
            <span class="count-tip">{{ userStore.activeOrgs.length }} 个活跃组织</span>
          </div>

          <div class="personal-row-wrap">
            <div
              class="org-item personal-item"
              :class="{ 'is-active': isInPersonalMode }"
            >
              <button
                type="button"
                class="org-item-main"
                @click="handleSelectPersonal"
              >
                <div class="org-item-title">
                  <el-icon class="personal-icon" :size="15">
                    <User />
                  </el-icon>
                  <span class="text-ellipsis">个人空间（个人签约）</span>
                </div>
                <div class="org-item-sub">
                  <span>独立于组织 · 点对点签约</span>
                  <span v-if="isPersonalDefault" class="default-hint">默认</span>
                </div>
              </button>

              <div class="org-item-actions">
                <el-tooltip
                  :content="isPersonalDefault ? '取消默认登录个人空间' : '设为默认登录个人空间'"
                  placement="top"
                >
                  <el-button
                    link
                    size="small"
                    :loading="pinningKey === 'PERSONAL'"
                    :aria-label="isPersonalDefault ? '取消默认登录个人空间' : '设为默认登录个人空间'"
                    @click.stop="handleToggleDefaultPersonal"
                  >
                    <el-icon :color="isPersonalDefault ? 'var(--z-warn-dot)' : 'var(--z-ink-muted)'">
                      <StarFilled v-if="isPersonalDefault" />
                      <Star v-else />
                    </el-icon>
                  </el-button>
                </el-tooltip>
                <el-icon v-if="isInPersonalMode" color="var(--z-brand)" :size="14">
                  <Check />
                </el-icon>
                <el-icon v-else-if="switchingPersonal" class="is-loading" :size="14" />
              </div>
            </div>
          </div>

          <div class="switcher-divider" />

          <div v-if="userStore.activeOrgs.length === 0" class="empty-orgs">
            当前暂无活跃组织，可创建新组织或通过邀请码加入
          </div>

          <div v-else class="org-list">
            <div
              v-for="org in userStore.activeOrgs"
              :key="org.orgId"
              class="org-item"
              :class="{ 'is-active': org.orgId === userStore.currentOrgId }"
            >
              <button
                type="button"
                class="org-item-main"
                @click="handleSelectOrg(org)"
              >
                <div class="org-item-title">
                  <img
                    v-if="org.logoUrl"
                    :src="resolvePublicAssetUrl(org.logoUrl)"
                    alt=""
                    class="org-logo-item"
                  >
                  <span class="text-ellipsis">{{ org.orgName }}</span>
                  <el-badge
                    v-if="org.pendingSignCount && org.pendingSignCount > 0"
                    :value="org.pendingSignCount"
                    type="danger"
                    class="pending-badge"
                  />
                </div>
                <div class="org-item-sub">
                  <span>{{ formatOrgRoleLabel(org) }}</span>
                  <span v-if="isOrgDefault(org)" class="default-hint">默认</span>
                </div>
              </button>

              <div class="org-item-actions">
                <el-tooltip
                  :content="isOrgDefault(org) ? '取消默认登录组织' : '设为默认登录组织'"
                  placement="top"
                >
                  <el-button
                    link
                    size="small"
                    :loading="pinningKey === org.orgId"
                    :aria-label="isOrgDefault(org) ? `取消将${org.orgName}设为默认登录组织` : `将${org.orgName}设为默认登录组织`"
                    @click.stop="handleToggleDefaultOrg(org)"
                  >
                    <el-icon :color="isOrgDefault(org) ? 'var(--z-warn-dot)' : 'var(--z-ink-muted)'">
                      <StarFilled v-if="isOrgDefault(org)" />
                      <Star v-else />
                    </el-icon>
                  </el-button>
                </el-tooltip>
                <el-icon v-if="org.orgId === userStore.currentOrgId" color="var(--z-brand)" :size="14">
                  <Check />
                </el-icon>
                <el-icon v-else-if="switchingOrgId === org.orgId" class="is-loading" :size="14" />
              </div>
            </div>
          </div>

          <div class="switcher-footer">
            <button type="button" class="footer-btn" @click="goHistoricalOrgs">
              <el-icon><Clock /></el-icon>
              <span>历史组织存档</span>
            </button>
            <button type="button" class="footer-btn" @click="openCreateDialog">
              <el-icon><Plus /></el-icon>
              <span>创建新组织</span>
            </button>
            <button type="button" class="footer-btn" @click="joinDialogVisible = true">
              <el-icon><Key /></el-icon>
              <span>输入邀请码加入</span>
            </button>
          </div>
        </div>
      </template>
    </el-dropdown>

    <el-dialog v-model="createDialogVisible" title="创建新组织" width="520px" append-to-body>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="dialog-alert"
        title="创建完成后，您的账号将自动成为该组织的「组织所有者」。"
      />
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
        <el-form-item label="办公地址">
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

    <el-dialog v-model="joinDialogVisible" title="输入邀请码加入组织" width="440px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="邀请码或邀请链接" required>
          <el-input
            v-model="inviteInput"
            placeholder="粘贴邀请码或完整邀请链接"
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
          预览邀请
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.org-switcher-wrap {
  display: inline-flex;
  align-items: center;
}

.org-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 280px;
  height: 34px;
  padding: 0 10px;
  border-radius: 6px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  color: var(--z-ink);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;

  &:hover {
    border-color: var(--z-accent-border);
    background-color: var(--z-accent-soft);
  }

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: 2px;
  }
}

.org-icon {
  color: var(--z-brand);
  flex-shrink: 0;
}

.org-logo-mini {
  width: 18px;
  height: 18px;
  border-radius: 4px;
  object-fit: cover;
  border: 1px solid var(--z-border);
  flex-shrink: 0;
}

.org-logo-item {
  width: 18px;
  height: 18px;
  border-radius: 4px;
  object-fit: cover;
  border: 1px solid var(--z-border);
  flex-shrink: 0;
}

.org-name {
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.arrow-icon {
  color: var(--z-ink-muted);
  flex-shrink: 0;
}

.switcher-panel {
  width: 310px;
  max-width: calc(100vw - 24px);
  padding: 8px 0;
}

.switcher-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 14px 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--z-ink-muted);
  border-bottom: 1px solid var(--z-border);
}

.count-tip {
  font-weight: 400;
}

.empty-orgs {
  padding: 18px 14px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--z-ink-muted);
  text-align: center;
}

.personal-row-wrap {
  padding: 6px 6px 4px;
}

.personal-icon {
  color: var(--z-brand);
  flex-shrink: 0;
}

.switcher-divider {
  height: 1px;
  margin: 2px 12px 4px;
  background-color: var(--z-border);
}

.org-list {
  max-height: 260px;
  overflow-y: auto;
  padding: 4px 6px;
}

.org-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  border-radius: var(--z-radius-sm);
  transition: background-color 0.15s;

  &:hover {
    background-color: var(--z-muted);
  }

  &.is-active {
    background-color: var(--z-accent-soft);
  }
}

.org-item-main {
  flex: 1;
  min-width: 0;
  padding: 0;
  border: none;
  background: transparent;
  font: inherit;
  color: inherit;
  text-align: left;
  cursor: pointer;
  border-radius: 4px;

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: 2px;
  }
}

.org-item-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);
}

.text-ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pending-badge {
  line-height: 1;
  :deep(.el-badge__content) {
    position: static;
    transform: none;
  }
}

.org-item-sub {
  margin-top: 2px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--z-ink-muted);
}

.default-hint {
  color: var(--z-warn-fg);
  font-weight: 600;
}

.org-item-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.switcher-footer {
  border-top: 1px solid var(--z-border);
  margin-top: 4px;
  padding: 6px 6px 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.footer-btn {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border: none;
  border-radius: var(--z-radius-sm);
  background: transparent;
  color: var(--z-ink-secondary);
  font-size: 13px;
  cursor: pointer;
  text-align: left;

  &:hover {
    background-color: var(--z-accent-soft);
    color: var(--z-accent-text);
  }

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: -2px;
  }
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
