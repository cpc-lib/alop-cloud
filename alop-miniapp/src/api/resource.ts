import { request } from '@/utils/request'

export const listResources = (params?: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/resources', method: 'GET', data: params })

export const getResource = (id: string | number) =>
  request<any>({ url: `/api/app/v1/resources/${id}`, method: 'GET' })
