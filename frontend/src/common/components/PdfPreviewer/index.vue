<script lang="ts" setup>
import type { PDFDocumentProxy, RenderTask } from "pdfjs-dist"
import { ArrowLeft, ArrowRight, Document, Refresh, ZoomIn, ZoomOut } from "@element-plus/icons-vue"
import * as pdfjsLib from "pdfjs-dist"
import pdfWorkerUrl from "pdfjs-dist/build/pdf.worker.min.mjs?url"

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfWorkerUrl

interface Props {
  source?: Blob | ArrayBuffer | string | null
  fileName?: string
  loading?: boolean
  errorMessage?: string
}

const props = withDefaults(defineProps<Props>(), {
  source: null,
  fileName: "劳动合同文件.pdf",
  loading: false,
  errorMessage: ""
})

const emit = defineEmits<{
  retry: []
  loaded: [totalPages: number]
  pageChange: [page: number]
}>()

const canvasRef = ref<HTMLCanvasElement | null>(null)
const renderedWidth = ref(0)
const renderedHeight = ref(0)
const currentPage = ref(1)
const totalPages = ref(0)
const scale = ref(1.15)
const rendering = ref(false)
const internalError = ref("")

let pdfDoc: PDFDocumentProxy | null = null
let activeRenderTask: RenderTask | null = null
let renderSequence = 0
let canvasResizeObserver: ResizeObserver | null = null

/** 取消当前尚未完成的 PDF Canvas 渲染任务，避免并发 render 报错 */
async function cancelActiveRender() {
  if (!activeRenderTask) {
    return
  }
  const task = activeRenderTask
  activeRenderTask = null
  try {
    task.cancel()
    await task.promise
  } catch {
    // 忽略 pdf.js 主动取消引发的 RenderingCancelledException
  }
}

/** 同步 Canvas 在页面上的实际 CSS 显示尺寸供叠加层对齐 */
function syncRenderedMetrics() {
  const canvas = canvasRef.value
  if (!canvas) {
    renderedWidth.value = 0
    renderedHeight.value = 0
    return
  }
  const rect = canvas.getBoundingClientRect()
  renderedWidth.value = Math.round(rect.width)
  renderedHeight.value = Math.round(rect.height)
}

/** 销毁当前已加载的 PDF 文档实例 */
function destroyPdfDoc() {
  if (activeRenderTask) {
    try {
      activeRenderTask.cancel()
    } catch {
      // 忽略取消异常
    }
    activeRenderTask = null
  }
  if (pdfDoc) {
    pdfDoc.destroy()
    pdfDoc = null
  }
}

/** 将指定页码渲染到预览 Canvas */
async function renderPage(pageNum: number) {
  if (!pdfDoc || !canvasRef.value) {
    return
  }

  const seq = ++renderSequence
  await cancelActiveRender()
  if (seq !== renderSequence || !pdfDoc || !canvasRef.value) {
    return
  }

  rendering.value = true
  internalError.value = ""
  try {
    const page = await pdfDoc.getPage(pageNum)
    if (seq !== renderSequence || !canvasRef.value) {
      return
    }
    const viewport = page.getViewport({ scale: scale.value })
    const canvas = canvasRef.value
    const context = canvas.getContext("2d")
    if (!context) {
      return
    }

    // 同步画布像素尺寸并执行单任务串行渲染
    canvas.width = viewport.width
    canvas.height = viewport.height
    const renderTask = page.render({
      canvasContext: context,
      viewport
    })
    activeRenderTask = renderTask
    await renderTask.promise
    if (activeRenderTask === renderTask) {
      activeRenderTask = null
    }
    if (seq !== renderSequence) {
      return
    }
    await nextTick()
    syncRenderedMetrics()
    emit("pageChange", pageNum)
  } catch (err) {
    if (err instanceof Error && err.name === "RenderingCancelledException") {
      return
    }
    if (seq === renderSequence) {
      internalError.value = err instanceof Error ? err.message : "PDF 页面渲染失败"
    }
  } finally {
    if (seq === renderSequence) {
      rendering.value = false
    }
  }
}

/** 加载传入的 PDF Blob、ArrayBuffer 或 URL */
async function loadPdfSource() {
  destroyPdfDoc()
  internalError.value = ""
  totalPages.value = 0
  currentPage.value = 1

  if (!props.source) {
    return
  }

  rendering.value = true
  try {
    let dataInput: Uint8Array | string
    if (props.source instanceof Blob) {
      const arrayBuffer = await props.source.arrayBuffer()
      dataInput = new Uint8Array(arrayBuffer)
    } else if (props.source instanceof ArrayBuffer) {
      dataInput = new Uint8Array(props.source)
    } else {
      dataInput = props.source
    }

    // 使用 pdfjs-dist 解析 PDF 文档对象
    const loadingTask = typeof dataInput === "string"
      ? pdfjsLib.getDocument(dataInput)
      : pdfjsLib.getDocument({ data: dataInput })

    pdfDoc = await loadingTask.promise
    totalPages.value = pdfDoc.numPages
    emit("loaded", totalPages.value)
    await nextTick()

    // 若监听 @loaded 的父组件已主动跳转到目标页，则不再重复渲染第 1 页
    if (currentPage.value === 1) {
      await renderPage(1)
    }
  } catch (err) {
    internalError.value = err instanceof Error ? err.message : "无法解析该 PDF 文件，请确认后端返回合法 PDF 流"
  } finally {
    rendering.value = false
  }
}

/** 切换至上一页 */
function prevPage() {
  if (currentPage.value <= 1) {
    return
  }
  currentPage.value -= 1
  renderPage(currentPage.value)
}

/** 切换至下一页 */
function nextPage() {
  if (currentPage.value >= totalPages.value) {
    return
  }
  currentPage.value += 1
  renderPage(currentPage.value)
}

/** 跳转到指定页码（1-based） */
async function goToPage(pageNum: number) {
  if (!pdfDoc || totalPages.value === 0) {
    return
  }
  const safePage = Math.max(1, Math.min(pageNum, totalPages.value))
  if (safePage === currentPage.value && renderedWidth.value > 0) {
    return
  }
  currentPage.value = safePage
  await renderPage(safePage)
}

/** 调整预览缩放比例 */
function adjustScale(delta: number) {
  const nextScale = Number((scale.value + delta).toFixed(2))
  if (nextScale < 0.6 || nextScale > 2.4) {
    return
  }
  scale.value = nextScale
  renderPage(currentPage.value)
}

defineExpose({
  goToPage,
  currentPage,
  totalPages
})

watch(() => props.source, () => {
  loadPdfSource()
}, { immediate: true })

onMounted(() => {
  if (typeof ResizeObserver !== "undefined") {
    canvasResizeObserver = new ResizeObserver(() => {
      syncRenderedMetrics()
    })
    if (canvasRef.value) {
      canvasResizeObserver.observe(canvasRef.value)
    }
  }
})

watch(canvasRef, (el, prev) => {
  if (!canvasResizeObserver) {
    return
  }
  if (prev) {
    canvasResizeObserver.unobserve(prev)
  }
  if (el) {
    canvasResizeObserver.observe(el)
  }
})

onBeforeUnmount(() => {
  if (canvasResizeObserver) {
    canvasResizeObserver.disconnect()
    canvasResizeObserver = null
  }
  destroyPdfDoc()
})
</script>

<template>
  <div class="pdf-previewer">
    <div class="pdf-toolbar">
      <div class="pdf-title">
        <el-icon><Document /></el-icon>
        <span>{{ fileName }}</span>
      </div>
      <div class="pdf-controls">
        <el-button-group size="small">
          <el-button
            :icon="ArrowLeft"
            aria-label="上一页"
            :disabled="currentPage <= 1 || totalPages === 0"
            @click="prevPage"
          />
          <el-button disabled>
            {{ totalPages > 0 ? `${currentPage} / ${totalPages}` : "0 / 0" }}
          </el-button>
          <el-button
            :icon="ArrowRight"
            aria-label="下一页"
            :disabled="currentPage >= totalPages || totalPages === 0"
            @click="nextPage"
          />
        </el-button-group>
        <el-button-group size="small">
          <el-button
            :icon="ZoomOut"
            aria-label="缩小"
            :disabled="totalPages === 0"
            @click="adjustScale(-0.15)"
          />
          <el-button disabled>
            {{ Math.round(scale * 100) }}%
          </el-button>
          <el-button
            :icon="ZoomIn"
            aria-label="放大"
            :disabled="totalPages === 0"
            @click="adjustScale(0.15)"
          />
        </el-button-group>
      </div>
    </div>

    <div v-loading="loading || rendering" class="pdf-viewport">
      <template v-if="errorMessage || internalError">
        <el-empty :description="errorMessage || internalError">
          <el-button type="primary" :icon="Refresh" @click="emit('retry')">
            重新加载合同 PDF
          </el-button>
        </el-empty>
      </template>
      <template v-else-if="!source">
        <el-empty description="暂未获取到可预览的合同 PDF 文件流" />
      </template>
      <div v-else class="pdf-page-stage">
        <canvas ref="canvasRef" class="pdf-canvas" />
        <div
          v-if="totalPages > 0"
          class="pdf-overlay-layer"
        >
          <slot
            name="overlay"
            :page="currentPage"
            :width="renderedWidth"
            :height="renderedHeight"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.pdf-previewer {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--z-border);
  border-radius: var(--z-radius);
  overflow: hidden;
  background-color: var(--z-surface);
  height: 100%;
}

.pdf-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--z-border);
  background-color: var(--z-table-head-bg);
}

.pdf-title {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--z-ink);

  span {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.pdf-controls {
  display: flex;
  align-items: center;
  gap: 8px;
}

.pdf-viewport {
  flex: 1;
  min-height: 460px;
  max-height: 680px;
  overflow: auto;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  padding: 18px;
  background-color: var(--z-canvas-bg);
}

.pdf-page-stage {
  position: relative;
  display: inline-block;
  line-height: 0;
  max-width: 100%;
}

.pdf-canvas {
  display: block;
  background-color: var(--z-paper-bg);
  border: 1px solid var(--z-paper-border);
  box-shadow: 0 4px 16px rgba(15, 23, 42, 0.12);
  border-radius: 4px;
  max-width: 100%;
}

.pdf-overlay-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}
</style>
