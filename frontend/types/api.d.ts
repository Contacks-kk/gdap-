/** 所有后端 Result<T> 接口的标准响应包装格式 */
interface ApiResponseData<T> {
  code: number
  data: T
  message: string
  timestamp?: string
  traceId?: string | null
}
