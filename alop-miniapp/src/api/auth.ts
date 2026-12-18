import { request } from '@/utils/request'

export interface LoginPayload {
  account: string
  password: string
  tenantCode?: string
}

export const login = (data: LoginPayload) =>
  request<any>({ url: '/api/admin/v1/auth/login', method: 'POST', data })

export const logout = () =>
  request<void>({ url: '/api/admin/v1/auth/logout', method: 'POST' })

export const me = () =>
  request<any>({ url: '/api/admin/v1/auth/me', method: 'GET' })
