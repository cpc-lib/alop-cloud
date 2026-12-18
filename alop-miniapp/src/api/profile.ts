import { request } from '@/utils/request'

export interface UpdateAppProfilePayload {
  displayName?: string
  phone?: string
  email?: string
  avatarUrl?: string
}

export const getProfile = () =>
  request<any>({ url: '/api/app/v1/me', method: 'GET' })

export const updateProfile = (data: UpdateAppProfilePayload) =>
  request<any>({ url: '/api/app/v1/me/profile', method: 'PUT', data })
