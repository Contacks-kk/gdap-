<script lang="ts" setup>
import Layout from "./components/Layout.vue"
import Svg403 from "./images/403.svg?component" // vite-svg-loader 插件的功能
</script>

<template>
  <Layout
    code="403"
    title="暂无权限访问该页面"
    description="当前账号或所在组织角色未获授权访问此功能。如需办理相关业务，请联系组织管理员调整权限或切换至其他工作空间。"
  >
    <Svg403 />
  </Layout>
</template>
