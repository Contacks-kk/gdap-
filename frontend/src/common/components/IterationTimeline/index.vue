<script lang="ts" setup>
import type { ContractIterationNode, IterationPartyView } from "@@/utils/contract-iterations"
import { formatShortHash } from "@@/utils/crypto"
import { Check, WarningFilled } from "@element-plus/icons-vue"

const props = withDefaults(defineProps<{
  iterations: ContractIterationNode[]
  selectedSeq: number
  docViewMode: "signed" | "original"
  canDiff?: boolean
}>(), {
  canDiff: false
})

const emit = defineEmits<{
  (e: "select", seq: number): void
  (e: "toggleDocView", mode: "signed" | "original"): void
  (e: "diff"): void
}>()

const expandedPartyKey = ref<string | null>(null)

const selectedIteration = computed<ContractIterationNode | null>(() => {
  return props.iterations.find(item => item.seq === props.selectedSeq) || props.iterations[0] || null
})

/** 判定当前节点下方连线是否位于选中迭代的主演进链路上 */
function isBottomStemActive(idx: number): boolean {
  const older = props.iterations[idx + 1]
  if (!older) {
    return false
  }
  return props.iterations[idx].seq <= props.selectedSeq
}

/** 判定当前节点上方连线是否位于选中迭代的主演进链路上 */
function isTopStemActive(idx: number): boolean {
  if (idx <= 0) {
    return false
  }
  return props.iterations[idx - 1].seq <= props.selectedSeq
}

/** 判定节点圆点本身是否属于当前已选中的迭代链路 */
function isNodeOnActiveChain(seq: number): boolean {
  return seq <= props.selectedSeq
}

/** 提取签署方圆标单字缩写 */
function partyAvatarChar(party: IterationPartyView): string {
  const role = (party.roleLabel || "").trim()
  if (role.includes("甲方")) {
    return "甲"
  }
  if (role.includes("乙方")) {
    return "乙"
  }
  if (role.includes("用人") || role.includes("企业")) {
    return "企"
  }
  if (role.includes("员工")) {
    return "员"
  }
  return role.slice(0, 1) || "签"
}

/** 切换展开或收起某一方的签署留痕详情 */
function toggleParty(partyKey: string) {
  expandedPartyKey.value = expandedPartyKey.value === partyKey ? null : partyKey
}

watch(
  () => props.selectedSeq,
  () => {
    expandedPartyKey.value = null
  }
)
</script>

<template>
  <div class="iter-card">
    <div class="iter-head">
      <div class="iter-head-left">
        <span class="iter-title">签约迭代</span>
        <span class="iter-count">{{ iterations.length }} 次</span>
      </div>
      <el-button
        v-if="canDiff"
        link
        type="primary"
        size="small"
        @click="emit('diff')"
      >
        对比差异
      </el-button>
    </div>

    <el-empty v-if="iterations.length === 0" description="暂无签约迭代记录" :image-size="44" />

    <template v-else>
      <!-- 无箭头、连续实线直连靶心圆环与实心圆点的提交轨道 -->
      <div class="iter-list" role="listbox" aria-label="签约迭代列表">
        <button
          v-for="(item, idx) in iterations"
          :key="item.key"
          type="button"
          class="iter-row"
          :class="{ 'is-selected': item.seq === selectedSeq }"
          :aria-selected="item.seq === selectedSeq"
          @click="emit('select', item.seq)"
        >
          <span class="iter-rail" aria-hidden="true">
            <span
              v-if="idx > 0"
              class="rail-stem rail-stem--top"
              :class="{ 'is-active': isTopStemActive(idx) }"
            />
            <span
              v-if="idx < iterations.length - 1"
              class="rail-stem rail-stem--bottom"
              :class="{ 'is-active': isBottomStemActive(idx) }"
            />
            <!-- 选中节点渲染双环靶心（◎），其余节点渲染实心圆点（●），与竖线零缝隙直连 -->
            <span
              v-if="item.seq === selectedSeq"
              class="rail-node rail-node--target"
              :class="{ 'is-row-selected': item.seq === selectedSeq }"
            >
              <span class="rail-node-inner" />
            </span>
            <span
              v-else
              class="rail-node rail-node--solid"
              :class="{ 'is-active': isNodeOnActiveChain(item.seq) }"
            />
          </span>

          <span class="iter-content">
            <span class="iter-row-top">
              <span class="iter-label">#{{ item.seq }} {{ item.label }}</span>
              <span class="iter-time">{{ item.shortTime }}</span>
            </span>
            <span class="iter-row-sub">
              <span class="iter-summary">{{ item.summary }}</span>
              <span v-if="item.isLatest" class="iter-chip is-current">当前</span>
              <span v-else-if="!item.isFinalized" class="iter-chip is-pending">待签署</span>
            </span>
          </span>
        </button>
      </div>

      <!-- 当前选中迭代对应的签订双方 -->
      <div v-if="selectedIteration" class="parties-section">
        <div class="parties-head">
          <span class="parties-title">#{{ selectedIteration.seq }} 签订双方</span>
          <button
            v-if="selectedIteration.hasDistinctOriginal"
            type="button"
            class="parties-link"
            @click="emit('toggleDocView', docViewMode === 'signed' ? 'original' : 'signed')"
          >
            {{ docViewMode === "signed" ? "切换看原件" : "返回看定稿" }}
          </button>
        </div>

        <div class="parties-list">
          <div
            v-for="(party, pIdx) in selectedIteration.parties"
            :key="party.key"
            class="party-item"
            :class="{ 'is-clickable': party.hasRecord }"
          >
            <button
              v-if="party.hasRecord"
              type="button"
              class="party-main party-main-btn"
              :aria-expanded="expandedPartyKey === party.key"
              @click="toggleParty(party.key)"
            >
              <span class="party-avatar" :class="pIdx === 0 ? 'is-first' : 'is-second'">
                {{ partyAvatarChar(party) }}
              </span>
              <span class="party-info">
                <span class="party-name">
                  {{ party.roleLabel }} · {{ party.name }}
                </span>
                <span class="party-method">
                  {{ party.methodLabel }}
                </span>
              </span>
              <span class="party-status">
                <span class="party-time">{{ party.timeText }}</span>
                <el-icon v-if="party.status === 'SIGNED'" class="status-ic is-ok" :size="13">
                  <Check />
                </el-icon>
                <el-icon v-else-if="party.status === 'REJECTED'" class="status-ic is-bad" :size="13">
                  <WarningFilled />
                </el-icon>
                <span v-else class="status-dot-pending" />
              </span>
            </button>

            <div v-else class="party-main">
              <span class="party-avatar" :class="pIdx === 0 ? 'is-first' : 'is-second'">
                {{ partyAvatarChar(party) }}
              </span>
              <span class="party-info">
                <span class="party-name">
                  {{ party.roleLabel }} · {{ party.name }}
                </span>
                <span class="party-method">
                  {{ party.methodLabel }}
                </span>
              </span>
              <span class="party-status">
                <span class="party-time">{{ party.timeText }}</span>
                <el-icon v-if="party.status === 'SIGNED'" class="status-ic is-ok" :size="13">
                  <Check />
                </el-icon>
                <el-icon v-else-if="party.status === 'REJECTED'" class="status-ic is-bad" :size="13">
                  <WarningFilled />
                </el-icon>
                <span v-else class="status-dot-pending" />
              </span>
            </div>

            <div v-if="expandedPartyKey === party.key && party.hasRecord" class="party-detail">
              <div>动作：{{ party.actionLabel }}（{{ party.methodLabel }}）</div>
              <div v-if="party.clientIp">
                IP：{{ party.clientIp }}
              </div>
              <div v-if="party.signComment">
                备注：{{ party.signComment }}
              </div>
              <div v-if="party.signedFileHash">
                签后指纹：<span class="mono-text">{{ formatShortHash(party.signedFileHash, 8, 6) }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style lang="scss" scoped>
.iter-card {
  border-radius: var(--z-radius);
  border: 1px solid var(--z-border);
  background-color: var(--z-surface);
  overflow: hidden;
}

.iter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px 10px;
  border-bottom: 1px solid var(--z-border);
}

.iter-head-left {
  display: flex;
  align-items: baseline;
  gap: 7px;
}

.iter-title {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--z-ink);
}

.iter-count {
  font-size: 12px;
  color: var(--z-ink-muted);
  font-variant-numeric: tabular-nums;
}

.iter-list {
  display: flex;
  flex-direction: column;
  padding: 4px 0;
}

.iter-row {
  position: relative;
  display: flex;
  align-items: stretch;
  width: 100%;
  padding: 0 14px 0 6px;
  border: 0;
  background-color: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;

  &:hover {
    background-color: var(--z-table-hover);
  }

  &.is-selected {
    background-color: var(--z-accent-soft);
  }

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: -2px;
  }
}

.iter-rail {
  position: relative;
  width: 28px;
  flex-shrink: 0;
}

.rail-stem {
  position: absolute;
  left: 50%;
  width: 2px;
  transform: translateX(-50%);
  background-color: var(--z-border-strong);
  z-index: 1;

  &.is-active {
    background-color: var(--z-brand);
  }

  &--top {
    top: 0;
    height: 20px;
  }

  &--bottom {
    top: 20px;
    bottom: 0;
  }
}

.rail-node {
  position: absolute;
  left: 50%;
  top: 20px;
  transform: translate(-50%, -50%);
  border-radius: 999px;
  z-index: 2;
  transition: background-color 0.14s ease, border-color 0.14s ease;

  &--target {
    width: 15px;
    height: 15px;
    border: 2px solid var(--z-brand);
    background-color: var(--z-accent-soft);
    display: flex;
    align-items: center;
    justify-content: center;
  }

  &--solid {
    width: 9px;
    height: 9px;
    background-color: var(--z-border-strong);

    &.is-active {
      background-color: var(--z-brand);
    }
  }
}

.rail-node-inner {
  width: 5px;
  height: 5px;
  border-radius: 999px;
  background-color: var(--z-brand);
}

.iter-content {
  flex: 1;
  min-width: 0;
  padding: 10px 0 11px 4px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.iter-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.iter-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--z-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.iter-time {
  font-size: 11.5px;
  color: var(--z-ink-muted);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  flex-shrink: 0;
}

.iter-row-sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.iter-summary {
  font-size: 11.5px;
  color: var(--z-ink-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.iter-chip {
  padding: 0 6px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 600;
  line-height: 17px;
  flex-shrink: 0;

  &.is-current {
    background-color: var(--z-surface);
    border: 1px solid var(--z-accent-border);
    color: var(--z-accent-text);
  }

  &.is-pending {
    background-color: var(--z-warn-bg);
    border: 1px solid var(--z-warn-border);
    color: var(--z-warn-fg);
  }
}

.parties-section {
  border-top: 1px solid var(--z-border);
  padding: 12px 14px 14px;
}

.parties-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.parties-title {
  font-size: 12.5px;
  font-weight: 700;
  color: var(--z-ink);
}

.parties-link {
  padding: 0;
  border: 0;
  background: transparent;
  font-size: 12px;
  color: var(--z-link);
  cursor: pointer;

  &:hover {
    color: var(--z-link-hover);
    text-decoration: underline;
  }
}

.parties-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.party-item {
  border-radius: var(--z-radius-sm);
  background-color: var(--z-bg);
  padding: 8px 10px;
  transition: background-color 0.14s ease;

  &.is-clickable:hover {
    background-color: var(--z-muted);
  }
}

.party-main {
  display: flex;
  align-items: center;
  gap: 9px;
}

.party-main-btn {
  width: 100%;
  padding: 0;
  border: 0;
  background: transparent;
  font: inherit;
  color: inherit;
  text-align: left;
  cursor: pointer;
  border-radius: 4px;

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: 4px;
  }
}

.party-avatar {
  width: 26px;
  height: 26px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;

  &.is-first {
    background-color: var(--z-party-a-soft);
    color: var(--z-party-a);
  }

  &.is-second {
    background-color: var(--z-party-b-soft);
    color: var(--z-party-b);
  }
}

.party-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.party-name {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--z-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.party-method {
  display: block;
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--z-ink-muted);
}

.party-status {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
}

.party-time {
  font-size: 11.5px;
  color: var(--z-ink-muted);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.status-ic {
  &.is-ok {
    color: var(--z-success-dot);
  }

  &.is-bad {
    color: var(--z-danger-dot);
  }
}

.status-dot-pending {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  background-color: var(--z-warn-dot);
}

.party-detail {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--z-border);
  font-size: 11.5px;
  color: var(--z-ink-secondary);
  line-height: 1.6;
  overflow-wrap: anywhere;
}
</style>
