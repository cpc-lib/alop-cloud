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
};

export const crmApi = {
  listScopedCustomers: (limit = 50) =>
    apiRequest<ScopedListResult<ScopedCustomerItem>>(`/api/admin/v1/customers?limit=${limit}`, { method: 'GET' }),
  listScopedBills: (limit = 50) =>
    apiRequest<ScopedListResult<ScopedBillItem>>(`/api/admin/v1/bills?limit=${limit}`, { method: 'GET' }),
  createLead: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/leads', { method: 'POST', body: JSON.stringify(payload) }),
  convertLead: (leadId: number | string, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/leads/${leadId}/convert`, { method: 'POST', body: JSON.stringify(payload) }),
  createCustomer: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/customers', { method: 'POST', body: JSON.stringify(payload) }),
  getCustomer: (customerId: number | string) =>
    apiRequest(`/api/admin/v1/customers/${customerId}`, { method: 'GET' }),
  createOpportunity: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/opportunities', { method: 'POST', body: JSON.stringify(payload) }),
  createQuotation: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/quotations', { method: 'POST', body: JSON.stringify(payload) }),
};
