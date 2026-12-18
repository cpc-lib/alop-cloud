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

export const paymentApi = {
  createPayment: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/payments', { method: 'POST', body: JSON.stringify(payload) }),
  getPayment: (paymentNo: string) =>
    apiRequest(`/api/admin/v1/payments/${encodeURIComponent(paymentNo)}`, { method: 'GET' }),
  providerQuery: (paymentNo: string) =>
    apiRequest(`/api/admin/v1/payments/${encodeURIComponent(paymentNo)}/provider-query`, { method: 'POST' }),
  closePayment: (paymentNo: string) =>
    apiRequest(`/api/admin/v1/payments/${encodeURIComponent(paymentNo)}/close`, { method: 'POST' }),
  createRefund: (paymentNo: string, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/payments/${encodeURIComponent(paymentNo)}/refunds`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  createMerchant: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/payment-merchants', { method: 'POST', body: JSON.stringify(payload) }),
};

export const invoiceTaxApi = {
  applyInvoice: financeApi.applyInvoice,
  submitApplication: (applicationId: number, version = 0) =>
    apiRequest(`/api/admin/v1/invoice-applications/${applicationId}/submit`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
  redFlush: (invoiceId: number, redInvoiceNo: string, version = 0) =>
    apiRequest(`/api/admin/v1/invoices/${invoiceId}/red-flush?version=${version}&redInvoiceNo=${encodeURIComponent(redInvoiceNo)}`, {
      method: 'POST',
    }),
  listTaxRules: () => apiRequest('/api/admin/v1/tax/rules', { method: 'GET' }),
  createTaxRule: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/tax/rules', { method: 'POST', body: JSON.stringify(payload) }),
  publishTaxRule: (ruleId: number, version = 0) =>
    apiRequest(`/api/admin/v1/tax/rules/${ruleId}/publish`, {
      method: 'POST',
      body: JSON.stringify({ version, reason: 'Published via Admin UI' }),
    }),
  resolveTaxRate: financeApi.resolveTaxRate,
};

export const apOwnerApi = {
  listSuppliers: () => apiRequest('/api/admin/v1/suppliers', { method: 'GET' }),
  createSupplier: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/suppliers', { method: 'POST', body: JSON.stringify(payload) }),
  listPayables: () => apiRequest('/api/admin/v1/payables', { method: 'GET' }),
  createPaymentRequest: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/payment-requests', { method: 'POST', body: JSON.stringify(payload) }),
  executePaymentRequest: (requestId: number) =>
    apiRequest(`/api/admin/v1/ap/payment-requests/${requestId}/execute`, { method: 'POST' }),
  listOwners: () => apiRequest('/api/admin/v1/property-owners', { method: 'GET' }),
  createOwner: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/property-owners', { method: 'POST', body: JSON.stringify(payload) }),
  listSettlements: () => apiRequest('/api/admin/v1/owner-settlements', { method: 'GET' }),
  createSettlement: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/owner-settlements', { method: 'POST', body: JSON.stringify(payload) }),
  approveSettlement: (batchId: number, version = 0) =>
    apiRequest(`/api/admin/v1/owner-settlements/${batchId}/approve`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
};
