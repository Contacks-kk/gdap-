<script lang="ts" setup>
import type { TemplateDetailPayload } from "@@/types/domain"
import type { UploadFile } from "element-plus"
import { createTemplateApi, uploadTemplateApi } from "@@/apis/templates"
import { UploadFilled } from "@element-plus/icons-vue"

interface Props {
  modelValue: boolean
}

const props = defineProps<Props>()

const emit = defineEmits<{
  (e: "update:modelValue", value: boolean): void
  (e: "created", payload: TemplateDetailPayload): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: value => emit("update:modelValue", value)
})

const categoryOptions = [
  "入职合同",
  "实习协议",
  "保密协议",
  "兼职协议",
  "合作协议",
  "补充协议"
]

const createMode = ref<"FILE" | "HTML">("FILE")
const submitting = ref(false)
const selectedFile = ref<File | null>(null)
const form = reactive({
  templateCode: "",
  templateName: "",
  category: "入职合同",
  contentHtml: "",
  variablesSchema: "",
  changeSummary: ""
})

/** 重置新建合同原件表单 */
function resetForm() {
  createMode.value = "FILE"
  selectedFile.value = null
  form.templateCode = ""
  form.templateName = ""
  form.category = "入职合同"
  form.contentHtml = ""
  form.variablesSchema = ""
  form.changeSummary = ""
}

/** 捕获选中的合同原件文件并自动填充默认名称 */
function handleSelectCreateFile(uploadFile: UploadFile) {
  selectedFile.value = uploadFile.raw || null
  if (selectedFile.value && !form.templateName.trim()) {
    form.templateName = selectedFile.value.name.replace(/\.[^.]+$/, "")
  }
}

/** 提交新建合同原件（文件上传模式或兼容 HTML 模式） */
async function handleSubmit() {
  if (!form.templateCode.trim() || !form.templateName.trim()) {
    ElMessage.warning("请填写原件编码和原件名称")
    return
  }

  submitting.value = true
  try {
    if (createMode.value === "FILE") {
      if (!selectedFile.value) {
        ElMessage.warning("请上传合同原件文件（PDF / 图片 / Word）")
        return
      }

      const formData = new FormData()
      formData.append("templateCode", form.templateCode.trim())
      formData.append("templateName", form.templateName.trim())
      if (form.category.trim()) {
        formData.append("category", form.category.trim())
      }
      if (form.changeSummary.trim()) {
        formData.append("changeSummary", form.changeSummary.trim())
      }
      formData.append("file", selectedFile.value)

      const res = await uploadTemplateApi(formData)
      ElMessage.success("合同原件已上传，请继续在原文件上框选签署区域")
      visible.value = false
      if (res.data) {
        emit("created", res.data)
      }
      return
    }

    if (!form.contentHtml.trim()) {
      ElMessage.warning("请填写合同正文条款 HTML 内容")
      return
    }

    const res = await createTemplateApi({
      templateCode: form.templateCode.trim(),
      templateName: form.templateName.trim(),
      category: form.category.trim() || undefined,
      contentHtml: form.contentHtml.trim(),
      variablesSchema: form.variablesSchema.trim() || undefined
    })
    ElMessage.success("合同原件已创建")
    visible.value = false
    if (res.data) {
      emit("created", res.data)
    }
  } catch {
    // 拦截器已统一提示错误
  } finally {
    submitting.value = false
  }
}

watch(visible, (isOpen) => {
  if (isOpen) {
    resetForm()
  }
})
</script>

<template>
  <el-dialog v-model="visible" title="新增合同原件" width="640px" destroy-on-close>
    <el-radio-group v-model="createMode" size="small" class="mb-4">
      <el-radio-button value="FILE">
        上传原件文件（推荐）
      </el-radio-button>
      <el-radio-button value="HTML">
        HTML 文本模式（兼容）
      </el-radio-button>
    </el-radio-group>

    <el-form label-width="105px">
      <el-form-item label="原件编码" required>
        <el-input v-model="form.templateCode" placeholder="如 CTR-ENTRY-01" />
      </el-form-item>
      <el-form-item label="原件名称" required>
        <el-input v-model="form.templateName" placeholder="例如：标准入职协议" />
      </el-form-item>
      <el-form-item label="合同性质">
        <el-select
          v-model="form.category"
          filterable
          allow-create
          default-first-option
          clearable
          placeholder="选择或输入自定义合同性质"
          class="w-full"
        >
          <el-option v-for="item in categoryOptions" :key="item" :label="item" :value="item" />
        </el-select>
      </el-form-item>

      <template v-if="createMode === 'FILE'">
        <el-form-item label="原件文件" required>
          <el-upload
            drag
            :auto-upload="false"
            :limit="1"
            accept=".pdf,.png,.jpg,.jpeg,.docx,.doc,.rtf,.odt"
            :on-change="handleSelectCreateFile"
            :on-remove="() => selectedFile = null"
            class="w-full"
          >
            <el-icon class="el-icon--upload">
              <UploadFilled />
            </el-icon>
            <div class="el-upload__text">
              拖拽合同原件至此，或 <em>点击选取文件</em>
            </div>
            <template #tip>
              <div class="upload-tip">
                支持 PDF / PNG / JPG / JPEG（直接生成 PDF）；Word（.docx/.doc）依赖服务端 LibreOffice 无头转换，单文件最大 20MB。
              </div>
            </template>
          </el-upload>
        </el-form-item>
        <el-form-item label="版本说明">
          <el-input v-model="form.changeSummary" placeholder="选填，如：2026 标准版" />
        </el-form-item>
      </template>

      <template v-else>
        <el-form-item label="变量 Schema">
          <el-input
            v-model="form.variablesSchema"
            placeholder="JSON 或变量名清单（选填），如 employeeName, startDate"
          />
        </el-form-item>
        <el-form-item label="正文条款 HTML" required>
          <el-input
            v-model="form.contentHtml"
            type="textarea"
            :rows="7"
            placeholder="输入合同条款正文 HTML 内容"
          />
        </el-form-item>
      </template>
    </el-form>

    <template #footer>
      <el-button @click="visible = false">
        取消
      </el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">
        {{ createMode === "FILE" ? "上传并框选签署区" : "保存合同原件" }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style lang="scss" scoped>
.upload-tip {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--z-ink-muted);
}
</style>
