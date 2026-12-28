<script lang="ts" setup>
import type { InvitationPreview } from "@@/types/domain"
import { acceptInvitationApi, previewInvitationApi } from "@@/apis/invitations"
import { Check, Document, OfficeBuilding, WarningFilled } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const token = computed(() => String(route.params.token || ""))
const loading = ref(false)
const accepting = ref(false)
const loadError = ref("")
const preview = ref<InvitationPreview | null>(null)

const isLoggedIn = computed(() => Boolean(userStore.token))

const currentInvitePath = computed(() => `/invite/${encodeURIComponent(token.value)}`)

const hasTargetContract = computed(() => {
  return Boolean(preview.value?.hasContract || preview.value?.contractId || preview.value?.contractTitle)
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

const displayRoleNames = computed(() => {
  if (!preview.value) {
    return ["普通员工"]
  }
  if (preview.value.presetRoleName) {
    return [preview.value.presetRoleName]
  }
  if (preview.value.roleNames && preview.value.roleNames.length > 0) {
    return preview.value.roleNames
  }
  if (preview.value.roleCodes && preview.value.roleCodes.length > 0) {
    return preview.value.roleCodes.map(code => ROLE_CODE_LABELS[code] || code)
  }
  return ["普通员工"]
})

/** 将后端邀请失效原因码映射为用户可读说明 */
function formatInvalidReason(reason?: string | null, fallback?: string | null) {
  if (fallback) {
    return fallback
  }
  const reasonMap: Record<string, string> = {
    NOT_FOUND: "未找到对应的邀请记录，请确认链接是否完整。",
    ORG_DISABLED: "目标组织已被停用，当前无法接受邀请。",
    REVOKED: "该邀请已被组织管理员撤销，请联系对方重新生成。",
    EXHAUSTED: "该邀请已达到最大使用次数上限，请联系对方重新生成。",
    EXPIRED: "该邀请已超过有效期，请联系对方重新发送。",
    CONTRACT_UNAVAILABLE: "邀请关联的劳动合同已不存在或不可用，请联系组织 HR。",
    INVALID: "该邀请当前不可用，请联系组织管理员。"
  }
  if (reason && reasonMap[reason]) {
    return reasonMap[reason]
  }
  return "邀请可能已过期、已撤销或达到最大使用次数，请联系企业 HR 重新获取。"
}

/** 调用公开接口预览邀请详情与待认领合同 */
async function loadPreview() {
  if (!token.value) {
    loadError.value = "邀请令牌缺失"
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await previewInvitationApi(token.value)
    preview.value = res.data || null
    if (!preview.value) {
      loadError.value = "未查询到有效邀请信息"
    }
  } catch (error) {
    preview.value = null
    loadError.value = error instanceof Error ? error.message : "邀请链接无效或已过期"
  } finally {
    loading.value = false
  }
}

/** 携带 redirect 前往登录页 */
function goLogin() {
  router.push({
    path: "/login",
    query: {
      redirect: currentInvitePath.value
    }
  })
}

/** 携带 redirect 前往注册页 */
function goRegister() {
  router.push({
    path: "/register",
    query: {
      redirect: currentInvitePath.value
    }
  })
}

/** 接受邀请、加入组织并跳转至待签合同页或组织首页 */
async function handleAcceptInvite() {
  if (!preview.value || !preview.value.valid) {
    return
  }

  accepting.value = true
  try {
    const res = await acceptInvitationApi(token.value)
    const result = res.data
    if (!result) {
      throw new Error("接受邀请响应为空")
    }

    // 审批模式下成员尚非 ACTIVE，不直接切换进该组织上下文
    if (result.memberStatus === "PENDING_APPROVAL") {
      ElMessage.info(`已提交加入「${preview.value.orgName || "目标组织"}」的申请，请等待组织管理员审批`)
      await router.replace(result.redirectPath || "/select-org")
      return
    }

    ElMessage.success(`已成功加入「${preview.value.orgName || "目标组织"}」`)

    // 刷新组织列表并自动切换至新加入组织上下文
    await userStore.fetchMyOrgs().catch(() => undefined)

    const targetPath = result.contractId
      ? (result.redirectPath || `/employee/sign/${result.contractId}`)
      : undefined

    await userStore.switchOrg(result.orgId, {
      targetPath,
      replace: true
    })
  } catch {
    // 拦截器已统一提示错误
  } finally {
    accepting.value = false
  }
}

onMounted(() => {
  loadPreview()
})
</script>

<template>
  <div class="invite-page">
    <div class="invite-shell">
      <el-card v-loading="loading" shadow="never" class="invite-card">
        <div class="brand-row">
          <el-icon color="var(--z-brand)" :size="22">
            <OfficeBuilding />
          </el-icon>
          <span>组织加入与合同认领邀请</span>
        </div>

        <el-alert
          v-if="loadError"
          type="error"
          show-icon
          :closable="false"
          class="mt-4"
          :title="loadError"
        />

        <template v-else-if="preview">
          <div v-if="!preview.valid" class="invalid-box">
            <el-icon :size="40" color="var(--z-warn-dot)">
              <WarningFilled />
            </el-icon>
            <h3>该邀请已失效</h3>
            <p>{{ formatInvalidReason(preview.invalidReason, preview.message) }}</p>
            <el-button type="primary" @click="router.replace(isLoggedIn ? '/select-org' : '/login')">
              返回平台
            </el-button>
          </div>

          <template v-else>
            <div class="invite-hero">
              <div class="invite-org">
                {{ preview.orgName || "受邀组织" }}
              </div>
              <div class="invite-sub">
                {{ hasTargetContract ? "邀请您加入组织并认领签署劳动合同" : "邀请您加入组织成为成员" }}
                <span v-if="preview.deptName"> · 部门：{{ preview.deptName }}</span>
              </div>
            </div>

            <el-descriptions :column="1" border class="mt-4">
              <el-descriptions-item label="目标组织">
                {{ preview.orgName || "-" }}
              </el-descriptions-item>
              <el-descriptions-item label="邀请类型">
                {{ hasTargetContract ? "入会并认领签署" : "加入组织" }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.deptName" label="分配部门">
                {{ preview.deptName }}
              </el-descriptions-item>
              <el-descriptions-item label="授予角色">
                <div class="tag-list">
                  <el-tag
                    v-for="rName in displayRoleNames"
                    :key="rName"
                    size="small"
                  >
                    {{ rName }}
                  </el-tag>
                </div>
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.bindPhoneMasked" label="限定手机号">
                {{ preview.bindPhoneMasked }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.requireApproval" label="加入方式">
                需要组织管理员审批通过后生效
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.expireAt" label="有效期至">
                {{ preview.expireAt }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.remainingUses !== undefined && preview.remainingUses !== null" label="剩余可用次数">
                {{ preview.remainingUses }}
              </el-descriptions-item>
            </el-descriptions>

            <div v-if="hasTargetContract" class="contract-claim-box">
              <div class="claim-head">
                <el-icon color="var(--z-link)">
                  <Document />
                </el-icon>
                <span>关联待认领劳动合同</span>
              </div>
              <div class="claim-title">
                {{ preview.contractTitleMasked || preview.contractTitle || "待认领劳动合同" }}
              </div>
              <div v-if="preview.contractNo" class="claim-no">
                编号：{{ preview.contractNo }}
              </div>
              <div class="claim-tip">
                出于隐私保护已对合同标题脱敏；接受邀请并加入组织后，将自动跳转至该合同的完整在线预览与手写签署页面。
              </div>
            </div>

            <div v-if="!isLoggedIn" class="auth-actions">
              <el-alert
                type="info"
                show-icon
                :closable="false"
                class="mb-3"
                title="请先登录或注册平台全局账号，完成后将自动回到当前页面。"
              />
              <div class="btn-row">
                <el-button type="primary" size="large" class="flex-1" @click="goLogin">
                  登录并接受邀请
                </el-button>
                <el-button size="large" class="flex-1" @click="goRegister">
                  注册新账号并加入
                </el-button>
              </div>
            </div>

            <div v-else class="auth-actions">
              <div class="current-user-tip">
                当前已登录：<strong>{{ userStore.realName || userStore.username }}</strong>（{{ userStore.username }}）
              </div>
              <el-button
                type="primary"
                size="large"
                class="w-full"
                :icon="Check"
                :loading="accepting"
                @click="handleAcceptInvite"
              >
                {{ hasTargetContract ? "接受邀请并前往签署合同" : "接受邀请并加入组织" }}
              </el-button>
              <div class="switch-link">
                <el-button link type="info" @click="router.replace('/select-org')">
                  暂不加入，返回组织选择页
                </el-button>
              </div>
            </div>
          </template>
        </template>
      </el-card>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.invite-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 16px;
  background-color: var(--z-bg);
}

.invite-shell {
  width: 100%;
  max-width: 520px;
}

.invite-card {
  border-radius: 12px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  box-shadow: var(--z-card-shadow);
}

.brand-row {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink-secondary);
}

.invite-hero {
  margin-top: 18px;
  text-align: center;
}

.invite-org {
  font-size: 22px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--z-ink);
}

.invite-sub {
  margin-top: 6px;
  font-size: 13px;
  color: var(--z-ink-muted);
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.contract-claim-box {
  margin-top: 18px;
  padding: 14px 16px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
}

.claim-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--z-ink);
}

.claim-title {
  margin-top: 6px;
  font-size: 14px;
  font-weight: 600;
  color: var(--z-ink);
}

.claim-no {
  margin-top: 2px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.claim-tip {
  margin-top: 6px;
  font-size: 12px;
  color: var(--z-ink-muted);
}

.auth-actions {
  margin-top: 22px;
}

.btn-row {
  display: flex;
  gap: 10px;
}

.current-user-tip {
  margin-bottom: 12px;
  font-size: 13px;
  color: var(--z-ink-secondary);
  text-align: center;
}

.switch-link {
  margin-top: 10px;
  text-align: center;
}

.invalid-box {
  margin-top: 20px;
  padding: 20px 12px;
  text-align: center;
  color: var(--z-ink-secondary);

  h3 {
    margin: 12px 0 8px;
    font-size: 18px;
    color: var(--z-ink);
  }

  p {
    margin: 0 0 18px;
    font-size: 13px;
    line-height: 1.6;
  }
}
</style>
