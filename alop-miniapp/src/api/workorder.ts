import { request } from '@/utils/request'

export const listWorkOrders = () =>
  request<any>({ url: '/api/app/v1/work-orders/me', method: 'GET' })

export const getWorkOrder = (workOrderId: string | number) =>
  request<any>({ url: `/api/app/v1/work-orders/${workOrderId}`, method: 'GET' })

export const createWorkOrder = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/work-orders', method: 'POST', data })

export interface WorkOrderChargeSummary {
  workOrderId: number
  chargeMode: 'FREE' | 'PAID'
  payerType: 'TENANT' | 'OWNER' | 'PLATFORM'
  responsibilityReason: string | null
  materialFee: number
  laborFee: number
  totalAmount: number
  currency: string
  paymentStatus: string
  billId: number | null
  userConfirmedAt: string | null
  version: number
}

export interface WorkOrderDispatchEvidence {
  status: string
  arrivedAt: string | null
  completedAt: string | null
  beforeFileIds: string | null
  afterFileIds: string | null
  warrantyDays: number
}

export interface WorkOrderBillingSummary {
  charge: WorkOrderChargeSummary | null
  dispatch: WorkOrderDispatchEvidence | null
}

export const getWorkOrderBillingSummary = (workOrderId: string | number) =>
  request<WorkOrderBillingSummary>({
    url: `/api/app/v1/work-orders/${workOrderId}/billing-summary`,
    method: 'GET',
  })

export const confirmWorkOrderQuote = (workOrderId: string | number, version: number) =>
  request<WorkOrderChargeSummary>({
    url: `/api/app/v1/work-orders/${workOrderId}/charge/confirm-quote`,
    method: 'POST',
    data: { version },
  })
