import { API_BASE_URL } from '@/config/env'
import { clearToken, getToken } from '@/utils/token'
import type { ApiResponse } from '@/types/api'

export interface AlopRequestOptions extends UniApp.RequestOptions {
  /** When true, 401/503 responses do not force-redirect guest visitors to the login page. */
  allowAnonymous?: boolean
}

export async function request<T>(options: AlopRequestOptions): Promise<T> {
  const { allowAnonymous = false, ...uniOptions } = options
  const token = getToken()
  const tenantId = uni.getStorageSync('alop_tenant_id')
  const method = (uniOptions.method || 'GET').toUpperCase()
  const isCommand = method === 'POST' || method === 'PUT' || method === 'DELETE'
  const idemKey = `app-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`

  const response = await uni.request({
    ...uniOptions,
    dataType: 'text',
    url: uniOptions.url.startsWith('http') ? uniOptions.url : `${API_BASE_URL}${uniOptions.url}`,
    header: {
      ...(isCommand ? { 'Idempotency-Key': idemKey } : {}),
      ...uniOptions.header,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(token && tenantId ? { 'X-Tenant-Id': String(tenantId) } : {})
    }
  })

  const rawData = response.data
  const body = (typeof rawData === 'string' && rawData.trim().startsWith('{')
    ? JSON.parse(rawData.replace(/([:\[,]\s*)(-?\d{16,})(?=\s*[,}\]])/g, '$1"$2"'))
    : rawData) as ApiResponse<T>
  if (response.statusCode === 401) {
    if (!allowAnonymous) {
      clearSessionAndLogin()
    }
    throw new Error('请先登录后操作')
  }
  if (response.statusCode < 200 || response.statusCode >= 300 || String(body?.code) !== '0') {
    throw new Error(body?.message || '请求失败')
  }
  return body.data
}

function clearSessionAndLogin() {
  clearToken()
  uni.removeStorageSync('alop_tenant_id')
  uni.navigateTo({ url: '/pages/login/index' })
}
