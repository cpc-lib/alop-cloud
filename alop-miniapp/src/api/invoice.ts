import { request } from '@/utils/request'

export const listInvoices = () =>
  request<any>({ url: '/api/app/v1/invoices/me', method: 'GET' })

export const applyInvoice = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/invoices/applications', method: 'POST', data })
