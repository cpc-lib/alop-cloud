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
  quoteApprovalStatus?: string | null
}

export interface WorkOrderVerificationSummary {
  workOrderId: number
  status: string
  rating: number
  comment: string
  verifiedAt: string | null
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
  verification?: WorkOrderVerificationSummary | null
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

export const rejectWorkOrderQuote = (workOrderId: string | number, version: number, reason: string) =>
  request<WorkOrderChargeSummary>({
    url: `/api/app/v1/work-orders/${workOrderId}/charge/reject-quote`,
    method: 'POST',
    data: { version, reason },
  })

export const verifyAndRateWorkOrder = (workOrderId: string | number, rating: number, comment: string) =>
  request<WorkOrderVerificationSummary>({
    url: `/api/app/v1/work-orders/${workOrderId}/verify-and-rate`,
    method: 'POST',
    data: { rating, comment },
  })

export interface TechnicianPoolItem {
  dispatchId: number
  workOrderId: number
  assigneeType: string
  status: string
  respondDeadlineAt: string | null
  warrantyDays: number
  version: number
}

export interface TechnicianDispatchItem {
  id: number
  workOrderId: number
  dispatchMode: string
  assigneeType: string
  assigneeId: number | null
  status: string
  acceptedAt: string | null
  arrivedAt: string | null
  completedAt: string | null
  checkinLat: number | null
  checkinLng: number | null
  beforeFileIds: string | null
  afterFileIds: string | null
  warrantyDays: number
  version: number
}

export const technicianApi = {
  listPool: () =>
    request<{ items: TechnicianPoolItem[] }>({
      url: '/api/app/v1/technician/dispatches/pool',
      method: 'GET',
    }),
  listMine: () =>
    request<{ items: TechnicianDispatchItem[] }>({
      url: '/api/app/v1/technician/dispatches/mine',
      method: 'GET',
    }),
  claim: (dispatchId: number, version: number, assigneeType = 'EXTERNAL_FREELANCER') =>
    request<TechnicianDispatchItem>({
      url: `/api/app/v1/technician/dispatches/${dispatchId}/claim`,
      method: 'POST',
      data: { version, assigneeType },
    }),
  checkin: (
    dispatchId: number,
    payload: { version: number; checkinLat: number; checkinLng: number; beforeFileIds: string },
  ) =>
    request<TechnicianDispatchItem>({
      url: `/api/app/v1/technician/dispatches/${dispatchId}/checkin`,
      method: 'POST',
      data: payload,
    }),
  complete: (dispatchId: number, payload: { version: number; afterFileIds: string }) =>
    request<{ dispatch: TechnicianDispatchItem; externalSettlementRequired: boolean }>({
      url: `/api/app/v1/technician/dispatches/${dispatchId}/complete`,
      method: 'POST',
      data: payload,
    }),
}
