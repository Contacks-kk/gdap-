<script lang="ts" setup>
import type { FormInstance, FormRules } from "element-plus"
import { registerApi } from "@@/apis/auth"
import loginBgImg from "@@/assets/images/login-bg.jpg"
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
  return redirectPath.value.startsWith("/invite/") || redirectPath.value.startsWith("/personal/sign/")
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

    <main class="auth-stage" :style="{ backgroundImage: `url(${loginBgImg})` }">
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
    </main>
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
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 28px;
  border-bottom: 1px solid var(--z-border);
  background-color: var(--z-overlay-bg);
  backdrop-filter: blur(10px);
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

.auth-stage {
  position: relative;
  flex: 1;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 36px clamp(24px, 7vw, 112px);
  background-color: var(--z-bg);
  background-repeat: no-repeat;
  background-size: cover;
  background-position: left center;

  &::before {
    content: "";
    position: absolute;
    inset: 0;
    pointer-events: none;
    background: linear-gradient(90deg, rgba(248, 250, 252, 0) 46%, rgba(248, 250, 252, 0.56) 72%, rgba(248, 250, 252, 0.8) 100%);
  }

  @media (max-width: 900px) {
    justify-content: center;
    padding: 24px 16px;
    background-position: center center;

    &::before {
      background: rgba(248, 250, 252, 0.78);
    }
  }
}

.auth-card-panel {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 440px;
}

.auth-card {
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(14px);
  box-shadow: var(--el-box-shadow);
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

:global(html.dark) .auth-page {
  background-color: var(--z-bg);
}

:global(html.dark) .auth-topbar {
  border-bottom-color: var(--z-border);
  background-color: rgba(17, 24, 39, 0.86);
}

:global(html.dark) .auth-stage {
  background-color: var(--z-bg);

  &::before {
    background: linear-gradient(90deg, rgba(11, 17, 32, 0.24) 0%, rgba(11, 17, 32, 0.66) 56%, rgba(11, 17, 32, 0.9) 100%);
  }

  @media (max-width: 900px) {
    &::before {
      background: rgba(11, 17, 32, 0.78);
    }
  }
}

:global(html.dark) .auth-card {
  border-color: var(--z-border);
  background-color: rgba(17, 24, 39, 0.92);
  box-shadow: 0 18px 44px rgba(0, 0, 0, 0.45);
}
</style>
