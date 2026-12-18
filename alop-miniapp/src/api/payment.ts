import { request } from '@/utils/request'

export const createPayment = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/payments', method: 'POST', data })

export const getPayment = (paymentNo: string | number) =>
  request<any>({ url: `/api/app/v1/payments/${paymentNo}`, method: 'GET' })

export const createPaymentAttempt = (paymentNo: string | number, data: Record<string, any>) =>
  request<any>({ url: `/api/app/v1/payments/${paymentNo}/attempts`, method: 'POST', data })
