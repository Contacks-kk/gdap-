import type { AuditLogItem, PageQuery, PageResult } from "@@/types/domain"
import { request } from "@/http/axios"

/** 分页查询系统操作审计日志 */
export function getAuditLogListApi(
  params: Pick<PageQuery, "pageNum" | "pageSize"> & {
    moduleName?: string
    contractId?: number
    permissionCode?: string
    bizType?: string
  }
) {
  return request<ApiResponseData<PageResult<AuditLogItem>>>({
    url: "/audit/logs",
    method: "get",
    params,
    silentError: true
  })
}
