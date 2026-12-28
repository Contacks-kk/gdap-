<script lang="ts" setup>
import { getApiBaseUrl, resetApiBaseUrl, setApiBaseUrl } from "@@/utils/local-storage"
import { Connection } from "@element-plus/icons-vue"

const visible = ref(false)
const currentBaseUrl = ref(getApiBaseUrl())
const inputUrl = ref(currentBaseUrl.value)

/** 打开接口地址配置弹窗并回填当前生效值 */
function openDialog() {
  currentBaseUrl.value = getApiBaseUrl()
  inputUrl.value = currentBaseUrl.value
  visible.value = true
}

/** 保存自定义后端 API Base URL */
function handleSave() {
  const nextVal = inputUrl.value.trim()
  if (nextVal.length === 0) {
    ElMessage.warning("请输入有效的 API Base URL，例如 /api 或 http://localhost:8080/api")
    return
  }

  // 持久化接口地址并更新当前展示
  setApiBaseUrl(nextVal)
  currentBaseUrl.value = getApiBaseUrl()
  visible.value = false
  ElMessage.success(`API Base URL 已切换为 ${currentBaseUrl.value}`)
}

/** 恢复默认的 Vite 代理接口前缀 */
function handleReset() {
  resetApiBaseUrl()
  currentBaseUrl.value = getApiBaseUrl()
  inputUrl.value = currentBaseUrl.value
  ElMessage.success(`已恢复默认地址：${currentBaseUrl.value}`)
}
</script>

<template>
  <div class="api-endpoint-trigger">
    <el-tooltip :content="`当前接口地址：${currentBaseUrl}（点击切换）`" placement="bottom">
      <el-button text size="small" aria-label="配置后端接口地址" @click="openDialog">
        <el-icon class="mr-1">
          <Connection />
        </el-icon>
        <span class="endpoint-text">{{ currentBaseUrl }}</span>
      </el-button>
    </el-tooltip>

    <el-dialog v-model="visible" title="后端 API Base URL 配置" width="480px" append-to-body>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb-4"
        title="开发环境默认使用 /api，通过 Vite Proxy 自动转发到 http://localhost:8080/api。"
      />
      <el-form label-position="top">
        <el-form-item label="API Base URL">
          <el-input
            v-model="inputUrl"
            placeholder="例如 /api 或 http://localhost:8080/api"
            clearable
          />
        </el-form-item>
      </el-form>
      <div class="preset-row">
        <span class="preset-label">快捷预设：</span>
        <el-button size="small" plain @click="inputUrl = '/api'">
          Vite 代理 (/api)
        </el-button>
        <el-button size="small" plain @click="inputUrl = 'http://localhost:8080/api'">
          本机直连 (localhost:8080/api)
        </el-button>
      </div>
      <template #footer>
        <el-button @click="handleReset">
          恢复默认
        </el-button>
        <el-button @click="visible = false">
          取消
        </el-button>
        <el-button type="primary" @click="handleSave">
          应用配置
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.api-endpoint-trigger {
  display: inline-flex;
  align-items: center;
}

.endpoint-text {
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}

.preset-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.preset-label {
  font-size: 12px;
  color: var(--z-ink-muted);
}
</style>
