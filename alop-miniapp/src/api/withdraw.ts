import { request } from '@/utils/request'

export type WithdrawSourceType =
  | 'DEPOSIT_REFUND'
  | 'OVERPAYMENT_REFUND'
  | 'TECHNICIAN_COMMISSION'
  | 'OWNER_SETTLEMENT'

export type WithdrawChannel =
  | 'WECHAT_REFUND'
  | 'ALIPAY_REFUND'
  | 'WECHAT_TRANSFER'
  | 'ALIPAY_TRANSFER'
  | 'BANK_FALLBACK'

export interface WithdrawOrderItem {
  id: number
  withdrawNo: string
  sourceType: WithdrawSourceType
  sourceId: number
  channel: WithdrawChannel
  amount: number
  currency: string
  payeeName: string | null
  payeeAccountMasked: string | null
  payeeBankName: string | null
  status: string
  providerBillNo: string | null
  failReason: string | null
  version: number
  createdAt: string
}

export const withdrawApi = {
  create: (payload: {
    withdrawNo: string
    sourceType: WithdrawSourceType
    sourceId: number
    channel: WithdrawChannel
    amount: number
    currency?: string
    payeeName?: string
    payeeAccount?: string
    payeeBankName?: string
    originalPaymentNo?: string
  }) =>
    request<WithdrawOrderItem>({
      url: '/api/app/v1/withdraws',
      method: 'POST',
      data: payload,
    }),
  listMine: () =>
    request<{ items: WithdrawOrderItem[] }>({
      url: '/api/app/v1/withdraws/me',
      method: 'GET',
    }),
  confirmReceipt: (withdrawId: number, version: number) =>
    request<WithdrawOrderItem>({
      url: `/api/app/v1/withdraws/${withdrawId}/confirm-receipt`,
      method: 'POST',
      data: { version },
    }),
}
