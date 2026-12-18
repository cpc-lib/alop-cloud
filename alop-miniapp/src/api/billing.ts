import { request } from '@/utils/request'

export const listBills = () =>
  request<any>({ url: '/api/app/v1/bills/me', method: 'GET' })

export const getBill = (id: string | number) =>
  request<any>({ url: `/api/app/v1/bills/${id}`, method: 'GET' })
