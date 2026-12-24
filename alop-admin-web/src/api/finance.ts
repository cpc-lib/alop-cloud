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
  createWithdrawFromPaymentRequest: (
    requestId: number,
    payload: {
      applicantUserId: number;
      sourceType: 'TECHNICIAN_COMMISSION' | 'OWNER_SETTLEMENT';
      channel: 'WECHAT_TRANSFER' | 'ALIPAY_TRANSFER' | 'BANK_FALLBACK';
      merchantMode?: 'TENANT_DIRECT' | 'PLATFORM_MANAGED';
      credentialRef?: string;
      amount: number;
      currency?: string;
      payeeName: string;
      payeeAccount: string;
      payeeBankName?: string;
    }
  ) =>
    apiRequest(`/api/admin/v1/ap/payment-requests/${requestId}/create-withdraw`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};

export interface ReconciliationOverview {
  latestBatchStatus: string;
  latestStatementDate: string | null;
  totalChannelCount: number;
  totalLocalCount: number;
  matchedCount: number;
  matchRatePercent: number;
  openExceptionCount: number;
  criticalExceptionCount: number;
}

export interface ReconciliationBatch {
  id: number;
  batchNo: string;
  channel: string;
  statementDate: string;
  status: string;
  totalChannelCount: number;
  totalLocalCount: number;
  matchedCount: number;
  exceptionCount: number;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface ReconciliationItem {
  id: number;
  batchId: number;
  channelTradeNo: string | null;
  paymentNo: string | null;
  channelAmount: number | null;
  localAmount: number | null;
  diffAmount: number | null;
  channelStatus: string | null;
  localStatus: string | null;
  resultType: string;
  exceptionId: number | null;
}

export interface ReconciliationException {
  id: number;
  exceptionNo: string;
  exceptionType: string;
  severity: string;
  businessType: string | null;
  businessId: number | null;
  channelPayload: string | null;
  localPayload: string | null;
  status: string;
  resolutionType: string | null;
  resolutionReason: string | null;
  resolvedBy: number | null;
  resolvedAt: string | null;
}

export const reconciliationApi = {
  getOverview: () =>
    apiRequest<ReconciliationOverview>('/api/admin/v1/reconciliation/overview', { method: 'GET' }),
  listBatches: (params?: { channel?: string; statementDate?: string; status?: string }) => {
    const qs = new URLSearchParams();
    if (params?.channel) qs.set('channel', params.channel);
    if (params?.statementDate) qs.set('statementDate', params.statementDate);
    if (params?.status) qs.set('status', params.status);
    const suffix = qs.toString() ? `?${qs.toString()}` : '';
    return apiRequest<{ items: ReconciliationBatch[] }>(`/api/admin/v1/reconciliation/batches${suffix}`, { method: 'GET' });
  },
  executeBatch: (channel: string, statementDate: string) =>
    apiRequest<ReconciliationBatch>('/api/admin/v1/reconciliation/batches/execute', {
      method: 'POST',
      body: JSON.stringify({ channel, statementDate }),
    }),
  listBatchItems: (batchId: number, resultType?: string) => {
    const suffix = resultType ? `?resultType=${encodeURIComponent(resultType)}` : '';
    return apiRequest<{ items: ReconciliationItem[] }>(
      `/api/admin/v1/reconciliation/batches/${batchId}/items${suffix}`,
      { method: 'GET' }
    );
  },
  listExceptions: (params?: { status?: string; severity?: string }) => {
    const qs = new URLSearchParams();
    if (params?.status) qs.set('status', params.status);
    if (params?.severity) qs.set('severity', params.severity);
    const suffix = qs.toString() ? `?${qs.toString()}` : '';
    return apiRequest<{ items: ReconciliationException[] }>(
      `/api/admin/v1/reconciliation/exceptions${suffix}`,
      { method: 'GET' }
    );
  },
  resolveException: (exceptionId: number, resolutionType: string, resolutionReason: string) =>
    apiRequest<ReconciliationException>(
      `/api/admin/v1/reconciliation/exceptions/${exceptionId}/resolve`,
      {
        method: 'POST',
        body: JSON.stringify({ resolutionType, resolutionReason }),
      }
    ),
  runFiveLayerCheck: (statementDate: string) =>
    apiRequest<{
      statementDate: string;
      l3CollectionAllocationMismatches: number;
      l4InvoiceQuotaMismatches: number;
      l5LedgerImbalances: number;
      balanced: boolean;
      totalExceptionsRecorded: number;
      exceptionNos: string[];
    }>('/api/admin/v1/reconciliation/five-layer/check', {
      method: 'POST',
      body: JSON.stringify({ statementDate }),
    }),
  pullStatement: (payload: {
    channel: string;
    merchantMode: string;
    merchantId: string;
    credentialRef: string;
    statementDate: string;
  }) =>
    apiRequest<{
      statementId: number;
      channel: string;
      statementDate: string;
      sha256Hex: string;
      archiveBucket: string | null;
      archiveObjectKey: string | null;
      importedCount: number;
      skippedCount: number;
      status: string;
    }>('/api/admin/v1/reconciliation/statements/pull', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  checkPayouts: (payload: {
    channel: string;
    statementDate: string;
    localPayouts: Array<{
      withdrawNo: string;
      channel: string;
      amount: number;
      status: string;
      providerBillNo?: string | null;
    }>;
  }) =>
    apiRequest<{
      channel: string;
      statementDate: string;
      matchedCount: number;
      mismatchCount: number;
      channelOnlyCount: number;
      localOnlyCount: number;
      unknownStaleCount: number;
      balanced: boolean;
      exceptionNos: string[];
    }>('/api/admin/v1/reconciliation/payouts/check', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};

export interface WithdrawAdminItem {
  id: number;
  withdrawNo: string;
  applicantUserId: number;
  sourceType: string;
  sourceId: number;
  channel: string;
  merchantMode: string;
  credentialRef: string | null;
  amount: number;
  currency: string;
  payeeName: string | null;
  payeeAccountMasked: string | null;
  payeeBankName: string | null;
  status: string;
  providerBillNo: string | null;
  failReason: string | null;
  version: number;
  createdAt: string;
}

export const withdrawAdminApi = {
  list: (status?: string) => {
    const suffix = status ? `?status=${encodeURIComponent(status)}` : '';
    return apiRequest<{ items: WithdrawAdminItem[] }>(`/api/admin/v1/withdraws${suffix}`, { method: 'GET' });
  },
  dispatch: (withdrawId: number, version: number, rawPayeeAccount?: string) =>
    apiRequest<WithdrawAdminItem>(`/api/admin/v1/withdraws/${withdrawId}/dispatch`, {
      method: 'POST',
      body: JSON.stringify({ version, rawPayeeAccount: rawPayeeAccount || undefined }),
    }),
  reconcileUnknown: (withdrawId: number, version: number) =>
    apiRequest<WithdrawAdminItem>(`/api/admin/v1/withdraws/${withdrawId}/reconcile-unknown`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
};
