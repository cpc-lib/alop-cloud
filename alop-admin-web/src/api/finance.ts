import { apiDownloadBlob, apiRequest } from '@/api/client';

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

export interface InvoiceApplicationAdminItem {
  id: number;
  applicationNo: string;
  customerId: number;
  invoiceType: string;
  title: string;
  requestedAmount: number;
  status: string;
  submittedAt: string | null;
  version: number;
}

export interface InvoiceAdminItem {
  id: number;
  invoiceNo: string;
  applicationId: number;
  applicationNo: string | null;
  customerId: number | null;
  title: string | null;
  provider: string;
  invoiceType: string;
  blueOrRed: string;
  amount: number;
  taxAmount: number;
  status: string;
  issuedAt: string | null;
  version: number;
  providerSerialNo?: string | null;
  pdfUrl?: string | null;
  ofdUrl?: string | null;
  xmlUrl?: string | null;
  fileSyncedAt?: string | null;
}

export interface InvoiceFileLinksView {
  invoiceId: number;
  invoiceNo: string;
  provider: string;
  providerSerialNo: string | null;
  pdfUrl: string | null;
  ofdUrl: string | null;
  xmlUrl: string | null;
  imgUrls: string | null;
  proxyPdfPath: string;
  urlSource: string | null;
  syncedAt: string | null;
}

export interface IssuedBlueInvoiceAdminResult {
  invoiceId: number;
  invoiceNo: string;
  applicationId: number;
  invoiceType: string;
  amount: number;
  taxAmount: number;
  taxRate: number;
  provider: string;
  status: string;
}

export const invoiceTaxApi = {
  applyInvoice: financeApi.applyInvoice,
  listApplications: (status?: string) => {
    const qs = status ? `?status=${encodeURIComponent(status)}` : '';
    return apiRequest<{ items: InvoiceApplicationAdminItem[] }>(`/api/admin/v1/invoice-applications${qs}`, {
      method: 'GET',
    });
  },
  listInvoices: (status?: string) => {
    const qs = status ? `?status=${encodeURIComponent(status)}` : '';
    return apiRequest<{ items: InvoiceAdminItem[] }>(`/api/admin/v1/invoices${qs}`, {
      method: 'GET',
    });
  },
  issueBlueInvoice: (
    applicationId: number,
    payload: { version: number; invoiceNo?: string; provider?: string; taxRate?: number }
  ) =>
    apiRequest<IssuedBlueInvoiceAdminResult>(`/api/admin/v1/invoice-applications/${applicationId}/issue`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  submitApplication: (applicationId: number, version = 0) =>
    apiRequest(`/api/admin/v1/invoice-applications/${applicationId}/submit`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
  redFlush: (invoiceId: number, redInvoiceNo: string, version = 0) =>
    apiRequest(`/api/admin/v1/invoices/${invoiceId}/red-flush?version=${version}&redInvoiceNo=${encodeURIComponent(redInvoiceNo)}`, {
      method: 'POST',
    }),
  downloadInvoicePdf: (invoiceId: number | string, invoiceNo?: string) =>
    apiDownloadBlob(
      `/api/admin/v1/invoices/${invoiceId}/pdf`,
      `${(invoiceNo || `invoice-${invoiceId}`).replace(/[^A-Za-z0-9._-]/g, '_')}.pdf`
    ),
  getDownloadUrl: (invoiceId: number | string) =>
    apiRequest<InvoiceFileLinksView>(`/api/admin/v1/invoices/${invoiceId}/download-url`, {
      method: 'GET',
    }),
  syncNuonuoFiles: (
    invoiceId: number | string,
    payload?: {
      providerSerialNo?: string;
      pdfUrl?: string;
      ofdUrl?: string;
      xmlUrl?: string;
      imgUrls?: string;
    }
  ) =>
    apiRequest<InvoiceFileLinksView>(`/api/admin/v1/invoices/${invoiceId}/sync-nuonuo-files`, {
      method: 'POST',
      body: JSON.stringify(payload ?? {}),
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
  listPaymentRequests: (status?: string) => {
    const suffix = status ? `?status=${encodeURIComponent(status)}` : '';
    return apiRequest(`/api/admin/v1/payment-requests${suffix}`, { method: 'GET' });
  },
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
    apiRequest(`/api/admin/v1/owner-settlements/${batchId}/approve?version=${version}`, {
      method: 'POST',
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

export interface SagaStatusBucket {
  sagaType: string;
  status: string;
  count: number;
}

export interface SagaDiscrepancyItem {
  sagaId: number;
  sagaType: string;
  sagaKey: string;
  status: string;
  discrepancyKind: string;
  attemptCount: number;
  lastError: string | null;
  nextRetryAt: string | null;
  leaseUntil: string | null;
  updatedAt: string | null;
  failedStepName: string | null;
  failedStepStatus: string | null;
  failedStepError: string | null;
}

export interface UnreconciledRefundReservationItem {
  reservationId: number;
  reservationNo: string;
  refundRequestId: string;
  reservedAmount: number | null;
  currency: string | null;
  createdAt: string | null;
  sagaId: number | null;
  sagaStatus: string | null;
  sagaLastError: string | null;
  discrepancyKind: string;
}

export interface SagaDiscrepancyReport {
  evaluatedAt: string;
  manualInterventionCount: number;
  retryWaitCount: number;
  leaseExpiredCount: number;
  unknownStepCount: number;
  unreconciledRefundReservationCount: number;
  healthy: boolean;
  statusBreakdown: SagaStatusBucket[];
  sagaDiscrepancies: SagaDiscrepancyItem[];
  unreconciledRefundReservations: UnreconciledRefundReservationItem[];
  recordedExceptionNos: string[];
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
  getSagaDiscrepancies: (params?: { staleThresholdMinutes?: number; limit?: number }) => {
    const qs = new URLSearchParams();
    if (params?.staleThresholdMinutes != null) {
      qs.set('staleThresholdMinutes', String(params.staleThresholdMinutes));
    }
    if (params?.limit != null) {
      qs.set('limit', String(params.limit));
    }
    const suffix = qs.toString() ? `?${qs.toString()}` : '';
    return apiRequest<SagaDiscrepancyReport>(
      `/api/admin/v1/reconciliation/saga-discrepancies${suffix}`,
      { method: 'GET' }
    );
  },
  checkSagaDiscrepancies: (payload?: { staleThresholdMinutes?: number; limit?: number }) =>
    apiRequest<SagaDiscrepancyReport>('/api/admin/v1/reconciliation/saga-discrepancies/check', {
      method: 'POST',
      body: JSON.stringify({
        staleThresholdMinutes: payload?.staleThresholdMinutes ?? 15,
        limit: payload?.limit ?? 100,
      }),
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
  confirmBankReceipt: (withdrawId: number, version: number, bankReceiptNo: string, remark?: string) =>
    apiRequest<WithdrawAdminItem>(`/api/admin/v1/withdraws/${withdrawId}/confirm-bank-receipt`, {
      method: 'POST',
      body: JSON.stringify({ version, bankReceiptNo, remark: remark || undefined }),
    }),
  reconcileUnknown: (withdrawId: number, version: number) =>
    apiRequest<WithdrawAdminItem>(`/api/admin/v1/withdraws/${withdrawId}/reconcile-unknown`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
};

// ---- Rent Pricing Rules & Utility Tariff Policies ----

export type RentChargeMode = 'FIXED_MONTHLY' | 'UNIT_AREA_MONTHLY' | 'UNIT_AREA_DAILY';
export type RentPaymentCycle = 'MONTHLY' | 'QUARTERLY' | 'SEMI_ANNUAL' | 'ANNUAL';
export type RentRoundingMode = 'HALF_UP' | 'DOWN' | 'CEIL';

export interface RentPricingRuleItem {
  id: number;
  tenantId: number;
  ruleCode: string;
  ruleName: string;
  chargeMode: RentChargeMode;
  unitPrice: number;
  currency: string;
  paymentCycle: RentPaymentCycle;
  cycleMonths: number;
  freeRentDays: number;
  escalationRatePct: number;
  escalationIntervalMonths: number;
  lateFeeDailyRatePct: number;
  graceDays: number;
  roundingMode: RentRoundingMode;
  status: 'ACTIVE' | 'INACTIVE';
  effectiveFrom: string;
  effectiveTo: string | null;
  remark: string | null;
  version: number;
  updatedAt: string;
}

export interface CreateRentRulePayload {
  ruleCode: string;
  ruleName: string;
  chargeMode: RentChargeMode;
  unitPrice: number;
  currency?: string;
  paymentCycle: RentPaymentCycle;
  freeRentDays: number;
  escalationRatePct: number;
  escalationIntervalMonths: number;
  lateFeeDailyRatePct: number;
  graceDays: number;
  roundingMode: RentRoundingMode;
  effectiveFrom: string;
  effectiveTo?: string | null;
  remark?: string;
}

export interface RentPeriodPreview {
  periodNo: number;
  periodStart: string;
  periodEnd: string;
  days: number;
  freeDaysApplied: number;
  escalationStep: number;
  monthlyRate: number;
  grossAmount: number;
  freeDiscount: number;
  payableAmount: number;
  formulaDesc: string;
}

export interface RentScheduleSimulationResult {
  chargeMode: RentChargeMode;
  paymentCycle: RentPaymentCycle;
  roundingMode: RentRoundingMode;
  areaSqm: number;
  baseMonthlyRent: number;
  periodCount: number;
  totalDays: number;
  totalFreeDaysApplied: number;
  totalGrossAmount: number;
  totalFreeRentDiscount: number;
  totalPayableAmount: number;
  averageMonthlyRent: number;
  overdueDays: number;
  chargeableOverdueDays: number;
  estimatedLateFee: number;
  periods: RentPeriodPreview[];
}

export type UtilityPricingMode = 'FLAT' | 'TIERED' | 'TIME_OF_USE';
export type UtilityAllocationMethod = 'DIRECT' | 'AREA_RATIO' | 'HEADCOUNT';

export interface UtilityTariffTierItem {
  tierNo: number;
  thresholdFrom: number;
  thresholdTo: number | null;
  timeBucket: string | null;
  unitPrice: number;
}

export interface UtilityTariffPlanItem {
  id: number;
  tenantId: number;
  tariffCode: string;
  tariffName: string;
  utilityType: string;
  pricingMode: UtilityPricingMode;
  currency: string;
  unitCode: string;
  versionNo: number;
  status: 'ACTIVE' | 'INACTIVE';
  effectiveFrom: string;
  effectiveTo: string | null;
  meterMultiplierDefault: number;
  lossFactorPct: number;
  allocationMethod: UtilityAllocationMethod;
  minChargeAmount: number;
  peakHoursDesc: string | null;
  remark: string | null;
  updatedAt: string;
  tiers: UtilityTariffTierItem[];
}

export interface CreateUtilityTariffPayload {
  tariffPlanCode: string;
  tariffName: string;
  chargeType: 'WATER' | 'ELECTRICITY' | 'GAS';
  tariffMode: UtilityPricingMode;
  currency?: string;
  flatUnitPrice?: number;
  tiers?: Array<{ tierCode: string; upperBound: number | null; unitPrice: number }>;
  timeOfUseRates?: Array<{ periodCode: string; unitPrice: number }>;
  meterMultiplierDefault?: number;
  lossFactorPct?: number;
  allocationMethod?: UtilityAllocationMethod;
  minChargeAmount?: number;
  peakHoursDesc?: string;
  remark?: string;
}

export interface UtilityTraceItem {
  label: string;
  rangeDesc: string;
  usage: number;
  unitPrice: number;
  amount: number;
}

export interface UtilitySimulationResult {
  tariffPlanId: number | null;
  tariffCode: string;
  utilityType: string;
  pricingMode: UtilityPricingMode;
  unitCode: string;
  readingDelta: number | null;
  meterMultiplier: number;
  rawUsage: number;
  lossFactorPct: number;
  lossUsage: number;
  billableUsage: number;
  subtotalAmount: number;
  minChargeAmount: number;
  minChargeApplied: boolean;
  totalAmount: number;
  traceItems: UtilityTraceItem[];
  calculationTraceJson: string;
}

export const billingRuleApi = {
  listRentRules: (status?: string) => {
    const suffix = status ? `?status=${encodeURIComponent(status)}` : '';
    return apiRequest<{ items: RentPricingRuleItem[] }>(`/api/admin/v1/billing/rent-rules${suffix}`, { method: 'GET' });
  },
  createRentRule: (payload: CreateRentRulePayload) =>
    apiRequest<RentPricingRuleItem>('/api/admin/v1/billing/rent-rules', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  updateRentRuleStatus: (ruleId: number, status: 'ACTIVE' | 'INACTIVE', version: number) =>
    apiRequest<RentPricingRuleItem>(`/api/admin/v1/billing/rent-rules/${ruleId}/status`, {
      method: 'POST',
      body: JSON.stringify({ status, version }),
    }),
  simulateRentSchedule: (payload: {
    ruleId?: number;
    chargeMode?: RentChargeMode;
    unitPrice?: number;
    areaSqm?: number;
    paymentCycle?: RentPaymentCycle;
    freeRentDays?: number;
    escalationRatePct?: number;
    escalationIntervalMonths?: number;
    lateFeeDailyRatePct?: number;
    graceDays?: number;
    roundingMode?: RentRoundingMode;
    startDate: string;
    endDate: string;
    overdueDays?: number;
  }) =>
    apiRequest<RentScheduleSimulationResult>('/api/admin/v1/billing/rent-rules/simulate', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listUtilityTariffs: (params?: { utilityType?: string; status?: string }) => {
    const qs = new URLSearchParams();
    if (params?.utilityType) qs.set('utilityType', params.utilityType);
    if (params?.status) qs.set('status', params.status);
    const suffix = qs.toString() ? `?${qs.toString()}` : '';
    return apiRequest<{ items: UtilityTariffPlanItem[] }>(`/api/admin/v1/utility-tariffs${suffix}`, { method: 'GET' });
  },
  createUtilityTariff: (payload: CreateUtilityTariffPayload) =>
    apiRequest<UtilityTariffPlanItem>('/api/admin/v1/utility-tariffs', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  updateUtilityTariffStatus: (
    tariffPlanId: number,
    status: 'ACTIVE' | 'INACTIVE',
    expectedStatus: 'ACTIVE' | 'INACTIVE',
  ) =>
    apiRequest<UtilityTariffPlanItem>(`/api/admin/v1/utility-tariffs/${tariffPlanId}/status`, {
      method: 'POST',
      body: JSON.stringify({ status, expectedStatus }),
    }),
  simulateUtilityCharge: (payload: {
    tariffPlanId?: number;
    utilityType?: string;
    pricingMode?: UtilityPricingMode;
    startReading?: number | null;
    endReading?: number | null;
    meterMultiplier?: number | null;
    usageQuantity?: number | null;
    lossFactorPct?: number | null;
    minChargeAmount?: number | null;
    peakUsage?: number | null;
    flatUsage?: number | null;
    valleyUsage?: number | null;
  }) =>
    apiRequest<UtilitySimulationResult>('/api/admin/v1/billing/utility/simulate', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};
