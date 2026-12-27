import type { DashboardSummary } from "@@/types/domain"
import { request } from "@/http/axios"

/** 获取当前组织概览看板聚合统计指标 */
export function getDashboardSummaryApi() {
  return request<ApiResponseData<DashboardSummary>>({
    url: "/dashboard/summary",
    method: "get",
    silentError: true
  })
}
