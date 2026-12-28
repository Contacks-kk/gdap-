import type { SealItem } from "@@/types/domain"
import { request } from "@/http/axios"

export interface CreateSealPayload {
  sealName: string
  sealType?: string
  sourceType?: "UPLOAD" | "HANDWRITTEN"
  sealNo?: string
  imageBase64?: string
  sealImagePath?: string
  isDefault?: boolean
}

/** 查询当前组织电子印章列表 */
export function getSealsApi() {
  return request<ApiResponseData<SealItem[]>>({
    url: "/org/seals",
    method: "get",
    silentError: true
  })
}

/** 新增当前组织电子印章 */
export function createSealApi(data: CreateSealPayload) {
  return request<ApiResponseData<SealItem>>({
    url: "/org/seals",
    method: "post",
    data
  })
}

/** 以鉴权 blob 方式拉取当前组织电子印章真实预览图片 */
export function getSealImageBlobApi(sealId: number | string) {
  return request<Blob>({
    url: `/org/seals/${sealId}/image`,
    method: "get",
    responseType: "blob",
    silentError: true
  })
}

/** 更新电子印章启用/停用状态 */
export function updateSealStatusApi(sealId: number | string, status: number | string) {
  return request<ApiResponseData<SealItem>>({
    url: `/org/seals/${sealId}/status`,
    method: "put",
    data: {
      status
    }
  })
}
