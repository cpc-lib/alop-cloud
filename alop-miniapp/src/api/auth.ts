import { request } from '@/utils/request'

export interface LoginPayload {
  code?: string
  account?: string
  password?: string
  tenantCode?: string
}

export interface AppLoginResult {
  token: string
  tokenType?: string
  expiresIn?: number
  tenantId?: number
  memberships?: Array<{
    tenantId: number
    tenantCode: string
    tenantName: string
    status: string
    isDefault: boolean
  }>
}

export const login = (data: LoginPayload) =>
  request<AppLoginResult>({ url: '/api/app/v1/auth/login', method: 'POST', data })

export const logout = () =>
  request<void>({ url: '/api/admin/v1/auth/logout', method: 'POST' })

export const me = () =>
  request<any>({ url: '/api/app/v1/me', method: 'GET' })
