<script lang="ts" setup>
import { Delete, RefreshLeft } from "@element-plus/icons-vue"
import SignaturePad from "signature_pad"

interface Props {
  height?: number
  penColor?: string
}

const props = withDefaults(defineProps<Props>(), {
  height: 210,
  penColor: "#0f172a"
})

const emit = defineEmits<{
  change: [dataUrl: string]
}>()

const boardRef = ref<HTMLElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const isEmpty = ref(true)
let pad: SignaturePad | null = null
let resizeObserver: ResizeObserver | null = null

/** 裁切画布四周透明留白区域，确保签名图片在合同框内清晰饱满居中 */
function trimCanvasToDataUrl(sourceCanvas: HTMLCanvasElement, padding = 10): string {
  const width = sourceCanvas.width
  const height = sourceCanvas.height
  if (width === 0 || height === 0) {
    return ""
  }

  const ctx = sourceCanvas.getContext("2d")
  if (!ctx) {
    return sourceCanvas.toDataURL("image/png")
  }

  const imgData = ctx.getImageData(0, 0, width, height)
  const pixels = imgData.data
  let minX = width
  let minY = height
  let maxX = -1
  let maxY = -1

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const alpha = pixels[(y * width + x) * 4 + 3]
      if (alpha > 8) {
        if (x < minX) {
          minX = x
        }
        if (x > maxX) {
          maxX = x
        }
        if (y < minY) {
          minY = y
        }
        if (y > maxY) {
          maxY = y
        }
      }
    }
  }

  if (maxX < minX || maxY < minY) {
    return ""
  }

  const cropX = Math.max(0, minX - padding)
  const cropY = Math.max(0, minY - padding)
  const cropW = Math.min(width - cropX, maxX - minX + 1 + padding * 2)
  const cropH = Math.min(height - cropY, maxY - minY + 1 + padding * 2)

  const trimmed = document.createElement("canvas")
  trimmed.width = cropW
  trimmed.height = cropH
  const trimmedCtx = trimmed.getContext("2d")
  if (!trimmedCtx) {
    return sourceCanvas.toDataURL("image/png")
  }

  trimmedCtx.drawImage(sourceCanvas, cropX, cropY, cropW, cropH, 0, 0, cropW, cropH)
  return trimmed.toDataURL("image/png")
}

/** 根据容器宽度和设备像素比初始化或重置画布分辨率 */
function resizeCanvas() {
  const canvas = canvasRef.value
  if (!canvas) {
    return
  }

  const ratio = Math.max(window.devicePixelRatio || 1, 1)
  const rect = canvas.getBoundingClientRect()
  if (rect.width < 10) {
    return
  }
  const existingData = pad ? pad.toData() : []

  canvas.width = Math.round(rect.width * ratio)
  canvas.height = Math.round(props.height * ratio)
  const ctx = canvas.getContext("2d")
  if (ctx) {
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
  }

  if (pad) {
    pad.clear()
    if (existingData.length > 0) {
      pad.fromData(existingData)
    }
  }
}

/** 同步当前签名状态并向外抛出裁切后的 Base64 PNG 数据 */
function syncSignatureState() {
  if (!pad || !canvasRef.value) {
    isEmpty.value = true
    emit("change", "")
    return
  }
  isEmpty.value = pad.isEmpty()
  if (isEmpty.value) {
    emit("change", "")
    return
  }
  emit("change", trimCanvasToDataUrl(canvasRef.value))
}

/** 撤销最近一笔手写轨迹 */
function undoStroke() {
  if (!pad) {
    return
  }
  const data = pad.toData()
  if (data.length === 0) {
    return
  }
  data.pop()
  pad.fromData(data)
  syncSignatureState()
}

/** 清空全部手写签名内容 */
function clearSignature() {
  if (!pad) {
    return
  }
  pad.clear()
  syncSignatureState()
}

/** 导出当前裁切留白后的手写签名 PNG Base64 字符串 */
function getSignatureDataUrl(): string {
  if (!pad || pad.isEmpty() || !canvasRef.value) {
    return ""
  }
  return trimCanvasToDataUrl(canvasRef.value)
}

defineExpose({
  clearSignature,
  getSignatureDataUrl,
  resizeCanvas,
  isEmpty
})

onMounted(() => {
  const canvas = canvasRef.value
  if (!canvas) {
    return
  }

  // 初始化 signature_pad 实例并监听落笔结束事件
  pad = new SignaturePad(canvas, {
    penColor: props.penColor,
    backgroundColor: "rgba(255, 255, 255, 0)",
    minWidth: 1.4,
    maxWidth: 3.4
  })

  resizeCanvas()
  pad.addEventListener("endStroke", syncSignatureState)
  window.addEventListener("resize", resizeCanvas)

  // 弹窗打开动画结束后自动重算画布尺寸，避免宽度为 0 导致坐标偏移
  if (typeof ResizeObserver !== "undefined" && boardRef.value) {
    resizeObserver = new ResizeObserver(() => {
      resizeCanvas()
    })
    resizeObserver.observe(boardRef.value)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener("resize", resizeCanvas)
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (pad) {
    pad.removeEventListener("endStroke", syncSignatureState)
    pad.off()
    pad = null
  }
})
</script>

<template>
  <div class="signature-pad-wrapper">
    <div ref="boardRef" class="signature-board" :style="{ height: `${height}px` }">
      <canvas ref="canvasRef" class="signature-canvas" aria-label="手写签名画板" />
      <div v-if="isEmpty" class="signature-placeholder">
        请在此手写区域内签署您的姓名（支持鼠标或触控板书写）
      </div>
    </div>
    <div class="signature-actions">
      <span class="signature-hint">
        {{ isEmpty ? "尚未落笔" : "已采集手写笔迹，提交后将与合同 PDF 合成并计算存证哈希" }}
      </span>
      <div class="action-buttons">
        <el-button size="small" :icon="RefreshLeft" :disabled="isEmpty" @click="undoStroke">
          撤销一笔
        </el-button>
        <el-button size="small" type="danger" plain :icon="Delete" :disabled="isEmpty" @click="clearSignature">
          清空重写
        </el-button>
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.signature-pad-wrapper {
  width: 100%;
}

.signature-board {
  position: relative;
  width: 100%;
  border: 1.5px dashed var(--z-border-strong);
  border-radius: var(--z-radius);
  background-color: var(--z-bg);
  overflow: hidden;
  cursor: crosshair;
}

/* 暗色模式下使用柔和冷灰纸面而非深色底，确保导出的 #0f172a 深色墨迹透明 PNG 与所见及白底 PDF 完全一致且不刺眼 */
html.dark .signature-board {
  background-color: #e2e8f0;
  border-color: var(--z-border-strong);
}

.signature-canvas {
  width: 100%;
  height: 100%;
  display: block;
}

.signature-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  color: var(--z-ink-muted);
  font-size: 13px;
  padding: 0 16px;
  text-align: center;
}

html.dark .signature-placeholder {
  color: #475569;
}

.signature-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.signature-hint {
  font-size: 12px;
  color: var(--z-ink-muted);
}

.action-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
