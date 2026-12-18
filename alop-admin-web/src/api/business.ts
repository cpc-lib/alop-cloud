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
  listReservations: (status?: string) =>
    apiRequest(`/api/admin/v1/reservations${status ? `?status=${encodeURIComponent(status)}` : ''}`, { method: 'GET' }),
  getReservation: (reservationId: number) =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}`, { method: 'GET' }),
  createReservation: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/reservations', { method: 'POST', body: JSON.stringify(payload) }),
  confirmReservation: (reservationId: number, version = 0) =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}/confirm`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
  cancelReservation: (reservationId: number, version = 0, reason = 'Cancelled in Admin') =>
    apiRequest(`/api/admin/v1/reservations/${reservationId}/cancel`, {
      method: 'POST',
      body: JSON.stringify({ version, reason }),
    }),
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
  convertLead: (leadId: number, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/leads/${leadId}/convert`, { method: 'POST', body: JSON.stringify(payload) }),
  createCustomer: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/customers', { method: 'POST', body: JSON.stringify(payload) }),
  getCustomer: (customerId: number) =>
    apiRequest(`/api/admin/v1/customers/${customerId}`, { method: 'GET' }),
  createOpportunity: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/opportunities', { method: 'POST', body: JSON.stringify(payload) }),
  createQuotation: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/quotations', { method: 'POST', body: JSON.stringify(payload) }),
};
