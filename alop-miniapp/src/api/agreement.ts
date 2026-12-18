import { request } from '@/utils/request'

export const listAgreements = () =>
  request<any>({ url: '/api/app/v1/agreements/me', method: 'GET' })

export const getAgreement = (id: string | number) =>
  request<any>({ url: `/api/app/v1/agreements/${id}`, method: 'GET' })

export const signAgreement = (id: string | number, data: Record<string, any>) =>
  request<any>({ url: `/api/app/v1/agreements/${id}/sign`, method: 'POST', data })

export const getHandover = (handoverId: string | number) =>
  request<any>({ url: `/api/app/v1/handovers/${handoverId}`, method: 'GET' })
