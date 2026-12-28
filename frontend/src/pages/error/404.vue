<script lang="ts" setup>
import Layout from "./components/Layout.vue"
import Svg404 from "./images/404.svg?component" // vite-svg-loader 插件的功能
</script>

<template>
  <Layout
    code="404"
    title="访问的页面不存在"
    description="链接地址可能已变更、已失效或输入有误。请返回首页继续办理合同签署与存证业务。"
  >
    <Svg404 />
  </Layout>
</template>
