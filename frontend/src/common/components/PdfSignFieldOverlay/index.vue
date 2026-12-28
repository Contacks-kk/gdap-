<script lang="ts" setup>
import type { SignFieldItem } from "@@/types/domain"
import { Close, EditPen } from "@element-plus/icons-vue"

type SignFieldType = SignFieldItem["fieldType"]

interface Props {
  fields: SignFieldItem[]
  currentPage: number
  mode?: "edit" | "preview"
  drawTool?: SignFieldType | null
  selectedFieldId?: string | null
  signaturePreviewUrl?: string
  canSign?: boolean
  activeSignFieldType?: SignFieldType | null
}

const props = withDefaults(defineProps<Props>(), {
  mode: "preview",
  drawTool: null,
  selectedFieldId: null,
  signaturePreviewUrl: "",
  canSign: false,
  activeSignFieldType: null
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
function generateFieldId(fieldType: SignFieldType) {
  let prefix = "emp_sig_"
  if (fieldType === "COMPANY_SEAL") {
    prefix = "seal_"
  } else if (fieldType === "PARTY_A_SIGN") {
    prefix = "party_a_"
  } else if (fieldType === "PARTY_B_SIGN") {
    prefix = "party_b_"
  }
  return `${prefix}${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`
}

/** 判断框选类型是否属于手写签名区域 */
function isHandSignField(fieldType: SignFieldType): boolean {
  return fieldType === "EMPLOYEE_SIGN" || fieldType === "PARTY_A_SIGN" || fieldType === "PARTY_B_SIGN"
}

/** 返回框选类型对应的默认中文标签 */
function getDefaultFieldLabel(fieldType: SignFieldType): string {
  if (fieldType === "COMPANY_SEAL") {
    return "企业电子公章"
  }
  if (fieldType === "PARTY_A_SIGN") {
    return "甲方签名"
  }
  if (fieldType === "PARTY_B_SIGN") {
    return "乙方签名"
  }
  return "员工手写签名"
}

/** 返回框选类型对应的视觉样式类名 */
function getFieldTypeClass(fieldType: SignFieldType): string {
  if (fieldType === "COMPANY_SEAL") {
    return "is-seal"
  }
  if (fieldType === "PARTY_A_SIGN") {
    return "is-party-a"
  }
  if (fieldType === "PARTY_B_SIGN") {
    return "is-party-b"
  }
  return "is-employee"
}

/** 判断当前框选是否为当前用户可签或可预览签名的目标区域 */
function isTargetSignField(field: SignFieldItem): boolean {
  if (props.activeSignFieldType) {
    return field.fieldType === props.activeSignFieldType
  }
  return isHandSignField(field.fieldType)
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
    label: getDefaultFieldLabel(props.drawTool),
    page: props.currentPage,
    xRatio: Number(left.toFixed(4)),
    yRatio: Number(top.toFixed(4)),
    wRatio: Number(width.toFixed(4)),
    hRatio: Number(height.toFixed(4)),
    required: props.drawTool !== "COMPANY_SEAL"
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

/** 签署人在预览模式下点击目标签名框打开手写板 */
function handlePreviewFieldClick(field: SignFieldItem) {
  if (props.mode !== "preview" || !props.canSign || !isTargetSignField(field)) {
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
      :class="[
        getFieldTypeClass(field.fieldType),
        {
          'is-selected': mode === 'edit' && selectedFieldId === field.fieldId,
          'is-signed': mode === 'preview' && isTargetSignField(field) && Boolean(signaturePreviewUrl),
          'is-clickable': mode === 'preview' && canSign && isTargetSignField(field)
        }
      ]"
      :style="getFieldBoxStyle(field)"
      @pointerdown="handleBoxPointerDown($event, field)"
      @click="handlePreviewFieldClick(field)"
    >
      <template v-if="mode === 'preview' && isTargetSignField(field) && signaturePreviewUrl">
        <img :src="signaturePreviewUrl" alt="手写签名预览" class="sig-in-box-img">
      </template>

      <template v-else>
        <div class="field-caption">
          <el-icon v-if="mode === 'preview' && canSign && isTargetSignField(field)" :size="12">
            <EditPen />
          </el-icon>
          <span>
            {{
              mode === 'preview' && canSign && isTargetSignField(field)
                ? '点击此处或点【签约】落笔'
                : (field.label || getDefaultFieldLabel(field.fieldType))
            }}
          </span>
        </div>
      </template>

      <button
        v-if="mode === 'edit'"
        type="button"
        class="field-delete-btn"
        title="删除此区域"
        aria-label="删除此区域"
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
      v-if="drawingRectStyle && drawTool"
      class="sign-field-box is-drawing-temp"
      :class="getFieldTypeClass(drawTool)"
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

  &.is-employee,
  &.is-party-b {
    border: 1.5px dashed var(--z-paper-party-b);
    background-color: var(--z-paper-party-b-soft);
    color: var(--z-paper-party-b);
  }

  &.is-party-a {
    border: 1.5px dashed var(--z-paper-party-a);
    background-color: var(--z-paper-party-a-soft);
    color: var(--z-paper-party-a);
  }

  &.is-seal {
    border: 1.5px dashed var(--z-paper-seal);
    background-color: var(--z-paper-seal-soft);
    color: var(--z-paper-seal);
  }

  &.is-signed {
    border-style: solid;
    border-width: 1px;
    border-color: var(--z-paper-border);
    background-color: color-mix(in srgb, var(--z-paper-bg) 60%, transparent);
  }

  &.is-selected {
    border-style: solid;
    box-shadow: 0 0 0 2px var(--z-focus-ring);
  }

  &.is-clickable {
    pointer-events: auto;
    cursor: pointer;

    &.is-employee:hover,
    &.is-party-b:hover {
      box-shadow: inset 0 0 0 999px var(--z-paper-party-b-soft);
    }

    &.is-party-a:hover {
      box-shadow: inset 0 0 0 999px var(--z-paper-party-a-soft);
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
  background-color: #1e293b;
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  padding: 0;

  &:hover {
    background-color: var(--z-danger-dot);
  }

  &:focus-visible {
    outline: 2px solid var(--z-brand);
    outline-offset: 1px;
  }
}

.field-resize-handle {
  position: absolute;
  right: -4px;
  bottom: -4px;
  width: 10px;
  height: 10px;
  border-radius: 2px;
  background-color: #1e293b;
  border: 1px solid #ffffff;
  cursor: nwse-resize;
}
</style>
