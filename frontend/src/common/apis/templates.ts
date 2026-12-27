import type { ContractTemplateItem, SignFieldItem, TemplateDetailPayload, TemplateVersionItem } from "@@/types/domain"
import { request } from "@/http/axios"

export interface CreateTemplatePayload {
  templateCode: string
  templateName: string
  category?: string
  contentHtml: string
  variablesSchema?: string
}

export interface CreateTemplateVersionPayload {
  changeSummary?: string
  contentHtml: string
  variablesSchema?: string
  versionTag?: string
}

/** 查询当前组织合同模板列表 */
export function getTemplateListApi(params?: { keyword?: string }) {
  return request<ApiResponseData<ContractTemplateItem[]>>({
    url: "/templates",
    method: "get",
    params,
    silentError: true
  })
}

/** 创建合同模板 */
export function createTemplateApi(data: CreateTemplatePayload) {
  return request<ApiResponseData<TemplateDetailPayload>>({
    url: "/templates",
    method: "post",
    data
  })
}

/** 查询单个合同模板详情 */
export function getTemplateDetailApi(id: number | string) {
  return request<ApiResponseData<TemplateDetailPayload>>({
    url: `/templates/${id}`,
    method: "get",
    silentError: true
  })
}

/** 查询指定合同模板的全部版本历史 */
export function getTemplateVersionsApi(templateId: number | string) {
  return request<ApiResponseData<TemplateVersionItem[]>>({
    url: `/templates/${templateId}/versions`,
    method: "get",
    silentError: true
  })
}

/** 创建指定合同模板的新草稿修订版本 */
export function createTemplateVersionApi(templateId: number | string, data: CreateTemplateVersionPayload) {
  return request<ApiResponseData<TemplateVersionItem>>({
    url: `/templates/${templateId}/versions`,
    method: "post",
    data
  })
}

/** 发布模板版本并提交区块链哈希锚定 */
export function publishTemplateVersionApi(templateId: number | string, versionId: number | string) {
  return request<ApiResponseData<TemplateVersionItem>>({
    url: `/templates/${templateId}/versions/${versionId}/publish`,
    method: "post"
  })
}

/** 上传合同文件（PDF / 图片 / Word）创建 FILE 型模板及草稿 v1 */
export function uploadTemplateApi(formData: FormData) {
  return request<ApiResponseData<TemplateDetailPayload>>({
    url: "/templates/upload",
    method: "post",
    data: formData,
    headers: {
      "Content-Type": "multipart/form-data"
    }
  })
}

/** 上传合同文件创建已有模板的新草稿修订版本 */
export function uploadTemplateVersionApi(templateId: number | string, formData: FormData) {
  return request<ApiResponseData<TemplateVersionItem>>({
    url: `/templates/${templateId}/versions/upload`,
    method: "post",
    data: formData,
    headers: {
      "Content-Type": "multipart/form-data"
    }
  })
}

/** 保存草稿态模板版本上的归一化签名框/公章框坐标 */
export function saveTemplateSignFieldsApi(
  templateId: number | string,
  versionId: number | string,
  signFields: SignFieldItem[]
) {
  return request<ApiResponseData<TemplateVersionItem>>({
    url: `/templates/${templateId}/versions/${versionId}/sign-fields`,
    method: "put",
    data: signFields
  })
}

/** 下载指定模板版本文件二进制流 */
export function downloadTemplateVersionApi(templateId: number | string, versionId: number | string) {
  return request<Blob>({
    url: `/templates/${templateId}/versions/${versionId}/download`,
    method: "get",
    responseType: "blob",
    silentError: true
  })
}
