<script lang="ts" setup>
interface Props {
  code?: string
  title?: string
  description?: string
}

const {
  code = "",
  title = "",
  description = ""
} = defineProps<Props>()

const router = useRouter()

/** 返回上一个浏览历史页面 */
function goBack() {
  router.back()
}
</script>

<template>
  <main class="error">
    <div class="error-svg">
      <slot />
    </div>
    <span v-if="code" class="error-code mono-text">HTTP {{ code }}</span>
    <h1 v-if="title" class="error-title">
      {{ title }}
    </h1>
    <p v-if="description" class="error-description">
      {{ description }}
    </p>
    <div class="error-actions">
      <router-link to="/">
        <el-button type="primary" size="large">
          返回首页
        </el-button>
      </router-link>
      <el-button size="large" @click="goBack">
        返回上一页
      </el-button>
    </div>
  </main>
</template>

<style lang="scss" scoped>
.error {
  min-height: 100vh;
  padding: 32px 20px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  text-align: center;
  background-color: var(--z-bg);
  color: var(--z-ink);

  &-svg {
    width: min(400px, 100%);
    margin-bottom: 24px;

    :deep(svg) {
      display: block;
      width: 100%;
      height: auto;
    }
  }

  &-code {
    display: inline-flex;
    align-items: center;
    padding: 2px 10px;
    margin-bottom: 10px;
    border-radius: var(--z-radius-sm);
    background-color: var(--z-accent-soft);
    border: 1px solid var(--z-accent-border);
    color: var(--z-accent-text);
    font-weight: 600;
  }

  &-title {
    margin: 0;
    font-size: 22px;
    line-height: 1.35;
    font-weight: 600;
    letter-spacing: -0.02em;
    color: var(--z-ink);
  }

  &-description {
    margin: 10px 0 28px;
    max-width: 440px;
    font-size: 14px;
    line-height: 1.6;
    color: var(--z-ink-muted);
  }

  &-actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: center;
    gap: 12px;
  }
}
</style>
