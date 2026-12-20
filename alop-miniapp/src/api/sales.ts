import { request } from '@/utils/request'

export interface AppSaleProgressItem {
  contractNo: string
  status: string
  filingStatus: string
  areaSettlementStatus: string
  escrowStatus: string
  plannedDeliveryDate: string
}

export function fetchMySaleProgress(): Promise<AppSaleProgressItem[]> {
  return request<AppSaleProgressItem[]>({
    url: '/api/app/v1/sales/progress',
    method: 'GET'
  })
}
