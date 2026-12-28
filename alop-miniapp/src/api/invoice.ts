import { request } from '@/utils/request'

export interface InvoiceableAllocationItem {
  allocationId: number
  collectionId: number
  collectionNo: string | null
  receivableId: number
  receivableNo: string
  agreementId: number
  billId: number
  chargeType: string
  dueDate: string | null
  currency: string
  allocatedAmount: number
  invoicedAmount: number
  remainingInvoiceableAmount: number
  allocatedAt: string | null
}

export interface CustomerInvoiceApplicationItem {
  applicationId: number
  applicationNo: string
  invoiceType: string
  title: string
  requestedAmount: number
  status: string
  submittedAt: string | null
}

export const listInvoices = () =>
  request<any>({ url: '/api/app/v1/invoices/me', method: 'GET' })

export const listMyInvoiceApplications = () =>
  request<CustomerInvoiceApplicationItem[]>({
    url: '/api/app/v1/invoices/applications/me',
    method: 'GET'
  })

export const listInvoiceableAllocations = () =>
  request<{ items: InvoiceableAllocationItem[] }>({
    url: '/api/app/v1/finance/invoiceable-allocations',
    method: 'GET'
  })

export const applyInvoice = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/invoices/applications', method: 'POST', data })
