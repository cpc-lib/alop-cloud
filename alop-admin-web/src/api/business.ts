import { apiRequest } from '@/api/client';

export const assetApi = {
  createAsset: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/assets', { method: 'POST', body: JSON.stringify(payload) }),
  submitAsset: (assetId: number, version = 0) =>
    apiRequest(`/api/admin/v1/assets/${assetId}/submit?version=${version}`, { method: 'POST' }),
  createResource: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/resources', { method: 'POST', body: JSON.stringify(payload) }),
  checkAvailability: (resourceId: number, startTime: string, endTime: string) =>
    apiRequest(`/api/admin/v1/resources/${resourceId}/availability?startTime=${encodeURIComponent(startTime)}&endTime=${encodeURIComponent(endTime)}`, { method: 'GET' }),
};

export const reservationApi = {
  createReservation: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/reservations', { method: 'POST', body: JSON.stringify(payload) }),
  cancelReservation: (reservationId: number, version = 0) =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}/cancel?version=${version}`, { method: 'POST' }),
};

export const agreementApi = {
  createAgreement: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/agreements', { method: 'POST', body: JSON.stringify(payload) }),
  submitAgreement: (agreementId: number, version = 0) =>
    apiRequest(`/api/admin/v1/agreements/${agreementId}/submit?version=${version}`, { method: 'POST' }),
  signAgreement: (agreementId: number, version: number, requestId: string) =>
    apiRequest(`/api/admin/v1/agreements/${agreementId}/sign`, {
      method: 'POST',
      body: JSON.stringify({ version, requestId }),
    }),
};

export const crmApi = {
  createLead: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/leads', { method: 'POST', body: JSON.stringify(payload) }),
  createCustomer: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/customers', { method: 'POST', body: JSON.stringify(payload) }),
  getCustomer: (customerId: number) =>
    apiRequest(`/api/admin/v1/customers/${customerId}`, { method: 'GET' }),
};
