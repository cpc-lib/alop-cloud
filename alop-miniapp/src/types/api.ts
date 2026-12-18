export interface ApiResponse<T> {
  code: string | number
  message: string
  data: T
  traceId?: string
}
