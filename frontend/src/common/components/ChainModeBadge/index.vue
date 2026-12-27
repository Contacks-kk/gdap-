<script lang="ts" setup>
import type { ChainMode } from "@@/types/domain"

interface Props {
  mode?: ChainMode | null
  showTip?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  mode: undefined,
  showTip: true
})

const badgeMeta = computed(() => {
  if (props.mode === "FISCO") {
    return {
      label: "FISCO 上链",
      tip: "数据已通过 FISCO BCOS 联盟链节点共识上链存证，具备链上区块高度与交易哈希。",
      cls: "chain-badge--fisco"
    }
  }
  if (props.mode === "LOCAL") {
    return {
      label: "LOCAL 仿真",
      tip: "当前记录运行于本地仿真存证模式，仅用于开发联调，不可视为真实 FISCO BCOS 链上存证。",
      cls: "chain-badge--local"
    }
  }
  return {
    label: "未存证",
    tip: "该记录尚未产生链上或仿真存证凭证。",
    cls: "chain-badge--none"
  }
})
</script>

<template>
  <el-tooltip :disabled="!showTip" :content="badgeMeta.tip" placement="top">
    <span class="chain-badge" :class="badgeMeta.cls">
      <span class="chain-dot" />
      <span>{{ badgeMeta.label }}</span>
    </span>
  </el-tooltip>
</template>

<style lang="scss" scoped>
.chain-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 9px;
  border-radius: var(--z-radius-sm);
  font-size: 12px;
  font-weight: 500;
  line-height: 18px;
  white-space: nowrap;
  background-color: var(--z-muted);
  border: 1px solid var(--z-border);
  color: var(--z-ink-secondary);

  .chain-dot {
    width: 6px;
    height: 6px;
    border-radius: 999px;
    background-color: var(--z-ink-muted);
    flex-shrink: 0;
  }

  &--fisco {
    background-color: var(--z-success-bg);
    border-color: var(--z-success-border);
    color: var(--z-success-fg);

    .chain-dot {
      background-color: var(--z-success-dot);
    }
  }

  &--local {
    background-color: var(--z-warn-bg);
    border-color: var(--z-warn-border);
    color: var(--z-warn-fg);

    .chain-dot {
      background-color: var(--z-warn-dot);
    }
  }
}
</style>
