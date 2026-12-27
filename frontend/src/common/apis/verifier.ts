import type { PageQuery, PageResult, VerifyRecordItem, VerifyResponseItem } from "@@/types/domain"
import { request } from "@/http/axios"

/** 合同文件验真可选定位参数（支持业务合同编号或数字合同 ID 反查） */
export interface VerifyFileOptions {
  contractNo?: string
  contractId?: number
}

/** 构造文件验真接口的查询参数，仅携带非空有效字段 */
function buildVerifyFileParams(options?: VerifyFileOptions | number) {
  if (typeof options === "number") {
    return {
      contractId: options
    }
  }

  // 按需组装 contractNo 与 contractId，避免传递空字符串或无效 ID
  const params: Record<string, string | number> = {}
  const trimmedContractNo = options?.contractNo?.trim()
  if (trimmedContractNo) {
    params.contractNo = trimmedContractNo
  }

  if (options?.contractId !== undefined && Number.isInteger(options.contractId) && options.contractId > 0) {
    params.contractId = options.contractId
  }

  return Object.keys(params).length > 0 ? params : undefined
}

/** 上传合同 PDF 文件执行链上哈希比对验真（登录态接口） */
export function verifyContractFileApi(file: File, options?: VerifyFileOptions | number) {
  const formData = new FormData()
  formData.append("file", file)

  // 解析可选的合同编号或数字合同 ID 参数
  const params = buildVerifyFileParams(options)

  return request<ApiResponseData<VerifyResponseItem>>({
    url: "/verify/file",
    method: "post",
    params,
    data: formData
  })
}

/** 公开上传合同 PDF 文件执行链上哈希比对验真（免登录公开接口） */
export function verifyPublicContractFileApi(file: File, options?: VerifyFileOptions | number) {
  const formData = new FormData()
  formData.append("file", file)

  // 解析可选的合同编号或数字合同 ID 参数
  const params = buildVerifyFileParams(options)

  return request<ApiResponseData<VerifyResponseItem>>({
    url: "/verify/public/file",
    method: "post",
    skipOrgHeader: true,
    params,
    data: formData
  })
}

/** 分页查询历史验真记录（可选按 contractId 过滤） */
export function getVerifyRecordsApi(params: Pick<PageQuery, "pageNum" | "pageSize"> & { contractId?: number }) {
  return request<ApiResponseData<PageResult<VerifyRecordItem>>>({
    url: "/verify/records",
    method: "get",
    params,
    silentError: true
  })
}
