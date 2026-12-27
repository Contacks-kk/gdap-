<script lang="ts" setup>
import type { SignFieldItem } from "@@/types/domain"
import { Close, EditPen } from "@element-plus/icons-vue"

interface Props {
  fields: SignFieldItem[]
  currentPage: number
  mode?: "edit" | "preview"
  drawTool?: "EMPLOYEE_SIGN" | "COMPANY_SEAL" | null
  selectedFieldId?: string | null
  signaturePreviewUrl?: string
  canSign?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  mode: "preview",
  drawTool: null,
  selectedFieldId: null,
  signaturePreviewUrl: "",
  canSign: false
})

const emit = defineEmits<{
  "update:fields": [fields: SignFieldItem[]]
  "update:selectedFieldId": [id: string | null]
  "drawComplete": [field: SignFieldItem]
  "signFieldClick": [field: SignFieldItem]
}>()

const overlayRef = ref<HTMLElement | null>(null)

const pageFields = computed(() => {
  return props.fields.filter(item => item.page === props.currentPage)
})

interface DragState {
  kind: "draw" | "move" | "resize"
  fieldId?: string
  startX: number
  startY: number
  originX: number
  originY: number
  originW: number
  originH: number
  currentX: number
  currentY: number
}

const dragState = ref<DragState | null>(null)

/** 生成唯一框选区域 ID */
function generateFieldId(fieldType: "EMPLOYEE_SIGN" | "COMPANY_SEAL") {
  const prefix = fieldType === "COMPANY_SEAL" ? "seal_" : "emp_sig_"
  return `${prefix}${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`
}

/** 将鼠标/触控坐标归一化为相对于当前 PDF 页的 0..1 比例 */
function toNormalizedPoint(event: PointerEvent) {
  const el = overlayRef.value
  if (!el) {
    return null
  }
  const rect = el.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) {
    return null
  }
  const x = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width))
  const y = Math.max(0, Math.min(1, (event.clientY - rect.top) / rect.height))
  return {
    x,
    y
  }
}

/** 计算当前拖拽新建框的 CSS 百分比样式 */
const drawingRectStyle = computed(() => {
  const state = dragState.value
  if (!state || state.kind !== "draw") {
    return null
  }
  const left = Math.min(state.startX, state.currentX)
  const top = Math.min(state.startY, state.currentY)
  const width = Math.abs(state.currentX - state.startX)
  const height = Math.abs(state.currentY - state.startY)
  return {
    left: `${(left * 100).toFixed(2)}%`,
    top: `${(top * 100).toFixed(2)}%`,
    width: `${(width * 100).toFixed(2)}%`,
    height: `${(height * 100).toFixed(2)}%`
  }
})

/** 将指定签名框映射为百分比绝对定位样式 */
function getFieldBoxStyle(field: SignFieldItem) {
  return {
    left: `${(field.xRatio * 100).toFixed(3)}%`,
    top: `${(field.yRatio * 100).toFixed(3)}%`,
    width: `${(field.wRatio * 100).toFixed(3)}%`,
    height: `${(field.hRatio * 100).toFixed(3)}%`
  }
}

/** 开始在空白画布上拖拽绘制新框 */
function handleOverlayPointerDown(event: PointerEvent) {
  if (props.mode !== "edit") {
    return
  }
  if (!props.drawTool) {
    emit("update:selectedFieldId", null)
    return
  }

  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }

  overlayRef.value?.setPointerCapture(event.pointerId)
  dragState.value = {
    kind: "draw",
    startX: point.x,
    startY: point.y,
    originX: point.x,
    originY: point.y,
    originW: 0,
    originH: 0,
    currentX: point.x,
    currentY: point.y
  }
}

/** 开始移动已有框选区域 */
function handleBoxPointerDown(event: PointerEvent, field: SignFieldItem) {
  if (props.mode !== "edit") {
    return
  }
  event.stopPropagation()
  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }

  emit("update:selectedFieldId", field.fieldId)
  overlayRef.value?.setPointerCapture(event.pointerId)
  dragState.value = {
    kind: "move",
    fieldId: field.fieldId,
    startX: point.x,
    startY: point.y,
    originX: field.xRatio,
    originY: field.yRatio,
    originW: field.wRatio,
    originH: field.hRatio,
    currentX: point.x,
    currentY: point.y
  }
}

/** 开始拖拽右下角手柄调整框选尺寸 */
function handleResizePointerDown(event: PointerEvent, field: SignFieldItem) {
  if (props.mode !== "edit") {
    return
  }
  event.stopPropagation()
  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }

  emit("update:selectedFieldId", field.fieldId)
  overlayRef.value?.setPointerCapture(event.pointerId)
  dragState.value = {
    kind: "resize",
    fieldId: field.fieldId,
    startX: point.x,
    startY: point.y,
    originX: field.xRatio,
    originY: field.yRatio,
    originW: field.wRatio,
    originH: field.hRatio,
    currentX: point.x,
    currentY: point.y
  }
}

/** 处理拖拽绘制、平移或缩放过程 */
function handlePointerMove(event: PointerEvent) {
  const state = dragState.value
  if (!state) {
    return
  }
  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }

  state.currentX = point.x
  state.currentY = point.y

  if (state.kind === "draw" || !state.fieldId) {
    return
  }

  const dx = point.x - state.startX
  const dy = point.y - state.startY
  const nextFields = props.fields.map((item) => {
    if (item.fieldId !== state.fieldId) {
      return item
    }
    if (state.kind === "move") {
      const clampedX = Math.max(0, Math.min(1 - item.wRatio, state.originX + dx))
      const clampedY = Math.max(0, Math.min(1 - item.hRatio, state.originY + dy))
      return {
        ...item,
        xRatio: Number(clampedX.toFixed(4)),
        yRatio: Number(clampedY.toFixed(4))
      }
    }

    // 限制最小框尺寸且不得溢出页面右下边界
    const clampedW = Math.max(0.06, Math.min(1 - item.xRatio, state.originW + dx))
    const clampedH = Math.max(0.035, Math.min(1 - item.yRatio, state.originH + dy))
    return {
      ...item,
      wRatio: Number(clampedW.toFixed(4)),
      hRatio: Number(clampedH.toFixed(4))
    }
  })
  emit("update:fields", nextFields)
}

/** 结束拖拽并落定新建框选矩形 */
function handlePointerUp(event: PointerEvent) {
  const state = dragState.value
  if (!state) {
    return
  }
  try {
    overlayRef.value?.releasePointerCapture(event.pointerId)
  } catch {
    // 忽略未捕获释放异常
  }

  dragState.value = null
  if (state.kind !== "draw" || !props.drawTool) {
    return
  }

  let left = Math.min(state.startX, state.currentX)
  let top = Math.min(state.startY, state.currentY)
  let width = Math.abs(state.currentX - state.startX)
  let height = Math.abs(state.currentY - state.startY)

  // 点击式快速放置时自动赋予合理默认尺寸
  if (width < 0.03 || height < 0.025) {
    const defaultW = props.drawTool === "COMPANY_SEAL" ? 0.16 : 0.24
    const defaultH = props.drawTool === "COMPANY_SEAL" ? 0.11 : 0.08
    width = defaultW
    height = defaultH
    left = Math.max(0, Math.min(1 - width, state.startX))
    top = Math.max(0, Math.min(1 - height, state.startY))
  }

  const created: SignFieldItem = {
    fieldId: generateFieldId(props.drawTool),
    fieldType: props.drawTool,
    label: props.drawTool === "COMPANY_SEAL" ? "企业电子公章" : "员工手写签名",
    page: props.currentPage,
    xRatio: Number(left.toFixed(4)),
    yRatio: Number(top.toFixed(4)),
    wRatio: Number(width.toFixed(4)),
    hRatio: Number(height.toFixed(4)),
    required: props.drawTool === "EMPLOYEE_SIGN"
  }

  emit("update:fields", [...props.fields, created])
  emit("update:selectedFieldId", created.fieldId)
  emit("drawComplete", created)
}

/** 删除指定框选区域 */
function handleRemoveField(event: MouseEvent, fieldId: string) {
  event.stopPropagation()
  const next = props.fields.filter(item => item.fieldId !== fieldId)
  emit("update:fields", next)
  if (props.selectedFieldId === fieldId) {
    emit("update:selectedFieldId", null)
  }
}

/** 员工在预览模式下点击签名框打开手写板 */
function handlePreviewFieldClick(field: SignFieldItem) {
  if (props.mode !== "preview" || !props.canSign || field.fieldType !== "EMPLOYEE_SIGN") {
    return
  }
  emit("signFieldClick", field)
}
</script>

<template>
  <div
    ref="overlayRef"
    class="sign-field-overlay"
    :class="{
      'is-edit': mode === 'edit',
      'is-drawing': mode === 'edit' && Boolean(drawTool)
    }"
    @pointerdown="handleOverlayPointerDown"
    @pointermove="handlePointerMove"
    @pointerup="handlePointerUp"
    @pointercancel="handlePointerUp"
  >
    <div
      v-for="field in pageFields"
      :key="field.fieldId"
      class="sign-field-box"
      :class="{
        'is-employee': field.fieldType === 'EMPLOYEE_SIGN',
        'is-seal': field.fieldType === 'COMPANY_SEAL',
        'is-selected': mode === 'edit' && selectedFieldId === field.fieldId,
        'is-signed': mode === 'preview' && field.fieldType === 'EMPLOYEE_SIGN' && Boolean(signaturePreviewUrl),
        'is-clickable': mode === 'preview' && canSign && field.fieldType === 'EMPLOYEE_SIGN'
      }"
      :style="getFieldBoxStyle(field)"
      @pointerdown="handleBoxPointerDown($event, field)"
      @click="handlePreviewFieldClick(field)"
    >
      <template v-if="mode === 'preview' && field.fieldType === 'EMPLOYEE_SIGN' && signaturePreviewUrl">
        <img :src="signaturePreviewUrl" alt="手写签名预览" class="sig-in-box-img">
      </template>

      <template v-else>
        <div class="field-caption">
          <el-icon v-if="mode === 'preview' && canSign && field.fieldType === 'EMPLOYEE_SIGN'" :size="12">
            <EditPen />
          </el-icon>
          <span>
            {{
              mode === 'preview' && canSign && field.fieldType === 'EMPLOYEE_SIGN'
                ? '点击此处或点【签约】落笔'
                : field.label
            }}
          </span>
        </div>
      </template>

      <button
        v-if="mode === 'edit'"
        type="button"
        class="field-delete-btn"
        title="删除此区域"
        @pointerdown.stop
        @click="handleRemoveField($event, field.fieldId)"
      >
        <el-icon :size="11">
          <Close />
        </el-icon>
      </button>

      <div
        v-if="mode === 'edit'"
        class="field-resize-handle"
        title="拖拽调整尺寸"
        @pointerdown="handleResizePointerDown($event, field)"
      />
    </div>

    <div
      v-if="drawingRectStyle"
      class="sign-field-box is-drawing-temp"
      :class="drawTool === 'COMPANY_SEAL' ? 'is-seal' : 'is-employee'"
      :style="drawingRectStyle"
    />
  </div>
</template>

<style lang="scss" scoped>
.sign-field-overlay {
  position: absolute;
  inset: 0;
  pointer-events: none;
  user-select: none;
  touch-action: none;

  &.is-drawing {
    pointer-events: auto;
    cursor: crosshair;
  }
}

.sign-field-box {
  position: absolute;
  box-sizing: border-box;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 2px 4px;
  line-height: 1.2;
  transition: box-shadow 0.15s ease;

  &.is-employee {
    border: 1.5px dashed #059669;
    background-color: rgba(16, 185, 129, 0.08);
    color: #065f46;
  }

  &.is-seal {
    border: 1.5px dashed #b91c1c;
    background-color: rgba(185, 28, 28, 0.07);
    color: #991b1b;
  }

  &.is-signed {
    border-style: solid;
    border-width: 1px;
    border-color: rgba(24, 24, 27, 0.18);
    background-color: rgba(255, 255, 255, 0.55);
  }

  &.is-selected {
    border-style: solid;
    box-shadow: 0 0 0 2px rgba(24, 24, 27, 0.22);
  }

  &.is-clickable {
    pointer-events: auto;
    cursor: pointer;

    &:hover {
      background-color: rgba(16, 185, 129, 0.15);
    }
  }

  .is-edit & {
    pointer-events: auto;
    cursor: move;
  }

  &.is-drawing-temp {
    pointer-events: none;
    border-style: solid;
  }
}

.field-caption {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  font-size: 11px;
  font-weight: 600;
  text-align: center;
  word-break: break-word;
  pointer-events: none;
}

.sig-in-box-img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
  pointer-events: none;
}

.field-delete-btn {
  position: absolute;
  top: -8px;
  right: -8px;
  width: 18px;
  height: 18px;
  border-radius: 999px;
  border: 1px solid #ffffff;
  background-color: #18181b;
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  padding: 0;

  &:hover {
    background-color: #dc2626;
  }
}

.field-resize-handle {
  position: absolute;
  right: -4px;
  bottom: -4px;
  width: 10px;
  height: 10px;
  border-radius: 2px;
  background-color: #18181b;
  border: 1px solid #ffffff;
  cursor: nwse-resize;
}
</style>
