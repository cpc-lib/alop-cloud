import { request } from '@/utils/request'

export const listWorkOrders = () =>
  request<any>({ url: '/api/app/v1/work-orders/me', method: 'GET' })

export const getWorkOrder = (workOrderId: string | number) =>
  request<any>({ url: `/api/app/v1/work-orders/${workOrderId}`, method: 'GET' })

export const createWorkOrder = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/work-orders', method: 'POST', data })
