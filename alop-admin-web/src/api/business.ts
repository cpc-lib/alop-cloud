import { apiRequest } from '@/api/client';

export interface ScopedListResult<T> {
  effectiveScope: string;
  allowedOrgIds: number[];
  allowedTeamIds: number[];
  items: T[];
}

export interface ScopedAssetItem {
  id: number;
  assetCode: string;
  assetName: string;
  assetType: string;
  cityCode?: string | null;
  status: string;
  orgId?: number | null;
}

export interface ScopedCustomerItem {
  id: number;
  customerNo: string;
  customerName: string;
  customerType: string;
  status: string;
  orgId?: number | null;
}

export interface ScopedBillItem {
  id: number;
  billNo: string;
  payableAmount: number;
  dueDate?: string | null;
  status: string;
  orgId?: number | null;
}

export const assetApi = {
  listScopedAssets: (limit = 50) =>
    apiRequest<ScopedListResult<ScopedAssetItem>>(`/api/admin/v1/assets?limit=${limit}`, { method: 'GET' }),
  createAsset: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/assets', { method: 'POST', body: JSON.stringify(payload) }),
  submitAsset: (assetId: number | string, version = 0) =>
    apiRequest(`/api/admin/v1/assets/${assetId}/submit?version=${version}`, { method: 'POST' }),
  createResource: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/resources', { method: 'POST', body: JSON.stringify(payload) }),
  updateListingProfile: (resourceId: number | string, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/resources/${resourceId}/listing-profile`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    }),
  listRentableResources: (pageNo = 1, pageSize = 20, city?: string) => {
    const query = new URLSearchParams({ pageNo: String(pageNo), pageSize: String(pageSize) });
    if (city && city !== 'ALL') {
      query.set('city', city);
    }
    return apiRequest(`/api/app/v1/resources?${query.toString()}`, { method: 'GET' });
  },
  listResourceCities: () => apiRequest('/api/app/v1/resources/cities', { method: 'GET' }),
  listCertificates: (assetId: number | string, resourceUnitId?: number | string) =>
    apiRequest(
      `/api/admin/v1/assets/${assetId}/certificates${resourceUnitId ? `?resourceUnitId=${encodeURIComponent(String(resourceUnitId))}` : ''}`,
      { method: 'GET' }
    ),
  addCertificate: (assetId: number | string, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/assets/${assetId}/certificates`, { method: 'POST', body: JSON.stringify(payload) }),
  listOwnershipUnits: (assetId: number | string, resourceUnitId?: number | string) =>
    apiRequest(
      `/api/admin/v1/assets/${assetId}/ownership-units${resourceUnitId ? `?resourceUnitId=${encodeURIComponent(String(resourceUnitId))}` : ''}`,
      { method: 'GET' }
    ),
  addOwnershipUnit: (assetId: number | string, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/assets/${assetId}/ownership-units`, { method: 'POST', body: JSON.stringify(payload) }),
  checkAvailability: (resourceId: number | string, startTime: string, endTime: string) =>
    apiRequest(`/api/admin/v1/resources/${resourceId}/availability?startTime=${encodeURIComponent(startTime)}&endTime=${encodeURIComponent(endTime)}`, { method: 'GET' }),
};

export const searchApi = {
  getListingDashboard: (cityCode?: string, resourceType?: string) => {
    const query = new URLSearchParams();
    if (cityCode) query.set('cityCode', cityCode);
    if (resourceType) query.set('resourceType', resourceType);
    const qs = query.toString();
    return apiRequest(`/api/admin/v1/search/listings/dashboard${qs ? `?${qs}` : ''}`, { method: 'GET' });
  },
};

export const reservationApi = {
  listReservations: (status?: string) =>
    apiRequest(`/api/admin/v1/reservations${status ? `?status=${encodeURIComponent(status)}` : ''}`, { method: 'GET' }),
  getReservation: (reservationId: number | string) =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}`, { method: 'GET' }),
  createReservation: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/reservations', { method: 'POST', body: JSON.stringify(payload) }),
  confirmReservation: (reservationId: number | string, version = 0) =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}/confirm`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
  cancelReservation: (reservationId: number | string, version = 0, reason = 'Cancelled in Admin') =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}/cancel`, {
      method: 'POST',
      body: JSON.stringify({ version, reason }),
    }),
};

export interface AgreementListItem {
  id: number;
  agreementNo: string;
  agreementType: string;
  customerId: number;
  startTime: string | null;
  endTime: string | null;
  currency: string;
  totalAmount: number;
  depositAmount: number;
  status: string;
  version: number;
  previousAgreementId?: number | null;
}

export interface SecurityDepositAccount {
  id: number;
  tenantId: number;
  agreementId: number;
  customerId: number;
  currency: string;
  requiredAmount: number;
  receivedAmount: number;
  deductedAmount: number;
  refundedAmount: number;
  availableBalance: number;
  status: string;
  version: number;
}

export interface SecurityDepositTx {
  id: number;
  depositAccountId: number;
  transactionType: string;
  sourceType: string;
  sourceId: number | null;
  amount: number;
  currency: string;
  occurredAt: string | null;
  reason: string | null;
  createdBy: number | null;
}

export const agreementApi = {
  listAgreements: (status?: string, limit = 50) => {
    const q = new URLSearchParams({ limit: String(limit) });
    if (status) q.set('status', status);
    return apiRequest<{ items: AgreementListItem[] }>(`/api/admin/v1/agreements?${q.toString()}`, { method: 'GET' });
  },
  createAgreement: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/agreements', { method: 'POST', body: JSON.stringify(payload) }),
  submitAgreement: (agreementId: number | string, version = 0) =>
    apiRequest(`/api/admin/v1/agreements/${agreementId}/submit?version=${version}`, { method: 'POST' }),
  signAgreement: (agreementId: number | string, version: number, requestId: string) =>
    apiRequest(`/api/admin/v1/agreements/${agreementId}/sign`, {
      method: 'POST',
      body: JSON.stringify({ version, requestId }),
    }),
  terminateAgreement: (agreementId: number | string, version: number) =>
    apiRequest(`/api/admin/v1/agreements/${agreementId}/terminate?version=${version}`, { method: 'POST' }),
  closeAgreement: (agreementId: number | string, version: number, reason = 'NORMAL_EXPIRY') =>
    apiRequest(
      `/api/admin/v1/agreements/${agreementId}/close?version=${version}&reason=${encodeURIComponent(reason)}`,
      { method: 'POST' },
    ),
};

export interface DepositWithdrawOrderResult {
  withdrawNo: string;
  agreementId: number;
  depositAccountId: number;
  amount: number;
  currency: string;
  channel: string;
  status: string;
  providerBillNo?: string | null;
}

export interface HandoverOrderSummary {
  id: number;
  handoverNo: string;
  agreementId: number;
  handoverType: string;
  plannedAt: string | null;
  completedAt: string | null;
  status: string;
  signedFileId: number | null;
}

export interface HandoverItemSummary {
  id: number;
  handoverOrderId: number;
  itemType: string;
  itemName: string;
  beforeValue: string | null;
  afterValue: string | null;
  amount: number;
  evidenceFileId: number | null;
}

export interface RenewalPrioritySummary {
  id: number;
  agreementId: number;
  customerId: number;
  resourceUnitId: number;
  priorityStart: string | null;
  priorityEnd: string | null;
  priorityMode: string;
  status: string;
  decisionAt: string | null;
  decisionBy: number | null;
  decisionReason: string | null;
}

export interface PrelistingSummary {
  id: number;
  agreementId: number;
  renewalPriorityId: number | null;
  resourceUnitId: number;
  listingNo: string;
  askingMonthlyRent: number;
  currency: string;
  availableFromDate: string;
  earliestPrelistDate: string;
  incumbentCanBid: boolean;
  status: string;
  winningBidId: number | null;
  publishedBy: number | null;
  publishedAt: string | null;
  remark: string | null;
  version: number;
}

export interface BiddingEntrySummary {
  id: number;
  prelistingId: number;
  agreementId: number;
  bidderType: 'INCUMBENT' | 'PROSPECT' | string;
  bidderCustomerId: number;
  bidderName: string;
  bidMonthlyRent: number;
  proposedTermMonths: number;
  currency: string;
  remark: string | null;
  status: 'OPEN' | 'AWARDED' | 'OUTBID' | 'WITHDRAWN' | string;
  version: number;
  createdAt: string | null;
}

export interface RenewalOverview {
  agreementId: number;
  agreementNo: string;
  customerId: number;
  agreementStatus: string;
  currency: string;
  endTime: string | null;
  earliestPrelistDate: string;
  availableFromDate: string;
  daysUntilExpiry: number;
  inPrelistWindow: boolean;
  canPrelist: boolean;
  incumbentCanBid: boolean;
  prelistBlockReason: string | null;
  renewalPriority: RenewalPrioritySummary | null;
  prelisting: PrelistingSummary | null;
  bids: BiddingEntrySummary[];
}

export interface RenewalDepositCarryoverResult {
  scenario: 'INCREASED_TOP_UP' | 'UNCHANGED' | 'DECREASED_REFUNDABLE' | string;
  sourceAgreementId: number;
  targetAgreementId: number;
  sourceAccount: SecurityDepositAccount;
  targetAccount: SecurityDepositAccount;
  carryoverAmount: number;
  shortfallAmount: number;
  excessRefundableAmount: number;
  topUpReceivableNo: string | null;
  topUpReceivableId: number | null;
  idempotentReplay: boolean;
}

export interface DepositTopUpReceiptResult {
  account: SecurityDepositAccount;
  receivedNow: number;
  remainingShortfall: number;
  idempotentReplay: boolean;
}

export const depositApi = {
  getByAgreement: (agreementId: number | string) =>
    apiRequest<SecurityDepositAccount>(`/api/admin/v1/security-deposits/${agreementId}`, { method: 'GET' }),
  listTransactions: (agreementId: number | string) =>
    apiRequest<{ items: SecurityDepositTx[] }>(`/api/admin/v1/security-deposits/${agreementId}/transactions`, {
      method: 'GET',
    }),
  settle: (
    agreementId: number | string,
    payload: {
      version: number;
      deductions: Array<{ receivableId: number; amount: number }>;
      refundRemaining: boolean;
      reason: string;
    },
  ) =>
    apiRequest<SecurityDepositAccount>(`/api/admin/v1/security-deposits/${agreementId}/settle`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  createWithdraw: (
    agreementId: number | string,
    payload: {
      amount?: number;
      channel?: string;
      payeeName: string;
      payeeAccount: string;
      payeeBankName?: string;
      credentialRef?: string;
      reason?: string;
    },
  ) =>
    apiRequest<DepositWithdrawOrderResult>(`/api/admin/v1/security-deposits/${agreementId}/create-withdraw`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  renewalCarryover: (payload: {
    sourceAgreementId: number;
    targetAgreementId: number;
    newRequiredAmount: number;
    carryoverAmountOverride?: number;
    createTopUpReceivable?: boolean;
    topUpDueDate?: string;
    reason?: string;
  }) =>
    apiRequest<RenewalDepositCarryoverResult>('/api/admin/v1/security-deposits/renewal-carryover', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  recordTopUpReceipt: (
    agreementId: number | string,
    payload: {
      version: number;
      amount: number;
      paymentRef?: string;
      reason?: string;
    },
  ) =>
    apiRequest<DepositTopUpReceiptResult>(`/api/admin/v1/security-deposits/${agreementId}/top-up-receipt`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};

export const handoverAdminApi = {
  listByAgreement: (agreementId: number | string) =>
    apiRequest<{ items: HandoverOrderSummary[] }>(`/api/admin/v1/agreements/${agreementId}/handovers`, {
      method: 'GET',
    }),
  ensureMoveOut: (agreementId: number | string) =>
    apiRequest<HandoverOrderSummary>(`/api/admin/v1/agreements/${agreementId}/handovers/move-out`, {
      method: 'POST',
    }),
  listItems: (handoverOrderId: number | string) =>
    apiRequest<{ items: HandoverItemSummary[] }>(`/api/admin/v1/agreements/handovers/${handoverOrderId}/items`, {
      method: 'GET',
    }),
  addItem: (
    handoverOrderId: number | string,
    payload: {
      itemType: string;
      itemName: string;
      beforeValue?: string;
      afterValue?: string;
      unitPrice?: number;
      amount?: number;
      evidenceFileId?: number;
    },
  ) =>
    apiRequest<HandoverItemSummary>(`/api/admin/v1/agreements/handovers/${handoverOrderId}/items`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};

export const renewalAdminApi = {
  getOverview: (agreementId: number | string) =>
    apiRequest<RenewalOverview>(`/api/admin/v1/agreements/${agreementId}/renewal`, { method: 'GET' }),
  openWindow: (agreementId: number | string, priorityMode = 'MATCH_OFFER', windowDays = 90) =>
    apiRequest<RenewalPrioritySummary>(`/api/admin/v1/agreements/${agreementId}/renewal/open`, {
      method: 'POST',
      body: JSON.stringify({ priorityMode, windowDays }),
    }),
  recordDecision: (agreementId: number | string, decision: 'RENEW_REQUESTED' | 'DECLINED', reason?: string) =>
    apiRequest<RenewalPrioritySummary>(`/api/admin/v1/agreements/${agreementId}/renewal/decision`, {
      method: 'POST',
      body: JSON.stringify({ decision, reason }),
    }),
  publishPrelisting: (agreementId: number | string, askingMonthlyRent: number, remark?: string) =>
    apiRequest<PrelistingSummary>(`/api/admin/v1/agreements/${agreementId}/prelisting`, {
      method: 'POST',
      body: JSON.stringify({ askingMonthlyRent, remark }),
    }),
  submitBid: (
    agreementId: number | string,
    payload: {
      bidderType: 'INCUMBENT' | 'PROSPECT';
      bidderCustomerId?: number;
      bidderName?: string;
      bidMonthlyRent: number;
      proposedTermMonths?: number;
      remark?: string;
    },
  ) =>
    apiRequest<BiddingEntrySummary>(`/api/admin/v1/agreements/${agreementId}/prelisting/bids`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  awardBid: (agreementId: number | string, bidId: number | string, prelistingVersion: number) =>
    apiRequest<PrelistingSummary>(`/api/admin/v1/agreements/${agreementId}/prelisting/bids/${bidId}/award`, {
      method: 'POST',
      body: JSON.stringify({ prelistingVersion }),
    }),
  cancelPrelisting: (agreementId: number | string, prelistingVersion: number, reason?: string) =>
    apiRequest<PrelistingSummary>(`/api/admin/v1/agreements/${agreementId}/prelisting/cancel`, {
      method: 'POST',
      body: JSON.stringify({ prelistingVersion, reason }),
    }),
  createDraftFromAwarded: (agreementId: number | string) =>
    apiRequest<AwardedDraftResult>(`/api/admin/v1/agreements/${agreementId}/prelisting/create-draft`, {
      method: 'POST',
    }),
};

export interface AwardedDraftResult {
  agreementId: number;
  agreementNo: string;
  agreementType: string;
  customerId: number;
  resourceUnitId: number;
  startTime: string;
  endTime: string;
  currency: string;
  totalAmount: number;
  depositAmount: number;
  status: string;
  idempotentReplay: boolean;
}

export interface CrmLeadItem {
  id: number;
  tenantId: number;
  leadNo: string;
  source: string;
  name?: string | null;
  ownerUserId?: number | null;
  status: string;
  version: number;
}

export interface CrmOpportunityItem {
  opportunityId: number;
  tenantId: number;
  opportunityNo: string;
  customerId: number;
  opportunityType: string;
  stage: string;
  version: number;
}

export const crmApi = {
  listScopedCustomers: (limit = 50) =>
    apiRequest<ScopedListResult<ScopedCustomerItem>>(`/api/admin/v1/customers?limit=${limit}`, { method: 'GET' }),
  listScopedBills: (limit = 50) =>
    apiRequest<ScopedListResult<ScopedBillItem>>(`/api/admin/v1/bills?limit=${limit}`, { method: 'GET' }),
  listLeads: (status?: string, limit = 30) => {
    const qs = new URLSearchParams({ limit: String(limit) });
    if (status) qs.set('status', status);
    return apiRequest<CrmLeadItem[]>(`/api/admin/v1/leads?${qs.toString()}`, { method: 'GET' });
  },
  createLead: (payload: Record<string, unknown>) =>
    apiRequest<{ leadId: number }>('/api/admin/v1/leads', { method: 'POST', body: JSON.stringify(payload) }),
  convertLead: (leadId: number | string, payload: Record<string, unknown>) =>
    apiRequest<{ leadId: number; customer: { id: number; customerNo: string; customerName: string; version: number } }>(
      `/api/admin/v1/leads/${leadId}/convert`,
      { method: 'POST', body: JSON.stringify(payload) },
    ),
  createCustomer: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/customers', { method: 'POST', body: JSON.stringify(payload) }),
  getCustomer: (customerId: number | string) =>
    apiRequest(`/api/admin/v1/customers/${customerId}`, { method: 'GET' }),
  listOpportunities: (customerId?: number | string, stage?: string, limit = 30) => {
    const qs = new URLSearchParams({ limit: String(limit) });
    if (customerId) qs.set('customerId', String(customerId));
    if (stage) qs.set('stage', stage);
    return apiRequest<CrmOpportunityItem[]>(`/api/admin/v1/opportunities?${qs.toString()}`, { method: 'GET' });
  },
  createOpportunity: (payload: Record<string, unknown>) =>
    apiRequest<CrmOpportunityItem>('/api/admin/v1/opportunities', { method: 'POST', body: JSON.stringify(payload) }),
  advanceOpportunityStage: (
    opportunityId: number | string,
    payload: { version: number; targetStage: string; reason?: string; lostReasonCode?: string },
  ) =>
    apiRequest<CrmOpportunityItem>(`/api/admin/v1/opportunities/${opportunityId}/stage`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  createQuotation: (payload: Record<string, unknown>) =>
    apiRequest<{ quotationId: number; quotationNo: string; quotationVersionId: number; versionNo: number; totalAmount: number; status: string }>(
      '/api/admin/v1/quotations',
      { method: 'POST', body: JSON.stringify(payload) },
    ),
  sendQuotation: (quotationId: number | string, versionNo = 1) =>
    apiRequest(`/api/admin/v1/quotations/${quotationId}/versions/${versionNo}/send`, { method: 'POST' }),
  acceptQuotation: (quotationId: number | string, versionNo = 1) =>
    apiRequest(`/api/admin/v1/quotations/${quotationId}/versions/${versionNo}/accept`, { method: 'POST' }),
  completeViewing: (
    viewingId: number | string,
    payload?: { customerFeedback?: string; intentionLevel?: string; advisorComment?: string },
  ) =>
    apiRequest(`/api/admin/v1/viewings/${viewingId}/complete`, {
      method: 'POST',
      body: JSON.stringify(payload ?? {}),
    }),
};
