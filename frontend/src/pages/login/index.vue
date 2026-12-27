<script lang="ts" setup>
import type { FormInstance, FormRules } from "element-plus"
import { registerApi } from "@@/apis/auth"
import ApiEndpointSetting from "@@/components/ApiEndpointSetting/index.vue"
import { Check, Key, Lock, Phone, User } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const activeTab = ref<"login" | "register">(route.path === "/register" ? "register" : "login")
const loginLoading = ref(false)
const registerLoading = ref(false)

const loginFormRef = ref<FormInstance>()
const registerFormRef = ref<FormInstance>()

const redirectPath = computed(() => {
  return typeof route.query.redirect === "string" ? route.query.redirect : ""
})

const isInviteRedirect = computed(() => {
  return redirectPath.value.startsWith("/invite/")
})

const loginForm = reactive({
  username: "",
  password: ""
})

const registerForm = reactive({
  username: "",
  realName: "",
  phone: "",
  email: "",
  password: "",
  confirmPassword: ""
})

const loginRules: FormRules = {
  username: [
    {
      required: true,
      message: "请输入登录账号",
      trigger: "blur"
    }
  ],
  password: [
    {
      required: true,
      message: "请输入登录密码",
      trigger: "blur"
    }
  ]
}

const registerRules: FormRules = {
  username: [
    {
      required: true,
      message: "请输入用户名",
      trigger: "blur"
    },
    {
      min: 3,
      max: 64,
      message: "用户名长度为 3-64 个字符",
      trigger: "blur"
    }
  ],
  realName: [
    {
      required: true,
      message: "请输入真实姓名",
      trigger: "blur"
    }
  ],
  password: [
    {
      required: true,
      message: "请设置登录密码",
      trigger: "blur"
    },
    {
      min: 6,
      max: 64,
      message: "密码长度须为 6-64 位",
      trigger: "blur"
    }
  ],
  confirmPassword: [
    {
      required: true,
      message: "请再次确认密码",
      trigger: "blur"
    },
    {
      validator: (_rule, value, callback) => {
        if (value !== registerForm.password) {
          callback(new Error("两次输入的密码不一致"))
          return
        }
        callback()
      },
      trigger: "blur"
    }
  ]
}

/** 切换登录/注册标签并保留 redirect 查询参数 */
function switchTab(nextTab: "login" | "register") {
  activeTab.value = nextTab
  const nextPath = nextTab === "register" ? "/register" : "/login"
  if (route.path !== nextPath) {
    router.replace({
      path: nextPath,
      query: redirectPath.value ? { redirect: redirectPath.value } : {}
    })
  }
}

/** 提交账号密码登录并按多组织决策流程跳转 */
async function handleLogin() {
  if (!loginFormRef.value) {
    return
  }

  const valid = await loginFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }

  loginLoading.value = true
  try {
    await userStore.login({
      username: loginForm.username.trim(),
      password: loginForm.password
    })

    // 若登录响应未附带完整用户信息，则主动拉取 /api/auth/me
    if (!userStore.isGotUserInfo) {
      await userStore.getInfo()
    }

    ElMessage.success("登录成功")

    // 按 resolvedOrgId / defaultOrgId / 组织数量 / 邀请回调地址决策目标路由
    const targetPath = await userStore.resolvePostLoginRoute(redirectPath.value || undefined)
    await router.replace(targetPath)
  } catch {
    // 错误已由 axios 拦截器统一提示
  } finally {
    loginLoading.value = false
  }
}

/** 注册通用全局平台账号（不绑定单一固定角色） */
async function handleRegister() {
  if (!registerFormRef.value) {
    return
  }

  const valid = await registerFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }

  registerLoading.value = true
  try {
    await registerApi({
      username: registerForm.username.trim(),
      password: registerForm.password,
      realName: registerForm.realName.trim(),
      phone: registerForm.phone.trim() || undefined,
      email: registerForm.email.trim() || undefined
    })

    ElMessage.success(isInviteRedirect.value ? "账号注册成功，请登录以继续接受组织邀请" : "账号注册成功，请使用新账号登录")

    // 自动切回登录页并保留 redirect 查询参数与刚注册的用户名
    loginForm.username = registerForm.username.trim()
    loginForm.password = ""
    switchTab("login")
  } catch {
    // 错误已由 axios 拦截器统一提示
  } finally {
    registerLoading.value = false
  }
}

watch(
  () => route.path,
  (val) => {
    activeTab.value = val === "/register" ? "register" : "login"
  }
)
</script>

<template>
  <div class="auth-page">
    <div class="auth-topbar">
      <div class="auth-brand-mini">
        <span class="dot" />
        <span>FISCO BCOS 多组织劳动合同电子签署与可信存证平台</span>
      </div>
      <ApiEndpointSetting />
    </div>

    <div class="auth-shell">
      <section class="auth-hero">
        <div class="hero-badge">
          多组织 SaaS 隔离 · RBAC 精细授权 · 链上存证
        </div>
        <h1 class="hero-title">
          多组织劳动合同签署与
          <br>
          链上可信存证平台
        </h1>
        <p class="hero-desc">
          一个全局账号即可自由创建组织、接受邀请加入多企业并保留离职历史签署档案，支持模板版本发布上链、电子印章、批量发起与追加式变更存证链。
        </p>

        <div class="feature-cards">
          <div class="feature-card">
            <div class="feature-card-title">
              多组织工作台无缝切换
            </div>
            <div class="feature-card-body">
              浏览器标签页独立绑定 X-Org-Id 组织上下文，支持设置默认登录组织与多标签并行操作。
            </div>
          </div>
          <div class="feature-card">
            <div class="feature-card-title">
              模板发布锚定与签署核验
            </div>
            <div class="feature-card-body">
              模板版本发布即上链锚定 templateHash，签署端同步比对定稿哈希与追加式存证链。
            </div>
          </div>
          <div class="feature-card">
            <div class="feature-card-title">
              历史档案只读隔离保留
            </div>
            <div class="feature-card-body">
              成员离职后自动回收组织内部访问权，仅保留本人已签合同与历史组织只读存档。
            </div>
          </div>
        </div>
      </section>

      <section class="auth-card-panel">
        <el-card shadow="never" class="auth-card">
          <el-alert
            v-if="isInviteRedirect"
            type="success"
            :closable="false"
            show-icon
            class="mb-3"
            title="检测到组织邀请链接，登录或注册后将自动返回继续接受邀请。"
          />

          <el-tabs v-model="activeTab" stretch @tab-change="(name) => switchTab(name as 'login' | 'register')">
            <el-tab-pane label="账号登录" name="login">
              <el-form
                ref="loginFormRef"
                :model="loginForm"
                :rules="loginRules"
                label-position="top"
                size="large"
                class="mt-2"
                @keyup.enter="handleLogin"
              >
                <el-form-item label="用户名" prop="username">
                  <el-input
                    v-model="loginForm.username"
                    placeholder="请输入平台全局用户名"
                    :prefix-icon="User"
                    clearable
                  />
                </el-form-item>
                <el-form-item label="登录密码" prop="password">
                  <el-input
                    v-model="loginForm.password"
                    type="password"
                    show-password
                    placeholder="请输入账号密码"
                    :prefix-icon="Lock"
                  />
                </el-form-item>
                <el-button
                  type="primary"
                  class="w-full mt-2"
                  :loading="loginLoading"
                  @click="handleLogin"
                >
                  登录进入平台
                </el-button>
              </el-form>
              <div class="auth-footnote">
                <span>还没有平台账号？</span>
                <el-button link type="primary" @click="switchTab('register')">
                  立即注册全局账号
                </el-button>
              </div>
            </el-tab-pane>

            <el-tab-pane label="注册全局账号" name="register">
              <el-alert
                type="info"
                :closable="false"
                show-icon
                class="mb-3"
                title="注册后您可直接使用个人验真工作台，也可创建新组织或通过邀请链接加入任意企业。"
              />
              <el-form
                ref="registerFormRef"
                :model="registerForm"
                :rules="registerRules"
                label-position="top"
                size="default"
              >
                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="登录用户名" prop="username">
                      <el-input
                        v-model="registerForm.username"
                        placeholder="3-64 位字母或数字"
                        :prefix-icon="User"
                      />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="真实姓名" prop="realName">
                      <el-input
                        v-model="registerForm.realName"
                        placeholder="请输入真实姓名"
                        :prefix-icon="Check"
                      />
                    </el-form-item>
                  </el-col>
                </el-row>

                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="联系电话（选填）" prop="phone">
                      <el-input
                        v-model="registerForm.phone"
                        placeholder="手机号"
                        :prefix-icon="Phone"
                      />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="联系邮箱（选填）" prop="email">
                      <el-input
                        v-model="registerForm.email"
                        placeholder="name@example.com"
                      />
                    </el-form-item>
                  </el-col>
                </el-row>

                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="设置密码" prop="password">
                      <el-input
                        v-model="registerForm.password"
                        type="password"
                        show-password
                        placeholder="至少 6 位"
                        :prefix-icon="Lock"
                      />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="确认密码" prop="confirmPassword">
                      <el-input
                        v-model="registerForm.confirmPassword"
                        type="password"
                        show-password
                        placeholder="再次输入密码"
                        :prefix-icon="Key"
                      />
                    </el-form-item>
                  </el-col>
                </el-row>

                <el-button
                  type="primary"
                  class="w-full mt-1"
                  :loading="registerLoading"
                  @click="handleRegister"
                >
                  完成注册
                </el-button>
              </el-form>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </section>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.auth-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background-color: var(--z-bg);
}

.auth-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 28px;
  border-bottom: 1px solid var(--z-border);
  background-color: var(--z-surface);
}

.auth-brand-mini {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--z-ink);

  .dot {
    width: 8px;
    height: 8px;
    border-radius: 2px;
    background-color: var(--z-brand);
  }
}

.auth-shell {
  flex: 1;
  width: 100%;
  max-width: 1060px;
  margin: 0 auto;
  padding: 40px 24px;
  display: grid;
  grid-template-columns: 1.08fr 0.92fr;
  gap: 48px;
  align-items: center;

  @media (max-width: 900px) {
    grid-template-columns: 1fr;
    gap: 24px;
    padding: 24px 16px;
  }
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 500;
  color: var(--z-accent-text);
  background-color: var(--z-accent-soft);
  border: 1px solid var(--z-accent-border);
  margin-bottom: 18px;
}

.hero-title {
  margin: 0 0 14px;
  font-size: 32px;
  line-height: 1.24;
  font-weight: 700;
  letter-spacing: -0.03em;
  color: var(--z-ink);
}

.hero-desc {
  margin: 0 0 28px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--z-ink-muted);
}

.feature-cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.feature-card {
  padding: 14px 16px;
  border-radius: var(--z-radius);
  background-color: var(--z-surface);
  border: 1px solid var(--z-border);
  border-left: 3px solid var(--z-border-strong);
  transition: border-color 0.15s ease;

  &:hover {
    border-left-color: var(--z-brand);
  }

  &-title {
    font-size: 13px;
    font-weight: 600;
    color: var(--z-ink);
    margin-bottom: 3px;
  }

  &-body {
    font-size: 12px;
    line-height: 1.6;
    color: var(--z-ink-muted);
  }
}

.auth-card {
  border-radius: 12px;
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  box-shadow: 0 4px 20px rgba(9, 9, 11, 0.04) !important;
}

.auth-footnote {
  margin-top: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  font-size: 13px;
  color: var(--z-ink-muted);
}
</style>
