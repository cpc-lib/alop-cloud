import { apiRequest } from '@/api/client';

export const financeApi = {
  issueBill: (billId: number, version = 0) =>
    apiRequest(`/api/admin/v1/bills/${billId}/issue?version=${version}`, { method: 'POST' }),
  allocatePayment: (payload: {
    collectionId: number;
    collectionVersion: number;
    receivableId: number;
    receivableVersion: number;
    amount: number;
    currency: string;
  }) => apiRequest('/api/admin/v1/finance/allocations', { method: 'POST', body: JSON.stringify(payload) }),
  applyInvoice: (payload: {
    applicationNo: string;
    customerId: number;
    invoiceType: string;
    title: string;
    requestedAmount: number;
  }) => apiRequest('/api/admin/v1/invoices/applications', { method: 'POST', body: JSON.stringify(payload) }),
  resolveTaxRate: (jurisdictionCode: string, taxCategoryCode: string) =>
    apiRequest(`/api/admin/v1/tax/rules/effective-rate?jurisdictionCode=${encodeURIComponent(jurisdictionCode)}&taxCategoryCode=${encodeURIComponent(taxCategoryCode)}`, { method: 'GET' }),
};
