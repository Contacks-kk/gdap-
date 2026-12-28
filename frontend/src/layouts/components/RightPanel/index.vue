<script lang="ts" setup>
import { Setting } from "@element-plus/icons-vue"

const show = ref(false)
</script>

<template>
  <button
    type="button"
    class="handle-button"
    aria-label="打开界面设置面板"
    :aria-expanded="show"
    @click="show = true"
  >
    <el-icon :size="20">
      <Setting />
    </el-icon>
  </button>
  <el-drawer v-model="show" size="300px" :with-header="false">
    <slot />
  </el-drawer>
</template>

<style lang="scss" scoped>
.handle-button {
  width: 40px;
  height: 48px;
  border: none;
  background-color: var(--v3-rightpanel-button-bg-color);
  position: fixed;
  top: 45%;
  right: 0;
  border-radius: 6px 0 0 6px;
  z-index: 2000;
  cursor: pointer;
  pointer-events: auto;
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
}
</style>
