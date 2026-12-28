import { API_BASE_URL } from '@/config/env'
import { request } from '@/utils/request'
import { getToken } from '@/utils/token'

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

export interface InvoiceFileLinksView {
  invoiceId: number
  invoiceNo: string
  provider: string
  providerSerialNo: string | null
  pdfUrl: string | null
  ofdUrl: string | null
  xmlUrl: string | null
  imgUrls: string | null
  proxyPdfPath: string
  urlSource: string | null
  syncedAt: string | null
}

export const listInvoices = () =>
  request<any>({ url: '/api/app/v1/invoices/me', method: 'GET' })

export const getInvoiceDownloadUrl = (invoiceId: number | string) =>
  request<InvoiceFileLinksView>({
    url: `/api/app/v1/invoices/${invoiceId}/download-url`,
    method: 'GET'
  })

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

export async function downloadInvoicePdf(
  invoiceId: number | string,
  invoiceNo?: string
): Promise<{ source: string | null; officialPdfUrl: string | null }> {
  const url = `${API_BASE_URL}/api/app/v1/invoices/${invoiceId}/pdf`
  const token = getToken()
  const tenantId = uni.getStorageSync('alop_tenant_id')
  const headers: Record<string, string> = {
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...(token && tenantId ? { 'X-Tenant-Id': String(tenantId) } : {})
  }
  const safeName = `${(invoiceNo || `invoice-${invoiceId}`).replace(/[^A-Za-z0-9._-]/g, '_')}.pdf`

  // #ifdef H5
  const resp = await fetch(url, { method: 'GET', headers })
  if (!resp.ok) {
    throw new Error(`下载发票 PDF 失败 (HTTP ${resp.status})`)
  }
  const source = resp.headers.get('X-Invoice-Pdf-Source')
  const officialPdfUrl = resp.headers.get('X-Nuonuo-Pdf-Url')
  const blob = await resp.blob()
  const objectUrl = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = objectUrl
  link.download = safeName
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(objectUrl), 2000)
  return { source, officialPdfUrl }
  // #endif

  // #ifndef H5
  return await new Promise<{ source: string | null; officialPdfUrl: string | null }>((resolve, reject) => {
    uni.downloadFile({
      url,
      header: headers,
      success: (res) => {
        if (res.statusCode !== 200 || !res.tempFilePath) {
          reject(new Error(`下载发票 PDF 失败 (HTTP ${res.statusCode})`))
          return
        }
        uni.openDocument({
          filePath: res.tempFilePath,
          fileType: 'pdf',
          showMenu: true,
          success: () => resolve({ source: null, officialPdfUrl: null }),
          fail: (e) => reject(new Error(e?.errMsg || '打开 PDF 失败'))
        })
      },
      fail: (err) => reject(new Error(err?.errMsg || '网络错误，无法下载 PDF'))
    })
  })
  // #endif
}
