import { request } from '@/utils/request'

export const createViewing = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/viewings', method: 'POST', data })

export const listViewings = () =>
  request<any>({ url: '/api/app/v1/viewings/me', method: 'GET' })
