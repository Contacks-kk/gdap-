<script lang="ts" setup>
import { useLayoutMode } from "@@/composables/useLayoutMode"
import { Lock } from "@element-plus/icons-vue"
import { useUserStore } from "@/pinia/stores/user"

interface Props {
  collapse?: boolean
}

const { collapse = true } = defineProps<Props>()
const { isLeft, isTop } = useLayoutMode()
const userStore = useUserStore()

const homeTarget = computed(() => userStore.homePath || "/")
</script>

<template>
  <div class="layout-logo-container" :class="{ 'collapse': collapse, 'layout-mode-left': isLeft, 'layout-mode-top': isTop }">
    <router-link :to="homeTarget" class="brand-link">
      <div class="brand-emblem">
        <el-icon :size="15">
          <Lock />
        </el-icon>
      </div>
      <div v-if="!collapse" class="brand-copy">
        <span class="brand-title">链签存证</span>
        <span class="brand-sub">FISCO BCOS</span>
      </div>
    </router-link>
  </div>
</template>

<style lang="scss" scoped>
.layout-logo-container {
  position: relative;
  width: 100%;
  height: var(--v3-navigationbar-height);
  display: flex;
  align-items: center;
  justify-content: flex-start;
  overflow: hidden;
  padding: 0 18px;
  border-bottom: none;

  &.layout-mode-left {
    height: calc(var(--v3-navigationbar-height) + var(--v3-header-border-bottom-width));
    border-bottom: 1px solid var(--z-border);
  }

  &.collapse {
    justify-content: center;
    padding: 0;
  }
}

.layout-mode-top {
  border-bottom: none;
}

.brand-link {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  text-decoration: none;
}

.brand-emblem {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  background-color: var(--z-brand);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  line-height: 1.15;
}

.brand-title {
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--z-ink);
}

.brand-sub {
  font-size: 10px;
  letter-spacing: 0.08em;
  color: var(--z-ink-muted);
}
</style>
