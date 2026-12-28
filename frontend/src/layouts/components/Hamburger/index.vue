<script lang="ts" setup>
import { Expand, Fold } from "@element-plus/icons-vue"

interface Props {
  isActive?: boolean
}

const { isActive = false } = defineProps<Props>()

const emit = defineEmits<{
  toggleClick: []
}>()

/** 触发侧边栏折叠切换事件 */
function toggleClick() {
  emit("toggleClick")
}
</script>

<template>
  <button
    type="button"
    class="hamburger-btn"
    :aria-label="isActive ? '收起侧边栏' : '展开侧边栏'"
    :aria-expanded="isActive"
    @click="toggleClick"
  >
    <el-icon :size="20" class="icon">
      <Fold v-if="isActive" />
      <Expand v-else />
    </el-icon>
  </button>
</template>

<style lang="scss" scoped>
.hamburger-btn {
  border: none;
  background: transparent;
  font: inherit;
  color: inherit;
}

.icon {
  color: var(--v3-hamburger-text-color);
}
</style>
