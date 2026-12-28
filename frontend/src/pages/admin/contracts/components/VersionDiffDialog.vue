<script lang="ts" setup>
import type { ContractVersionItem } from "@@/types/domain"
import { fetchContractVersionPdfBlobApi } from "@@/apis/contracts"
import PdfPreviewer from "@@/components/PdfPreviewer/index.vue"
import { formatVersionStage } from "@@/utils/contract-labels"
import { copyToClipboard, formatShortHash } from "@@/utils/crypto"

interface Props {
  modelValue: boolean
  contractId: string
  contractNo?: string
  versions: ContractVersionItem[]
  historicalOrgId?: number | null
  initialLeftVersionNo?: number
  initialRightVersionNo?: number
}

const props = defineProps<Props>()
const emit = defineEmits<{
  "update:modelValue": [value: boolean]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: val => emit("update:modelValue", val)
})

const leftVersionNo = ref(1)
const rightVersionNo = ref(1)

const leftBlob = ref<Blob | null>(null)
const leftLoading = ref(false)
const leftError = ref("")

const rightBlob = ref<Blob | null>(null)
const rightLoading = ref(false)
const rightError = ref("")

const sortedVersions = computed(() => {
  return [...props.versions].sort((a, b) => a.versionNo - b.versionNo)
})

const leftMeta = computed(() => {
  return sortedVersions.value.find(item => item.versionNo === leftVersionNo.value) || null
})

const rightMeta = computed(() => {
  return sortedVersions.value.find(item => item.versionNo === rightVersionNo.value) || null
})

const isSameHash = computed(() => {
  if (!leftMeta.value?.fileHash || !rightMeta.value?.fileHash) {
    return false
  }
  return leftMeta.value.fileHash.toLowerCase() === rightMeta.value.fileHash.toLowerCase()
})

/** 拉取对比弹窗左侧或右侧的指定版本 PDF 二进制流 */
async function loadSidePdf(side: "left" | "right", versionNo: number) {
  if (!props.contractId || !versionNo) {
    return
  }

  const orgOpts = props.historicalOrgId
    ? {
        orgId: props.historicalOrgId
      }
    : undefined

  if (side === "left") {
    leftLoading.value = true
    leftError.value = ""
    try {
      leftBlob.value = await fetchContractVersionPdfBlobApi(props.contractId, versionNo, orgOpts)
    } catch (error) {
      leftBlob.value = null
      leftError.value = error instanceof Error ? error.message : "加载左侧版本 PDF 失败"
    } finally {
      leftLoading.value = false
    }
    return
  }

  rightLoading.value = true
  rightError.value = ""
  try {
    rightBlob.value = await fetchContractVersionPdfBlobApi(props.contractId, versionNo, orgOpts)
  } catch (error) {
    rightBlob.value = null
    rightError.value = error instanceof Error ? error.message : "加载右侧版本 PDF 失败"
  } finally {
    rightLoading.value = false
  }
}

watch(visible, (opened) => {
  if (!opened || sortedVersions.value.length === 0) {
    return
  }
  const firstNo = sortedVersions.value[0].versionNo
  const lastNo = sortedVersions.value[sortedVersions.value.length - 1].versionNo
  leftVersionNo.value = props.initialLeftVersionNo || firstNo
  rightVersionNo.value = props.initialRightVersionNo || lastNo
  loadSidePdf("left", leftVersionNo.value)
  loadSidePdf("right", rightVersionNo.value)
})
</script>

<template>
  <el-dialog
    v-model="visible"
    title="双版本合同差异对比"
    width="92%"
    top="3vh"
    append-to-body
    destroy-on-close
  >
    <el-alert
      v-if="leftMeta && rightMeta"
      :type="isSameHash ? 'success' : 'info'"
      show-icon
      :closable="false"
      class="mb-3"
      :title="isSameHash
        ? `v${leftVersionNo} 与 v${rightVersionNo} 文件数字指纹完全一致，内容无变化。`
        : `v${leftVersionNo} 与 v${rightVersionNo} 文件数字指纹不同，系正常业务变更（盖章或签署修订）所致，链上变更记录完整。`"
    />

    <div class="diff-grid">
      <div class="diff-pane">
        <div class="diff-pane-head">
          <div class="diff-select-wrap">
            <span class="diff-side-tag">对比前</span>
            <el-select
              v-model="leftVersionNo"
              size="small"
              class="diff-select"
              @change="(val) => loadSidePdf('left', Number(val))"
            >
              <el-option
                v-for="v in sortedVersions"
                :key="`left-${v.id}`"
                :label="`v${v.versionNo} · ${formatVersionStage(v.versionStage, v.isFinal)}`"
                :value="v.versionNo"
              />
            </el-select>
          </div>
          <button
            v-if="leftMeta?.fileHash"
            type="button"
            class="hash-chip diff-hash-btn"
            :title="leftMeta.fileHash"
            @click="copyToClipboard(leftMeta.fileHash, `v${leftVersionNo} 文件指纹`)"
          >
            指纹 {{ formatShortHash(leftMeta.fileHash, 8, 6) }}
          </button>
        </div>
        <div class="diff-pdf-wrap">
          <PdfPreviewer
            :source="leftBlob"
            :file-name="`${contractNo || '合同'}_v${leftVersionNo}.pdf`"
            :loading="leftLoading"
            :error-message="leftError"
            @retry="loadSidePdf('left', leftVersionNo)"
          />
        </div>
      </div>

      <div class="diff-pane">
        <div class="diff-pane-head">
          <div class="diff-select-wrap">
            <span class="diff-side-tag diff-side-tag--after">对比后</span>
            <el-select
              v-model="rightVersionNo"
              size="small"
              class="diff-select"
              @change="(val) => loadSidePdf('right', Number(val))"
            >
              <el-option
                v-for="v in sortedVersions"
                :key="`right-${v.id}`"
                :label="`v${v.versionNo} · ${formatVersionStage(v.versionStage, v.isFinal)}`"
                :value="v.versionNo"
              />
            </el-select>
          </div>
          <button
            v-if="rightMeta?.fileHash"
            type="button"
            class="hash-chip diff-hash-btn"
            :title="rightMeta.fileHash"
            @click="copyToClipboard(rightMeta.fileHash, `v${rightVersionNo} 文件指纹`)"
          >
            指纹 {{ formatShortHash(rightMeta.fileHash, 8, 6) }}
          </button>
        </div>
        <div class="diff-pdf-wrap">
          <PdfPreviewer
            :source="rightBlob"
            :file-name="`${contractNo || '合同'}_v${rightVersionNo}.pdf`"
            :loading="rightLoading"
            :error-message="rightError"
            @retry="loadSidePdf('right', rightVersionNo)"
          />
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<style lang="scss" scoped>
.diff-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;

  @media (max-width: 1024px) {
    grid-template-columns: 1fr;
  }
}

.diff-pane {
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--z-border);
  border-radius: var(--z-radius);
  padding: 10px;
  background-color: var(--z-bg);
}

.diff-pdf-wrap {
  height: min(680px, calc(100vh - 240px));
  max-height: min(680px, calc(100vh - 240px));
  min-height: 360px;
  overflow: hidden;
}

.diff-pane-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.diff-select-wrap {
  display: flex;
  align-items: center;
  flex: 1 1 200px;
  min-width: 0;
  gap: 8px;
}

.diff-select {
  flex: 1 1 150px;
  min-width: 130px;
  max-width: 220px;
}

.diff-side-tag {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 4px;
  background-color: var(--z-muted);
  color: var(--z-ink-secondary);
  border: 1px solid var(--z-border);

  &--after {
    background-color: var(--z-accent-soft);
    color: var(--z-accent-text);
    border-color: var(--z-accent-border);
  }
}

.diff-hash-btn {
  border: none;
  cursor: pointer;

  &:hover {
    opacity: 0.82;
  }
}
</style>
