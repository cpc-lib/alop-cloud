import { request } from '@/utils/request'

export const listAgreements = () =>
  request<any>({ url: '/api/app/v1/agreements/me', method: 'GET' })

export const getAgreement = (id: string | number) =>
  request<any>({ url: `/api/app/v1/agreements/${id}`, method: 'GET' })

export const signAgreement = (id: string | number, data: Record<string, any>) =>
  request<any>({ url: `/api/app/v1/agreements/${id}/sign`, method: 'POST', data })

export const getHandover = (handoverId: string | number) =>
  request<any>({ url: `/api/app/v1/handovers/${handoverId}`, method: 'GET' })

export const listHandoverItems = (handoverId: string | number) =>
  request<{ items: any[] }>({ url: `/api/app/v1/handovers/${handoverId}/items`, method: 'GET' })

export const listAgreementHandovers = (agreementId: string | number) =>
  request<{ items: any[] }>({ url: `/api/app/v1/agreements/${agreementId}/handovers`, method: 'GET' })

export const confirmHandover = (
  handoverId: string | number,
  data?: { signedFileId?: number; remark?: string }
) =>
  request<any>({ url: `/api/app/v1/handovers/${handoverId}/confirm`, method: 'POST', data: data || {} })

export const getRenewalOverview = (agreementId: string | number) =>
  request<any>({ url: `/api/app/v1/agreements/${agreementId}/renewal`, method: 'GET' })

export const submitRenewalDecision = (
  agreementId: string | number,
  data: { decision: 'RENEW_REQUESTED' | 'DECLINED'; reason?: string }
) =>
  request<any>({ url: `/api/app/v1/agreements/${agreementId}/renewal/decision`, method: 'POST', data })

export const submitCompetingBid = (
  agreementId: string | number,
  data: { bidMonthlyRent: number; proposedTermMonths?: number; remark?: string }
) =>
  request<any>({ url: `/api/app/v1/agreements/${agreementId}/prelisting/bids`, method: 'POST', data })

export const getMyDeposit = (agreementId: string | number) =>
  request<any>({ url: `/api/app/v1/security-deposits/${agreementId}`, method: 'GET' })

export const listMyDepositTransactions = (agreementId: string | number) =>
  request<{ items: any[] }>({ url: `/api/app/v1/security-deposits/${agreementId}/transactions`, method: 'GET' })
