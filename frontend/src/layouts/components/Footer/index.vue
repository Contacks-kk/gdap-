<script lang="ts" setup>
const appTitle = import.meta.env.VITE_APP_TITLE
</script>

<template>
  <footer class="layout-footer">
    {{ appTitle }} · 可信电子签署与区块链存证系统
  </footer>
</template>

<style lang="scss" scoped>
.layout-footer {
  width: 100%;
  min-height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}
</style>
