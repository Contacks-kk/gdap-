<script lang="ts" setup>
import { useLayoutMode } from "@@/composables/useLayoutMode"
import { useTheme } from "@@/composables/useTheme"
import { removeLayoutsConfig } from "@@/utils/local-storage"
import { Refresh } from "@element-plus/icons-vue"
import { useSettingsStore } from "@/pinia/stores/settings"
import SelectLayoutMode from "./SelectLayoutMode.vue"

const { isLeft } = useLayoutMode()
const { themeList, activeThemeName, setTheme } = useTheme()

const settingsStore = useSettingsStore()

// 使用 storeToRefs 将提取的属性保持其响应性
const {
  showTagsView,
  showLogo,
  fixedHeader,
  showFooter,
  showNotify,
  showThemeSwitch,
  showScreenfull,
  showSearchMenu,
  cacheTagsView,
  showWatermark,
  showGreyMode,
  showColorWeakness
} = storeToRefs(settingsStore)

/** 定义 switch 设置项 */
const switchSettings = {
  "显示标签栏": showTagsView,
  "显示 Logo": showLogo,
  "固定 Header": fixedHeader,
  "显示页脚": showFooter,
  "显示消息通知": showNotify,
  "显示切换主题按钮": showThemeSwitch,
  "显示全屏按钮": showScreenfull,
  "显示搜索按钮": showSearchMenu,
  "是否缓存标签栏": cacheTagsView,
  "开启系统水印": showWatermark,
  "显示灰色模式": showGreyMode,
  "显示色弱模式": showColorWeakness
}

// 非左侧模式时，Header 都是 fixed 布局
watchEffect(() => {
  !isLeft.value && (fixedHeader.value = true)
})

/** 重置项目配置 */
function resetLayoutsConfig() {
  removeLayoutsConfig()
  location.reload()
}
</script>

<template>
  <div class="setting-container">
    <h4>布局配置</h4>
    <SelectLayoutMode />
    <el-divider />
    <h4>主题模式</h4>
    <div class="theme-mode-group" role="group" aria-label="主题模式切换">
      <button
        v-for="theme in themeList"
        :key="theme.name"
        type="button"
        class="theme-mode-btn"
        :class="{ 'is-active': activeThemeName === theme.name }"
        :aria-pressed="activeThemeName === theme.name"
        @click="(e: MouseEvent) => setTheme(e, theme.name)"
      >
        {{ theme.title }}
      </button>
    </div>
    <el-divider />
    <h4>功能配置</h4>
    <div v-for="(settingValue, settingName, index) in switchSettings" :key="index" class="setting-item">
      <span class="setting-name">{{ settingName }}</span>
      <el-switch v-model="settingValue.value" :disabled="!isLeft && settingName === '固定 Header'" />
    </div>
    <el-button type="danger" :icon="Refresh" @click="resetLayoutsConfig">
      重 置
    </el-button>
  </div>
</template>

<style lang="scss" scoped>
@import "@@/assets/styles/mixins.scss";

.setting-container {
  padding: 20px;
  .theme-mode-group {
    display: grid;
    grid-template-columns: repeat(2, 1fr);
    gap: 6px;
    padding: 4px;
    border-radius: var(--z-radius-sm);
    background-color: var(--z-muted);
    border: 1px solid var(--z-border);
  }
  .theme-mode-btn {
    height: 32px;
    border: 1px solid transparent;
    border-radius: 4px;
    background: transparent;
    color: var(--z-ink-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
    transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;

    &:hover {
      color: var(--z-ink);
    }

    &.is-active {
      background-color: var(--z-surface);
      border-color: var(--z-border);
      color: var(--z-accent-text);
      font-weight: 600;
    }
  }
  .setting-item {
    font-size: 14px;
    color: var(--el-text-color-regular);
    padding: 5px 0;
    display: flex;
    justify-content: space-between;
    align-items: center;
    .setting-name {
      @extend %ellipsis;
    }
  }
  .el-button {
    margin-top: 40px;
    width: 100%;
  }
}
</style>
