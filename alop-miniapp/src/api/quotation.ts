import { request } from '@/utils/request'

export const getQuotation = (id: string | number) =>
  request<any>({ url: `/api/app/v1/quotations/${id}`, method: 'GET' })
