<script lang="ts" setup>
import type { PersonalInvitePreview } from "@@/apis/personal"
import {
  claimPersonalInviteApi,
  formatPersonalContractType,
  previewPersonalInviteApi
} from "@@/apis/personal"
import { Check, Document, EditPen, WarningFilled } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const token = computed(() => String(route.params.token || ""))
const loading = ref(false)
const claiming = ref(false)
const loadError = ref("")
const preview = ref<PersonalInvitePreview | null>(null)

const isLoggedIn = computed(() => Boolean(userStore.token))
const currentSignPath = computed(() => `/personal/sign/${encodeURIComponent(token.value)}`)

/** 将个人签约邀请失效原因码映射为用户可读说明 */
function formatInvalidReason(reason?: string | null, fallback?: string | null) {
  if (fallback) {
    return fallback
  }
  const reasonMap: Record<string, string> = {
    NOT_FOUND: "未找到对应的个人签约邀请，请确认链接是否完整。",
    EXPIRED: "该签约邀请已超过有效期，请联系甲方重新生成二维码。",
    REVOKED: "该签约邀请已作废或已被新链接替换，请联系甲方重新获取。",
    CLAIMED: "该协议已被其他账号认领绑定，无法重复认领。",
    CANCELLED: "甲方已取消该份未定稿合同，当前无法签署。",
    CONTRACT_UNAVAILABLE: "关联的个人协议已不存在或不可用。",
    PHONE_MISMATCH: "当前登录账号手机号与甲方指定的签署手机号不匹配。",
    INVALID: "该签约邀请当前不可用，请联系甲方核实。"
  }
  if (reason && reasonMap[reason]) {
    return reasonMap[reason]
  }
  return "签约链接可能已过期、已作废或已被认领，请联系发起方重新发送。"
}

/** 调用公开接口预览个人签约脱敏信息 */
async function loadPreview() {
  if (!token.value) {
    loadError.value = "签约邀请令牌缺失"
    return
  }

  loading.value = true
  loadError.value = ""
  try {
    const res = await previewPersonalInviteApi(token.value)
    preview.value = res.data || null
    if (!preview.value) {
      loadError.value = "未查询到有效的个人签约邀请信息"
    }
  } catch (error) {
    preview.value = null
    loadError.value = error instanceof Error ? error.message : "签约邀请链接无效或已过期"
  } finally {
    loading.value = false
  }
}

/** 携带 redirect 参数前往登录页 */
function goLogin() {
  router.push({
    path: "/login",
    query: {
      redirect: currentSignPath.value
    }
  })
}

/** 携带 redirect 参数前往注册页 */
function goRegister() {
  router.push({
    path: "/register",
    query: {
      redirect: currentSignPath.value
    }
  })
}

/** 登录用户认领该份个人协议并跳转到合同详情签署页 */
async function handleClaimInvite() {
  if (!preview.value || !preview.value.valid) {
    return
  }

  claiming.value = true
  try {
    const res = await claimPersonalInviteApi(token.value)
    const result = res.data
    if (!result || !result.contractId) {
      throw new Error("认领响应未返回目标合同 ID")
    }

    ElMessage.success("协议认领成功，正在前往签署工作台")

    // 跳转到个人合同详情页执行核对与手写签名
    await router.replace(result.redirectPath || `/personal/contracts/${result.contractId}`)
  } catch {
    // 拦截器已统一提示错误
  } finally {
    claiming.value = false
  }
}

onMounted(() => {
  loadPreview()
})
</script>

<template>
  <div class="personal-invite-page">
    <div class="personal-invite-shell">
      <el-card v-loading="loading" shadow="never" class="personal-invite-card">
        <div class="brand-row">
          <el-icon color="var(--z-brand)" :size="20">
            <EditPen />
          </el-icon>
          <span>个人直签邀请 · 区块链存证</span>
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
            <h3>该签约邀请已失效</h3>
            <p>{{ formatInvalidReason(preview.invalidReason, preview.message) }}</p>
            <el-button type="primary" @click="router.replace(isLoggedIn ? '/personal/contracts' : '/login')">
              返回平台
            </el-button>
          </div>

          <template v-else>
            <div class="invite-hero">
              <div class="invite-type-pill">
                {{ formatPersonalContractType(preview.contractType) }}
              </div>
              <div class="invite-title">
                {{ preview.contractTitleMasked || preview.contractTitle || "个人电子协议" }}
              </div>
              <div class="invite-sub">
                {{ preview.initiatorNameMasked || "发起方（甲方）" }} 邀请您认领并手写签署，定稿后永久上链存证
              </div>
            </div>

            <el-descriptions :column="1" border class="mt-4">
              <el-descriptions-item label="协议类型">
                {{ formatPersonalContractType(preview.contractType) }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.contractNo" label="协议编号">
                <span class="mono-text">{{ preview.contractNo }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="发起方（甲方）">
                {{ preview.initiatorNameMasked || "-" }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.expectedNameHint" label="签署对象提示">
                {{ preview.expectedNameHint }}
              </el-descriptions-item>
              <el-descriptions-item v-if="preview.bindPhoneMasked" label="限定手机号">
                <span class="mono-text">{{ preview.bindPhoneMasked }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="链接有效期至">
                {{ preview.expireAt || "未限制" }}
              </el-descriptions-item>
            </el-descriptions>

            <div class="privacy-box">
              <div class="privacy-head">
                <el-icon color="var(--z-link)">
                  <Document />
                </el-icon>
                <span>隐私与防冒签说明</span>
              </div>
              <p class="privacy-tip">
                出于隐私保护，未登录预览仅展示脱敏后的标题与发起方信息。认领绑定后，仅甲乙双方可查看完整协议正文、下载定稿 PDF 并核验链上哈希。
              </p>
            </div>

            <div v-if="!isLoggedIn" class="auth-actions">
              <el-alert
                type="info"
                show-icon
                :closable="false"
                class="mb-3"
                title="请先登录或注册平台账号，完成后将自动返回当前页面认领签署。"
              />
              <div class="btn-row">
                <el-button type="primary" size="large" class="flex-1" @click="goLogin">
                  登录并认领签署
                </el-button>
                <el-button size="large" class="flex-1" @click="goRegister">
                  注册新账号并签署
                </el-button>
              </div>
            </div>

            <div v-else class="auth-actions">
              <div class="current-user-tip">
                当前登录：<strong>{{ userStore.realName || userStore.username }}</strong>（{{ userStore.username }}）
              </div>
              <el-button
                type="primary"
                size="large"
                class="w-full"
                :icon="Check"
                :loading="claiming"
                @click="handleClaimInvite"
              >
                认领并前往签署
              </el-button>
              <div class="switch-link">
                <el-button link type="info" @click="router.replace('/personal/contracts')">
                  暂不认领，进入我的个人签约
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
.personal-invite-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 16px;
  background-color: var(--z-bg);
}

.personal-invite-shell {
  width: 100%;
  max-width: 520px;
}

.personal-invite-card {
  border-radius: 10px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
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

.invite-type-pill {
  display: inline-block;
  padding: 2px 10px;
  margin-bottom: 10px;
  border-radius: 999px;
  background-color: var(--z-accent-soft);
  border: 1px solid var(--z-accent-border);
  color: var(--z-accent-text);
  font-size: 12px;
  font-weight: 600;
}

.invite-title {
  font-size: 21px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--z-ink);
  word-break: break-word;
}

.invite-sub {
  margin-top: 6px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--z-ink-muted);
}

.privacy-box {
  margin-top: 16px;
  padding: 12px 14px;
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-muted);
}

.privacy-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--z-ink);
}

.privacy-tip {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--z-ink-secondary);
}

.auth-actions {
  margin-top: 20px;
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
  margin-top: 18px;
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
